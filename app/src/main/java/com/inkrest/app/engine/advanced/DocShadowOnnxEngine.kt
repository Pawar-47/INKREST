package com.inkrest.app.engine.advanced

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections

/**
 * ONNX Runtime wrapper for DocShadow SD7K.
 *
 * Reference preprocessing (fabio-sim/DocShadow-ONNX-TensorRT, onnx_runner/docshadow.py):
 * RGB, float32, [0,1], NCHW. The exported graph has a single "image" input and "result"
 * output. The release model accepts dynamic spatial dimensions; when the graph reports fixed
 * dimensions those are honoured, otherwise 512x512 is used instead of the previous 256x256
 * resize so thin handwriting survives in the illumination correction step better.
 */
class DocShadowOnnxEngine(
    private val preferredInputSize: Int = 512,
) {
    private var cachedSession: OrtSession? = null
    private var cachedModelPath: String? = null
    private var inputWidth = 256
    private var inputHeight = 256

    @Synchronized
    fun restore(source: Bitmap, modelFile: File): Bitmap {
        if (!modelFile.exists()) throw IllegalStateException("Model file is missing")
        val session = sessionFor(modelFile)
        val targetWidth = inputWidth
        val targetHeight = inputHeight
        val scaled = if (source.width == targetWidth && source.height == targetHeight) {
            source
        } else {
            Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
        }

        try {
            val pixelCount = targetWidth * targetHeight
            val pixels = IntArray(pixelCount)
            scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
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
            val shape = longArrayOf(1L, CHANNELS.toLong(), targetHeight.toLong(), targetWidth.toLong())
            val inputTensor = OnnxTensor.createTensor(environment, buffer, shape)
            try {
                val inputName = session.inputNames.first()
                val results = session.run(Collections.singletonMap(inputName, inputTensor))
                try {
                    val outputTensor = results.get(0) as? OnnxTensor
                        ?: throw IllegalStateException("Model output is not a tensor")
                    val shape = outputTensor.info.shape
                    if (shape.size != 4 || shape[0].toInt() != 1 || shape[1].toInt() != CHANNELS) {
                        throw IllegalStateException("Unexpected model output shape")
                    }
                    val outputHeight = shape[2].toInt().coerceAtLeast(1)
                    val outputWidth = shape[3].toInt().coerceAtLeast(1)
                    val floats = outputTensor.getFloatBuffer()
                        ?: throw IllegalStateException("Model output is not float")
                    val plane = outputHeight * outputWidth
                    if (floats.limit() < plane * CHANNELS) {
                        throw IllegalStateException("Model output buffer is too small")
                    }
                    val outputPixels = IntArray(plane)
                    for (index in 0 until plane) {
                        val red = toByte(floats.get(index))
                        val green = toByte(floats.get(plane + index))
                        val blue = toByte(floats.get(plane * 2 + index))
                        outputPixels[index] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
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

    @Synchronized
    fun inputDimensions(): Pair<Int, Int> = inputWidth to inputHeight

    private fun sessionFor(modelFile: File): OrtSession {
        val path = modelFile.absolutePath
        val existing = cachedSession
        if (existing != null && cachedModelPath == path) return existing
        runCatching { existing?.close() }
        val created = OrtEnvironment.getEnvironment().createSession(path)
        inferInputDimensions(created)
        cachedSession = created
        cachedModelPath = path
        return created
    }

    private fun inferInputDimensions(session: OrtSession) {
        val info = runCatching {
            session.inputInfo.values.firstOrNull()?.info as? TensorInfo
        }.getOrNull()
        val shape = info?.shape
        val dynamicSize = (preferredInputSize / 32) * 32
        if (shape != null && shape.size >= 4) {
            val height = shape[2].toInt()
            val width = shape[3].toInt()
            if (height in 64..2048 && width in 64..2048) {
                inputHeight = height
                inputWidth = width
                return
            }
        }
        inputHeight = dynamicSize.coerceIn(256, 768)
        inputWidth = dynamicSize.coerceIn(256, 768)
    }

    private fun toByte(value: Float): Int =
        (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)

    private companion object {
        const val CHANNELS = 3
    }
}
