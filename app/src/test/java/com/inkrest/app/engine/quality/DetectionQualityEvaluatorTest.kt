package com.inkrest.app.engine.quality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionQualityEvaluatorTest {

    @Test
    fun perfectMatchesScoreOne() {
        val boxes = listOf(
            DetectionBox(10, 20, 110, 60),
            DetectionBox(20, 80, 120, 120),
        )
        val metrics = DetectionQualityEvaluator.evaluate(boxes, boxes)
        assertEquals(1f, metrics.precision, 0.0001f)
        assertEquals(1f, metrics.recall, 0.0001f)
        assertEquals(1f, metrics.f1, 0.0001f)
        assertEquals(2, metrics.matched)
    }

    @Test
    fun duplicatePredictionCountsAsFalsePositive() {
        val expected = listOf(DetectionBox(0, 0, 100, 50))
        val predicted = listOf(
            DetectionBox(0, 0, 100, 50),
            DetectionBox(2, 0, 100, 50),
        )
        val metrics = DetectionQualityEvaluator.evaluate(expected, predicted)
        assertEquals(0.5f, metrics.precision, 0.0001f)
        assertEquals(1f, metrics.recall, 0.0001f)
        assertEquals(1, metrics.matched)
    }

    @Test
    fun missedLineLowersRecallAndWideMergeLowersPrecision() {
        val expected = listOf(
            DetectionBox(0, 0, 100, 40),
            DetectionBox(0, 50, 100, 90),
            DetectionBox(0, 100, 100, 140),
        )
        val predicted = listOf(
            DetectionBox(0, 0, 100, 40),
            // Merges two adjacent lines into one tall box, which overlaps neither at IoU 0.5.
            DetectionBox(0, 45, 100, 145),
        )
        val metrics = DetectionQualityEvaluator.evaluate(expected, predicted)
        assertEquals(1, metrics.matched)
        assertEquals(0.5f, metrics.precision, 0.0001f)
        assertTrue(metrics.recall < 0.4f)
        assertTrue(DetectionQualityEvaluator.intersectionOverUnion(
            DetectionBox(0, 0, 10, 10),
            DetectionBox(5, 0, 15, 10),
        ) < 0.5f)
    }
}
