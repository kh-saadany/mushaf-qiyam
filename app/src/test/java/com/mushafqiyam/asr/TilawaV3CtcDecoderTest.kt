package com.mushafqiyam.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TilawaV3CtcDecoderTest {

    private fun makeLogProbs(frameTokenIds: IntArray): FloatArray {
        val lp = FloatArray(TilawaV3CtcDecoder.OUTPUT_FRAMES * TilawaV3CtcDecoder.VOCAB_SIZE) { -10f }
        for (t in frameTokenIds.indices) {
            lp[t * TilawaV3CtcDecoder.VOCAB_SIZE + frameTokenIds[t]] = -0.01f
        }
        return lp
    }

    private fun makeSpeechState(dominantClass: Int): FloatArray {
        val logits = FloatArray(TilawaV3CtcDecoder.AUX_FRAMES * TilawaV3CtcDecoder.SPEECH_STATE_CLASSES) { -5f }
        for (t in 0 until TilawaV3CtcDecoder.AUX_FRAMES) {
            logits[t * TilawaV3CtcDecoder.SPEECH_STATE_CLASSES + dominantClass] = 5f
        }
        return logits
    }

    private fun idOf(ch: Char): Int = TilawaV3PhonemeProjector.COMPACT_TOKENS.indexOf(ch) + 1

    @Test
    fun testCrossWindowDeduplicationAndBlankSeparation() {
        val decoder = TilawaV3CtcDecoder()
        val speech = makeSpeechState(dominantClass = 1)
        val b = idOf('ب')
        val a = idOf('a')

        // Window 1 ends with token 'ب' repeated
        val out1 = decoder.processStep(makeLogProbs(intArrayOf(0, b, b, 0, a, b, b, b)), speech)
        assertEquals("بaب", out1.deltaRawTokens)
        assertFalse(out1.didEndpointReset)

        // Window 2 starts with the SAME 'ب' -> must NOT duplicate across boundary
        val out2 = decoder.processStep(makeLogProbs(intArrayOf(b, b, 0, b, 0, 0, 0, 0)), speech)
        // First 'ب' suppressed by prev/carried; blank resets prev -> second 'ب' IS emitted
        assertEquals("ب", out2.deltaRawTokens)
    }

    @Test
    fun testNonSpeechDominantSuppressesHallucinatedTokens() {
        val decoder = TilawaV3CtcDecoder()
        val nonSpeech = makeSpeechState(dominantClass = 2)
        val b = idOf('ب')
        val s = idOf('س')
        val m = idOf('م')

        val out = decoder.processStep(makeLogProbs(intArrayOf(b, s, m, 0, 0, 0, 0, 0)), nonSpeech)
        assertEquals("", out.deltaRawTokens)
        assertEquals("", out.cumulativeCanonicalText)
        assertTrue(out.speechState.isNonSpeechDominant)
    }

    @Test
    fun testSilenceEndpointResetsUtteranceAfterFourChunks() {
        val decoder = TilawaV3CtcDecoder(endpointSilenceChunks = 4)
        val speech = makeSpeechState(dominantClass = 1)
        val silence = makeSpeechState(dominantClass = 0)
        val blanks = makeLogProbs(IntArray(8) { 0 })

        val outSpeech = decoder.processStep(
            makeLogProbs(intArrayOf(idOf('ب'), idOf('i'), idOf('س'), idOf('م'), 0, 0, 0, 0)),
            speech
        )
        assertEquals("بسم", outSpeech.cumulativeCanonicalText)

        repeat(3) {
            val s = decoder.processStep(blanks, silence)
            assertFalse(s.didEndpointReset)
            assertEquals("بسم", s.cumulativeCanonicalText)
        }

        val resetOut = decoder.processStep(blanks, silence)
        assertTrue(resetOut.didEndpointReset)
        assertEquals("", resetOut.cumulativeCanonicalText)
    }

    @Test
    fun testSilenceEndpointResetsEvenWhenSpeechStateBiasesToSpeech() {
        val decoder = TilawaV3CtcDecoder(endpointSilenceChunks = 4)
        val speech = makeSpeechState(dominantClass = 1)
        val blanks = makeLogProbs(IntArray(8) { 0 })

        val outSpeech = decoder.processStep(
            makeLogProbs(intArrayOf(idOf('ب'), idOf('i'), idOf('س'), idOf('م'), 0, 0, 0, 0)),
            speech
        )
        assertEquals("بسم", outSpeech.cumulativeCanonicalText)

        // Exact reproduction of 08:58:33 field log: speech_state stays biased to 'speech' during blank silence
        repeat(3) {
            val s = decoder.processStep(blanks, speech)
            assertFalse(s.didEndpointReset)
            assertEquals("بسم", s.cumulativeCanonicalText)
        }
        val resetOut = decoder.processStep(blanks, speech)
        assertTrue(resetOut.didEndpointReset)
        assertEquals("", resetOut.cumulativeCanonicalText)
    }

    @Test
    fun testLowConfidenceNonSpeechDoesNotSuppressTokens() {
        val decoder = TilawaV3CtcDecoder()
        // Equal logits [0, 0, 0] -> softmax(non_speech) = 0.333 < 0.65
        val uncertainLogits = FloatArray(TilawaV3CtcDecoder.AUX_FRAMES * TilawaV3CtcDecoder.SPEECH_STATE_CLASSES) { 0f }
        // Slightly higher non_speech [0.0, 0.0, 0.3] -> softmax(non_speech) ≈ 0.40 < 0.65
        for (t in 0 until TilawaV3CtcDecoder.AUX_FRAMES) {
            uncertainLogits[t * TilawaV3CtcDecoder.SPEECH_STATE_CLASSES + 2] = 0.3f
        }
        val out = decoder.processStep(
            makeLogProbs(intArrayOf(idOf('ق'), idOf('u'), idOf('ل'), 0, 0, 0, 0, 0)),
            uncertainLogits
        )
        assertEquals("قل", out.cumulativeCanonicalText)
        assertEquals("قuل", out.deltaRawTokens)
    }

    @Test
    fun testRollingCapHandlesSmallMaxCharsWithoutBoundaryNoCrash() {
        val decoder = TilawaV3CtcDecoder(maxRawUtteranceChars = 12)
        val speech = makeSpeechState(dominantClass = 1)
        val h = idOf('ه')
        val l = idOf('ل')
        // 16 chars with NO '|' separator when maxRawUtteranceChars = 12 (< TRIM_KEEP_CHARS = 160)
        decoder.processStep(makeLogProbs(intArrayOf(h, l, h, l, h, l, h, l)), speech)
        val out = decoder.processStep(makeLogProbs(intArrayOf(h, l, h, l, h, l, h, l)), speech)
        assertTrue(out.cumulativeCanonicalText.isNotEmpty())
    }

    @Test
    fun testRollingCapPreservesWordBoundary() {
        val decoder = TilawaV3CtcDecoder(maxRawUtteranceChars = 12)
        val speech = makeSpeechState(dominantClass = 1)
        val tokens1 = intArrayOf(idOf('ب'), idOf('س'), idOf('م'), idOf('|'), idOf('ق'), idOf('ل'), idOf('|'), 0)
        decoder.processStep(makeLogProbs(tokens1), speech)
        val tokens2 = intArrayOf(idOf('ه'), idOf('و'), idOf('|'), idOf('ل'), idOf('A'), idOf('ه'), idOf('|'), 0)
        val out = decoder.processStep(makeLogProbs(tokens2), speech)
        // Trimming must drop oldest complete word(s) at '|' boundary and retain valid trailing words
        assertTrue("Expected trailing 'الله' to remain, actual='${out.cumulativeCanonicalText}'", out.cumulativeCanonicalText.contains("الله"))
        assertFalse("Expected leading 'بسم' to be trimmed, actual='${out.cumulativeCanonicalText}'", out.cumulativeCanonicalText.startsWith("بسم"))
    }

    @Test
    fun testDefaultRollingCapBoundsContinuousRecitation() {
        assertEquals(120, TilawaV3CtcDecoder.MAX_RAW_UTTERANCE_CHARS)
        val decoder = TilawaV3CtcDecoder()
        val speech = makeSpeechState(dominantClass = 1)
        val word = intArrayOf(idOf('م'), idOf('a'), idOf('ن'), idOf('|'), idOf('ط'), idOf('a'), idOf('غ'), idOf('|'))
        var lastLen = 0
        repeat(40) {
            val out = decoder.processStep(makeLogProbs(word), speech)
            lastLen = out.cumulativeCanonicalText.length
            assertTrue(
                "Projected cumulative buffer grew too large ($lastLen chars)",
                lastLen <= TilawaV3CtcDecoder.MAX_RAW_UTTERANCE_CHARS
            )
        }
        assertTrue("Expected buffer to stay non-empty after continuous stream", lastLen > 0)
    }
}
