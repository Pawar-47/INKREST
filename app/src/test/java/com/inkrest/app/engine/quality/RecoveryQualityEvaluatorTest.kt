package com.inkrest.app.engine.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryQualityEvaluatorTest {

    @Test
    fun identicalBuffersProduceNeutralDifferenceAndRetention() {
        val pixels = intArrayOf(
            0xFFF0F0F0.toInt(),
            0xFF202020.toInt(),
            0xFFD0D0D0.toInt(),
            0xFF909090.toInt(),
        )
        val metrics = RecoveryQualityEvaluator.evaluate(pixels, pixels)
        assertEquals(1f, metrics.strokeRetention, 0.0001f)
        assertEquals(0f, metrics.meanAbsoluteLumaDifference, 0.0001f)
        assertEquals(0.25f, metrics.referenceDarkRatio, 0.0001f)
        assertTrue(metrics.candidateContrastStdDev > 0f)
    }

    @Test
    fun lostDarkStrokeLowersRetention() {
        val reference = intArrayOf(
            0xFF101010.toInt(),
            0xFF101010.toInt(),
            0xFFF5F5F5.toInt(),
            0xFFF5F5F5.toInt(),
        )
        val candidate = intArrayOf(
            0xFFF5F5F5.toInt(),
            0xFFF5F5F5.toInt(),
            0xFFF5F5F5.toInt(),
            0xFFF5F5F5.toInt(),
        )
        val metrics = RecoveryQualityEvaluator.evaluate(reference, candidate)
        assertEquals(0f, metrics.strokeRetention, 0.0001f)
        assertEquals(0.5f, metrics.referenceDarkRatio, 0.001f)
        assertEquals(0f, metrics.candidateDarkRatio, 0.001f)
    }
}
