package com.inkrest.app.engine.advanced

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections

/**
 * Thin ONNX Runtime wrapper for the DocShadow SD7K shadow-removal model.
 * Input: 1x3x256x256 RGB float in [0,1]. Output: 1x3x256x256 RGB float in [0,1].
 */
class DocShadowOnnxEngine(
    private val inputWidth: Int = 256,
    private val inputHeight: Int = 256,
) {
    private var cachedSession: OrtSession? = null
    private var cachedModelPath: String? = null

    @Synchronized
    fun restore(source: Bitmap, modelFile: File): Bitmap {
        if (!modelFile.exists()) throw IllegalStateException("Model file is missing")
        val session = sessionFor(modelFile)
        val scaled = if (source.width == inputWidth && source.height == inputHeight) {
            source
        } else {
            Bitmap.createScaledBitmap(source, inputWidth, inputHeight, true)
        }

        try {
            val pixelCount = inputWidth * inputHeight
            val pixels = IntArray(pixelCount)
            scaled.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
            val buffer = ByteBuffer
                .allocateDirect(pixelCount * CHANNELS * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            for (channel in 0 until CHANNELS) {
                val offset = channel * pixelCount
                for (index in pixels.indices) {
                    val pixel = pixels[index]
                    val value = when (channel) {
                        0 -> (pixel shr 16) and 0xFF
                        1 -> (pixel shr 8) and 0xFF
                        else -> pixel and 0xFF
                    }
                    buffer.put(offset + index, value / 255f)
                }
            }
            buffer.rewind()

            val environment = OrtEnvironment.getEnvironment()
            val shape = longArrayOf(1L, CHANNELS.toLong(), inputHeight.toLong(), inputWidth.toLong())
            val inputTensor = OnnxTensor.createTensor(environment, buffer, shape)
            try {
                val inputName = session.inputNames.first()
                val results = session.run(Collections.singletonMap(inputName, inputTensor))
                try {
                    val outputTensor = results.get(0) as? OnnxTensor
                        ?: throw IllegalStateException("Model output is not a tensor")
                    @Suppress("UNCHECKED_CAST")
                    val data = outputTensor.value as? Array<Array<Array<FloatArray>>>
                        ?: throw IllegalStateException("Unexpected model output shape")
                    val channels = data[0]
                    if (channels.size < CHANNELS || channels[0].isEmpty()) {
                        throw IllegalStateException("Unexpected model output channels")
                    }
                    val outputHeight = channels[0].size
                    val outputWidth = channels[0][0].size
                    val outputPixels = IntArray(outputWidth * outputHeight)
                    for (y in 0 until outputHeight) {
                        for (x in 0 until outputWidth) {
                            val red = toByte(channels[0][y][x])
                            val green = toByte(channels[1][y][x])
                            val blue = toByte(channels[2][y][x])
                            outputPixels[y * outputWidth + x] =
                                (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
                        }
                    }
                    val output = Bitmap.createBitmap(
                        outputWidth,
                        outputHeight,
                        Bitmap.Config.ARGB_8888,
                    )
                    output.setPixels(
                        outputPixels,
                        0,
                        outputWidth,
                        0,
                        0,
                        outputWidth,
                        outputHeight,
                    )
                    return output
                } finally {
                    results.close()
                }
            } finally {
                inputTensor.close()
            }
        } finally {
            if (scaled !== source) scaled.recycle()
        }
    }

    @Synchronized
    fun close() {
        runCatching { cachedSession?.close() }
        cachedSession = null
        cachedModelPath = null
    }

    private fun sessionFor(modelFile: File): OrtSession {
        val path = modelFile.absolutePath
        val existing = cachedSession
        if (existing != null && cachedModelPath == path) return existing
        runCatching { existing?.close() }
        val created = OrtEnvironment.getEnvironment().createSession(path)
        cachedSession = created
        cachedModelPath = path
        return created
    }

    private fun toByte(value: Float): Int =
        (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)

    private companion object {
        const val CHANNELS = 3
    }
}
