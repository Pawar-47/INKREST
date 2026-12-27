package com.inkrest.app.engine.advanced

import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import com.inkrest.app.engine.FaithfulRecoveryPipeline
import com.inkrest.app.engine.RecoveryTuning
import com.inkrest.app.engine.RecoveryVariant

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
    val strokeRetention: Float?,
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
 * low-frequency illumination/colour gain map, which is applied to the source before the
 * deterministic pipeline. Strokes therefore still come from the source image. The result
 * is compared with the faithful output and replaced by it if artifact checks fail.
 */
class AdvancedRestorationEngine(
    private val pipeline: FaithfulRecoveryPipeline,
    private val onnxEngine: DocShadowOnnxEngine = DocShadowOnnxEngine(),
) {
    fun restoreWithModel(
        source: Bitmap,
        modelFile: java.io.File,
        baseVariant: RecoveryVariant,
        tuning: RecoveryTuning,
    ): AdvancedRestorationOutcome {
        val faithful = pipeline.recoverVariant(source, baseVariant, tuning)
        var correctedSource: Bitmap? = null
        var candidate: Bitmap? = null
        try {
            val corrected = applyNeuralGainCorrection(source, modelFile)
            correctedSource = corrected
            val enhanced = pipeline.recoverVariant(corrected, baseVariant, strongerTuning(tuning))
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
            val enhanced = pipeline.recoverVariant(source, baseVariant, strongerTuning(tuning))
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

    private fun strongerTuning(base: RecoveryTuning): RecoveryTuning = base.copy(
        naturalClaheClip = base.naturalClaheClip + 0.5,
        inkClaheClip = base.inkClaheClip + 0.6,
        pencilClaheClip = base.pencilClaheClip + 0.7,
        naturalSharpenAmount = base.naturalSharpenAmount + 0.15,
        inkSharpenAmount = base.inkSharpenAmount + 0.25,
        pencilSharpenAmount = base.pencilSharpenAmount + 0.25,
        inkLow = (base.inkLow - 8.0).coerceAtLeast(25.0),
        pencilLow = (base.pencilLow - 8.0).coerceAtLeast(35.0),
        pencilAdaptiveWeight = (base.pencilAdaptiveWeight + 0.05).coerceAtMost(0.42),
    )

    private fun applyNeuralGainCorrection(source: Bitmap, modelFile: java.io.File): Bitmap {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }
        // The ONNX engine chooses the model's real input size (512 for dynamic graphs) and
        // returns a shadow-free RGB page at that resolution. The source comparison image is
        // resized to the same resolution so the gain map is computed pixel-for-pixel.
        val neuralSmall = onnxEngine.restore(source, modelFile)
        val inputSmall = if (source.width == neuralSmall.width && source.height == neuralSmall.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, neuralSmall.width, neuralSmall.height, true)
        }

        val srcRgba = Mat()
        val srcRgb = Mat()
        val smallSrcRgba = Mat()
        val smallSrcRgb = Mat()
        val neuralRgba = Mat()
        val neuralRgb = Mat()
        val smallSrcF = Mat()
        val smallNeuralF = Mat()
        val offset = Mat()
        val srcSafe = Mat()
        val neuralSafe = Mat()
        val gain = Mat()
        val lower = Mat()
        val upper = Mat()
        val gainBlurred = Mat()
        val gainUp = Mat()
        val sourceF = Mat()
        val outputF = Mat()
        val outRgb = Mat()
        val outRgba = Mat()

        try {
            Utils.bitmapToMat(source, srcRgba)
            Imgproc.cvtColor(srcRgba, srcRgb, Imgproc.COLOR_RGBA2RGB)
            Utils.bitmapToMat(inputSmall, smallSrcRgba)
            Imgproc.cvtColor(smallSrcRgba, smallSrcRgb, Imgproc.COLOR_RGBA2RGB)
            Utils.bitmapToMat(neuralSmall, neuralRgba)
            Imgproc.cvtColor(neuralRgba, neuralRgb, Imgproc.COLOR_RGBA2RGB)

            smallSrcRgb.convertTo(smallSrcF, CvType.CV_32FC3, 1.0 / 255.0)
            neuralRgb.convertTo(smallNeuralF, CvType.CV_32FC3, 1.0 / 255.0)
            fillWithScalar(offset, smallSrcF.size(), Scalar(0.02, 0.02, 0.02))
            Core.add(smallSrcF, offset, srcSafe)
            Core.add(smallNeuralF, offset, neuralSafe)
            Core.divide(neuralSafe, srcSafe, gain)
            fillWithScalar(lower, gain.size(), Scalar(0.45, 0.45, 0.45))
            fillWithScalar(upper, gain.size(), Scalar(2.0, 2.0, 2.0))
            Core.max(gain, lower, gain)
            Core.min(gain, upper, gain)
            // Smooth enough to remove model texture while keeping local shadow boundaries
            // at the higher model resolution.
            Imgproc.GaussianBlur(gain, gainBlurred, Size(0.0, 0.0), 2.5)
            Imgproc.resize(
                gainBlurred,
                gainUp,
                Size(srcRgb.cols().toDouble(), srcRgb.rows().toDouble()),
                0.0,
                0.0,
                Imgproc.INTER_LINEAR,
            )

            srcRgb.convertTo(sourceF, CvType.CV_32FC3, 1.0 / 255.0)
            Core.multiply(sourceF, gainUp, outputF)
            outputF.convertTo(outRgb, CvType.CV_8U, 255.0)
            Imgproc.cvtColor(outRgb, outRgba, Imgproc.COLOR_RGB2RGBA)
            val output = Bitmap.createBitmap(outRgb.cols(), outRgb.rows(), Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(outRgba, output)
            return output
        } finally {
            srcRgba.release()
            srcRgb.release()
            smallSrcRgba.release()
            smallSrcRgb.release()
            neuralRgba.release()
            neuralRgb.release()
            smallSrcF.release()
            smallNeuralF.release()
            offset.release()
            srcSafe.release()
            neuralSafe.release()
            gain.release()
            lower.release()
            upper.release()
            gainBlurred.release()
            gainUp.release()
            sourceF.release()
            outputF.release()
            outRgb.release()
            outRgba.release()
            if (inputSmall !== source) inputSmall.recycle()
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

            val metrics = com.inkrest.app.engine.quality.RecoveryQualityEvaluator.evaluate(
                referencePixels = faithfulPixels,
                candidatePixels = candidatePixels,
            )
            val finding = when {
                metrics.candidateContrastStdDev < 4f -> ArtifactFinding.BLANK_RESULT
                metrics.strokeRetention < 0.65f -> ArtifactFinding.STROKE_LOSS
                metrics.strokeRetention > 2.8f -> ArtifactFinding.DARK_ARTIFACT_INCREASE
                metrics.meanAbsoluteLumaDifference > 68f -> ArtifactFinding.LARGE_APPEARANCE_CHANGE
                else -> ArtifactFinding.PASSED
            }
            return ArtifactReport(finding, metrics.strokeRetention)
        } finally {
            if (faithfulSmall !== faithful) faithfulSmall.recycle()
            if (candidateSmall !== candidate) candidateSmall.recycle()
        }
    }

    private fun fillWithScalar(destination: Mat, size: Size, scalar: Scalar) {
        val temporary = Mat(size, CvType.CV_32FC3, scalar)
        try {
            temporary.copyTo(destination)
        } finally {
            temporary.release()
        }
    }

    private companion object {
        const val ARTIFACT_SIZE = 192
    }
}
