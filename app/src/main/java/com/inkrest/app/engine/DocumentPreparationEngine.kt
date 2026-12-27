package com.inkrest.app.engine

import android.graphics.Bitmap
import kotlin.math.roundToInt

/**
 * Decides the working copy used by recovery, diagnosis and recognition. It never mutates the
 * source and never upscales a small source. Decoding with [com.inkrest.app.image.BitmapDecoder]
 * already resolves EXIF orientation and real (non power-of-two lossy) sampling.
 */
class DocumentPreparationEngine {
    fun prepare(source: Bitmap, maxDimension: Int): Bitmap {
        val longestSide = maxOf(source.width, source.height)
        if (longestSide <= maxDimension) return source
        val scale = maxDimension.toDouble() / longestSide
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }
}
