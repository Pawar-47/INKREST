package com.inkrest.app.engine.advanced

import android.graphics.Bitmap
import com.inkrest.app.engine.FaithfulRecoveryPipeline
import com.inkrest.app.engine.OpenCvBackground
import com.inkrest.app.engine.RecoveryTuning
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.engine.quality.RecoveryQualityEvaluator
import com.inkrest.app.engine.quality.RecoveryQualityMetrics
import java.io.File
import kotlinx.coroutines.CancellationException
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

enum class AdvancedResultKind {
    MODEL_ENHANCED,
    CLASSICAL_FALLBACK,
    FAITHFUL_FALLBACK;

    companion object {
        fun fromStored(value: String): AdvancedResultKind? = entries.firstOrNull { it.name == value }
    }
}

enum class ArtifactFinding {
    PASSED,
    STROKE_LOSS,
    DARK_ARTIFACT_INCREASE,
    BACKGROUND_ARTIFACT,
    LARGE_APPEARANCE_CHANGE,
    BLANK_RESULT,
    NOT_CHECKED;

    companion object {
        fun fromStored(value: String): ArtifactFinding =
            entries.firstOrNull { it.name == value } ?: NOT_CHECKED
    }
}

enum class AdvancedFallbackReason {
    NONE,
    MODEL_NOT_INSTALLED,
    MODEL_RUNTIME_FAILURE;

    companion object {
        fun fromStored(value: String?): AdvancedFallbackReason =
            entries.firstOrNull { it.name == value } ?: NONE
    }
}

data class ArtifactReport(
    val finding: ArtifactFinding,
    val metrics: RecoveryQualityMetrics?,
) {
    val passed: Boolean
        get() = finding == ArtifactFinding.PASSED || finding == ArtifactFinding.NOT_CHECKED
}

data class AdvancedRestorationOutcome(
    val bitmap: Bitmap,
    val kind: AdvancedResultKind,
    val baseVariant: RecoveryVariant,
    val artifact: ArtifactReport,
    val fallbackReason: AdvancedFallbackReason = AdvancedFallbackReason.NONE,
)

/**
 * Advanced Enhancement. With the optional model installed, DocShadow supplies only a
 * low-frequency paper illumination/colour field ratio, which is applied to the source before
 * the deterministic pipeline. Model output is first reduced to a per-channel paper field on
 * both the source and the model output, so model grain, stroke thickening or hallucinated
 * texture cannot leak into the gain map; only the illumination/colour change is transferred.
 * The result is compared with the faithful output using independent stroke and background
 * metrics and replaced by the faithful result if artifact checks fail.
 */
class AdvancedRestorationEngine(
    private val pipeline: FaithfulRecoveryPipeline,
    private val onnxEngine: DocShadowOnnxEngine = DocShadowOnnxEngine(),
) {
    fun restoreWithModel(
        source: Bitmap,
        modelFile: File,
        baseVariant: RecoveryVariant,
        tuning: RecoveryTuning,
    ): AdvancedRestorationOutcome {
        val faithful = pipeline.recoverVariant(source, baseVariant, tuning)
        var correctedSource: Bitmap? = null
        var candidate: Bitmap? = null
        try {
            val corrected = applyNeuralPaperCorrection(source, modelFile)
            correctedSource = corrected
            val enhanced = pipeline.recoverVariant(corrected, baseVariant, tuning)
            candidate = enhanced
            val report = checkArtifacts(faithful, enhanced)
            return if (report.passed) {
                candidate = null
                faithful.recycle()
                AdvancedRestorationOutcome(
                    bitmap = enhanced,
                    kind = AdvancedResultKind.MODEL_ENHANCED,
                    baseVariant = baseVariant,
                    artifact = report,
                )
            } else {
                candidate = null
                enhanced.recycle()
                AdvancedRestorationOutcome(
                    bitmap = faithful,
                    kind = AdvancedResultKind.FAITHFUL_FALLBACK,
                    baseVariant = baseVariant,
                    artifact = report,
                )
            }
        } catch (error: CancellationException) {
            candidate?.takeIf { !it.isRecycled }?.recycle()
            if (!faithful.isRecycled) faithful.recycle()
            throw error
        } catch (error: Throwable) {
            candidate?.takeIf { !it.isRecycled }?.recycle()
            runCatching { onnxEngine.close() }
            return AdvancedRestorationOutcome(
                bitmap = faithful,
                kind = AdvancedResultKind.FAITHFUL_FALLBACK,
                baseVariant = baseVariant,
                artifact = ArtifactReport(ArtifactFinding.NOT_CHECKED, null),
                fallbackReason = AdvancedFallbackReason.MODEL_RUNTIME_FAILURE,
            )
        } finally {
            correctedSource?.takeIf { !it.isRecycled }?.recycle()
            candidate?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    fun restoreClassical(
        source: Bitmap,
        baseVariant: RecoveryVariant,
        tuning: RecoveryTuning,
    ): AdvancedRestorationOutcome {
        val faithful = pipeline.recoverVariant(source, baseVariant, tuning)
        var candidate: Bitmap? = null
        try {
            val enhanced = pipeline.recoverVariant(source, baseVariant, classicalTuning(tuning))
            candidate = enhanced
            val report = checkArtifacts(faithful, enhanced)
            return if (report.passed) {
                candidate = null
                faithful.recycle()
                AdvancedRestorationOutcome(
                    bitmap = enhanced,
                    kind = AdvancedResultKind.CLASSICAL_FALLBACK,
                    baseVariant = baseVariant,
                    artifact = report,
                    fallbackReason = AdvancedFallbackReason.MODEL_NOT_INSTALLED,
                )
            } else {
                candidate = null
                enhanced.recycle()
                AdvancedRestorationOutcome(
                    bitmap = faithful,
                    kind = AdvancedResultKind.FAITHFUL_FALLBACK,
                    baseVariant = baseVariant,
                    artifact = report,
                    fallbackReason = AdvancedFallbackReason.MODEL_NOT_INSTALLED,
                )
            }
        } catch (error: CancellationException) {
            candidate?.takeIf { !it.isRecycled }?.recycle()
            if (!faithful.isRecycled) faithful.recycle()
            throw error
        } catch (error: Throwable) {
            candidate?.takeIf { !it.isRecycled }?.recycle()
            return AdvancedRestorationOutcome(
                bitmap = faithful,
                kind = AdvancedResultKind.FAITHFUL_FALLBACK,
                baseVariant = baseVariant,
                artifact = ArtifactReport(ArtifactFinding.NOT_CHECKED, null),
                fallbackReason = AdvancedFallbackReason.MODEL_NOT_INSTALLED,
            )
        } finally {
            candidate?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    fun faithfulFallback(
        source: Bitmap,
        baseVariant: RecoveryVariant,
        tuning: RecoveryTuning,
        reason: AdvancedFallbackReason,
    ): AdvancedRestorationOutcome = AdvancedRestorationOutcome(
        bitmap = pipeline.recoverVariant(source, baseVariant, tuning),
        kind = AdvancedResultKind.FAITHFUL_FALLBACK,
        baseVariant = baseVariant,
        artifact = ArtifactReport(ArtifactFinding.NOT_CHECKED, null),
        fallbackReason = reason,
    )

    private fun classicalTuning(base: RecoveryTuning): RecoveryTuning = base.copy(
        naturalClaheClip = base.naturalClaheClip + 0.20,
        inkClaheClip = base.inkClaheClip + 0.25,
        pencilClaheClip = base.pencilClaheClip + 0.30,
        naturalSharpenAmount = base.naturalSharpenAmount + 0.04,
        inkSharpenAmount = base.inkSharpenAmount + 0.06,
        pencilSharpenAmount = base.pencilSharpenAmount + 0.06,
        inkLow = (base.inkLow - 4.0).coerceAtLeast(30.0),
        pencilLow = (base.pencilLow - 4.0).coerceAtLeast(45.0),
        inkWhitenThreshold = (base.inkWhitenThreshold - 2.0).coerceAtLeast(220.0),
        pencilWhitenThreshold = (base.pencilWhitenThreshold - 2.0).coerceAtLeast(220.0),
    )

    /**
     * Extracts only the illumination/colour correction from DocShadow. Paper fields are
     * estimated independently on the source and on the model output, then their ratio is
     * blurred and applied to the full-resolution source. Strokes never come from the model, so
     * DocShadow cannot thicken handwriting, copy its own background grain into the gain map or
     * create dark halos around characters.
     */
    private fun applyNeuralPaperCorrection(source: Bitmap, modelFile: File): Bitmap {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }
        val neuralSmall = onnxEngine.restore(source, modelFile)
        val sourceSmall = if (source.width == neuralSmall.width && source.height == neuralSmall.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, neuralSmall.width, neuralSmall.height, true)
        }
        val srcRgba = Mat()
        val srcRgb = Mat()
        val neuralRgba = Mat()
        val neuralRgb = Mat()
        val srcChannels = ArrayList<Mat>(3)
        val neuralChannels = ArrayList<Mat>(3)
        val fullRgba = Mat()
        val fullRgb = Mat()
        val fullChannels = ArrayList<Mat>(3)
        val outputChannels = ArrayList<Mat>(3)
        val mergedRgb = Mat()
        val mergedRgba = Mat()
        try {
            Utils.bitmapToMat(sourceSmall, srcRgba)
            Imgproc.cvtColor(srcRgba, srcRgb, Imgproc.COLOR_RGBA2RGB)
            Utils.bitmapToMat(neuralSmall, neuralRgba)
            Imgproc.cvtColor(neuralRgba, neuralRgb, Imgproc.COLOR_RGBA2RGB)
            Core.split(srcRgb, srcChannels)
            Core.split(neuralRgb, neuralChannels)

            Utils.bitmapToMat(source, fullRgba)
            Imgproc.cvtColor(fullRgba, fullRgb, Imgproc.COLOR_RGBA2RGB)
            Core.split(fullRgb, fullChannels)

            for (channel in 0..2) {
                val sourcePaper = Mat()
                val neuralPaper = Mat()
                val sourcePaperF = Mat()
                val neuralPaperF = Mat()
                val gain = Mat()
                val lower = Mat()
                val upper = Mat()
                val smoothed = Mat()
                val gainUp = Mat()
                val sourceFullF = Mat()
                val outputF = Mat()
                val output8 = Mat()
                try {
                    OpenCvBackground.estimate(srcChannels[channel], sourcePaper)
                    OpenCvBackground.estimate(neuralChannels[channel], neuralPaper)
                    // +4 avoids division by near-black pixels while preserving the paper ratio.
                    sourcePaper.convertTo(sourcePaperF, CvType.CV_32F, 1.0, 4.0)
                    neuralPaper.convertTo(neuralPaperF, CvType.CV_32F, 1.0, 4.0)
                    Core.divide(neuralPaperF, sourcePaperF, gain)
                    lower.create(gain.size(), CvType.CV_32F)
                    lower.setTo(Scalar(0.55))
                    upper.create(gain.size(), CvType.CV_32F)
                    upper.setTo(Scalar(2.0))
                    Core.max(gain, lower, gain)
                    Core.min(gain, upper, gain)
                    Imgproc.GaussianBlur(gain, smoothed, Size(0.0, 0.0), 2.0)
                    Imgproc.resize(
                        smoothed,
                        gainUp,
                        Size(source.width.toDouble(), source.height.toDouble()),
                        0.0,
                        0.0,
                        Imgproc.INTER_LINEAR,
                    )
                    fullChannels[channel].convertTo(sourceFullF, CvType.CV_32F, 1.0 / 255.0)
                    Core.multiply(sourceFullF, gainUp, outputF)
                    outputF.convertTo(output8, CvType.CV_8U, 255.0)
                    outputChannels.add(output8)
                } finally {
                    sourcePaper.release()
                    neuralPaper.release()
                    sourcePaperF.release()
                    neuralPaperF.release()
                    gain.release()
                    lower.release()
                    upper.release()
                    smoothed.release()
                    gainUp.release()
                    sourceFullF.release()
                    outputF.release()
                }
            }
            Core.merge(outputChannels, mergedRgb)
            Imgproc.cvtColor(mergedRgb, mergedRgba, Imgproc.COLOR_RGB2RGBA)
            val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(mergedRgba, output)
            return output
        } finally {
            srcRgba.release()
            srcRgb.release()
            neuralRgba.release()
            neuralRgb.release()
            srcChannels.forEach { it.release() }
            neuralChannels.forEach { it.release() }
            fullRgba.release()
            fullRgb.release()
            fullChannels.forEach { it.release() }
            outputChannels.forEach { it.release() }
            mergedRgb.release()
            mergedRgba.release()
            if (sourceSmall !== source) sourceSmall.recycle()
            if (!neuralSmall.isRecycled) neuralSmall.recycle()
        }
    }

    private fun checkArtifacts(faithful: Bitmap, candidate: Bitmap): ArtifactReport {
        val faithfulSmall = Bitmap.createScaledBitmap(faithful, ARTIFACT_SIZE, ARTIFACT_SIZE, true)
        val candidateSmall = Bitmap.createScaledBitmap(candidate, ARTIFACT_SIZE, ARTIFACT_SIZE, true)
        try {
            val faithfulPixels = IntArray(ARTIFACT_SIZE * ARTIFACT_SIZE)
            val candidatePixels = IntArray(ARTIFACT_SIZE * ARTIFACT_SIZE)
            faithfulSmall.getPixels(faithfulPixels, 0, ARTIFACT_SIZE, 0, 0, ARTIFACT_SIZE, ARTIFACT_SIZE)
            candidateSmall.getPixels(
                candidatePixels,
                0,
                ARTIFACT_SIZE,
                0,
                0,
                ARTIFACT_SIZE,
                ARTIFACT_SIZE,
            )
            val metrics = RecoveryQualityEvaluator.evaluate(
                referencePixels = faithfulPixels,
                candidatePixels = candidatePixels,
            )
            val finding = when {
                metrics.candidateContrastStdDev < 4f -> ArtifactFinding.BLANK_RESULT
                metrics.strokePreservation < 0.80f -> ArtifactFinding.STROKE_LOSS
                metrics.backgroundTextureChange > 0.35f ||
                    metrics.paperLumaStdChange > 0.45f -> ArtifactFinding.BACKGROUND_ARTIFACT
                metrics.strokePrecision < 0.68f ||
                    (metrics.inkAreaRatio > 1.50f && metrics.strokePrecision < 0.82f) ->
                    ArtifactFinding.DARK_ARTIFACT_INCREASE
                metrics.meanAbsoluteLumaDifference > 85f -> ArtifactFinding.LARGE_APPEARANCE_CHANGE
                else -> ArtifactFinding.PASSED
            }
            return ArtifactReport(finding, metrics)
        } finally {
            if (faithfulSmall !== faithful) faithfulSmall.recycle()
            if (candidateSmall !== candidate) candidateSmall.recycle()
        }
    }

    private companion object {
        const val ARTIFACT_SIZE = 256
    }
}
