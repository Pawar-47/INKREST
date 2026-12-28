package com.inkrest.app.engine.quality

data class DetectionBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val isValid: Boolean
        get() = right > left && bottom > top
}

data class DetectionQualityMetrics(
    val precision: Float,
    val recall: Float,
    val f1: Float,
    val matched: Int,
    val expectedCount: Int,
    val predictedCount: Int,
)

/**
 * Pure region-matching metrics for text-line detection benchmarks. Boxes are matched greedily
 * by highest IoU at the requested threshold; duplicate predictions on one reference box count
 * as false positives, so inflated overlapping boxes are penalised.
 */
object DetectionQualityEvaluator {
    fun evaluate(
        expected: List<DetectionBox>,
        predicted: List<DetectionBox>,
        iouThreshold: Float = 0.5f,
    ): DetectionQualityMetrics {
        val validExpected = expected.filter { it.isValid }
        val validPredicted = predicted.filter { it.isValid }
        if (validExpected.isEmpty() && validPredicted.isEmpty()) {
            return DetectionQualityMetrics(1f, 1f, 1f, 0, 0, 0)
        }
        if (validExpected.isEmpty() || validPredicted.isEmpty()) {
            return DetectionQualityMetrics(
                precision = if (validPredicted.isEmpty()) 0f else 0f,
                recall = if (validExpected.isEmpty()) 0f else 0f,
                f1 = 0f,
                matched = 0,
                expectedCount = validExpected.size,
                predictedCount = validPredicted.size,
            )
        }
        val pairs = ArrayList<Triple<Int, Int, Float>>()
        validExpected.forEachIndexed { expectedIndex, expectedBox ->
            validPredicted.forEachIndexed { predictedIndex, predictedBox ->
                val iou = intersectionOverUnion(expectedBox, predictedBox)
                if (iou >= iouThreshold) {
                    pairs.add(Triple(expectedIndex, predictedIndex, iou))
                }
            }
        }
        pairs.sortByDescending { it.third }
        val usedExpected = BooleanArray(validExpected.size)
        val usedPredicted = BooleanArray(validPredicted.size)
        var matched = 0
        for ((expectedIndex, predictedIndex, _) in pairs) {
            if (!usedExpected[expectedIndex] && !usedPredicted[predictedIndex]) {
                usedExpected[expectedIndex] = true
                usedPredicted[predictedIndex] = true
                matched++
            }
        }
        val precision = matched.toFloat() / validPredicted.size.toFloat()
        val recall = matched.toFloat() / validExpected.size.toFloat()
        val f1 = if (precision + recall > 0f) {
            2f * precision * recall / (precision + recall)
        } else {
            0f
        }
        return DetectionQualityMetrics(
            precision = precision,
            recall = recall,
            f1 = f1,
            matched = matched,
            expectedCount = validExpected.size,
            predictedCount = validPredicted.size,
        )
    }

    fun intersectionOverUnion(first: DetectionBox, second: DetectionBox): Float {
        val left = maxOf(first.left, second.left)
        val top = maxOf(first.top, second.top)
        val right = minOf(first.right, second.right)
        val bottom = minOf(first.bottom, second.bottom)
        val intersectionWidth = (right - left).coerceAtLeast(0)
        val intersectionHeight = (bottom - top).coerceAtLeast(0)
        val intersection = intersectionWidth * intersectionHeight
        if (intersection == 0) return 0f
        val areaFirst = (first.right - first.left).coerceAtLeast(0) *
            (first.bottom - first.top).coerceAtLeast(0)
        val areaSecond = (second.right - second.left).coerceAtLeast(0) *
            (second.bottom - second.top).coerceAtLeast(0)
        val union = areaFirst + areaSecond - intersection
        return if (union > 0) intersection.toFloat() / union.toFloat() else 0f
    }
}
