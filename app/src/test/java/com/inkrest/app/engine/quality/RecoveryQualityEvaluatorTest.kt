package com.inkrest.app.engine.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryQualityEvaluatorTest {

    @Test
    fun identicalBuffersProduceNeutralDifferenceAndPreservation() {
        val pixels = intArrayOf(
            0xFFF0F0F0.toInt(),
            0xFF202020.toInt(),
            0xFFD0D0D0.toInt(),
            0xFFE0E0E0.toInt(),
        )
        val metrics = RecoveryQualityEvaluator.evaluate(pixels, pixels)
        assertEquals(1f, metrics.strokePreservation, 0.0001f)
        assertEquals(1f, metrics.strokePrecision, 0.0001f)
        assertEquals(1f, metrics.inkAreaRatio, 0.0001f)
        assertEquals(0f, metrics.backgroundTextureChange, 0.0001f)
        assertEquals(0f, metrics.paperLumaStdChange, 0.0001f)
        assertEquals(0f, metrics.meanAbsoluteLumaDifference, 0.0001f)
        assertEquals(0.25f, metrics.referenceInkRatio, 0.0001f)
        assertTrue(metrics.candidateContrastStdDev > 0f)
    }

    @Test
    fun lostDarkStrokeLowersPreservationAndArea() {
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
        assertEquals(0f, metrics.strokePreservation, 0.0001f)
        assertEquals(0f, metrics.strokePrecision, 0.0001f)
        assertEquals(0f, metrics.inkAreaRatio, 0.0001f)
        assertEquals(0.5f, metrics.referenceInkRatio, 0.0001f)
        assertEquals(0f, metrics.candidateInkRatio, 0.0001f)
    }

    @Test
    fun thickenedStrokeRaisesInkAreaEvenWhenSupported() {
        val size = 8
        val reference = IntArray(size * size) { 0xFFF0F0F0.toInt() }
        val candidate = IntArray(size * size) { 0xFFF0F0F0.toInt() }
        for (y in 2..5) {
            reference[y * size + 2] = 0xFF202020.toInt()
            candidate[y * size + 2] = 0xFF202020.toInt()
            candidate[y * size + 3] = 0xFF202020.toInt()
        }
        val metrics = RecoveryQualityEvaluator.evaluate(reference, candidate)
        assertEquals(1f, metrics.strokePreservation, 0.0001f)
        assertTrue(metrics.strokePrecision > 0.9f)
        assertTrue(metrics.inkAreaRatio > 1.8f)
    }

    @Test
    fun addedBackgroundNoiseIncreasesTextureWithoutClaimingStrokeLoss() {
        val size = 12
        val reference = IntArray(size * size) { 0xFFF0F0F0.toInt() }
        val candidate = IntArray(size * size) { 0xFFF0F0F0.toInt() }
        for (y in 3..8) {
            reference[y * size + 3] = 0xFF202020.toInt()
            candidate[y * size + 3] = 0xFF202020.toInt()
        }
        // Speckle noise in paper areas away from the stroke.
        for (y in 0 until size) {
            for (x in 7 until size step 2) {
                candidate[y * size + x] = 0xFFC8C8C8.toInt()
            }
        }
        val metrics = RecoveryQualityEvaluator.evaluate(reference, candidate)
        assertEquals(1f, metrics.strokePreservation, 0.0001f)
        assertTrue(metrics.backgroundTextureChange > 0.1f)
        assertTrue(metrics.inkAreaRatio <= 1.5f || metrics.strokePrecision < 1f)
    }
}
