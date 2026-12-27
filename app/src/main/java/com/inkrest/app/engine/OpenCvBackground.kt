package com.inkrest.app.engine

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

internal object OpenCvBackground {
    /**
     * Estimates the local paper brightness on a downsampled copy: morphological closing
     * removes dark writing, then a Gaussian blur smooths remaining illumination.
     */
    fun estimate(channel: Mat, destination: Mat) {
        val width = channel.cols()
        val height = channel.rows()
        val smallWidth = (width / 8).coerceAtLeast(8)
        val smallHeight = (height / 8).coerceAtLeast(8)

        val small = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(9.0, 9.0))
        val closed = Mat()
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
            val sigma = (maxOf(smallWidth, smallHeight) / 10.0).coerceAtLeast(3.0)
            Imgproc.GaussianBlur(closed, smallBackground, Size(0.0, 0.0), sigma)
            Imgproc.resize(
                smallBackground,
                destination,
                Size(width.toDouble(), height.toDouble()),
                0.0,
                0.0,
                Imgproc.INTER_LINEAR,
            )
        } finally {
            small.release()
            kernel.release()
            closed.release()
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
}
