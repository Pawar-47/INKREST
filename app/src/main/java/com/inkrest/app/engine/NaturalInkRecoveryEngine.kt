package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Natural Ink Enhanced: an independent ink-recovery pipeline. It selects the color channel
 * that carries the strongest ink population (for example the red channel for blue ballpoint),
 * flattens the illumination field, and adapts its tonal mapping to the measured ink density
 * instead of applying fixed input thresholds.
 */
class NaturalInkRecoveryEngine {

    fun selectChannelIndex(channels: List<Mat>, backgrounds: List<Mat>): Int =
        channels.indices.maxByOrNull { index ->
            OpenCvRecoveryOps.channelInkScore(channels[index], backgrounds[index])
        } ?: 0

    fun recover(channel: Mat, background: Mat, tuning: RecoveryTuning): Bitmap {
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
                tuning.inkDenoiseDiameter.coerceIn(3, 9),
                tuning.inkDenoiseColor,
                tuning.inkDenoiseColor,
            )
            val inkAnchor = OpenCvRecoveryOps.estimateInkAnchor(denoised)
            OpenCvRecoveryOps.unsharp(
                denoised,
                amount = tuning.inkSharpenAmount.coerceIn(0.1, 0.9),
                sigma = 1.0,
                destination = sharpened,
            )
            val paperAnchor = (tuning.inkHigh + 35.0).coerceIn(236.0, 252.0)
            OpenCvRecoveryOps.adaptiveStretch(
                source = sharpened,
                inkAnchor = inkAnchor,
                targetInk = tuning.inkLow,
                paperAnchor = paperAnchor,
                destination = stretched,
            )
            OpenCvRecoveryOps.softWhitenPaper(
                source = stretched,
                threshold = tuning.inkWhitenThreshold,
                destination = cleaned,
                softness = 28.0,
            )
            return OpenCvRecoveryOps.toBitmap(cleaned)
        } finally {
            normalized.release()
            claheOut.release()
            denoised.release()
            sharpened.release()
            stretched.release()
            cleaned.release()
        }
    }
}
