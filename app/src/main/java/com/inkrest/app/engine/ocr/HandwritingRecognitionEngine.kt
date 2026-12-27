package com.inkrest.app.engine.ocr

import android.graphics.Bitmap
import com.inkrest.app.data.model.ModelAvailability
import com.inkrest.app.data.model.TrOcrModelManager
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Handwriting HTR built on TrOCR small handwritten (line images).
 *
 * ML Kit line boxes are used as line proposals; when none are detected a horizontal-projection
 * fallback segments the page. Each line crop is decoded by TrOCR. If the model is absent, its
 * files fail verification, or no line can be decoded, the engine returns null/partial results so
 * the caller can fall back to printed ML Kit text without losing the page.
 */
class HandwritingRecognitionEngine(
    private val modelManager: TrOcrModelManager,
    private val onnxEngine: TrOcrOnnxEngine = TrOcrOnnxEngine(),
) {
    fun recognize(bitmap: Bitmap, proposals: OcrPageResult): OcrPageResult? {
        if (modelManager.availability() != ModelAvailability.READY) return null
        val tokenizer = modelManager.tokenizer() ?: return null
        val manifest = modelManager.manifest
        val encoderFile = manifest.files.firstOrNull { it.role == "encoder" }
            ?.let(modelManager::fileFor) ?: return null
        val decoderFile = manifest.files.firstOrNull { it.role == "decoder" }
            ?.let(modelManager::fileFor) ?: return null

        val proposalSegments = proposals.lines
            .filter {
                it.hasRegion &&
                    (it.right - it.left) >= MIN_BOX_WIDTH &&
                    (it.bottom - it.top) >= MIN_BOX_HEIGHT
            }
            .sortedWith(compareBy<OcrLine> { (it.top + it.bottom) / 2 }.thenBy { it.left })
            .map { line ->
                LineSegment(
                    left = line.left,
                    top = line.top,
                    right = line.right,
                    bottom = line.bottom,
                    fallbackText = line.text,
                    fallbackConfidence = line.confidence,
                )
            }
        val segments = if (proposalSegments.isNotEmpty()) {
            proposalSegments
        } else {
            detectLineSegments(bitmap)
        }
        if (segments.isEmpty()) return null

        val output = ArrayList<OcrLine>(min(segments.size, MAX_LINES))
        var modelDecodedLines = 0
        for (segment in segments.take(MAX_LINES)) {
            val crop = cropSegment(bitmap, segment) ?: continue
            try {
                val result = try {
                    onnxEngine.recognizeLine(
                        lineBitmap = crop,
                        encoderFile = encoderFile,
                        decoderFile = decoderFile,
                        tokenizer = tokenizer,
                        inputSize = manifest.inputWidth,
                        decoderStartTokenId = manifest.decoderStartTokenId,
                        eosTokenId = manifest.eosTokenId,
                        maxTokens = manifest.maxTokens,
                    )
                } catch (_: Exception) {
                    null
                }
                val modelText = result?.text?.trim().orEmpty()
                if (modelText.isNotBlank()) modelDecodedLines++
                val fallbackText = segment.fallbackText?.trim().orEmpty()
                val text = modelText.ifBlank { fallbackText }
                if (text.isBlank() && result == null) continue
                output.add(
                    OcrLine(
                        text = text,
                        left = segment.left,
                        top = segment.top,
                        right = segment.right,
                        bottom = segment.bottom,
                        confidence = if (modelText.isNotBlank()) {
                            result?.confidence ?: segment.fallbackConfidence
                        } else {
                            segment.fallbackConfidence
                        },
                    ),
                )
            } finally {
                if (crop !== bitmap && !crop.isRecycled) crop.recycle()
            }
        }
        if (modelDecodedLines == 0) return null
        return OcrPageResult(
            lines = output.sortedWith(
                compareBy<OcrLine> { (it.top + it.bottom) / 2 }.thenBy { it.left },
            ),
            imageWidth = bitmap.width,
            imageHeight = bitmap.height,
            engineVersion = ENGINE_VERSION,
        )
    }

    fun close() {
        onnxEngine.close()
    }

    private fun cropSegment(bitmap: Bitmap, segment: LineSegment): Bitmap? {
        val width = segment.right - segment.left
        val height = segment.bottom - segment.top
        if (width <= 1 || height <= 1) return null
        val padX = max(MIN_PAD_X, (height * PAD_X_RATIO).roundToInt())
        val padY = max(MIN_PAD_Y, (height * PAD_Y_RATIO).roundToInt())
        val left = (segment.left - padX).coerceIn(0, bitmap.width - 1)
        val top = (segment.top - padY).coerceIn(0, bitmap.height - 1)
        val right = (segment.right + padX).coerceIn(left + 1, bitmap.width)
        val bottom = (segment.bottom + padY).coerceIn(top + 1, bitmap.height)
        return try {
            Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Horizontal-projection line detector used only when ML Kit returns no usable line boxes.
     * The result supplies line crops for TrOCR; it is not itself a text recognizer.
     */
    private fun detectLineSegments(bitmap: Bitmap): List<LineSegment> {
        if (bitmap.width < MIN_BOX_WIDTH || bitmap.height < MIN_BOX_HEIGHT) return emptyList()
        val scale = min(1f, ANALYSIS_MAX_WIDTH / bitmap.width.toFloat())
        val analysisWidth = max(1, (bitmap.width * scale).roundToInt())
        val analysisHeight = max(1, (bitmap.height * scale).roundToInt())
        val analysis = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, analysisWidth, analysisHeight, true)
        } else {
            bitmap
        }
        val pixels = IntArray(analysisWidth * analysisHeight)
        try {
            analysis.getPixels(pixels, 0, analysisWidth, 0, 0, analysisWidth, analysisHeight)
        } finally {
            if (analysis !== bitmap && !analysis.isRecycled) analysis.recycle()
        }

        val luma = IntArray(pixels.size)
        val histogram = IntArray(256)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val red = (pixel shr 16) and 0xFF
            val green = (pixel shr 8) and 0xFF
            val blue = pixel and 0xFF
            val value = (red * 299 + green * 587 + blue * 114) / 1000
            luma[index] = value
            histogram[value]++
        }
        val total = luma.size
        val darkLevel = percentile(histogram, total, 0.05f)
        val paperLevel = percentile(histogram, total, 0.90f)
        if (paperLevel - darkLevel < MIN_CONTRAST) return emptyList()
        val threshold = (darkLevel + (paperLevel - darkLevel) * 0.45f).roundToInt()

        val minInkPixels = max(2, analysisWidth / 180)
        val rowActive = BooleanArray(analysisHeight)
        for (y in 0 until analysisHeight) {
            var inkCount = 0
            val rowOffset = y * analysisWidth
            for (x in 0 until analysisWidth) {
                if (luma[rowOffset + x] < threshold) {
                    inkCount++
                    if (inkCount >= minInkPixels) break
                }
            }
            rowActive[y] = inkCount >= minInkPixels
        }

        val bands = ArrayList<IntArray>()
        val gapTolerance = max(2, analysisHeight / 200)
        val minBandHeight = max(4, analysisHeight / 260)
        val maxBandHeight = max(minBandHeight + 1, analysisHeight / 5)
        var y = 0
        while (y < analysisHeight) {
            if (!rowActive[y]) {
                y++
                continue
            }
            val start = y
            var lastActive = y
            var gap = 0
            y++
            while (y < analysisHeight) {
                if (rowActive[y]) {
                    lastActive = y
                    gap = 0
                } else {
                    gap++
                    if (gap > gapTolerance) break
                }
                y++
            }
            val end = lastActive
            val bandHeight = end - start + 1
            if (bandHeight in minBandHeight..maxBandHeight) {
                bands.add(intArrayOf(start, end))
            }
        }
        if (bands.isEmpty()) return emptyList()

        val segments = ArrayList<LineSegment>(bands.size)
        for (band in bands) {
            var minX = analysisWidth
            var maxX = -1
            for (bandY in band[0]..band[1]) {
                val rowOffset = bandY * analysisWidth
                for (x in 0 until analysisWidth) {
                    if (luma[rowOffset + x] < threshold) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                    }
                }
            }
            if (maxX < minX) continue
            val left = (minX / scale).roundToInt().coerceIn(0, bitmap.width - 1)
            val right = ((maxX + 1) / scale).roundToInt().coerceIn(left + 1, bitmap.width)
            val top = (band[0] / scale).roundToInt().coerceIn(0, bitmap.height - 1)
            val bottom = ((band[1] + 1) / scale).roundToInt().coerceIn(top + 1, bitmap.height)
            if (right - left < MIN_BOX_WIDTH || bottom - top < MIN_BOX_HEIGHT) continue
            segments.add(
                LineSegment(
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    fallbackText = null,
                    fallbackConfidence = null,
                ),
            )
        }
        return segments
    }

    private fun percentile(histogram: IntArray, total: Int, fraction: Float): Int {
        val target = (total * fraction).roundToInt().coerceIn(0, total)
        var accumulated = 0
        for (value in histogram.indices) {
            accumulated += histogram[value]
            if (accumulated >= target) return value
        }
        return histogram.lastIndex
    }

    private data class LineSegment(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val fallbackText: String?,
        val fallbackConfidence: Float?,
    )

    companion object {
        const val ENGINE_VERSION = "trocr-small-handwritten-onnx-quantized"
        private const val ANALYSIS_MAX_WIDTH = 720f
        private const val MIN_CONTRAST = 25
        private const val MIN_BOX_WIDTH = 8
        private const val MIN_BOX_HEIGHT = 8
        private const val MAX_LINES = 48
        private const val MIN_PAD_X = 4
        private const val MIN_PAD_Y = 2
        private const val PAD_X_RATIO = 0.35f
        private const val PAD_Y_RATIO = 0.12f
    }
}
