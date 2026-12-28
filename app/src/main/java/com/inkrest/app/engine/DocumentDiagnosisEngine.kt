package com.inkrest.app.engine

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.roundToInt
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Heuristic, deterministic document diagnosis. It reports visual conditions and
 * severity bands, never scientific probabilities.
 */
class DocumentDiagnosisEngine {

    fun diagnose(source: Bitmap): DocumentDiagnosis {
        check(OpenCVLoader.initLocal()) { "OpenCV native library could not be loaded" }

        val working = scaleForAnalysis(source)
        val rgba = Mat()
        val rgb = Mat()
        val gray = Mat()
        val background = Mat()
        val normalized = Mat()
        val blurred = Mat()
        val laplacian = Mat()
        val meanMat = MatOfDouble()
        val stdMat = MatOfDouble()

        try {
            Utils.bitmapToMat(working, rgba)
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
            OpenCvBackground.estimate(gray, background)
            OpenCvBackground.normalize(gray, background, normalized)

            Core.meanStdDev(gray, meanMat, stdMat)
            val grayStd = stdMat.toArray()[0]

            Core.meanStdDev(background, meanMat, stdMat)
            val backgroundMean = meanMat.toArray()[0].coerceAtLeast(1.0)
            val backgroundStd = stdMat.toArray()[0]
            val backgroundVariation = backgroundStd / backgroundMean
            val backgroundMinMax = Core.minMaxLoc(background)
            val backgroundRange = backgroundMinMax.maxVal - backgroundMinMax.minVal

            Imgproc.Laplacian(gray, laplacian, CvType.CV_64F)
            Core.meanStdDev(laplacian, meanMat, stdMat)
            val laplacianStd = stdMat.toArray()[0]
            val laplacianVariance = laplacianStd * laplacianStd

            Imgproc.GaussianBlur(gray, blurred, Size(0.0, 0.0), 1.2)

            val rows = normalized.rows()
            val cols = normalized.cols()
            val totalPixels = (rows * cols).toDouble()
            val flatValue = DoubleArray(1)
            val grayValue = DoubleArray(1)
            val blurValue = DoubleArray(1)
            val rgbValue = DoubleArray(3)

            var strokeCount = 0L
            var strongStrokeCount = 0L
            var faintStrokeCount = 0L
            var veryFaintCount = 0L
            var darknessSum = 0.0
            var saturationSum = 0.0
            var backgroundResidualSum = 0.0
            var backgroundSampleCount = 0L

            for (y in 0 until rows) {
                for (x in 0 until cols) {
                    normalized.get(y, x, flatValue)
                    gray.get(y, x, grayValue)
                    blurred.get(y, x, blurValue)
                    val darkness = 255.0 - flatValue[0]

                    if (darkness < 14.0) {
                        backgroundResidualSum += abs(grayValue[0] - blurValue[0])
                        backgroundSampleCount++
                    }

                    if (darkness > 16.0) {
                        strokeCount++
                        darknessSum += darkness
                        if (darkness < 70.0) faintStrokeCount++
                        if (darkness >= 55.0) strongStrokeCount++
                        if (darkness in 12.0..48.0) veryFaintCount++
                        rgb.get(y, x, rgbValue)
                        val maxChannel = maxOf(rgbValue[0], rgbValue[1], rgbValue[2])
                        val minChannel = minOf(rgbValue[0], rgbValue[1], rgbValue[2])
                        if (maxChannel > 1.0) {
                            saturationSum += (maxChannel - minChannel) / maxChannel
                        }
                    }
                }
            }

            val strokeRatio = strokeCount / totalPixels
            val averageDarkness = if (strokeCount > 0) darknessSum / strokeCount else 0.0
            val averageSaturation = if (strokeCount > 0) saturationSum / strokeCount else 0.0
            val faintRatio = if (strokeCount > 0) {
                faintStrokeCount.toDouble() / strokeCount.toDouble()
            } else {
                0.0
            }
            val veryFaintRatio = veryFaintCount / totalPixels
            val paperSigma = OpenCvRecoveryOps.estimatePaperNoiseSigma(normalized)
            val noiseResidual = if (backgroundSampleCount > 0) {
                backgroundResidualSum / backgroundSampleCount
            } else {
                0.0
            }

            val conditions = ArrayList<DetectedCondition>()
            val hasWriting = strokeRatio >= 0.004

            val pencilDetected = hasWriting &&
                averageSaturation < 0.085 &&
                averageDarkness in 18.0..82.0
            if (pencilDetected) {
                val confidence = if (
                    averageDarkness < 56.0 &&
                    averageSaturation < 0.055 &&
                    strokeRatio >= 0.008
                ) {
                    DiagnosisConfidence.LIKELY
                } else {
                    DiagnosisConfidence.POSSIBLE
                }
                val severity = when {
                    averageDarkness < 42.0 -> DiagnosisSeverity.STRONG
                    averageDarkness < 60.0 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(DetectedCondition(DiagnosisCondition.PENCIL, confidence, severity))
            }

            val fadedInkDetected = !pencilDetected &&
                hasWriting &&
                (averageDarkness < 82.0 || faintRatio > 0.40) &&
                (grayStd < 44.0 || averageDarkness < 70.0)
            if (fadedInkDetected) {
                val confidence = if (averageDarkness < 54.0 || grayStd < 30.0) {
                    DiagnosisConfidence.LIKELY
                } else {
                    DiagnosisConfidence.POSSIBLE
                }
                val severity = when {
                    averageDarkness < 48.0 -> DiagnosisSeverity.STRONG
                    averageDarkness < 66.0 || faintRatio > 0.62 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(
                    DetectedCondition(DiagnosisCondition.FADED_WRITING, confidence, severity),
                )
            }

            if (backgroundVariation > 0.085 || backgroundRange > 65.0) {
                val confidence = if (backgroundVariation > 0.16 || backgroundRange > 100.0) {
                    DiagnosisConfidence.LIKELY
                } else {
                    DiagnosisConfidence.POSSIBLE
                }
                val severity = when {
                    backgroundVariation > 0.25 || backgroundRange > 130.0 -> DiagnosisSeverity.STRONG
                    backgroundVariation > 0.14 || backgroundRange > 85.0 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(
                    DetectedCondition(DiagnosisCondition.UNEVEN_LIGHTING, confidence, severity),
                )
            }

            if (backgroundRange > 85.0) {
                val confidence = if (backgroundRange > 115.0) {
                    DiagnosisConfidence.LIKELY
                } else {
                    DiagnosisConfidence.POSSIBLE
                }
                val severity = when {
                    backgroundRange > 140.0 -> DiagnosisSeverity.STRONG
                    backgroundRange > 105.0 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(DetectedCondition(DiagnosisCondition.SHADOWS, confidence, severity))
            }

            if (hasWriting && laplacianVariance < 150.0) {
                val confidence = if (laplacianVariance < 65.0) {
                    DiagnosisConfidence.LIKELY
                } else {
                    DiagnosisConfidence.POSSIBLE
                }
                val severity = when {
                    laplacianVariance < 28.0 -> DiagnosisSeverity.STRONG
                    laplacianVariance < 70.0 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(DetectedCondition(DiagnosisCondition.BLUR, confidence, severity))
            }

            if (backgroundSampleCount > totalPixels * 0.30 && noiseResidual > 2.4) {
                val confidence = if (noiseResidual > 4.5) {
                    DiagnosisConfidence.LIKELY
                } else {
                    DiagnosisConfidence.POSSIBLE
                }
                val severity = when {
                    noiseResidual > 8.0 -> DiagnosisSeverity.STRONG
                    noiseResidual > 5.0 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(
                    DetectedCondition(DiagnosisCondition.BACKGROUND_NOISE, confidence, severity),
                )
            }

            if (paperSigma > 3.2) {
                val confidence = if (paperSigma > 4.8) {
                    DiagnosisConfidence.LIKELY
                } else {
                    DiagnosisConfidence.POSSIBLE
                }
                val severity = when {
                    paperSigma > 6.5 -> DiagnosisSeverity.STRONG
                    paperSigma > 4.8 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(
                    DetectedCondition(DiagnosisCondition.PAPER_TEXTURE, confidence, severity),
                )
            }

            // Conservative bleed-through hint: many low-contrast neutral marks together with a
            // smaller population of strong ink strokes. This is phrased as possible because a
            // faded pencil page can produce a similar histogram.
            if (
                hasWriting &&
                veryFaintRatio > 0.025 &&
                strongStrokeCount.toDouble() >= totalPixels * 0.001 &&
                faintRatio > 0.55 &&
                averageSaturation < 0.075
            ) {
                val confidence = if (veryFaintRatio > 0.06) {
                    DiagnosisConfidence.POSSIBLE
                } else {
                    DiagnosisConfidence.UNCERTAIN
                }
                val severity = when {
                    veryFaintRatio > 0.08 -> DiagnosisSeverity.MODERATE
                    else -> DiagnosisSeverity.MILD
                }
                conditions.add(
                    DetectedCondition(DiagnosisCondition.BLEED_THROUGH, confidence, severity),
                )
            }

            val recommendedVariant = when {
                pencilDetected -> RecoveryVariant.PENCIL_ENHANCED
                fadedInkDetected -> RecoveryVariant.INK_ENHANCED
                else -> RecoveryVariant.NATURAL
            }

            val reliability = if (
                strokeRatio >= 0.003 &&
                minOf(source.width, source.height) >= 360
            ) {
                DiagnosisReliability.GOOD
            } else {
                DiagnosisReliability.LIMITED
            }

            return DocumentDiagnosis(
                conditions = conditions.sortedBy { it.condition.ordinal },
                recommendedVariant = recommendedVariant,
                reliability = reliability,
                createdAt = System.currentTimeMillis(),
            )
        } finally {
            rgba.release()
            rgb.release()
            gray.release()
            background.release()
            normalized.release()
            blurred.release()
            laplacian.release()
            meanMat.release()
            stdMat.release()
            if (working !== source) working.recycle()
        }
    }

    private fun scaleForAnalysis(source: Bitmap): Bitmap {
        val longestSide = maxOf(source.width, source.height)
        if (longestSide <= ANALYSIS_MAX_DIMENSION) return source
        val scale = ANALYSIS_MAX_DIMENSION.toDouble() / longestSide
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }

    private companion object {
        const val ANALYSIS_MAX_DIMENSION = 384
    }
}
