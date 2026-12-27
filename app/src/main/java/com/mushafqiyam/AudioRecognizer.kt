package com.mushafqiyam

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import com.mushafqiyam.asr.SpeechStateSummary
import com.mushafqiyam.asr.StreamingAsrEngine
import com.mushafqiyam.asr.TilawaModelManager
import com.mushafqiyam.asr.TilawaModelTier
import com.mushafqiyam.asr.TilawaV3Engine
import com.mushafqiyam.asr.TilawaV3PhonemeProjector
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * AudioRecognizer: Real-time Streaming Automatic Speech Recognition for the Holy Quran.
 * Coordinates microphone capture (VOICE_RECOGNITION with MIC fallback), bounded producer/consumer
 * queueing, thermal silence gating, diagnostics (AudioDiag / MemoryDiag), and a pluggable
 * [StreamingAsrEngine] (default: [TilawaV3Engine] via ONNX Runtime).
 */
class AudioRecognizer(
    context: Context,
    private val engine: StreamingAsrEngine = TilawaV3Engine()
) {

    private val appContext: Context = context.applicationContext

    companion object {
        private const val TAG = "AudioRecognizer"
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SAMPLES = 640 // 40ms audio chunk
        private const val MAX_QUEUED_CHUNKS = 100 // ~4 seconds bounded ring buffer
        private const val MIN_MODEL_BYTES = 10L * 1024L * 1024L
        private val MODEL_CANDIDATES = listOf(
            "tilawa-v3-lite-c16-l256-int8-1.onnx",
            "tilawa-v3-full-c16-l256-int8-1.onnx",
            "tilawa-v3.int8.onnx"
        )
    }

    private var audioRecord: AudioRecord? = null
    private val isRecording = AtomicBoolean(false)
    private var captureThread: Thread? = null
    private var inferenceThread: Thread? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    val isEngineInitialized: Boolean
        get() = engine.isInitialized

    @Volatile
    var activeModelTier: TilawaModelTier = TilawaModelTier.LITE
        private set

    val activeEngineInfo: String
        get() = "${engine.engineName} [${engine.modelTierInfo}]"

    @Volatile
    var pendingStartListening: Boolean = false

    private val queueLock = Object()
    private val pcmQueue = ArrayDeque<FloatArray>(MAX_QUEUED_CHUNKS)
    private val pendingPartialRef = AtomicReference<String?>(null)
    private val partialDispatchRunnable = Runnable {
        val latest = pendingPartialRef.getAndSet(null) ?: return@Runnable
        try {
            onPartialResult?.invoke(latest)
        } catch (t: Throwable) {
            AppLogger.e(TAG, "Exception in onPartialResult: ${t.message}", t)
            CrashHandler.recordException(appContext, TAG, "Exception in onPartialResult", t)
        }
    }

    @Volatile
    private var lastSpeechTimestampMs = System.currentTimeMillis()
    private var lastAudioLevelPostMs = 0L

    @Volatile
    private var lastEmittedProjected: String = ""

    // Lightweight audio diagnostics counters
    @Volatile
    private var diagPeakRms: Float = 0f
    @Volatile
    private var diagRmsSum: Double = 0.0
    @Volatile
    private var diagRmsChunks: Int = 0
    @Volatile
    private var diagStepCount: Int = 0
    @Volatile
    private var diagStepElapsedMsSum: Long = 0L
    @Volatile
    private var diagSpeechStateSum: SpeechStateSummary = SpeechStateSummary.EMPTY
    @Volatile
    private var diagDroppedChunks: Int = 0

    // Callbacks for UI updates
    var onAudioLevel: ((Float) -> Unit)? = null
    var onPartialResult: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onMemoryUpdate: ((String) -> Unit)? = null

    private fun resolveFilePath(modelDirInAssets: String, fileName: String): String? {
        val targetDir = File(appContext.filesDir, modelDirInAssets)
        val internalFile = File(targetDir, fileName)
        if (internalFile.exists() && internalFile.length() > 0) {
            AppLogger.i(TAG, "Found existing $fileName in storage (${internalFile.length()} bytes): ${internalFile.absolutePath}")
            return internalFile.absolutePath
        }

        return try {
            targetDir.mkdirs()
            val tmpFile = File(targetDir, "$fileName.tmp")
            if (tmpFile.exists()) tmpFile.delete()

            appContext.assets.open("$modelDirInAssets/$fileName").use { input ->
                FileOutputStream(tmpFile).use { output ->
                    input.copyTo(output)
                }
            }

            if (tmpFile.exists() && tmpFile.length() > 0) {
                if (internalFile.exists()) internalFile.delete()
                val renamed = tmpFile.renameTo(internalFile)
                if (renamed && internalFile.exists()) {
                    AppLogger.i(TAG, "Copied and atomically committed $fileName from APK assets (${internalFile.length()} bytes): ${internalFile.absolutePath}")
                    internalFile.absolutePath
                } else {
                    AppLogger.e(TAG, "Failed to rename $tmpFile to $internalFile")
                    null
                }
            } else {
                AppLogger.w(TAG, "Temporary asset copy failed or zero bytes for $fileName")
                null
            }
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Could not resolve asset $modelDirInAssets/$fileName: ${t.localizedMessage}")
            null
        }
    }

    /**
     * Initializes the configured [StreamingAsrEngine] (default: Tilawa v3 via ONNX Runtime).
     * Separates model storage under `filesDir/tilawa_v3_model` to avoid colliding with legacy Sherpa v3.1 models.
     */
    fun initEngine(modelDirInAssets: String = "tilawa_v3_model"): Boolean {
        if (engine.isInitialized) {
            AppLogger.i(TAG, "${engine.engineName} already initialized (idempotent)")
            if (pendingStartListening) {
                pendingStartListening = false
                startListening()
            }
            return true
        }
        return try {
            AppLogger.i(TAG, "Initializing ${engine.engineName} (Dir: $modelDirInAssets)...")

            // Always ensure LITE fallback exists on disk when bundled in APK
            val litePath = resolveFilePath(modelDirInAssets, TilawaModelTier.LITE.fileName)
            var fallbackPath: String? = litePath
            if (fallbackPath == null) {
                for (candidate in MODEL_CANDIDATES) {
                    val resolved = resolveFilePath(modelDirInAssets, candidate)
                    if (resolved != null) {
                        fallbackPath = resolved
                        break
                    }
                }
            }

            val desiredTier = TilawaModelManager.getEffectiveTier(appContext)
            var initSucceeded = false

            if (desiredTier == TilawaModelTier.FULL) {
                val fullFile = TilawaModelManager.getModelFile(appContext, TilawaModelTier.FULL)
                if (fullFile.exists() && fullFile.length() >= TilawaModelManager.MIN_FULL_MODEL_BYTES) {
                    AppLogger.i(TAG, "Attempting FULL model init: ${fullFile.name} (${fullFile.length()} bytes)")
                    initSucceeded = try {
                        engine.initialize(fullFile.absolutePath)
                    } catch (t: Throwable) {
                        AppLogger.e(TAG, "FULL model init threw exception/OOM; falling back to LITE", t)
                        false
                    }
                    if (initSucceeded) {
                        activeModelTier = TilawaModelTier.FULL
                    } else {
                        try { engine.release() } catch (_: Throwable) {}
                        TilawaModelManager.setSelectedTier(appContext, TilawaModelTier.LITE)
                        AppLogger.w(TAG, "Reset selected model tier to LITE after FULL init failure")
                    }
                } else {
                    TilawaModelManager.setSelectedTier(appContext, TilawaModelTier.LITE)
                }
            }

            if (!initSucceeded) {
                val modelFile = if (fallbackPath != null) File(fallbackPath) else null
                if (fallbackPath != null && modelFile != null && modelFile.exists()) {
                    AppLogger.i(TAG, "Model candidate: ${modelFile.name} (${modelFile.length()} bytes)")

                    if (modelFile.length() < MIN_MODEL_BYTES) {
                        AppLogger.e(TAG, "ABORTING: Model file is suspiciously small (< 10MB, actual: ${modelFile.length()} bytes).")
                        mainHandler.post { onError?.invoke("ملف نموذج التلاوة غير مكتمل (${modelFile.length() / 1024} KB)") }
                        return false
                    }

                    val ok = engine.initialize(fallbackPath)
                    if (!ok) {
                        AppLogger.e(TAG, "${engine.engineName} failed to initialize with $fallbackPath")
                        mainHandler.post { onError?.invoke("تنبيه المحرك: تعذر تهيئة نموذج Tilawa v3") }
                        return false
                    }
                    activeModelTier = if (modelFile.name == TilawaModelTier.FULL.fileName) {
                        TilawaModelTier.FULL
                    } else {
                        TilawaModelTier.LITE
                    }
                    initSucceeded = true
                }
            }

            if (initSucceeded) {
                cleanupLegacyModels()
                AppLogger.i(TAG, "Engine initialized successfully: $activeEngineInfo (tier=${activeModelTier.storageValue})")
                logMemoryUsage("Post-Init")
                if (pendingStartListening) {
                    pendingStartListening = false
                    startListening()
                }
                true
            } else {
                AppLogger.w(TAG, "Tilawa v3 model file missing under $modelDirInAssets")
                mainHandler.post { onError?.invoke("ملف نموذج التلاوة (Tilawa v3) غير متوفر") }
                false
            }
        } catch (e: UnsatisfiedLinkError) {
            AppLogger.e(TAG, "Native ONNX Runtime link error", e)
            mainHandler.post { onError?.invoke("تنبيه المحرك: تعذر ربط مكتبة ONNX Runtime (${e.localizedMessage})") }
            false
        } catch (t: Throwable) {
            AppLogger.e(TAG, "ASR engine init error", t)
            mainHandler.post { onError?.invoke("تنبيه المحرك: ${t.localizedMessage}") }
            false
        }
    }

    private fun cleanupLegacyModels() {
        try {
            val legacyDirs = listOf("tilawa_model", "tilawa_whisper")
            for (dirName in legacyDirs) {
                val dir = File(appContext.filesDir, dirName)
                if (dir.exists()) {
                    dir.deleteRecursively()
                    AppLogger.i(TAG, "Reclaimed space: removed legacy model dir $dirName")
                }
            }
        } catch (_: Throwable) {}
    }

    /**
     * Reports live Java Heap and Native RAM diagnostics.
     */
    fun logMemoryUsage(contextTag: String = "Periodic") {
        try {
            val rt = Runtime.getRuntime()
            val usedHeapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
            val totalHeapMb = rt.totalMemory() / (1024 * 1024)
            val maxHeapMb = rt.maxMemory() / (1024 * 1024)
            val nativeAllocMb = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
            val memStr = "RAM: Heap ${usedHeapMb}MB/${totalHeapMb}MB (Max ${maxHeapMb}MB) | Native: ${nativeAllocMb}MB"
            AppLogger.i("MemoryDiag", "[$contextTag] $memStr")
            mainHandler.post { onMemoryUpdate?.invoke(memStr) }
        } catch (_: Throwable) {}
    }

    /**
     * Projects `tilawa-atomic-v3` token strings into canonical base Arabic words.
     */
    fun projectPhonemesToCanonical(rawPhonemes: String): String =
        TilawaV3PhonemeProjector.project(rawPhonemes)

    private fun enqueuePcmChunk(samples: FloatArray, readSamples: Int) {
        val copy = samples.copyOf(readSamples)
        synchronized(queueLock) {
            if (pcmQueue.size >= MAX_QUEUED_CHUNKS) {
                pcmQueue.removeFirst()
                diagDroppedChunks++
            }
            pcmQueue.addLast(copy)
            queueLock.notifyAll()
        }
    }

    private fun clearPcmQueue() {
        synchronized(queueLock) {
            pcmQueue.clear()
        }
    }

    private fun resetDiagnostics() {
        diagPeakRms = 0f
        diagRmsSum = 0.0
        diagRmsChunks = 0
        diagStepCount = 0
        diagStepElapsedMsSum = 0L
        diagSpeechStateSum = SpeechStateSummary.EMPTY
        diagDroppedChunks = 0
    }

    @SuppressLint("MissingPermission")
    fun startListening(): Boolean {
        if (isRecording.get()) return true
        if (!engine.isInitialized) {
            AppLogger.i(TAG, "${engine.engineName} not initialized yet; queueing pendingStartListening = true")
            pendingStartListening = true
            return false
        }

        return try {
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, channelConfig, audioFormat)
            val bufferSize = maxOf(minBufferSize, SAMPLE_RATE * 2 / 5)

            // Prefer VOICE_RECOGNITION to bypass destructive OEM AGC/NS on Samsung/Android phones.
            // Fall back to MIC if the device rejects VOICE_RECOGNITION initialization.
            var activeSourceName = "VOICE_RECOGNITION"
            var recInstance = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                channelConfig,
                audioFormat,
                bufferSize
            )
            if (recInstance.state != AudioRecord.STATE_INITIALIZED) {
                try { recInstance.release() } catch (_: Throwable) {}
                AppLogger.w(TAG, "VOICE_RECOGNITION AudioRecord failed; falling back to MIC")
                activeSourceName = "MIC"
                recInstance = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    channelConfig,
                    audioFormat,
                    bufferSize
                )
            }
            audioRecord = recInstance

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                try { audioRecord?.release() } catch (_: Throwable) {}
                audioRecord = null
                AppLogger.e(TAG, "AudioRecord failed to initialize (fallback source=$activeSourceName)")
                mainHandler.post { onError?.invoke("فشل في تشغيل الميكروفون") }
                return false
            }

            resetDiagnostics()
            clearPcmQueue()
            engine.resetAll()
            lastEmittedProjected = ""
            lastSpeechTimestampMs = System.currentTimeMillis()

            audioRecord?.startRecording()
            isRecording.set(true)
            logMemoryUsage("Start-Listening")
            AppLogger.i(TAG, "$activeEngineInfo streaming listening started (16kHz Mono, source=$activeSourceName)")

            // 1. Dedicated Inference Consumer Worker Thread
            inferenceThread = thread(start = true, name = "TilawaInferenceThread") {
                AppLogger.i(TAG, "Tilawa v3 Inference Consumer thread started")
                var lastDiagLogMs = System.currentTimeMillis()
                var lastRawLen = 0

                while (isRecording.get()) {
                    try {
                        val now = System.currentTimeMillis()
                        if (now - lastSpeechTimestampMs > 2500L && synchronized(queueLock) { pcmQueue.isEmpty() }) {
                            Thread.sleep(80)
                            continue
                        }

                        val chunk: FloatArray? = synchronized(queueLock) {
                            if (pcmQueue.isEmpty()) {
                                try { queueLock.wait(60L) } catch (_: InterruptedException) {}
                            }
                            if (pcmQueue.isNotEmpty()) pcmQueue.removeFirst() else null
                        }

                        if (chunk != null) {
                            val result = engine.acceptAudio(chunk, chunk.size)
                            if (result != null) {
                                diagStepCount += result.stepsExecuted
                                diagStepElapsedMsSum += result.stepElapsedMs
                                diagSpeechStateSum += result.speechState

                                if (result.deltaRawTokens.isNotEmpty()) {
                                    lastSpeechTimestampMs = System.currentTimeMillis()
                                }

                                val projected = result.cumulativeCanonicalText
                                lastRawLen = projected.length

                                if (projected.isNotBlank() && projected != lastEmittedProjected) {
                                    lastEmittedProjected = projected
                                    AppLogger.i(TAG, "Tilawa v3 delta='${result.deltaRawTokens}' -> Canonical='$projected'")
                                    pendingPartialRef.set(projected)
                                    mainHandler.removeCallbacks(partialDispatchRunnable)
                                    mainHandler.post(partialDispatchRunnable)
                                }

                                if (result.didEndpointReset) {
                                    lastEmittedProjected = ""
                                }
                            }
                        }

                        val afterMs = System.currentTimeMillis()
                        if (afterMs - lastDiagLogMs >= 4000L) {
                            lastDiagLogMs = afterMs
                            logMemoryUsage("Continuous-Inference")
                            val chunks = diagRmsChunks
                            val avgRms = if (chunks > 0) (diagRmsSum / chunks).toFloat() else 0f
                            val peakRms = diagPeakRms
                            val steps = diagStepCount
                            val avgStepMs = if (steps > 0) diagStepElapsedMsSum.toFloat() / steps else 0f
                            val ss = diagSpeechStateSum
                            val dropped = diagDroppedChunks
                            resetDiagnostics()
                            if (steps > 0 && avgStepMs > 0f && activeModelTier == TilawaModelTier.LITE) {
                                TilawaModelManager.saveMeasuredLiteStepMs(appContext, avgStepMs)
                            }
                            AppLogger.i(
                                TAG,
                                "AudioDiag: avgRms=${"%.4f".format(avgRms)} peakRms=${"%.4f".format(peakRms)} chunks=$chunks steps=$steps avgStepMs=${"%.1f".format(avgStepMs)} speech=${ss.speechFrames} sil=${ss.silenceFrames} nonSpeech=${ss.nonSpeechFrames} dropped=$dropped rawLen=$lastRawLen"
                            )
                        }
                    } catch (t: Throwable) {
                        AppLogger.e(TAG, "Error in Tilawa v3 inference loop", t)
                    }
                }
                AppLogger.i(TAG, "Tilawa v3 Inference Consumer thread stopped")
            }

            // 2. Dedicated Audio Capture Producer Thread (never blocks on inference)
            captureThread = thread(start = true, name = "TilawaAudioCaptureThread") {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
                val readChunk = ShortArray(CHUNK_SAMPLES)
                val floatSamples = FloatArray(CHUNK_SAMPLES)
                var streamClearedForSilence = false

                AppLogger.i(TAG, "Audio Capture Producer loop started (16kHz Mono, chunk=$CHUNK_SAMPLES samples)")

                while (isRecording.get()) {
                    try {
                        val readSamples = audioRecord?.read(readChunk, 0, readChunk.size) ?: 0
                        if (readSamples > 0) {
                            var sum = 0.0
                            for (i in 0 until readSamples) {
                                val s = readChunk[i] / 32768.0f
                                floatSamples[i] = s
                                sum += (s.toDouble() * s.toDouble())
                            }
                            val rms = sqrt(sum / readSamples).toFloat()
                            if (rms > diagPeakRms) diagPeakRms = rms
                            diagRmsSum += rms.toDouble()
                            diagRmsChunks++
                            val now = System.currentTimeMillis()
                            if (rms > 0.0025f) {
                                lastSpeechTimestampMs = now
                                streamClearedForSilence = false
                            }

                            if (now - lastAudioLevelPostMs >= 80L) {
                                lastAudioLevelPostMs = now
                                val level = (rms * 5.0f).coerceIn(0.0f, 1.0f)
                                mainHandler.post {
                                    try {
                                        onAudioLevel?.invoke(level)
                                    } catch (_: Throwable) {}
                                }
                            }

                            val silenceDurationMs = now - lastSpeechTimestampMs
                            if (silenceDurationMs <= 3500L) {
                                enqueuePcmChunk(floatSamples, readSamples)
                            } else if (!streamClearedForSilence) {
                                clearPcmQueue()
                                engine.resetAll()
                                lastEmittedProjected = ""
                                streamClearedForSilence = true
                                AppLogger.i(TAG, "Thermal/Silence gate: prolonged silence (>3.5s), cleared queue & reset engine state")
                            }
                        }
                    } catch (t: Throwable) {
                        AppLogger.e(TAG, "Error in audio capture loop", t)
                    }
                }
                AppLogger.i(TAG, "Audio Capture Producer loop stopped")
            }
            true
        } catch (t: Throwable) {
            AppLogger.e(TAG, "Error starting audio recording", t)
            mainHandler.post { onError?.invoke("خطأ: ${t.localizedMessage}") }
            false
        }
    }

    fun resetStream() {
        pendingPartialRef.set(null)
        mainHandler.removeCallbacks(partialDispatchRunnable)
        clearPcmQueue()
        engine.resetAll()
        lastEmittedProjected = ""
        AppLogger.i(TAG, "Audio stream explicitly reset")
    }

    fun stopListening() {
        pendingStartListening = false
        pendingPartialRef.set(null)
        mainHandler.removeCallbacks(partialDispatchRunnable)
        if (!isRecording.get()) return
        isRecording.set(false)

        synchronized(queueLock) {
            queueLock.notifyAll()
        }

        try { captureThread?.join(500) } catch (_: Throwable) {}
        try { inferenceThread?.join(500) } catch (_: Throwable) {}
        pendingPartialRef.set(null)
        mainHandler.removeCallbacks(partialDispatchRunnable)

        try {
            audioRecord?.apply {
                if (state == AudioRecord.STATE_INITIALIZED) stop()
                release()
            }
        } catch (_: Throwable) {}

        audioRecord = null
        captureThread = null
        inferenceThread = null
        clearPcmQueue()

        logMemoryUsage("Stop-Listening")
        AppLogger.i(TAG, "Audio recording and inference worker stopped")
    }

    /**
     * Safely swaps the active ONNX model tier without ever holding two sessions in RAM.
     * Automatically rolls back to LITE if initializing FULL fails or throws OOM.
     */
    @Synchronized
    fun switchModelTier(targetTier: TilawaModelTier): Boolean {
        if (engine.isInitialized && activeModelTier == targetTier) {
            TilawaModelManager.setSelectedTier(appContext, targetTier)
            return true
        }

        val wasListening = isRecording.get()
        stopListening()
        clearPcmQueue()

        // Release active session completely BEFORE loading the replacement model
        try {
            engine.release()
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Error releasing current engine before swap: ${t.localizedMessage}")
        }
        logMemoryUsage("Pre-Switch-${targetTier.storageValue}")

        val targetFile: File? = when (targetTier) {
            TilawaModelTier.FULL -> {
                val f = TilawaModelManager.getModelFile(appContext, TilawaModelTier.FULL)
                if (f.exists() && f.length() >= TilawaModelManager.MIN_FULL_MODEL_BYTES) f else null
            }
            TilawaModelTier.LITE -> {
                val path = resolveFilePath(TilawaModelManager.MODEL_DIR_NAME, TilawaModelTier.LITE.fileName)
                if (path != null) File(path) else null
            }
        }

        var switched = false
        if (targetFile != null) {
            switched = try {
                engine.initialize(targetFile.absolutePath)
            } catch (t: Throwable) {
                AppLogger.e(TAG, "Failed to initialize ${targetTier.storageValue} model during swap", t)
                false
            }
        }

        if (switched) {
            activeModelTier = targetTier
            TilawaModelManager.setSelectedTier(appContext, targetTier)
            logMemoryUsage("Post-Switch-${targetTier.storageValue}")
            AppLogger.i(TAG, "Switched active model tier to ${targetTier.storageValue}: $activeEngineInfo")
            if (wasListening) startListening()
            return true
        }

        // Rollback cleanly to LITE if FULL failed
        if (targetTier == TilawaModelTier.FULL) {
            try { engine.release() } catch (_: Throwable) {}
            TilawaModelManager.setSelectedTier(appContext, TilawaModelTier.LITE)
            val litePath = resolveFilePath(TilawaModelManager.MODEL_DIR_NAME, TilawaModelTier.LITE.fileName)
            if (litePath != null) {
                val restored = try {
                    engine.initialize(litePath)
                } catch (t: Throwable) {
                    AppLogger.e(TAG, "Rollback to LITE failed", t)
                    false
                }
                if (restored) {
                    activeModelTier = TilawaModelTier.LITE
                    logMemoryUsage("Rollback-LITE")
                    AppLogger.w(TAG, "Rolled back cleanly to LITE after FULL swap failure")
                    if (wasListening) startListening()
                }
            }
        }
        return false
    }

    fun release() {
        stopListening()
        try {
            engine.release()
        } catch (t: Throwable) {
            AppLogger.w(TAG, "Error releasing ${engine.engineName}: ${t.localizedMessage}")
        }
        AppLogger.i(TAG, "AudioRecognizer fully released")
    }
}
