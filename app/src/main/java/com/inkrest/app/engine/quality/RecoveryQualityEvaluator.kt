package com.inkrest.app.engine.quality

import kotlin.math.sqrt

data class RecoveryQualityMetrics(
    val referenceDarkRatio: Float,
    val candidateDarkRatio: Float,
    val strokeRetention: Float,
    val meanAbsoluteLumaDifference: Float,
    val candidateContrastStdDev: Float,
)

/**
 * Shared image-quality metrics used by advanced restoration artifact checks and benchmark
 * tooling. Metrics complement human review; they are never used as proof of readability.
 */
object RecoveryQualityEvaluator {
    const val DARK_LUMA_THRESHOLD = 120f

    fun luma(pixel: Int): Float {
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        return 0.299f * red + 0.587f * green + 0.114f * blue
    }

    fun evaluate(
        referencePixels: IntArray,
        candidatePixels: IntArray,
    ): RecoveryQualityMetrics {
        require(referencePixels.size == candidatePixels.size) {
            "reference and candidate pixel buffers must have the same size"
        }
        require(referencePixels.isNotEmpty()) { "pixel buffers must not be empty" }

        var referenceDark = 0
        var candidateDark = 0
        var differenceSum = 0f
        var candidateMean = 0f
        val candidateLuma = FloatArray(candidatePixels.size)
        for (index in candidatePixels.indices) {
            val reference = luma(referencePixels[index])
            val candidate = luma(candidatePixels[index])
            candidateLuma[index] = candidate
            if (reference < DARK_LUMA_THRESHOLD) referenceDark++
            if (candidate < DARK_LUMA_THRESHOLD) candidateDark++
            differenceSum += kotlin.math.abs(candidate - reference)
            candidateMean += candidate
        }
        candidateMean /= candidateLuma.size
        var variance = 0f
        for (value in candidateLuma) {
            val delta = value - candidateMean
            variance += delta * delta
        }
        val referenceRatio = referenceDark.toFloat() / referencePixels.size
        val candidateRatio = candidateDark.toFloat() / candidatePixels.size
        val retention = when {
            referenceDark > 0 -> candidateDark.toFloat() / referenceDark.toFloat()
            candidateDark > 0 -> 2.0f
            else -> 1.0f
        }
        return RecoveryQualityMetrics(
            referenceDarkRatio = referenceRatio,
            candidateDarkRatio = candidateRatio,
            strokeRetention = retention,
            meanAbsoluteLumaDifference = differenceSum / candidatePixels.size,
            candidateContrastStdDev = sqrt(variance / candidateLuma.size),
        )
    }
}
