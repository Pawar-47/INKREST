package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/**
 * Natural Ink Enhanced: an independent ink-recovery pipeline.
 *
 * Each RGB channel is flat-fielded against its own paper field, then the per-pixel minimum of
 * the normalized channels forms an ink evidence image. Blue ink is dark in the red channel,
 * black/neutral ink is dark in every channel and coloured paper is normalized to white in all
 * channels, so the minimum retains ink of any hue while rejecting paper tint. Edge-preserving
 * denoising runs before the measured paper-noise floor is cored out, so paper grain is
 * suppressed without binarising or thickening thin strokes.
 */
class NaturalInkRecoveryEngine {

    fun recover(
        channels: List<Mat>,
        backgrounds: List<Mat>,
        tuning: RecoveryTuning,
    ): Bitmap {
        val normalized = ArrayList<Mat>(3)
        val inkEvidence = Mat()
        val claheOut = Mat()
        val denoised = Mat()
        val separated = Mat()
        val sharpened = Mat()
        try {
            for (index in 0..2) {
                val channelNormalized = Mat()
                OpenCvBackground.normalize(channels[index], backgrounds[index], channelNormalized)
                normalized.add(channelNormalized)
            }
            normalized[0].copyTo(inkEvidence)
            Core.min(inkEvidence, normalized[1], inkEvidence)
            Core.min(inkEvidence, normalized[2], inkEvidence)

            val claheClip = (0.65 + tuning.inkClaheClip.coerceIn(0.6, 4.0) * 0.22)
                .coerceIn(0.65, 1.45)
            val clahe = Imgproc.createCLAHE(claheClip, Size(8.0, 8.0))
            clahe.apply(inkEvidence, claheOut)

            val diameter = tuning.inkDenoiseDiameter.coerceIn(3, 9)
            val sigmaColor = (tuning.inkDenoiseColor * 0.30).coerceIn(8.0, 26.0)
            val sigmaSpace = (diameter * 0.55).coerceIn(1.5, 5.0)
            OpenCvRecoveryOps.bilateralDenoise(
                claheOut,
                diameter,
                sigmaColor,
                sigmaSpace,
                denoised,
            )

            val anchors = OpenCvRecoveryOps.estimateToneAnchors(denoised)
            val paperSigma = OpenCvRecoveryOps.estimatePaperNoiseSigma(denoised)
            val cleanup = ((240.0 - tuning.inkWhitenThreshold) / 28.0).coerceIn(0.0, 1.5)
            val floor = max(1.6, paperSigma * (1.15 + cleanup * 1.15))
            val emphasis = (60.0 / tuning.inkLow.coerceIn(28.0, 95.0)).coerceIn(0.6, 1.8)
            val gain = (
                (1.10 + tuning.inkClaheClip.coerceIn(0.6, 3.6) * 0.30)
                    .coerceIn(1.10, 2.05) * emphasis
                ).coerceIn(1.0, 2.4)
            val paperTarget = (248.0 + cleanup * 4.0).coerceIn(240.0, 253.0)
            OpenCvRecoveryOps.separatePaper(
                source = denoised,
                anchors = anchors,
                floor = floor,
                gain = gain,
                paperTarget = paperTarget,
                destination = separated,
            )
            val sharpAmount = tuning.inkSharpenAmount.coerceIn(0.0, 0.9) * 0.26
            if (sharpAmount > 0.01) {
                OpenCvRecoveryOps.unsharp(separated, sharpAmount, 0.9, sharpened)
            } else {
                separated.copyTo(sharpened)
            }
            return OpenCvRecoveryOps.toBitmap(sharpened)
        } finally {
            normalized.forEach { it.release() }
            inkEvidence.release()
            claheOut.release()
            denoised.release()
            separated.release()
            sharpened.release()
        }
    }
}
