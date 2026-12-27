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

/**
 * Shared OpenCV primitives used by the independent recovery engines. Keeping them here makes
 * every mode use the same tested tone mapping and paper-cleanup rules.
 */
internal object OpenCvRecoveryOps {

    /**
     * Estimates the mean tone of the darker (ink/pencil) population with Otsu's method.
     * Returns null when the channel has no usable foreground population.
     */
    fun estimateInkAnchor(source: Mat): Double? {
        val mask = Mat()
        try {
            Imgproc.threshold(
                source,
                mask,
                0.0,
                255.0,
                Imgproc.THRESH_BINARY_INV + Imgproc.THRESH_OTSU,
            )
            val total = source.total().toDouble().coerceAtLeast(1.0)
            val count = Core.countNonZero(mask).toDouble()
            if (count < total * 0.0008 || count > total * 0.55) return null
            val meanInk = Core.mean(source, mask).`val`[0]
            return if (meanInk.isFinite() && meanInk in 5.0..244.0) meanInk else null
        } finally {
            mask.release()
        }
    }

    /**
     * Adaptive tone mapping: the measured mean ink tone is mapped toward [targetInk] and the
     * measured paper tone is mapped toward white. The gain is capped so faint-paper noise is
     * not amplified without bound. Controls still move [targetInk] and the paper anchor.
     */
    fun adaptiveStretch(
        source: Mat,
        inkAnchor: Double?,
        targetInk: Double,
        paperAnchor: Double,
        destination: Mat,
    ) {
        val anchor = (inkAnchor ?: 170.0).coerceIn(20.0, 228.0)
        val paper = paperAnchor.coerceIn((anchor + 16.0).coerceAtMost(254.0), 254.0)
        val target = targetInk.coerceIn(0.0, 125.0)
        val alpha = ((255.0 - target) / (paper - anchor)).coerceIn(0.75, 4.5)
        val beta = target - anchor * alpha
        source.convertTo(destination, CvType.CV_8U, alpha, beta)
    }

    fun unsharp(
        source: Mat,
        amount: Double,
        sigma: Double,
        destination: Mat,
    ) {
        val blurred = Mat()
        try {
            Imgproc.GaussianBlur(source, blurred, Size(0.0, 0.0), sigma)
            Core.addWeighted(source, 1.0 + amount, blurred, -amount, 0.0, destination)
        } finally {
            blurred.release()
        }
    }

    /**
     * Soft paper cleanup. Pixels at or below [threshold] - [softness] are untouched (weak
     * marks survive), a smooth shoulder lifts the upper-paper range, and pixels at or above
     * [threshold] become white. Unlike a hard threshold this avoids a harsh posterized edge.
     */
    fun softWhitenPaper(
        source: Mat,
        threshold: Double,
        destination: Mat,
        softness: Double = 30.0,
    ) {
        val lut = buildWhiteningLut(threshold, softness)
        try {
            if (source.channels() == 1) {
                Core.LUT(source, lut, destination)
                return
            }
            val sourceChannels = ArrayList<Mat>(source.channels())
            val cleanedChannels = ArrayList<Mat>(source.channels())
            try {
                Core.split(source, sourceChannels)
                sourceChannels.forEach { channel ->
                    val cleaned = Mat()
                    Core.LUT(channel, lut, cleaned)
                    cleanedChannels.add(cleaned)
                }
                Core.merge(cleanedChannels, destination)
            } finally {
                sourceChannels.forEach { it.release() }
                cleanedChannels.forEach { it.release() }
            }
        } finally {
            lut.release()
        }
    }

    private fun buildWhiteningLut(threshold: Double, softness: Double): Mat {
        val high = threshold.coerceIn(200.0, 255.0)
        val start = (high - softness.coerceIn(6.0, 48.0)).coerceAtLeast(0.0)
        val values = ByteArray(256)
        for (value in 0..255) {
            val mapped = when {
                value >= high -> 255.0
                value <= start -> value.toDouble()
                else -> start + (value - start) * (255.0 - start) / (high - start)
            }
            values[value] = mapped.roundToInt().coerceIn(0, 255).toByte()
        }
        val lut = Mat(1, 256, CvType.CV_8UC1)
        lut.put(0, 0, values)
        return lut
    }

    fun oddAdaptiveBlockSize(width: Int, height: Int, divisor: Int): Int {
        val base = (minOf(width, height) / divisor.coerceAtLeast(1)).coerceIn(25, 61)
        return if (base % 2 == 0) base + 1 else base
    }

    /**
     * Scores a color channel as an ink carrier: a channel whose foreground population is both
     * dark and substantial wins. Mean absolute deviation across the whole page was biased by
     * paper texture rather than writing.
     */
    fun channelInkScore(channel: Mat, background: Mat): Double {
        val normalized = Mat()
        val mask = Mat()
        try {
            OpenCvBackground.normalize(channel, background, normalized)
            Imgproc.threshold(
                normalized,
                mask,
                0.0,
                255.0,
                Imgproc.THRESH_BINARY_INV + Imgproc.THRESH_OTSU,
            )
            val total = normalized.total().toDouble().coerceAtLeast(1.0)
            val count = Core.countNonZero(mask).toDouble()
            if (count < total * 0.0005 || count > total * 0.60) return 0.0
            val meanInk = Core.mean(normalized, mask).`val`[0]
            val fraction = (count / total).coerceIn(0.0005, 0.25)
            return (255.0 - meanInk).coerceAtLeast(0.0) * sqrt(fraction)
        } finally {
            normalized.release()
            mask.release()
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

    @Suppress("unused")
    private val sharedScalar = Scalar(0.0)
}
