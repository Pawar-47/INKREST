package com.inkrest.app.engine.recognition

import android.graphics.Bitmap
import com.inkrest.app.engine.ocr.OcrLine
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Measures word-blob widths directly from the selected OCR candidate image. These widths are
 * used by [ContextAwareRecognitionEngine] as pixel-grounded visual evidence beside the
 * glyph-width model. Segmentation is intentionally conservative: if the image has too little
 * contrast or the line is fully connected cursive, no evidence is returned rather than
 * inventing word boundaries.
 */
class VisualWordEvidenceExtractor {

    fun extract(bitmap: Bitmap, lines: List<OcrLine>): List<LineVisualEvidence?> =
        lines.map { line -> extractLine(bitmap, line) }

    private fun extractLine(bitmap: Bitmap, line: OcrLine): LineVisualEvidence? {
        if (!line.hasRegion) return null
        val left = line.left.coerceIn(0, bitmap.width - 1)
        val top = line.top.coerceIn(0, bitmap.height - 1)
        val right = line.right.coerceIn(left + 1, bitmap.width)
        val bottom = line.bottom.coerceIn(top + 1, bitmap.height)
        val width = right - left
        val height = bottom - top
        if (width < 8 || height < 8) return null
        if (width * height > MAX_PIXELS_PER_LINE) return null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, left, top, width, height)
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
        val paper = percentile(histogram, total, 0.85f)
        val ink = percentile(histogram, total, 0.08f)
        val contrast = paper - ink
        if (contrast < MIN_CONTRAST) return null
        val threshold = paper - max(10, (contrast * 0.32f).roundToInt())
        val columnInk = IntArray(width)
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                if (luma[rowOffset + x] < threshold) columnInk[x]++
            }
        }
        val gapThreshold = max(2, (height * 0.28f).roundToInt())
        val widths = ArrayList<Float>()
        var x = 0
        while (x < width) {
            while (x < width && columnInk[x] == 0) x++
            if (x >= width) break
            val start = x
            var lastInk = x
            var gap = 0
            x++
            while (x < width) {
                if (columnInk[x] > 0) {
                    lastInk = x
                    gap = 0
                } else {
                    gap++
                    if (gap > gapThreshold) break
                }
                x++
            }
            val segmentWidth = lastInk + 1 - start
            if (segmentWidth >= 2) {
                widths.add(segmentWidth.toFloat() / height.toFloat())
                if (widths.size >= MAX_WORD_BLOBS) break
            }
        }
        if (widths.isEmpty()) return null
        return LineVisualEvidence(
            observedWordWidths = widths,
            lineAspect = width.toFloat() / height.toFloat(),
        )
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

    private companion object {
        const val MAX_PIXELS_PER_LINE = 600_000
        const val MAX_WORD_BLOBS = 64
        const val MIN_CONTRAST = 18
    }
}
