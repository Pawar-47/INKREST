package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class ToneAnchors(
    val ink: Double?,
    val paper: Double?,
)

/**
 * Shared OpenCV primitives used by the independent recovery engines and text detection.
 * All tone mapping here is data-driven: anchors are measured from the page rather than fixed
 * to one paper colour, so a dark notebook photo and a bright printed scan receive different
 * curves instead of the same hard threshold.
 */
internal object OpenCvRecoveryOps {

    /**
     * Measured mean tone of the ink and paper populations using Otsu's split. Returns null for
     * an anchor when one class is too small to be trusted.
     */
    fun estimateToneAnchors(source: Mat): ToneAnchors {
        val inkMask = Mat()
        val paperMask = Mat()
        try {
            Imgproc.threshold(
                source,
                inkMask,
                0.0,
                255.0,
                Imgproc.THRESH_BINARY_INV + Imgproc.THRESH_OTSU,
            )
            val total = source.total().toDouble().coerceAtLeast(1.0)
            val inkCount = Core.countNonZero(inkMask).toDouble()
            Core.bitwise_not(inkMask, paperMask)
            val paperCount = total - inkCount
            val inkMean = if (inkCount >= total * 0.0008 && inkCount <= total * 0.55) {
                Core.mean(source, inkMask).`val`[0].takeIf { it.isFinite() && it in 5.0..244.0 }
            } else {
                null
            }
            val paperMean = if (paperCount >= total * 0.25) {
                Core.mean(source, paperMask).`val`[0].takeIf { it.isFinite() && it in 60.0..254.0 }
            } else {
                null
            }
            return ToneAnchors(inkMean, paperMean)
        } finally {
            inkMask.release()
            paperMask.release()
        }
    }

    /**
     * Robust estimate of residual paper texture/noise after flat-fielding and denoising. The
     * high-pass residual is measured only on the bright paper class (derived from Otsu) so
     * handwriting edges do not inflate the noise floor and cause faint pencil to be erased.
     */
    fun estimatePaperNoiseSigma(source: Mat): Double {
        val paperMask = Mat()
        val blurred = Mat()
        val residual = Mat()
        val residualF = Mat()
        val residualSqF = Mat()
        try {
            Imgproc.threshold(
                source,
                paperMask,
                0.0,
                255.0,
                Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU,
            )
            val total = source.total().toDouble().coerceAtLeast(1.0)
            val paperCount = Core.countNonZero(paperMask).toDouble()
            if (paperCount < total * 0.20 || paperCount > total * 0.999) {
                val mean = Core.mean(source).`val`[0].roundToInt().coerceIn(0, 255).toDouble()
                Imgproc.threshold(source, paperMask, mean, 255.0, Imgproc.THRESH_BINARY)
                if (Core.countNonZero(paperMask) < total * 0.10) return 2.5
            }
            Imgproc.GaussianBlur(source, blurred, Size(0.0, 0.0), 2.5)
            Core.absdiff(source, blurred, residual)
            residual.convertTo(residualF, CvType.CV_32F)
            Core.multiply(residualF, residualF, residualSqF)
            val meanSquare = Core.mean(residualSqF, paperMask).`val`[0]
            if (!meanSquare.isFinite() || meanSquare <= 0.0) return 2.5
            return sqrt(meanSquare).coerceIn(0.8, 30.0)
        } finally {
            paperMask.release()
            blurred.release()
            residual.release()
            residualF.release()
            residualSqF.release()
        }
    }

    /**
     * Flat-field removal of background paper grain and paper tone variation while preserving
     * strokes:
     *  - pixels within [floor] of the measured paper level become [paperTarget];
     *  - darker marks above the noise floor are mapped linearly from the paper level with
     *    [gain], so faint writing retains its soft edge while paper noise is cored out;
     *  - values brighter than the paper anchor compress smoothly to white.
     * This replaces the previous shoulder LUT which had slope >1 in the paper range and
     * therefore amplified paper texture.
     */
    fun separatePaper(
        source: Mat,
        anchors: ToneAnchors,
        floor: Double,
        gain: Double,
        paperTarget: Double,
        destination: Mat,
    ) {
        val fallbackPaper = fallbackPaperLevel(source)
        val paper = (anchors.paper ?: fallbackPaper).coerceIn(90.0, 254.0)
        val ink = (anchors.ink ?: (paper - 70.0)).coerceIn(5.0, 244.0)
        val safePaper = maxOf(paper, ink + 8.0).coerceAtMost(254.0)
        val safeFloor = floor.coerceIn(0.5, 48.0)
        val safeGain = gain.coerceIn(0.5, 3.2)
        val target = paperTarget.coerceIn(170.0, 254.0)
        val lut = buildPaperSeparationLut(safePaper, safeFloor, safeGain, target)
        try {
            Core.LUT(source, lut, destination)
        } finally {
            lut.release()
        }
    }

    private fun fallbackPaperLevel(source: Mat): Double {
        val mean = Core.mean(source).`val`[0]
        return (mean * 1.06 + 4.0).coerceIn(120.0, 250.0)
    }

    private fun buildPaperSeparationLut(
        paper: Double,
        floor: Double,
        gain: Double,
        target: Double,
    ): Mat {
        val values = ByteArray(256)
        for (value in 0..255) {
            val mapped = when {
                value >= paper -> {
                    if (paper >= 254.0) {
                        255.0
                    } else {
                        val t = ((value - paper) / (255.0 - paper)).coerceIn(0.0, 1.0)
                        target + (255.0 - target) * t
                    }
                }
                else -> {
                    val excess = (paper - value) - floor
                    if (excess <= 0.0) target else target - gain * excess
                }
            }
            values[value] = mapped.roundToInt().coerceIn(0, 255).toByte()
        }
        val lut = Mat(1, 256, CvType.CV_8UC1)
        lut.put(0, 0, values)
        return lut
    }

    fun bilateralDenoise(
        source: Mat,
        diameter: Int,
        sigmaColor: Double,
        sigmaSpace: Double,
        destination: Mat,
    ) {
        Imgproc.bilateralFilter(
            source,
            destination,
            diameter.coerceIn(3, 9),
            sigmaColor.coerceIn(4.0, 60.0),
            sigmaSpace.coerceIn(1.5, 12.0),
        )
    }

    fun unsharp(
        source: Mat,
        amount: Double,
        sigma: Double,
        destination: Mat,
    ) {
        val blurred = Mat()
        try {
            Imgproc.GaussianBlur(source, blurred, Size(0.0, 0.0), sigma.coerceAtLeast(0.3))
            Core.addWeighted(source, 1.0 + amount, blurred, -amount, 0.0, destination)
        } finally {
            blurred.release()
        }
    }

    /**
     * Sauvola-style local threshold with a minimum contrast guard:
     *   T = localMean * (1 + k * (localStd / 128 - 1))
     *   T = max(T, localMean - minContrast)
     * The guard keeps faint handwriting visible when a tile is mostly blank paper and local
     * standard deviation is tiny. Returns an 8-bit mask (255 = ink candidate).
     */
    fun sauvolaLocalThreshold(
        gray: Mat,
        radius: Int,
        k: Double,
        minContrast: Double,
    ): Mat {
        val srcF = Mat()
        val mean = Mat()
        val sq = Mat()
        val meanSq = Mat()
        val meanOfMean = Mat()
        val variance = Mat()
        val std = Mat()
        val stdNorm = Mat()
        val factor = Mat()
        val threshold = Mat()
        val gap = Mat()
        val minThreshold = Mat()
        val zero = Mat()
        val mask = Mat()
        try {
            val size = Size((radius * 2 + 1).toDouble(), (radius * 2 + 1).toDouble())
            gray.convertTo(srcF, CvType.CV_32F)
            Imgproc.boxFilter(srcF, mean, -1, size)
            Core.multiply(srcF, srcF, sq)
            Imgproc.boxFilter(sq, meanSq, -1, size)
            Core.multiply(mean, mean, meanOfMean)
            Core.subtract(meanSq, meanOfMean, variance)
            zero.create(mean.size(), CvType.CV_32F)
            zero.setTo(Scalar(0.0))
            Core.max(variance, zero, variance)
            Core.sqrt(variance, std)
            std.convertTo(stdNorm, CvType.CV_32F, 1.0 / 128.0)
            val safeK = k.coerceIn(0.0, 0.8)
            stdNorm.convertTo(factor, CvType.CV_32F, safeK, 1.0 - safeK)
            Core.multiply(mean, factor, threshold)
            gap.create(mean.size(), CvType.CV_32F)
            gap.setTo(Scalar(minContrast.coerceIn(1.0, 80.0)))
            Core.subtract(mean, gap, minThreshold)
            Core.max(threshold, minThreshold, threshold)
            Core.compare(srcF, threshold, mask, Core.CMP_LT)
            return mask
        } finally {
            srcF.release()
            mean.release()
            sq.release()
            meanSq.release()
            meanOfMean.release()
            variance.release()
            std.release()
            stdNorm.release()
            factor.release()
            threshold.release()
            gap.release()
            minThreshold.release()
            zero.release()
        }
    }

    fun toBitmap(source: Mat): Bitmap {
        val rgba = Mat()
        try {
            when (source.channels()) {
                1 -> Imgproc.cvtColor(source, rgba, Imgproc.COLOR_GRAY2RGBA)
                3 -> Imgproc.cvtColor(source, rgba, Imgproc.COLOR_RGB2RGBA)
                4 -> source.copyTo(rgba)
                else -> error("Unsupported output channel count: ${source.channels()}")
            }
            val bitmap = Bitmap.createBitmap(source.cols(), source.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(rgba, bitmap)
            return bitmap
        } finally {
            rgba.release()
        }
    }

    fun ensureGray(bitmap: Bitmap): Mat? {
        val rgba = Mat()
        val gray = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val result = Mat()
            gray.copyTo(result)
            return result
        } finally {
            rgba.release()
            gray.release()
        }
    }
}
