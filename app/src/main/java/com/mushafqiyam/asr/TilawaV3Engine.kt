package com.mushafqiyam.asr

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.mushafqiyam.AppLogger
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Direct ONNX Runtime streaming engine for `Tilawa v3` (`models-v3`).
 * Dynamically inspects `OrtSession.inputInfo` / `outputInfo` so the exact same code runs
 * `tilawa-v3-lite-c16-l256-int8` (74 cache states) and `tilawa-v3-full-c16-l256-int8` (98 states).
 */
class TilawaV3Engine : StreamingAsrEngine {

    companion object {
        private const val TAG = "TilawaV3Engine"
        private const val WINDOW_FRAMES = 45
        private const val SHIFT_FRAMES = 32
        private const val MELS = KaldiFbankExtractor.MELS
        private const val INPUT_NAME_X = "x"
        private const val OUTPUT_LOG_PROBS = "log_probs"
        private const val OUTPUT_SPEECH_STATE = "speech_state"
        private const val MIN_MODEL_BYTES = 10L * 1024L * 1024L
        private const val INTRA_OP_THREADS = 2
        private const val INTER_OP_THREADS = 1
    }

    private class StateSpec(
        val inputName: String,
        val outputName: String,
        val shape: LongArray,
        val javaType: OnnxJavaType,
        val elementCount: Int,
        val byteBuffer: ByteBuffer
    ) {
        val floatBuffer: FloatBuffer? = if (javaType == OnnxJavaType.FLOAT) byteBuffer.asFloatBuffer() else null
        val longBuffer: LongBuffer? = if (javaType == OnnxJavaType.INT64) byteBuffer.asLongBuffer() else null
    }

    private val engineLock = Any()

    @Volatile
    private var initialized = false

    @Volatile
    private var initializedModelPath: String? = null

    @Volatile
    override var modelTierInfo: String = "uninitialized"
        private set

    override val isInitialized: Boolean
        get() = initialized

    override val engineName: String
        get() = "Tilawa-v3 (ORT)"

    private var env: OrtEnvironment? = null
    private var sessionOptions: OrtSession.SessionOptions? = null
    private var session: OrtSession? = null
    private var stateSpecs: List<StateSpec> = emptyList()
    private var requestedOutputs: Set<String> = emptySet()
    private val stateTensors = HashMap<String, OnnxTensor>(128)
    private val feedMap = HashMap<String, OnnxTensor>(128)

    private var xFloatBuffer: FloatBuffer? = null
    private val xShape = longArrayOf(1L, WINDOW_FRAMES.toLong(), MELS.toLong())
    private val logProbsScratch = FloatArray(TilawaV3CtcDecoder.OUTPUT_FRAMES * TilawaV3CtcDecoder.VOCAB_SIZE)
    private val speechStateScratch = FloatArray(TilawaV3CtcDecoder.AUX_FRAMES * TilawaV3CtcDecoder.SPEECH_STATE_CLASSES)

    private val fbankExtractor = KaldiFbankExtractor()
    private val frameQueue = ArrayDeque<FloatArray>(128)
    private val ctcDecoder = TilawaV3CtcDecoder()

    override fun initialize(modelPath: String): Boolean {
        synchronized(engineLock) {
            if (initialized && initializedModelPath == modelPath) {
                AppLogger.i(TAG, "Tilawa v3 already initialized for $modelPath (idempotent)")
                return true
            }
            if (initialized) {
                releaseLocked()
            }

            val modelFile = File(modelPath)
            if (!modelFile.exists() || modelFile.length() < MIN_MODEL_BYTES) {
                AppLogger.e(TAG, "Invalid model file: $modelPath (exists=${modelFile.exists()}, bytes=${modelFile.length()})")
                return false
            }

            return try {
                val ortEnv = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(INTRA_OP_THREADS)
                    setInterOpNumThreads(INTER_OP_THREADS)
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }
                val ortSession = ortEnv.createSession(modelPath, opts)

                val inputInfo = ortSession.inputInfo
                val outputInfo = ortSession.outputInfo

                if (!inputInfo.containsKey(INPUT_NAME_X)) {
                    throw IllegalStateException("Model missing required input tensor '$INPUT_NAME_X'")
                }
                if (!outputInfo.containsKey(OUTPUT_LOG_PROBS) || !outputInfo.containsKey(OUTPUT_SPEECH_STATE)) {
                    throw IllegalStateException("Model missing required outputs ('$OUTPUT_LOG_PROBS' / '$OUTPUT_SPEECH_STATE')")
                }

                val discoveredSpecs = ArrayList<StateSpec>(inputInfo.size)
                val outNames = HashSet<String>(inputInfo.size + 2).apply {
                    add(OUTPUT_LOG_PROBS)
                    add(OUTPUT_SPEECH_STATE)
                }

                for ((inName, nodeInfo) in inputInfo) {
                    if (inName == INPUT_NAME_X) continue
                    val outName = "new_$inName"
                    if (!outputInfo.containsKey(outName)) {
                        AppLogger.w(TAG, "Skipping unexpected non-cache input '$inName' (no matching '$outName')")
                        continue
                    }
                    val tensorInfo = nodeInfo.info as? TensorInfo
                        ?: throw IllegalStateException("Cache input '$inName' is not a TensorInfo")
                    val javaType = tensorInfo.type
                    val bytesPerElem = when (javaType) {
                        OnnxJavaType.FLOAT -> 4
                        OnnxJavaType.INT64 -> 8
                        else -> throw IllegalStateException("Unsupported cache tensor type $javaType for '$inName'")
                    }
                    val shape = tensorInfo.shape.clone()
                    var elemCountLong = 1L
                    for (dim in shape) {
                        if (dim < 0L) {
                            throw IllegalStateException("Dynamic cache dimension not supported for '$inName': ${shape.contentToString()}")
                        }
                        elemCountLong *= dim
                    }
                    val elemCount = elemCountLong.toInt()
                    val directBuf = ByteBuffer.allocateDirect(elemCount * bytesPerElem).order(ByteOrder.nativeOrder())
                    discoveredSpecs.add(
                        StateSpec(
                            inputName = inName,
                            outputName = outName,
                            shape = shape,
                            javaType = javaType,
                            elementCount = elemCount,
                            byteBuffer = directBuf
                        )
                    )
                    outNames.add(outName)
                }

                if (discoveredSpecs.isEmpty()) {
                    throw IllegalStateException("Model exposed zero cache state tensors; incompatible architecture")
                }

                xFloatBuffer = ByteBuffer
                    .allocateDirect(WINDOW_FRAMES * MELS * 4)
                    .order(ByteOrder.nativeOrder())
                    .asFloatBuffer()

                env = ortEnv
                sessionOptions = opts
                session = ortSession
                stateSpecs = discoveredSpecs
                requestedOutputs = outNames
                frameQueue.clear()
                fbankExtractor.reset()
                ctcDecoder.resetAll()
                rebuildZeroStateTensorsLocked(ortEnv)

                modelTierInfo = when (discoveredSpecs.size) {
                    74 -> "lite (74 states)"
                    98 -> "full (98 states)"
                    else -> "${discoveredSpecs.size} states"
                }
                initializedModelPath = modelPath
                initialized = true
                AppLogger.i(TAG, "Tilawa v3 initialized: tier=$modelTierInfo, model=${modelFile.name} (${modelFile.length()} bytes)")
                true
            } catch (t: Throwable) {
                AppLogger.e(TAG, "Failed to initialize Tilawa v3 engine: ${t.message}", t)
                releaseLocked()
                false
            }
        }
    }

    override fun acceptAudio(samples: FloatArray, length: Int): AsrStepResult? {
        synchronized(engineLock) {
            val ortEnv = env ?: return null
            val ortSession = session ?: return null
            val xBuf = xFloatBuffer ?: return null
            if (!initialized || length <= 0) return null

            val newFrames = fbankExtractor.push(samples, length)
            for (frame in newFrames) {
                frameQueue.addLast(frame)
            }

            if (frameQueue.size < WINDOW_FRAMES) {
                return null
            }

            var stepsExecuted = 0
            var totalElapsedMs = 0L
            var combinedSpeech = SpeechStateSummary.EMPTY
            val combinedDelta = StringBuilder()
            var latestCanonical = ""
            var anyEndpointReset = false

            while (frameQueue.size >= WINDOW_FRAMES) {
                val stepStartNs = System.nanoTime()

                xBuf.clear()
                for (i in 0 until WINDOW_FRAMES) {
                    xBuf.put(frameQueue[i])
                }
                xBuf.flip()

                var xTensor: OnnxTensor? = null
                try {
                    xTensor = OnnxTensor.createTensor(ortEnv, xBuf, xShape)
                    feedMap.clear()
                    feedMap[INPUT_NAME_X] = xTensor
                    feedMap.putAll(stateTensors)

                    ortSession.run(feedMap, requestedOutputs).use { result ->
                        val lpTensor = result.get(OUTPUT_LOG_PROBS).get() as OnnxTensor
                        val lpBuf = lpTensor.floatBuffer
                        lpBuf.rewind()
                        val lpCopy = minOf(lpBuf.remaining(), logProbsScratch.size)
                        lpBuf.get(logProbsScratch, 0, lpCopy)

                        val ssTensor = result.get(OUTPUT_SPEECH_STATE).get() as OnnxTensor
                        val ssBuf = ssTensor.floatBuffer
                        ssBuf.rewind()
                        val ssCopy = minOf(ssBuf.remaining(), speechStateScratch.size)
                        ssBuf.get(speechStateScratch, 0, ssCopy)

                        updateStateTensorsLocked(ortEnv, result)
                    }
                } finally {
                    try { xTensor?.close() } catch (_: Throwable) {}
                    feedMap.remove(INPUT_NAME_X)
                }

                repeat(SHIFT_FRAMES) {
                    if (frameQueue.isNotEmpty()) frameQueue.removeFirst()
                }

                val stepOut = ctcDecoder.processStep(logProbsScratch, speechStateScratch)
                latestCanonical = stepOut.cumulativeCanonicalText
                if (stepOut.deltaRawTokens.isNotEmpty()) combinedDelta.append(stepOut.deltaRawTokens)
                combinedSpeech += stepOut.speechState
                if (stepOut.didEndpointReset) anyEndpointReset = true

                stepsExecuted++
                totalElapsedMs += (System.nanoTime() - stepStartNs) / 1_000_000L
            }

            return AsrStepResult(
                cumulativeCanonicalText = latestCanonical,
                deltaRawTokens = combinedDelta.toString(),
                speechState = combinedSpeech,
                didEndpointReset = anyEndpointReset,
                stepElapsedMs = totalElapsedMs,
                stepsExecuted = stepsExecuted
            )
        }
    }

    private fun updateStateTensorsLocked(ortEnv: OrtEnvironment, result: OrtSession.Result) {
        for (spec in stateSpecs) {
            val outTensor = result.get(spec.outputName).get() as OnnxTensor
            val newTensor = when (spec.javaType) {
                OnnxJavaType.FLOAT -> {
                    val dst = spec.floatBuffer!!
                    val src = outTensor.floatBuffer
                    src.rewind()
                    dst.clear()
                    dst.put(src)
                    dst.rewind()
                    OnnxTensor.createTensor(ortEnv, dst, spec.shape)
                }
                OnnxJavaType.INT64 -> {
                    val dst = spec.longBuffer!!
                    val src = outTensor.longBuffer
                    src.rewind()
                    dst.clear()
                    dst.put(src)
                    dst.rewind()
                    OnnxTensor.createTensor(ortEnv, dst, spec.shape)
                }
                else -> throw IllegalStateException("Unsupported cache type: ${spec.javaType}")
            }
            val oldTensor = stateTensors.put(spec.inputName, newTensor)
            try { oldTensor?.close() } catch (_: Throwable) {}
        }
    }

    private fun rebuildZeroStateTensorsLocked(ortEnv: OrtEnvironment) {
        closeStateTensorsLocked()
        for (spec in stateSpecs) {
            spec.byteBuffer.clear()
            for (i in 0 until spec.byteBuffer.capacity()) {
                spec.byteBuffer.put(0.toByte())
            }
            spec.byteBuffer.clear()
            val tensor = when (spec.javaType) {
                OnnxJavaType.FLOAT -> {
                    val fb = spec.floatBuffer!!
                    fb.clear()
                    OnnxTensor.createTensor(ortEnv, fb, spec.shape)
                }
                OnnxJavaType.INT64 -> {
                    val lb = spec.longBuffer!!
                    lb.clear()
                    OnnxTensor.createTensor(ortEnv, lb, spec.shape)
                }
                else -> throw IllegalStateException("Unsupported cache type: ${spec.javaType}")
            }
            stateTensors[spec.inputName] = tensor
        }
    }

    private fun closeStateTensorsLocked() {
        for (tensor in stateTensors.values) {
            try { tensor.close() } catch (_: Throwable) {}
        }
        stateTensors.clear()
        feedMap.clear()
    }

    override fun resetUtterance() {
        synchronized(engineLock) {
            ctcDecoder.resetUtterance()
        }
    }

    override fun resetAll() {
        synchronized(engineLock) {
            fbankExtractor.reset()
            frameQueue.clear()
            ctcDecoder.resetAll()
            val ortEnv = env
            if (initialized && ortEnv != null) {
                try {
                    rebuildZeroStateTensorsLocked(ortEnv)
                } catch (t: Throwable) {
                    AppLogger.w(TAG, "Error resetting Tilawa v3 state tensors: ${t.message}")
                }
            }
        }
    }

    override fun release() {
        synchronized(engineLock) {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        initialized = false
        initializedModelPath = null
        modelTierInfo = "uninitialized"
        frameQueue.clear()
        fbankExtractor.reset()
        ctcDecoder.resetAll()
        closeStateTensorsLocked()
        try { session?.close() } catch (_: Throwable) {}
        session = null
        try { sessionOptions?.close() } catch (_: Throwable) {}
        sessionOptions = null
        // Do not close OrtEnvironment singleton; it is process-scoped in ORT Java.
        env = null
        xFloatBuffer = null
        stateSpecs = emptyList()
        requestedOutputs = emptySet()
        AppLogger.i(TAG, "Tilawa v3 engine released")
    }
}
