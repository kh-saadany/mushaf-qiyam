package com.mushafqiyam.asr

import kotlin.math.exp

/**
 * Stateful greedy CTC + `speech_state` decoder for `Tilawa v3`.
 * Preserves cross-window CTC deduplication (`prev` from `v2.5.1/listener.ts`),
 * suppresses `non_speech` noise hallucinations using calibrated softmax probability (>= 0.65
 * from `v2.5.1/engine/gating.ts`), maintains a bounded rolling utterance buffer,
 * and triggers soft utterance resets on sustained blank chunks without discarding encoder cache.
 */
class TilawaV3CtcDecoder(
    private val endpointSilenceChunks: Int = ENDPOINT_SILENCE_CHUNKS,
    private val maxRawUtteranceChars: Int = MAX_RAW_UTTERANCE_CHARS
) {

    companion object {
        const val VOCAB_SIZE = TilawaV3PhonemeProjector.VOCAB_SIZE
        const val OUTPUT_FRAMES = 8
        const val AUX_FRAMES = 16
        const val SPEECH_STATE_CLASSES = 3
        const val ENDPOINT_SILENCE_CHUNKS = 6 // ~1.92 s (6 * 320 ms) to preserve 4-6 count madds
        const val MAX_RAW_UTTERANCE_CHARS = 240
        const val NON_SPEECH_SUPPRESS_ABOVE = 0.65f
        private const val TRIM_KEEP_CHARS = 160
    }

    data class StepDecodeOutput(
        val cumulativeCanonicalText: String,
        val deltaRawTokens: String,
        val speechState: SpeechStateSummary,
        val didEndpointReset: Boolean
    )

    private var prevTokenId: Int = TilawaV3PhonemeProjector.BLANK_ID
    private val rawUtterance = StringBuilder(256)
    private var consecutiveSilentChunks: Int = 0

    fun processStep(logProbs: FloatArray, speechStateLogits: FloatArray): StepDecodeOutput {
        val summary = summarizeSpeechState(speechStateLogits)
        val suppressNonSpeech = meanNonSpeechProb(speechStateLogits) >= NON_SPEECH_SUPPRESS_ABOVE

        val deltaBuilder = StringBuilder(OUTPUT_FRAMES)
        var localPrev = prevTokenId

        val availableFrames = minOf(OUTPUT_FRAMES, logProbs.size / VOCAB_SIZE)
        for (t in 0 until availableFrames) {
            val base = t * VOCAB_SIZE
            var bestId = 0
            var bestVal = logProbs[base]
            for (v in 1 until VOCAB_SIZE) {
                val valV = logProbs[base + v]
                if (valV > bestVal) {
                    bestVal = valV
                    bestId = v
                }
            }

            if (bestId != TilawaV3PhonemeProjector.BLANK_ID && bestId != localPrev) {
                if (bestId != TilawaV3PhonemeProjector.FOREIGN_ID) {
                    val ch = TilawaV3PhonemeProjector.tokenChar(bestId)
                    if (ch != null) deltaBuilder.append(ch)
                }
            }
            localPrev = bestId
        }

        prevTokenId = localPrev

        val delta = deltaBuilder.toString()
        var didEndpointReset = false

        when {
            suppressNonSpeech -> {
                consecutiveSilentChunks++
            }
            delta.isNotEmpty() -> {
                appendDelta(delta)
                consecutiveSilentChunks = 0
            }
            else -> {
                // In Tilawa v3, speech_state biases toward 'speech' on pure silence;
                // rely on blank CTC chunks (delta.isEmpty()) for soft utterance endpointing.
                consecutiveSilentChunks++
            }
        }

        if (rawUtterance.isNotEmpty() && consecutiveSilentChunks >= endpointSilenceChunks) {
            resetUtterance()
            didEndpointReset = true
        }

        val cumulativeCanonical = if (rawUtterance.isEmpty()) {
            ""
        } else {
            TilawaV3PhonemeProjector.project(rawUtterance.toString())
        }

        return StepDecodeOutput(
            cumulativeCanonicalText = cumulativeCanonical,
            deltaRawTokens = if (suppressNonSpeech) "" else delta,
            speechState = summary,
            didEndpointReset = didEndpointReset
        )
    }

    private fun meanNonSpeechProb(logits: FloatArray): Float {
        val frames = minOf(AUX_FRAMES, logits.size / SPEECH_STATE_CLASSES)
        if (frames <= 0) return 0f
        var sum = 0.0
        for (t in 0 until frames) {
            val base = t * SPEECH_STATE_CLASSES
            val l0 = logits[base].toDouble()
            val l1 = logits[base + 1].toDouble()
            val l2 = logits[base + 2].toDouble()
            val m = maxOf(l0, l1, l2)
            val e0 = exp(l0 - m)
            val e1 = exp(l1 - m)
            val e2 = exp(l2 - m)
            sum += e2 / (e0 + e1 + e2)
        }
        return (sum / frames).toFloat()
    }

    private fun summarizeSpeechState(logits: FloatArray): SpeechStateSummary {
        var silence = 0
        var speech = 0
        var nonSpeech = 0
        val frames = minOf(AUX_FRAMES, logits.size / SPEECH_STATE_CLASSES)
        for (t in 0 until frames) {
            val base = t * SPEECH_STATE_CLASSES
            val lSil = logits[base]
            val lSp = logits[base + 1]
            val lNs = logits[base + 2]
            if (lSp >= lSil && lSp >= lNs) {
                speech++
            } else if (lNs >= lSil) {
                nonSpeech++
            } else {
                silence++
            }
        }
        return SpeechStateSummary(speechFrames = speech, silenceFrames = silence, nonSpeechFrames = nonSpeech)
    }

    private fun appendDelta(delta: String) {
        if (delta.isEmpty()) return
        // Avoid leading duplicate word boundary separators
        val startIdx = if (delta[0] == '|' && (rawUtterance.isEmpty() || rawUtterance[rawUtterance.length - 1] == '|')) 1 else 0
        if (startIdx < delta.length) {
            rawUtterance.append(delta, startIdx, delta.length)
        }
        if (rawUtterance.length > maxRawUtteranceChars) {
            val minCut = (rawUtterance.length - TRIM_KEEP_CHARS).coerceAtLeast(1)
            val boundaryIdx = rawUtterance.indexOf('|', startIndex = minCut)
            if (boundaryIdx in 1 until rawUtterance.length - 1) {
                rawUtterance.delete(0, boundaryIdx + 1)
            } else {
                val earlierBoundary = rawUtterance.indexOf('|')
                if (earlierBoundary in 0 until rawUtterance.length - 1) {
                    rawUtterance.delete(0, earlierBoundary + 1)
                } else {
                    rawUtterance.delete(0, (rawUtterance.length - TRIM_KEEP_CHARS).coerceAtLeast(0))
                }
            }
        }
    }

    fun resetUtterance() {
        rawUtterance.setLength(0)
        prevTokenId = TilawaV3PhonemeProjector.BLANK_ID
        consecutiveSilentChunks = 0
    }

    fun resetAll() {
        resetUtterance()
    }
}
