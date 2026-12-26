package com.mushafqiyam.asr

/**
 * Aggregated frame counts from Tilawa v3's 20 ms `speech_state` auxiliary head.
 * Class mapping from `models-v3` manifest: 0=silence, 1=speech, 2=non_speech.
 */
data class SpeechStateSummary(
    val speechFrames: Int,
    val silenceFrames: Int,
    val nonSpeechFrames: Int
) {
    val totalFrames: Int
        get() = speechFrames + silenceFrames + nonSpeechFrames

    val isSpeechDominant: Boolean
        get() = speechFrames >= 3 || (speechFrames > 0 && speechFrames >= silenceFrames && speechFrames >= nonSpeechFrames)

    val isNonSpeechDominant: Boolean
        get() = speechFrames < 3 && nonSpeechFrames > speechFrames && nonSpeechFrames >= silenceFrames

    val isSilenceDominant: Boolean
        get() = !isSpeechDominant && !isNonSpeechDominant

    operator fun plus(other: SpeechStateSummary): SpeechStateSummary = SpeechStateSummary(
        speechFrames = speechFrames + other.speechFrames,
        silenceFrames = silenceFrames + other.silenceFrames,
        nonSpeechFrames = nonSpeechFrames + other.nonSpeechFrames
    )

    companion object {
        val EMPTY = SpeechStateSummary(0, 0, 0)
    }
}

/**
 * Output produced after one or more streaming ASR inference steps.
 */
data class AsrStepResult(
    val cumulativeCanonicalText: String,
    val deltaRawTokens: String,
    val speechState: SpeechStateSummary,
    val didEndpointReset: Boolean,
    val stepElapsedMs: Long,
    val stepsExecuted: Int
)

/**
 * Abstraction for an offline, streaming ASR engine backing [com.mushafqiyam.AudioRecognizer].
 */
interface StreamingAsrEngine {
    val isInitialized: Boolean
    val engineName: String
    val modelTierInfo: String

    fun initialize(modelPath: String): Boolean
    fun acceptAudio(samples: FloatArray, length: Int = samples.size): AsrStepResult?
    fun resetUtterance()
    fun resetAll()
    fun release()
}
