package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/**
 * Deterministic, offline faithful recovery orchestrator. Every mode is independent and works
 * on its own copy of the shared prepared image:
 *  - Natural: source-preserving colour recovery with illumination flattening and a measured
 *    paper-noise floor;
 *  - Ink Enhanced: [NaturalInkRecoveryEngine], channel-normalized ink evidence recovery;
 *  - Pencil Enhanced: [PencilRecoveryEngine], graphite-specific recovery.
 * The input bitmap is never modified and every returned output is a new bitmap.
 */
class FaithfulRecoveryPipeline(
    private val preparationEngine: DocumentPreparationEngine = DocumentPreparationEngine(),
    private val inkEngine: NaturalInkRecoveryEngine = NaturalInkRecoveryEngine(),
    private val pencilEngine: PencilRecoveryEngine = PencilRecoveryEngine(),
) {

    fun recover(
        source: Bitmap,
        tuning: RecoveryTuning = RecoveryTuning.Default,
    ): Map<RecoveryVariant, Bitmap> {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }

        val working = preparationEngine.prepare(source, WORKING_MAX_DIMENSION)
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
            results[RecoveryVariant.INK_ENHANCED] = inkEngine.recover(channels, backgrounds, tuning)
            results[RecoveryVariant.PENCIL_ENHANCED] = pencilEngine.recover(rgb, tuning)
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

        val working = preparationEngine.prepare(source, WORKING_MAX_DIMENSION)
        val rgba = Mat()
        val rgb = Mat()
        val channels = ArrayList<Mat>(3)
        val backgrounds = ArrayList<Mat>(3)
        try {
            Utils.bitmapToMat(working, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)

            return when (variant) {
                RecoveryVariant.PENCIL_ENHANCED -> pencilEngine.recover(rgb, tuning)

                RecoveryVariant.NATURAL -> {
                    splitWithBackgrounds(rgb, channels, backgrounds)
                    buildNatural(channels, backgrounds, tuning)
                }

                RecoveryVariant.INK_ENHANCED -> {
                    splitWithBackgrounds(rgb, channels, backgrounds)
                    inkEngine.recover(channels, backgrounds, tuning)
                }
            }
        } finally {
            rgba.release()
            rgb.release()
            channels.forEach { it.release() }
            backgrounds.forEach { it.release() }
            if (working !== source) working.recycle()
        }
    }

    /**
     * Produces the illumination-normalized colour page without mode-specific paper
     * binarisation. Used by engineering validation/debug bundles to show what the shared
     * background stage did before Natural/Ink/Pencil processing.
     */
    fun backgroundCorrected(source: Bitmap): Bitmap {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }
        val working = preparationEngine.prepare(source, WORKING_MAX_DIMENSION)
        val rgba = Mat()
        val rgb = Mat()
        val channels = ArrayList<Mat>(3)
        val backgrounds = ArrayList<Mat>(3)
        val normalized = ArrayList<Mat>(3)
        val merged = Mat()
        try {
            Utils.bitmapToMat(working, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            Core.split(rgb, channels)
            for (index in 0..2) {
                val background = Mat()
                OpenCvBackground.estimate(channels[index], background)
                backgrounds.add(background)
                val channelNormalized = Mat()
                OpenCvBackground.normalize(channels[index], background, channelNormalized)
                normalized.add(channelNormalized)
            }
            Core.merge(normalized, merged)
            return OpenCvRecoveryOps.toBitmap(merged)
        } finally {
            rgba.release()
            rgb.release()
            channels.forEach { it.release() }
            backgrounds.forEach { it.release() }
            normalized.forEach { it.release() }
            merged.release()
            if (working !== source) working.recycle()
        }
    }

    private fun splitWithBackgrounds(
        rgb: Mat,
        channels: ArrayList<Mat>,
        backgrounds: ArrayList<Mat>,
    ) {
        Core.split(rgb, channels)
        for (index in 0..2) {
            val background = Mat()
            OpenCvBackground.estimate(channels[index], background)
            backgrounds.add(background)
        }
    }

    private fun buildNatural(
        channels: List<Mat>,
        backgrounds: List<Mat>,
        tuning: RecoveryTuning,
    ): Bitmap {
        val scalarBackground = Mat()
        val partialBackground = Mat()
        val effectiveBackgrounds = ArrayList<Mat>(3)
        val normalized = ArrayList<Mat>(3)
        val merged = Mat()
        val lab = Mat()
        val planes = ArrayList<Mat>(3)
        val claheL = Mat()
        val denoisedL = Mat()
        val separatedL = Mat()
        val sharpenedL = Mat()
        val smoothA = Mat()
        val smoothB = Mat()
        val labMerged = Mat()
        val naturalRgb = Mat()

        try {
            // Blend per-channel and scalar paper fields: removes most coloured shadow casts and
            // luminance gradients while retaining a share of the page's original paper colour.
            Core.addWeighted(backgrounds[0], 0.34, backgrounds[1], 0.33, 0.0, partialBackground)
            Core.addWeighted(partialBackground, 1.0, backgrounds[2], 0.33, 0.0, scalarBackground)
            for (index in 0..2) {
                val effective = Mat()
                Core.addWeighted(backgrounds[index], 0.72, scalarBackground, 0.28, 0.0, effective)
                effectiveBackgrounds.add(effective)
                val channelNormalized = Mat()
                OpenCvBackground.normalize(channels[index], effective, channelNormalized)
                normalized.add(channelNormalized)
            }
            Core.merge(normalized, merged)
            Imgproc.cvtColor(merged, lab, Imgproc.COLOR_RGB2Lab)
            Core.split(lab, planes)

            val claheClip = (0.55 + tuning.naturalClaheClip.coerceIn(0.5, 3.2) * 0.22)
                .coerceIn(0.55, 1.45)
            val clahe = Imgproc.createCLAHE(claheClip, Size(8.0, 8.0))
            clahe.apply(planes[0], claheL)

            // Bilateral runs before the paper-noise floor is measured: smoothing low-amplitude
            // grain here prevents the previous pipeline's sequence of CLAHE -> stretch ->
            // sharpen from amplifying paper texture into artificial strokes.
            OpenCvRecoveryOps.bilateralDenoise(claheL, 5, 18.0, 2.5, denoisedL)

            val anchors = OpenCvRecoveryOps.estimateToneAnchors(denoisedL)
            val paperSigma = OpenCvRecoveryOps.estimatePaperNoiseSigma(denoisedL)
            val cleanup = ((248.0 - tuning.naturalWhitenThreshold) / 16.0).coerceIn(-0.3, 1.0)
            val floor = max(1.4, paperSigma * (1.20 + cleanup.coerceAtLeast(0.0) * 1.0))
            val gain = (
                (1.0 + tuning.naturalClaheClip.coerceIn(0.5, 3.2) * 0.10).coerceIn(1.0, 1.35) *
                    (0.95 + cleanup.coerceAtLeast(0.0) * 0.30)
                ).coerceIn(0.9, 1.5)
            val paperTarget = (250.0 + cleanup.coerceIn(-0.3, 1.0) * 2.0).coerceIn(247.0, 253.0)
            OpenCvRecoveryOps.separatePaper(
                source = denoisedL,
                anchors = anchors,
                floor = floor,
                gain = gain,
                paperTarget = paperTarget,
                destination = separatedL,
            )
            val sharpAmount = tuning.naturalSharpenAmount.coerceIn(0.0, 0.6) * 0.22
            if (sharpAmount > 0.01) {
                OpenCvRecoveryOps.unsharp(separatedL, sharpAmount, 1.1, sharpenedL)
            } else {
                separatedL.copyTo(sharpenedL)
            }

            // Preserve ink hue and a little paper colour while suppressing chroma speckle.
            Imgproc.GaussianBlur(planes[1], smoothA, Size(0.0, 0.0), 0.9)
            Imgproc.GaussianBlur(planes[2], smoothB, Size(0.0, 0.0), 0.9)
            val outPlanes = ArrayList<Mat>(3)
            outPlanes.add(sharpenedL)
            outPlanes.add(smoothA)
            outPlanes.add(smoothB)
            Core.merge(outPlanes, labMerged)
            Imgproc.cvtColor(labMerged, naturalRgb, Imgproc.COLOR_Lab2RGB)
            return OpenCvRecoveryOps.toBitmap(naturalRgb)
        } finally {
            scalarBackground.release()
            partialBackground.release()
            effectiveBackgrounds.forEach { it.release() }
            normalized.forEach { it.release() }
            merged.release()
            lab.release()
            planes.forEach { it.release() }
            claheL.release()
            denoisedL.release()
            separatedL.release()
            sharpenedL.release()
            smoothA.release()
            smoothB.release()
            labMerged.release()
            naturalRgb.release()
        }
    }

    private companion object {
        const val WORKING_MAX_DIMENSION = 1600
    }
}
