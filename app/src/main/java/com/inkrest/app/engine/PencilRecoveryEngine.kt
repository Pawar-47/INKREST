package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/**
 * Pencil Enhanced: graphite-specific recovery.
 *
 * Neutral graphite has almost no chroma, while coloured ink, bleed-through and ruled lines do.
 * Adding a fraction of the channel chroma range to luminance raises coloured marks toward the
 * paper level without erasing neutral graphite. Recovery then uses gentler edge-preserving
 * denoising and a lower noise floor than ink mode so soft, faint pencil strokes survive, and
 * paper texture is cored out instead of being contrast-amplified.
 */
class PencilRecoveryEngine {

    fun recover(rgb: Mat, tuning: RecoveryTuning): Bitmap {
        val channels = ArrayList<Mat>(3)
        val gray = Mat()
        val maxChannel = Mat()
        val minChannel = Mat()
        val chroma = Mat()
        val graphite = Mat()
        val background = Mat()
        val normalized = Mat()
        val claheOut = Mat()
        val denoised = Mat()
        val separated = Mat()
        val sharpened = Mat()
        try {
            Core.split(rgb, channels)
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            channels[0].copyTo(maxChannel)
            channels[0].copyTo(minChannel)
            for (index in 1..2) {
                Core.max(maxChannel, channels[index], maxChannel)
                Core.min(minChannel, channels[index], minChannel)
            }
            Core.subtract(maxChannel, minChannel, chroma)
            // Coloured ink becomes brighter in this graphite-specific channel; neutral pencil
            // and graphite are left untouched.
            Core.addWeighted(gray, 1.0, chroma, 0.80, 0.0, graphite)

            OpenCvBackground.estimate(graphite, background)
            OpenCvBackground.normalize(graphite, background, normalized)

            val claheClip = (0.70 + tuning.pencilClaheClip.coerceIn(0.6, 4.5) * 0.20)
                .coerceIn(0.70, 1.45)
            val clahe = Imgproc.createCLAHE(claheClip, Size(8.0, 8.0))
            clahe.apply(normalized, claheOut)

            val diameter = tuning.pencilDenoiseDiameter.coerceIn(3, 9)
            val sigmaColor = (tuning.pencilDenoiseSigma * 0.24).coerceIn(7.0, 22.0)
            val sigmaSpace = (diameter * 0.50).coerceIn(1.5, 5.0)
            OpenCvRecoveryOps.bilateralDenoise(
                claheOut,
                diameter,
                sigmaColor,
                sigmaSpace,
                denoised,
            )

            val anchors = OpenCvRecoveryOps.estimateToneAnchors(denoised)
            val paperSigma = OpenCvRecoveryOps.estimatePaperNoiseSigma(denoised)
            val cleanup = ((240.0 - tuning.pencilWhitenThreshold) / 28.0).coerceIn(0.0, 1.5)
            val floor = max(1.3, paperSigma * (1.05 + cleanup * 0.95))
            val emphasis = (74.0 / tuning.pencilLow.coerceIn(40.0, 110.0)).coerceIn(0.65, 1.65)
            val gain = (
                (1.15 + tuning.pencilClaheClip.coerceIn(0.8, 4.2) * 0.16)
                    .coerceIn(1.15, 1.80) *
                    emphasis *
                    (1.0 + tuning.pencilAdaptiveWeight.coerceIn(0.05, 0.45) * 0.35)
                ).coerceIn(1.0, 2.0)
            val paperTarget = (247.0 + cleanup * 4.5).coerceIn(240.0, 253.0)
            OpenCvRecoveryOps.separatePaper(
                source = denoised,
                anchors = anchors,
                floor = floor,
                gain = gain,
                paperTarget = paperTarget,
                destination = separated,
            )
            val sharpAmount = tuning.pencilSharpenAmount.coerceIn(0.0, 0.8) * 0.20
            if (sharpAmount > 0.01) {
                OpenCvRecoveryOps.unsharp(separated, sharpAmount, 1.0, sharpened)
            } else {
                separated.copyTo(sharpened)
            }
            return OpenCvRecoveryOps.toBitmap(sharpened)
        } finally {
            channels.forEach { it.release() }
            gray.release()
            maxChannel.release()
            minChannel.release()
            chroma.release()
            graphite.release()
            background.release()
            normalized.release()
            claheOut.release()
            denoised.release()
            separated.release()
            sharpened.release()
        }
    }
}
