package com.inkrest.app.engine.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextQualityEvaluatorTest {

    @Test
    fun identicalTranscriptScoresZeroErrors() {
        val metrics = TextQualityEvaluator.evaluate(
            reference = "Dear Sir, I hope this letter finds you well.",
            hypothesis = "dear sir, i hope this letter finds you well.",
        )
        assertEquals(0.0, metrics.characterErrorRate, 0.0001)
        assertEquals(0.0, metrics.wordErrorRate, 0.0001)
    }

    @Test
    fun wordAndCharacterErrorsAreMeasuredAgainstReferenceLength() {
        val metrics = TextQualityEvaluator.evaluate(
            reference = "meet me tomorrow",
            hypothesis = "meet me tornorrow",
        )
        assertEquals(3, metrics.referenceWords)
        assertEquals(1.0 / 3.0, metrics.wordErrorRate, 0.0001)
        assertEquals(2.0 / "meet me tomorrow".length, metrics.characterErrorRate, 0.0001)
    }

    @Test
    fun missingWordsIncreaseBothErrorRates() {
        val metrics = TextQualityEvaluator.evaluate(
            reference = "please let me know",
            hypothesis = "please know",
        )
        assertEquals(2.0 / 4.0, metrics.wordErrorRate, 0.0001)
        assertTrue(metrics.characterErrorRate > 0.0)
    }
}
