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
 * Line proposals come from [TextLineDetector] (illumination-normalized, Sauvola local
 * threshold, ruling-line suppression, component line grouping). ML Kit printed line boxes are
 * used only as a fallback if detection returns nothing; this prevents a printed-text detector
 * from dictating handwriting crops. Each line crop is decoded by TrOCR. If the model is absent,
 * its files fail verification, or no line can be decoded, the engine returns null so the caller
 * falls back to printed ML Kit text without losing the page.
 */
class HandwritingRecognitionEngine(
    private val modelManager: TrOcrModelManager,
    private val lineDetector: TextLineDetector = TextLineDetector(),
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

        val detected = runCatching { lineDetector.detect(bitmap) }.getOrNull()
        val detectedSegments = detected?.lines?.map { line ->
            LineSegment(
                left = line.left,
                top = line.top,
                right = line.right,
                bottom = line.bottom,
                fallbackText = null,
                fallbackConfidence = null,
            )
        }.orEmpty()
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
        val segments = if (detectedSegments.isNotEmpty()) detectedSegments else proposalSegments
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
            lines = output,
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
        private const val MIN_BOX_WIDTH = 8
        private const val MIN_BOX_HEIGHT = 8
        private const val MAX_LINES = 48
        private const val MIN_PAD_X = 4
        private const val MIN_PAD_Y = 2
        private const val PAD_X_RATIO = 0.35f
        private const val PAD_Y_RATIO = 0.12f
    }
}
