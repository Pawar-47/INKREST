package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Pencil Enhanced: graphite-specific recovery. Colored marks are suppressed before tone
 * mapping by adding their chroma back to the luminance, while neutral graphite is untouched.
 * The adaptive threshold is blurred before blending so weak, thin strokes are not turned into
 * jagged binary blobs.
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
        val sharpened = Mat()
        val stretched = Mat()
        val binary = Mat()
        val binarySoft = Mat()
        val blended = Mat()
        val cleaned = Mat()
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
            // Neutral graphite has ~zero chroma and is unchanged. Colored ink marks become
            // brighter in this graphite-specific channel, so pencil mode stays pencil-only.
            Core.addWeighted(gray, 1.0, chroma, 0.75, 0.0, graphite)

            OpenCvBackground.estimate(graphite, background)
            OpenCvBackground.normalize(graphite, background, normalized)
            val clahe = Imgproc.createCLAHE(tuning.pencilClaheClip, Size(8.0, 8.0))
            clahe.apply(normalized, claheOut)
            Imgproc.bilateralFilter(
                claheOut,
                denoised,
                tuning.pencilDenoiseDiameter.coerceIn(3, 9),
                tuning.pencilDenoiseSigma,
                tuning.pencilDenoiseSigma,
            )
            val inkAnchor = OpenCvRecoveryOps.estimateInkAnchor(denoised)
            OpenCvRecoveryOps.unsharp(
                denoised,
                amount = tuning.pencilSharpenAmount.coerceIn(0.05, 0.85),
                sigma = 1.1,
                destination = sharpened,
            )
            val paperAnchor = (tuning.pencilHigh + 30.0).coerceIn(236.0, 252.0)
            OpenCvRecoveryOps.adaptiveStretch(
                source = sharpened,
                inkAnchor = inkAnchor,
                targetInk = tuning.pencilLow,
                paperAnchor = paperAnchor,
                destination = stretched,
            )
            val blockSize = OpenCvRecoveryOps.oddAdaptiveBlockSize(
                stretched.cols(),
                stretched.rows(),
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
            Imgproc.GaussianBlur(binary, binarySoft, Size(0.0, 0.0), 1.0)
            val adaptiveWeight = tuning.pencilAdaptiveWeight.coerceIn(0.05, 0.4)
            Core.addWeighted(
                stretched,
                1.0 - adaptiveWeight,
                binarySoft,
                adaptiveWeight,
                0.0,
                blended,
            )
            OpenCvRecoveryOps.softWhitenPaper(
                source = blended,
                threshold = tuning.pencilWhitenThreshold,
                destination = cleaned,
                softness = 34.0,
            )
            return OpenCvRecoveryOps.toBitmap(cleaned)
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
            sharpened.release()
            stretched.release()
            binary.release()
            binarySoft.release()
            blended.release()
            cleaned.release()
        }
    }
}
