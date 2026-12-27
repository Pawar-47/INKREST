package com.inkrest.app.engine.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp

data class TrOcrLineResult(
    val text: String,
    val confidence: Float?,
)

/**
 * ONNX Runtime wrapper for the TrOCR small handwritten encoder/decoder pair.
 *
 * Preprocessing follows the original TrOCR/ViTImageProcessor pipeline: RGB line crop resized to
 * 384x384, scaled to [0, 1], normalized with mean=0.5/std=0.5 (range [-1, 1]) and laid out NCHW.
 * Decoding is greedy (argmax) without beam search; confidence is the mean probability of the
 * chosen tokens under the decoder softmax, which is useful for review but is not calibrated.
 */
class TrOcrOnnxEngine {
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null
    private var cachedEncoderPath: String? = null
    private var cachedDecoderPath: String? = null
    private var encoderInputName: String = "pixel_values"
    private var decoderIdsInputName: String = "input_ids"
    private var decoderEncoderInputName: String = "encoder_hidden_states"
    private var decoderLogitsOutputName: String? = null

    @Synchronized
    fun recognizeLine(
        lineBitmap: Bitmap,
        encoderFile: File,
        decoderFile: File,
        tokenizer: TrOcrTokenizer,
        inputSize: Int = 384,
        decoderStartTokenId: Int = 2,
        eosTokenId: Int = 2,
        maxTokens: Int = 64,
    ): TrOcrLineResult {
        if (!encoderFile.exists() || !decoderFile.exists()) {
            throw IllegalStateException("TrOCR model files are missing")
        }
        val sessions = sessionsFor(encoderFile, decoderFile)
        val encoder = sessions.first
        val decoder = sessions.second
        val size = inputSize.coerceAtLeast(64)
        val environment = OrtEnvironment.getEnvironment()

        val scaled = if (lineBitmap.width == size && lineBitmap.height == size) {
            lineBitmap
        } else {
            Bitmap.createScaledBitmap(lineBitmap, size, size, true)
        }
        val pixels = IntArray(size * size)
        try {
            scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        } finally {
            if (scaled !== lineBitmap && !scaled.isRecycled) scaled.recycle()
        }

        val planeSize = size * size
        val buffer = ByteBuffer
            .allocateDirect(planeSize * CHANNELS * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val red = ((pixel shr 16) and 0xFF) / 127.5f - 1f
            val green = ((pixel shr 8) and 0xFF) / 127.5f - 1f
            val blue = (pixel and 0xFF) / 127.5f - 1f
            buffer.put(index, red)
            buffer.put(planeSize + index, green)
            buffer.put(planeSize * 2 + index, blue)
        }
        buffer.rewind()

        val pixelTensor = OnnxTensor.createTensor(
            environment,
            buffer,
            longArrayOf(1, CHANNELS.toLong(), size.toLong(), size.toLong()),
        )
        var encoderResultsRef: OrtSession.Result? = null
        var hiddenTensorRef: OnnxTensor? = null
        try {
            val encoderResults = encoder.run(mapOf(encoderInputName to pixelTensor))
            encoderResultsRef = encoderResults
            val hidden = encoderResults.get(0) as? OnnxTensor
                ?: throw IllegalStateException("TrOCR encoder produced no tensor")
            val hiddenShape = hidden.info.shape
            val hiddenFloats = hidden.getFloatBuffer()
                ?: throw IllegalStateException("TrOCR encoder output is not float")
            val hiddenTensor = OnnxTensor.createTensor(environment, hiddenFloats, hiddenShape)
            hiddenTensorRef = hiddenTensor

            val ids = ArrayList<Long>(maxTokens + 1)
            ids.add(decoderStartTokenId.toLong())
            val generated = ArrayList<Int>(maxTokens)
            var confidenceSum = 0.0
            var confidenceCount = 0

            for (step in 0 until maxTokens) {
                val idsBuffer = ByteBuffer
                    .allocateDirect(ids.size * Long.SIZE_BYTES)
                    .order(ByteOrder.nativeOrder())
                    .asLongBuffer()
                ids.forEach { idsBuffer.put(it) }
                idsBuffer.rewind()
                val idsTensor = OnnxTensor.createTensor(
                    environment,
                    idsBuffer,
                    longArrayOf(1, ids.size.toLong()),
                )
                val decoderInputs = mapOf(
                    decoderIdsInputName to idsTensor,
                    decoderEncoderInputName to hiddenTensor,
                )
                val decoderResults = try {
                    val logitsOutput = decoderLogitsOutputName
                    if (logitsOutput != null) {
                        // Request only logits; present.* key/value outputs are unused without cache.
                        decoder.run(decoderInputs, setOf(logitsOutput))
                    } else {
                        decoder.run(decoderInputs)
                    }
                } finally {
                    idsTensor.close()
                }
                try {
                    val logits = decoderResults.get(0) as? OnnxTensor
                        ?: throw IllegalStateException("TrOCR decoder produced no tensor")
                    val shape = logits.info.shape
                    if (shape.isEmpty()) throw IllegalStateException("TrOCR logits have no shape")
                    val vocabSize = shape[shape.size - 1].toInt()
                    if (vocabSize <= 0) throw IllegalStateException("Unexpected TrOCR vocabulary size")
                    val sequenceLength = if (shape.size >= 3) shape[shape.size - 2].toInt() else 1
                    if (sequenceLength <= 0) {
                        throw IllegalStateException("Unexpected TrOCR sequence length")
                    }
                    val logitsBuffer = logits.getFloatBuffer()
                        ?: throw IllegalStateException("TrOCR logits are not float")
                    val offset = (sequenceLength - 1) * vocabSize
                    if (offset < 0 || offset + vocabSize > logitsBuffer.limit()) {
                        throw IllegalStateException("TrOCR logits buffer is too small")
                    }
                    var bestId = 0
                    var bestScore = Float.NEGATIVE_INFINITY
                    for (token in 0 until vocabSize) {
                        val score = logitsBuffer.get(offset + token)
                        if (score > bestScore) {
                            bestScore = score
                            bestId = token
                        }
                    }
                    if (bestId == eosTokenId) break
                    var sumExp = 0.0
                    for (token in 0 until vocabSize) {
                        sumExp += exp((logitsBuffer.get(offset + token) - bestScore).toDouble())
                    }
                    val probability = if (sumExp > 0.0) (1.0 / sumExp).toFloat() else 0f
                    generated.add(bestId)
                    ids.add(bestId.toLong())
                    confidenceSum += probability
                    confidenceCount++
                    if (generated.size >= REPEAT_LIMIT &&
                        generated.takeLast(REPEAT_LIMIT).all { it == bestId }
                    ) {
                        break
                    }
                } finally {
                    decoderResults.close()
                }
            }

            val text = tokenizer.decode(generated)
            val confidence = if (confidenceCount > 0) {
                (confidenceSum / confidenceCount).toFloat()
            } else {
                null
            }
            return TrOcrLineResult(text = text, confidence = confidence)
        } finally {
            hiddenTensorRef?.close()
            encoderResultsRef?.close()
            pixelTensor.close()
        }
    }

    @Synchronized
    fun close() {
        runCatching { encoderSession?.close() }
        runCatching { decoderSession?.close() }
        encoderSession = null
        decoderSession = null
        cachedEncoderPath = null
        cachedDecoderPath = null
        decoderLogitsOutputName = null
    }

    private fun sessionsFor(encoderFile: File, decoderFile: File): Pair<OrtSession, OrtSession> {
        val encoderPath = encoderFile.absolutePath
        val decoderPath = decoderFile.absolutePath
        val cachedEncoder = encoderSession
        val cachedDecoder = decoderSession
        if (cachedEncoder != null && cachedDecoder != null &&
            cachedEncoderPath == encoderPath && cachedDecoderPath == decoderPath
        ) {
            return cachedEncoder to cachedDecoder
        }
        close()
        val environment = OrtEnvironment.getEnvironment()
        val encoder = environment.createSession(encoderPath)
        val decoder = try {
            environment.createSession(decoderPath)
        } catch (error: Exception) {
            runCatching { encoder.close() }
            throw error
        }
        try {
            encoderInputName = encoder.inputNames.firstOrNull { it.contains("pixel_values") }
                ?: encoder.inputNames.firstOrNull()
                ?: throw IllegalStateException("TrOCR encoder has no inputs")
            decoderIdsInputName = decoder.inputNames.firstOrNull { it.contains("input_ids") }
                ?: throw IllegalStateException("TrOCR decoder is missing input_ids")
            decoderEncoderInputName = decoder.inputNames
                .firstOrNull { it.contains("encoder_hidden_states") }
                ?: throw IllegalStateException("TrOCR decoder is missing encoder_hidden_states")
            decoderLogitsOutputName = decoder.outputNames.firstOrNull { it == "logits" }
                ?: decoder.outputNames.firstOrNull { it.contains("logits", ignoreCase = true) }
        } catch (error: Exception) {
            runCatching { encoder.close() }
            runCatching { decoder.close() }
            throw error
        }
        encoderSession = encoder
        decoderSession = decoder
        cachedEncoderPath = encoderPath
        cachedDecoderPath = decoderPath
        return encoder to decoder
    }

    private companion object {
        const val CHANNELS = 3
        const val REPEAT_LIMIT = 8
    }
}
