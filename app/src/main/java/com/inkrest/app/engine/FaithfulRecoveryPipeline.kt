package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.roundToInt

/**
 * Deterministic, offline faithful recovery. Every stage is classical OpenCV and every
 * output is a new bitmap; the input bitmap is never modified.
 */
class FaithfulRecoveryPipeline {

    fun recover(
        source: Bitmap,
        tuning: RecoveryTuning = RecoveryTuning.Default,
    ): Map<RecoveryVariant, Bitmap> {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }

        val working = resizeForWork(source)
        val rgba = Mat()
        val rgb = Mat()
        val channels = ArrayList<Mat>(3)
        val backgrounds = ArrayList<Mat>(3)
        val results = LinkedHashMap<RecoveryVariant, Bitmap>()

        try {
            Utils.bitmapToMat(working, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            Core.split(rgb, channels)

            for (index in 0..2) {
                val background = Mat()
                OpenCvBackground.estimate(channels[index], background)
                backgrounds.add(background)
            }

            results[RecoveryVariant.NATURAL] = buildNatural(channels, backgrounds, tuning)

            val inkChannelIndex = channels.indices.maxByOrNull { index ->
                channelContrast(channels[index], backgrounds[index])
            } ?: 0
            results[RecoveryVariant.INK_ENHANCED] = buildInk(
                channels[inkChannelIndex],
                backgrounds[inkChannelIndex],
                tuning,
            )

            results[RecoveryVariant.PENCIL_ENHANCED] = buildPencil(rgb, tuning)
            return results
        } catch (error: Exception) {
            results.values.forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            throw error
        } finally {
            rgba.release()
            rgb.release()
            channels.forEach { it.release() }
            backgrounds.forEach { it.release() }
            if (working !== source) working.recycle()
        }
    }

    /**
     * Generates a single variant, used by interactive editing previews and saves.
     */
    fun recoverVariant(
        source: Bitmap,
        variant: RecoveryVariant,
        tuning: RecoveryTuning = RecoveryTuning.Default,
    ): Bitmap {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }

        val working = resizeForWork(source)
        val rgba = Mat()
        val rgb = Mat()
        try {
            Utils.bitmapToMat(working, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)

            return when (variant) {
                RecoveryVariant.PENCIL_ENHANCED -> buildPencil(rgb, tuning)
                RecoveryVariant.NATURAL -> withChannelBackgrounds(rgb) { channels, backgrounds ->
                    buildNatural(channels, backgrounds, tuning)
                }
                RecoveryVariant.INK_ENHANCED -> withChannelBackgrounds(rgb) { channels, backgrounds ->
                    val inkChannelIndex = channels.indices.maxByOrNull { index ->
                        channelContrast(channels[index], backgrounds[index])
                    } ?: 0
                    buildInk(channels[inkChannelIndex], backgrounds[inkChannelIndex], tuning)
                }
            }
        } finally {
            rgba.release()
            rgb.release()
            if (working !== source) working.recycle()
        }
    }

    private inline fun withChannelBackgrounds(
        rgb: Mat,
        block: (ArrayList<Mat>, ArrayList<Mat>) -> Bitmap,
    ): Bitmap {
        val channels = ArrayList<Mat>(3)
        val backgrounds = ArrayList<Mat>(3)
        try {
            Core.split(rgb, channels)
            for (index in 0..2) {
                val background = Mat()
                OpenCvBackground.estimate(channels[index], background)
                backgrounds.add(background)
            }
            return block(channels, backgrounds)
        } finally {
            channels.forEach { it.release() }
            backgrounds.forEach { it.release() }
        }
    }

    private fun resizeForWork(source: Bitmap): Bitmap {
        val longestSide = maxOf(source.width, source.height)
        if (longestSide <= WORKING_MAX_DIMENSION) return source

        val scale = WORKING_MAX_DIMENSION.toDouble() / longestSide
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private fun buildNatural(
        channels: List<Mat>,
        backgrounds: List<Mat>,
        tuning: RecoveryTuning,
    ): Bitmap {
        val normalized = ArrayList<Mat>(3)
        val merged = Mat()
        val lab = Mat()
        val labPlanes = ArrayList<Mat>(3)
        val labMerged = Mat()
        val naturalRgb = Mat()
        val cleaned = Mat()

        try {
            for (index in 0..2) {
                val channelNormalized = Mat()
                OpenCvBackground.normalize(channels[index], backgrounds[index], channelNormalized)
                normalized.add(channelNormalized)
            }
            Core.merge(normalized, merged)
            Imgproc.cvtColor(merged, lab, Imgproc.COLOR_RGB2Lab)
            Core.split(lab, labPlanes)

            val clahe = Imgproc.createCLAHE(tuning.naturalClaheClip, Size(8.0, 8.0))
            val luminanceEnhanced = Mat()
            clahe.apply(labPlanes[0], luminanceEnhanced)
            labPlanes[0].release()
            labPlanes[0] = luminanceEnhanced

            val luminanceSharpened = Mat()
            unsharp(
                labPlanes[0],
                amount = tuning.naturalSharpenAmount,
                sigma = 1.2,
                destination = luminanceSharpened,
            )
            labPlanes[0].release()
            labPlanes[0] = luminanceSharpened

            Core.merge(labPlanes, labMerged)
            Imgproc.cvtColor(labMerged, naturalRgb, Imgproc.COLOR_Lab2RGB)
            whitenPaper(naturalRgb, threshold = tuning.naturalWhitenThreshold, destination = cleaned)
            return toBitmap(cleaned)
        } finally {
            normalized.forEach { it.release() }
            merged.release()
            lab.release()
            labPlanes.forEach { it.release() }
            labMerged.release()
            naturalRgb.release()
            cleaned.release()
        }
    }

    private fun buildInk(channel: Mat, background: Mat, tuning: RecoveryTuning): Bitmap {
        val normalized = Mat()
        val claheOut = Mat()
        val denoised = Mat()
        val sharpened = Mat()
        val stretched = Mat()
        val cleaned = Mat()

        try {
            OpenCvBackground.normalize(channel, background, normalized)
            val clahe = Imgproc.createCLAHE(tuning.inkClaheClip, Size(8.0, 8.0))
            clahe.apply(normalized, claheOut)
            Imgproc.bilateralFilter(
                claheOut,
                denoised,
                tuning.inkDenoiseDiameter,
                tuning.inkDenoiseColor,
                tuning.inkDenoiseColor,
            )
            unsharp(denoised, amount = tuning.inkSharpenAmount, sigma = 1.0, destination = sharpened)
            stretchContrast(
                sharpened,
                low = tuning.inkLow,
                high = tuning.inkHigh,
                destination = stretched,
            )
            whitenPaper(stretched, threshold = tuning.inkWhitenThreshold, destination = cleaned)
            return toBitmap(cleaned)
        } finally {
            normalized.release()
            claheOut.release()
            denoised.release()
            sharpened.release()
            stretched.release()
            cleaned.release()
        }
    }

    private fun buildPencil(rgb: Mat, tuning: RecoveryTuning): Bitmap {
        val gray = Mat()
        val background = Mat()
        val normalized = Mat()
        val claheOut = Mat()
        val denoised = Mat()
        val sharpened = Mat()
        val stretched = Mat()
        val binary = Mat()
        val blended = Mat()
        val cleaned = Mat()

        try {
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            OpenCvBackground.estimate(gray, background)
            OpenCvBackground.normalize(gray, background, normalized)
            val clahe = Imgproc.createCLAHE(tuning.pencilClaheClip, Size(8.0, 8.0))
            clahe.apply(normalized, claheOut)
            Imgproc.bilateralFilter(
                claheOut,
                denoised,
                tuning.pencilDenoiseDiameter,
                tuning.pencilDenoiseSigma,
                tuning.pencilDenoiseSigma,
            )
            unsharp(
                denoised,
                amount = tuning.pencilSharpenAmount,
                sigma = 1.1,
                destination = sharpened,
            )
            stretchContrast(
                sharpened,
                low = tuning.pencilLow,
                high = tuning.pencilHigh,
                destination = stretched,
            )

            val blockSize = oddAdaptiveBlockSize(
                sharpened.cols(),
                sharpened.rows(),
                tuning.adaptiveBlockDivisor,
            )
            Imgproc.adaptiveThreshold(
                stretched,
                binary,
                255.0,
                Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                Imgproc.THRESH_BINARY,
                blockSize,
                tuning.pencilAdaptiveC,
            )
            Core.addWeighted(
                stretched,
                1.0 - tuning.pencilAdaptiveWeight,
                binary,
                tuning.pencilAdaptiveWeight,
                0.0,
                blended,
            )
            whitenPaper(blended, threshold = tuning.pencilWhitenThreshold, destination = cleaned)
            return toBitmap(cleaned)
        } finally {
            gray.release()
            background.release()
            normalized.release()
            claheOut.release()
            denoised.release()
            sharpened.release()
            stretched.release()
            binary.release()
            blended.release()
            cleaned.release()
        }
    }

    private fun channelContrast(channel: Mat, background: Mat): Double {
        val difference = Mat()
        try {
            Core.absdiff(channel, background, difference)
            return Core.mean(difference).`val`[0]
        } finally {
            difference.release()
        }
    }

    private fun unsharp(src: Mat, amount: Double, sigma: Double, destination: Mat) {
        val blurred = Mat()
        try {
            Imgproc.GaussianBlur(src, blurred, Size(0.0, 0.0), sigma)
            Core.addWeighted(src, 1.0 + amount, blurred, -amount, 0.0, destination)
        } finally {
            blurred.release()
        }
    }

    private fun stretchContrast(src: Mat, low: Double, high: Double, destination: Mat) {
        val alpha = 255.0 / (high - low)
        val beta = -low * alpha
        src.convertTo(destination, CvType.CV_8U, alpha, beta)
    }

    private fun whitenPaper(src: Mat, threshold: Double, destination: Mat) {
        if (src.channels() == 1) {
            whitenSingleChannel(src, threshold, destination)
            return
        }

        val sourceChannels = ArrayList<Mat>(src.channels())
        val cleanedChannels = ArrayList<Mat>(src.channels())
        try {
            Core.split(src, sourceChannels)
            sourceChannels.forEach { channel ->
                val cleaned = Mat()
                whitenSingleChannel(channel, threshold, cleaned)
                cleanedChannels.add(cleaned)
            }
            Core.merge(cleanedChannels, destination)
        } finally {
            sourceChannels.forEach { it.release() }
            cleanedChannels.forEach { it.release() }
        }
    }

    private fun whitenSingleChannel(src: Mat, threshold: Double, destination: Mat) {
        src.copyTo(destination)
        val mask = Mat()
        try {
            Imgproc.threshold(src, mask, threshold, 255.0, Imgproc.THRESH_BINARY)
            destination.setTo(Scalar(255.0), mask)
        } finally {
            mask.release()
        }
    }

    private fun oddAdaptiveBlockSize(width: Int, height: Int, divisor: Int): Int {
        val base = (minOf(width, height) / divisor.coerceAtLeast(1)).coerceIn(25, 61)
        return if (base % 2 == 0) base + 1 else base
    }

    private fun toBitmap(source: Mat): Bitmap {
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

    private companion object {
        const val WORKING_MAX_DIMENSION = 1600
    }
}
