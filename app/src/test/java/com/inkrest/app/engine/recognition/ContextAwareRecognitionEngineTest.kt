package com.inkrest.app.engine.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextAwareRecognitionEngineTest {

    private val engine = ContextAwareRecognitionEngine(
        lexicon = setOf(
            "please", "let", "me", "know", "if", "you", "can", "meet", "tomorrow",
            "today", "project", "meeting", "dear", "sir", "regards", "will", "the", "is",
        ),
    )

    @Test
    fun contextualEngineRepairsConfusionUsingVisualAndPhraseEvidence() {
        val result = engine.process(
            listOf(
                RecognitionLineInput(
                    text = "Please let me know if you can meet me tornorrow.",
                    left = 20,
                    top = 40,
                    right = 900,
                    bottom = 86,
                    confidence = 0.82f,
                ),
            ),
        )
        assertEquals("Please let me know if you can meet me tornorrow.", result.rawText)
        assertEquals("Please let me know if you can meet me tomorrow.", result.contextualText)
        val corrected = result.tokens.firstOrNull { it.status == TokenStatus.CONTEXT_CORRECTED }
        assertEquals("tornorrow", corrected?.raw)
        assertEquals("tomorrow", corrected?.finalWord)
        assertTrue(result.changedTokenCount == 1)
        assertTrue(corrected?.visualPlausibility ?: 0f > 0.5f)
    }

    @Test
    fun knownWordsArePreservedWithoutSilentRewriting() {
        val result = engine.process(
            listOf(RecognitionLineInput("Please meet me today", confidence = 0.91f)),
        )
        assertEquals("Please meet me today", result.contextualText)
        assertEquals(0, result.changedTokenCount)
        assertTrue(result.tokens.all { it.raw == it.finalWord })
    }

    @Test
    fun unknownWordWithoutCandidateRemainsVisibleAsUncertain() {
        val result = engine.process(
            listOf(RecognitionLineInput("Please zxqv", confidence = 0.4f)),
        )
        val token = result.tokens.first { it.raw == "zxqv" }
        assertEquals("zxqv", token.finalWord)
        assertEquals(TokenStatus.UNCERTAIN, token.status)
        assertFalse(result.hasContextualChangeForTest())
    }

    @Test
    fun multipleCorrectionsOnOneLinePreserveRemainingPositions() {
        val result = engine.process(
            listOf(
                RecognitionLineInput(
                    text = "Please meet me tornorrow, me tornorrow.",
                    left = 20,
                    top = 40,
                    right = 900,
                    bottom = 86,
                    confidence = 0.82f,
                ),
            ),
        )
        assertEquals("Please meet me tornorrow, me tornorrow.", result.rawText)
        assertEquals("Please meet me tomorrow, me tomorrow.", result.contextualText)
        assertEquals(2, result.changedTokenCount)
    }

    @Test
    fun contextCarriesAcrossUnfinishedLine() {
        val result = engine.process(
            listOf(
                RecognitionLineInput("Please let me know if you can meet me", confidence = 0.84f),
                RecognitionLineInput("tornorrow", confidence = 0.82f),
            ),
        )
        assertEquals("tornorrow", result.rawText.lines().last())
        assertTrue(result.contextualText.endsWith("meet me\ntomorrow"))
        assertTrue(result.changedTokenCount >= 1)
    }

    @Test
    fun visualEvidenceIsUsedWithLineTextButNeverInventsText() {
        val result = engine.process(
            listOf(
                RecognitionLineInput(
                    text = "meet me tornorrow",
                    left = 0,
                    top = 0,
                    right = 600,
                    bottom = 60,
                    confidence = 0.8f,
                    visualEvidence = LineVisualEvidence(
                        observedWordWidths = listOf(1.0f, 0.5f, 1.7f),
                        lineAspect = 10f,
                    ),
                ),
            ),
        )
        val corrected = result.tokens.firstOrNull { it.raw == "tornorrow" }
        assertEquals("tomorrow", corrected?.finalWord)
        assertTrue(corrected?.visualPlausibility ?: 0f > 0.75f)
        assertEquals("meet me tornorrow", result.rawText)
    }

    @Test
    fun codecRoundTripsFlaggedTokens() {
        val result = engine.process(
            listOf(RecognitionLineInput("meet me tornorrow", confidence = 0.7f)),
        )
        val encoded = ContextCorrectionCodec.encode(result.tokens)
        val decoded = ContextCorrectionCodec.decode(encoded)
        val original = result.tokens.filter {
            it.status != TokenStatus.NORMAL && it.status != TokenStatus.HIGH_CONFIDENCE
        }
        assertEquals(original, decoded)
    }
}

private fun ContextualRecognitionResult.hasContextualChangeForTest(): Boolean =
    contextualText != rawText
