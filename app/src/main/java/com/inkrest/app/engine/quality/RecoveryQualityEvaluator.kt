package com.inkrest.app.engine.quality

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

data class RecoveryQualityMetrics(
    val referenceInkRatio: Float,
    val candidateInkRatio: Float,
    /** Fraction of original ink pixels that still have candidate ink within 1 px. */
    val strokePreservation: Float,
    /** Fraction of candidate ink pixels that lie within 1 px of original ink. */
    val strokePrecision: Float,
    /** Candidate ink area divided by reference ink area. >1 means thickening/extra marks. */
    val inkAreaRatio: Float,
    val backgroundTextureReference: Float,
    val backgroundTextureCandidate: Float,
    /** Relative high-frequency paper texture change; negative = cleaner paper. */
    val backgroundTextureChange: Float,
    /** Relative paper luma spread change away from strokes; negative = more uniform. */
    val paperLumaStdChange: Float,
    val meanAbsoluteLumaDifference: Float,
    val referenceContrastStdDev: Float,
    val candidateContrastStdDev: Float,
)

/**
 * Independent image-quality metrics used by advanced restoration artifact checks, recovery
 * validation and benchmark tooling.
 *
 * The metrics deliberately do not treat a larger dark-pixel count as "stroke retention > 100%".
 * Ink masks are derived independently from each image with Otsu's threshold, then compared in
 * both directions with a 1 px positional tolerance:
 *  - stroke preservation (recall): original ink must still be present;
 *  - stroke precision: candidate dark pixels must be supported by original ink, otherwise they
 *    are added texture/noise/false marks;
 *  - ink area ratio: exposes thickening or thinning separately from both scores;
 *  - background texture / paper spread changes: expose paper grain and uneven background.
 * These are still image measurements, not proof of human readability; OCR CER/WER and
 * human-reviewed samples must be reported alongside them.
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
        val size = referencePixels.size

        val referenceLuma = FloatArray(size) { luma(referencePixels[it]) }
        val candidateLuma = FloatArray(size) { luma(candidatePixels[it]) }

        val referenceThreshold = otsuThreshold(referenceLuma)
        val candidateThreshold = otsuThreshold(candidateLuma)
        val referenceInk = BooleanArray(size) { referenceThreshold >= 0 && referenceLuma[it] <= referenceThreshold }
        val candidateInk = BooleanArray(size) { candidateThreshold >= 0 && candidateLuma[it] <= candidateThreshold }

        val referenceInkCount = referenceInk.count { it }
        val candidateInkCount = candidateInk.count { it }
        val referenceDilated = dilate(referenceInk, size)
        val candidateDilated = dilate(candidateInk, size)

        var preserved = 0
        var supported = 0
        for (index in 0 until size) {
            if (referenceInk[index] && candidateDilated[index]) preserved++
            if (candidateInk[index] && referenceDilated[index]) supported++
        }
        val strokePreservation = when {
            referenceInkCount == 0 -> 1f
            else -> preserved.toFloat() / referenceInkCount.toFloat()
        }
        val strokePrecision = when {
            candidateInkCount == 0 && referenceInkCount == 0 -> 1f
            candidateInkCount == 0 -> 0f
            else -> supported.toFloat() / candidateInkCount.toFloat()
        }
        val inkAreaRatio = when {
            referenceInkCount == 0 && candidateInkCount == 0 -> 1f
            referenceInkCount == 0 -> 0f
            else -> candidateInkCount.toFloat() / referenceInkCount.toFloat()
        }

        var referenceMean = 0f
        var candidateMean = 0f
        var referenceContrastMean = 0f
        var candidateContrastMean = 0f
        for (index in 0 until size) {
            referenceContrastMean += referenceLuma[index]
            candidateContrastMean += candidateLuma[index]
        }
        referenceContrastMean /= size
        candidateContrastMean /= size
        var referenceContrastVariance = 0f
        var candidateContrastVariance = 0f
        for (index in 0 until size) {
            val rd = referenceLuma[index] - referenceContrastMean
            val cd = candidateLuma[index] - candidateContrastMean
            referenceContrastVariance += rd * rd
            candidateContrastVariance += cd * cd
        }
        val referenceContrastStdDev = sqrt(referenceContrastVariance / size)
        val candidateContrastStdDev = sqrt(candidateContrastVariance / size)

        val width = sqrt(size.toFloat()).toInt().coerceAtLeast(1)
        val height = if (width > 0 && size % width == 0) {
            size / width
        } else {
            1
        }
        val referenceLocalMeanSmall = localMean(referenceLuma, width, height, 1)
        val candidateLocalMeanSmall = localMean(candidateLuma, width, height, 1)

        var referencePaperCount = 0
        var referenceTextureSum = 0f
        var candidateTextureSum = 0f
        var differenceSum = 0f
        for (index in 0 until size) {
            val r = referenceLuma[index]
            val c = candidateLuma[index]
            differenceSum += abs(c - r)
            // Exclude 1 px around original strokes from the paper statistics so stroke edges do
            // not masquerade as paper noise.
            if (!referenceDilated[index]) {
                referencePaperCount++
                referenceMean += r
                candidateMean += c
                val refHigh = abs(r - referenceLocalMeanSmall[index])
                val candHigh = abs(c - candidateLocalMeanSmall[index])
                referenceTextureSum += refHigh
                candidateTextureSum += candHigh
            }
        }
        val referenceTexture = if (referencePaperCount > 0) {
            referenceTextureSum / referencePaperCount
        } else {
            0f
        }
        val candidateTexture = if (referencePaperCount > 0) {
            candidateTextureSum / referencePaperCount
        } else {
            0f
        }
        val backgroundTextureChange = if (referenceTexture > 0.05f) {
            (candidateTexture - referenceTexture) / referenceTexture
        } else if (candidateTexture > 0.05f) {
            1f
        } else {
            0f
        }

        val refPaperMean = if (referencePaperCount > 0) referenceMean / referencePaperCount else 0f
        val candPaperMean = if (referencePaperCount > 0) candidateMean / referencePaperCount else 0f
        var refPaperVar = 0f
        var candPaperVar = 0f
        if (referencePaperCount > 0) {
            for (index in 0 until size) {
                if (!referenceDilated[index]) {
                    val rd = referenceLuma[index] - refPaperMean
                    val cd = candidateLuma[index] - candPaperMean
                    refPaperVar += rd * rd
                    candPaperVar += cd * cd
                }
            }
            refPaperVar /= referencePaperCount
            candPaperVar /= referencePaperCount
        }
        val refPaperStd = sqrt(refPaperVar)
        val candPaperStd = sqrt(candPaperVar)
        val paperLumaStdChange = if (refPaperStd > 0.05f) {
            (candPaperStd - refPaperStd) / refPaperStd
        } else if (candPaperStd > 0.05f) {
            1f
        } else {
            0f
        }

        return RecoveryQualityMetrics(
            referenceInkRatio = referenceInkCount.toFloat() / size,
            candidateInkRatio = candidateInkCount.toFloat() / size,
            strokePreservation = strokePreservation.coerceIn(0f, 1f),
            strokePrecision = strokePrecision.coerceIn(0f, 1f),
            inkAreaRatio = inkAreaRatio,
            backgroundTextureReference = referenceTexture,
            backgroundTextureCandidate = candidateTexture,
            backgroundTextureChange = backgroundTextureChange,
            paperLumaStdChange = paperLumaStdChange,
            meanAbsoluteLumaDifference = differenceSum / size,
            referenceContrastStdDev = referenceContrastStdDev,
            candidateContrastStdDev = candidateContrastStdDev,
        )
    }

    private fun otsuThreshold(luma: FloatArray): Int {
        val histogram = IntArray(256)
        var minimum = 255
        var maximum = 0
        for (value in luma) {
            val bin = value.toInt().coerceIn(0, 255)
            histogram[bin]++
            if (bin < minimum) minimum = bin
            if (bin > maximum) maximum = bin
        }
        if (minimum == maximum) return -1
        val total = luma.size.toDouble()
        var sum = 0.0
        for (bin in 0..255) sum += bin.toDouble() * histogram[bin]
        var sumBackground = 0.0
        var weightBackground = 0.0
        var bestVariance = -1.0
        var bestThreshold = minimum
        for (bin in 0..255) {
            weightBackground += histogram[bin]
            if (weightBackground == 0.0) continue
            val weightForeground = total - weightBackground
            if (weightForeground <= 0.0) break
            sumBackground += bin.toDouble() * histogram[bin]
            val meanBackground = sumBackground / weightBackground
            val meanForeground = (sum - sumBackground) / weightForeground
            val difference = meanBackground - meanForeground
            val variance = weightBackground * weightForeground * difference * difference
            if (variance > bestVariance) {
                bestVariance = variance
                bestThreshold = bin
            }
        }
        return if (bestVariance > 0.0) bestThreshold else -1
    }

    private fun dilate(mask: BooleanArray, size: Int): BooleanArray {
        val width = sqrt(size.toFloat()).toInt().coerceAtLeast(1)
        val height = if (width > 0 && size % width == 0) size / width else 1
        if (width * height != size) return mask.copyOf()
        val output = BooleanArray(size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (!mask[index]) continue
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until height) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until width) continue
                        output[ny * width + nx] = true
                    }
                }
            }
        }
        return output
    }

    private fun localMean(luma: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
        val size = luma.size
        if (width * height != size) {
            return FloatArray(size) { luma[it] }
        }
        val stride = width + 1
        val integral = LongArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            for (x in 0 until width) {
                rowSum += (luma[y * width + x] * 100f).toLong()
                integral[(y + 1) * stride + (x + 1)] =
                    integral[y * stride + (x + 1)] + rowSum
            }
        }
        val output = FloatArray(size)
        for (y in 0 until height) {
            val y0 = max(0, y - radius)
            val y1 = (y + radius + 1).coerceAtMost(height)
            for (x in 0 until width) {
                val x0 = max(0, x - radius)
                val x1 = (x + radius + 1).coerceAtMost(width)
                val sum = integral[y1 * stride + x1] -
                    integral[y0 * stride + x1] -
                    integral[y1 * stride + x0] +
                    integral[y0 * stride + x0]
                val count = (x1 - x0) * (y1 - y0)
                output[y * width + x] = if (count > 0) sum / (100f * count) else luma[y * width + x]
            }
        }
        return output
    }
}
