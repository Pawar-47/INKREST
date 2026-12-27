package com.inkrest.app.engine

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Deterministic, offline faithful recovery orchestrator. Every mode is independent:
 *  - Natural: source-preserving color recovery with adaptive luminance flattening;
 *  - Ink Enhanced: [NaturalInkRecoveryEngine], channel-aware ink recovery;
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

            val inkChannelIndex = inkEngine.selectChannelIndex(channels, backgrounds)
            results[RecoveryVariant.INK_ENHANCED] = inkEngine.recover(
                channels[inkChannelIndex],
                backgrounds[inkChannelIndex],
                tuning,
            )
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
                    val inkChannelIndex = inkEngine.selectChannelIndex(channels, backgrounds)
                    inkEngine.recover(
                        channels[inkChannelIndex],
                        backgrounds[inkChannelIndex],
                        tuning,
                    )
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
        val normalized = ArrayList<Mat>(3)
        val merged = Mat()
        val lab = Mat()
        val labPlanes = ArrayList<Mat>(3)
        val enhancedL = Mat()
        val stretchedL = Mat()
        val sharpenedL = Mat()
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
            clahe.apply(labPlanes[0], enhancedL)

            // Preserve color evidence: only luminance is flattened and gently darkened around
            // the measured ink tone. Chroma channels are untouched.
            val inkAnchor = OpenCvRecoveryOps.estimateInkAnchor(enhancedL)
            OpenCvRecoveryOps.adaptiveStretch(
                source = enhancedL,
                inkAnchor = inkAnchor,
                targetInk = 52.0,
                paperAnchor = 250.0,
                destination = stretchedL,
            )
            OpenCvRecoveryOps.unsharp(
                source = stretchedL,
                amount = tuning.naturalSharpenAmount.coerceIn(0.0, 0.6),
                sigma = 1.2,
                destination = sharpenedL,
            )

            labPlanes[0].release()
            labPlanes[0] = sharpenedL
            Core.merge(labPlanes, labMerged)
            Imgproc.cvtColor(labMerged, naturalRgb, Imgproc.COLOR_Lab2RGB)
            OpenCvRecoveryOps.softWhitenPaper(
                source = naturalRgb,
                threshold = tuning.naturalWhitenThreshold,
                destination = cleaned,
                softness = 20.0,
            )
            return OpenCvRecoveryOps.toBitmap(cleaned)
        } finally {
            normalized.forEach { it.release() }
            merged.release()
            lab.release()
            labPlanes.forEach { it.release() }
            enhancedL.release()
            stretchedL.release()
            labMerged.release()
            naturalRgb.release()
            cleaned.release()
        }
    }

    private companion object {
        const val WORKING_MAX_DIMENSION = 1600
    }
}
