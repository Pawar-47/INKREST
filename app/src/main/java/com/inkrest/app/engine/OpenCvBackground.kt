package com.inkrest.app.engine

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.roundToInt

internal object OpenCvBackground {
    /**
     * Estimates the local paper brightness from a downsampled copy. A robust closing plus
     * median step removes dark writing without following thin strokes, and a wide Gaussian
     * keeps only the illumination field. The result is clamped to be at least as bright as
     * the source channel so mild noise above the estimated paper never clips in normalize().
     */
    fun estimate(channel: Mat, destination: Mat) {
        val width = channel.cols()
        val height = channel.rows()
        val longest = max(width, height).coerceAtLeast(1)
        val analysisLongest = 192.0
        val scale = minOf(1.0, analysisLongest / longest)
        val smallWidth = max(8, (width * scale).roundToInt())
        val smallHeight = max(8, (height * scale).roundToInt())

        val small = Mat()
        val kernelSize = odd(max(5, minOf(smallWidth, smallHeight) / 10).coerceIn(5, 9))
        val kernel = Imgproc.getStructuringElement(
            Imgproc.MORPH_ELLIPSE,
            Size(kernelSize.toDouble(), kernelSize.toDouble()),
        )
        val closed = Mat()
        val median = Mat()
        val medianKernel = odd(max(3, minOf(smallWidth, smallHeight) / 28).coerceIn(3, 7))
        val smallBackground = Mat()

        try {
            Imgproc.resize(
                channel,
                small,
                Size(smallWidth.toDouble(), smallHeight.toDouble()),
                0.0,
                0.0,
                Imgproc.INTER_AREA,
            )
            Imgproc.morphologyEx(small, closed, Imgproc.MORPH_CLOSE, kernel)
            Imgproc.medianBlur(closed, median, medianKernel)
            val sigma = (max(smallWidth, smallHeight) / 12.0).coerceAtLeast(2.5)
            Imgproc.GaussianBlur(median, smallBackground, Size(0.0, 0.0), sigma)
            Imgproc.resize(
                smallBackground,
                destination,
                Size(width.toDouble(), height.toDouble()),
                0.0,
                0.0,
                Imgproc.INTER_LINEAR,
            )
            Core.max(destination, channel, destination)
        } finally {
            small.release()
            kernel.release()
            closed.release()
            median.release()
            smallBackground.release()
        }
    }

    fun normalize(channel: Mat, background: Mat, destination: Mat) {
        val channelFloat = Mat()
        val backgroundFloat = Mat()
        val ones = Mat(
            Size(channel.cols().toDouble(), channel.rows().toDouble()),
            CvType.CV_32F,
            Scalar(1.0),
        )
        val safeBackground = Mat()
        val normalizedFloat = Mat()
        try {
            channel.convertTo(channelFloat, CvType.CV_32F)
            background.convertTo(backgroundFloat, CvType.CV_32F)
            Core.max(backgroundFloat, ones, safeBackground)
            Core.divide(channelFloat, safeBackground, normalizedFloat, 255.0)
            normalizedFloat.convertTo(destination, CvType.CV_8U)
        } finally {
            channelFloat.release()
            backgroundFloat.release()
            ones.release()
            safeBackground.release()
            normalizedFloat.release()
        }
    }

    private fun odd(value: Int): Int = if (value % 2 == 0) value + 1 else value
}
