package com.inkrest.app.engine.validation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.ceil

data class ValidationTile(
    val label: String,
    val bitmap: Bitmap,
    val detailLine: String? = null,
)

/**
 * Builds an aligned, labelled side-by-side engineering comparison sheet from the original,
 * shared background-corrected output, each faithful recovery mode and any advanced result.
 * Bitmaps are drawn at identical tile geometry, with per-tile independent quality metrics.
 */
class ValidationSheetComposer {

    fun compose(tiles: List<ValidationTile>): Bitmap {
        require(tiles.isNotEmpty()) { "At least one validation tile is required" }
        val columns = 2
        val rows = ceil(tiles.size / columns.toFloat()).toInt()
        val titleHeight = 92
        val padding = 28
        val gap = 24
        val tileWidth = 560
        val footerHeight = 118
        val referenceAspect = tiles.first().bitmap.width.toFloat() /
            tiles.first().bitmap.height.toFloat().coerceAtLeast(1f)
        val tileImageHeight = (tileWidth / referenceAspect.coerceIn(0.35f, 3.2f)).toInt()
            .coerceIn(260, 760)
        val sheetWidth = padding * 2 + columns * tileWidth + (columns - 1) * gap
        val sheetHeight = padding * 2 + titleHeight + rows * (tileImageHeight + footerHeight) +
            (rows - 1) * gap
        val output = Bitmap.createBitmap(sheetWidth, sheetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.rgb(17, 24, 39))

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 27f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textSize = 20f
        }
        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val tileBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
        }
        canvas.drawText(
            "INKREST engineering validation · aligned outputs & independent metrics",
            padding.toFloat(),
            padding + 40f,
            titlePaint,
        )
        tiles.forEachIndexed { index, tile ->
            val column = index % columns
            val row = index / columns
            val left = padding + column * (tileWidth + gap)
            val top = padding + titleHeight + row * (tileImageHeight + footerHeight + gap)
            val imageRect = RectF(
                left.toFloat(),
                top.toFloat(),
                (left + tileWidth).toFloat(),
                (top + tileImageHeight).toFloat(),
            )
            canvas.drawRect(imageRect, tileBackgroundPaint)
            drawFitted(canvas, tile.bitmap, imageRect, imagePaint)
            canvas.drawRect(imageRect, framePaint)
            val labelTop = top + tileImageHeight + 32f
            canvas.drawText(tile.label, left + 4f, labelTop, labelPaint)
            tile.detailLine?.let { detail ->
                drawWrapped(canvas, detail, left + 4f, labelTop + 28f, tileWidth - 8f, detailPaint)
            }
        }
        return output
    }

    private fun drawFitted(canvas: Canvas, bitmap: Bitmap, bounds: RectF, paint: Paint) {
        val sourceAspect = bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)
        val boundsAspect = bounds.width() / bounds.height().coerceAtLeast(1f)
        val destination = Rect()
        if (sourceAspect > boundsAspect) {
            val height = bounds.width() / sourceAspect
            val top = bounds.top + (bounds.height() - height) / 2f
            destination.set(bounds.left.toInt(), top.toInt(), bounds.right.toInt(), (top + height).toInt())
        } else {
            val width = bounds.height() * sourceAspect
            val left = bounds.left + (bounds.width() - width) / 2f
            destination.set(left.toInt(), bounds.top.toInt(), (left + width).toInt(), bounds.bottom.toInt())
        }
        canvas.drawBitmap(bitmap, null, destination, paint)
    }

    private fun drawWrapped(
        canvas: Canvas,
        text: String,
        x: Float,
        firstBaseline: Float,
        maxWidth: Float,
        paint: Paint,
    ) {
        val words = text.split(' ')
        var line = StringBuilder()
        var baseline = firstBaseline
        var lines = 0
        words.forEach { word ->
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                canvas.drawText(line.toString(), x, baseline, paint)
                baseline += 25f
                lines++
                line = StringBuilder(word)
            } else {
                line = StringBuilder(candidate)
            }
        }
        if (line.isNotEmpty() && lines < MAX_DETAIL_LINES) {
            canvas.drawText(line.toString(), x, baseline, paint)
        }
    }

    private companion object {
        const val MAX_DETAIL_LINES = 3
    }
}
