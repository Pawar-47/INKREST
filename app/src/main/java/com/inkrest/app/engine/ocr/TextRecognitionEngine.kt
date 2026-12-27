package com.inkrest.app.engine.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float?,
) {
    val hasRegion: Boolean
        get() = right > left && bottom > top
}

data class OcrPageResult(
    val lines: List<OcrLine>,
    val imageWidth: Int,
    val imageHeight: Int,
    val engineVersion: String,
)

interface TextRecognitionEngine {
    suspend fun recognize(bitmap: Bitmap): OcrPageResult
}

/**
 * Bundled ML Kit Text Recognition v2 (Latin script). Runs fully on-device.
 */
class MlKitTextRecognitionEngine : TextRecognitionEngine {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun recognize(bitmap: Bitmap): OcrPageResult =
        suspendCoroutine { continuation ->
            val input = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(input)
                .addOnSuccessListener { text ->
                    val lines = ArrayList<OcrLine>()
                    text.textBlocks.forEach { block ->
                        block.lines.forEach { line ->
                            val box = line.boundingBox
                            val confidence = line.confidence.takeIf { it > 0f }
                            lines.add(
                                OcrLine(
                                    text = line.text,
                                    left = box?.left ?: -1,
                                    top = box?.top ?: -1,
                                    right = box?.right ?: -1,
                                    bottom = box?.bottom ?: -1,
                                    confidence = confidence,
                                ),
                            )
                        }
                    }
                    continuation.resume(
                        OcrPageResult(
                            lines = lines,
                            imageWidth = bitmap.width,
                            imageHeight = bitmap.height,
                            engineVersion = ENGINE_VERSION,
                        ),
                    )
                }
                .addOnFailureListener { error ->
                    continuation.resumeWithException(error)
                }
        }

    companion object {
        const val ENGINE_VERSION = "mlkit-text-recognition-v2-latin-bundled"
    }
}

object OcrCodec {
    fun encode(lines: List<OcrLine>): String = lines.joinToString(separator = "\n") { line ->
        listOf(
            escape(line.text),
            line.left.toString(),
            line.top.toString(),
            line.right.toString(),
            line.bottom.toString(),
            line.confidence?.toString().orEmpty(),
        ).joinToString(separator = "\t")
    }

    fun decode(encoded: String): List<OcrLine> {
        if (encoded.isEmpty()) return emptyList()
        return encoded.split('\n').mapNotNull { row ->
            val parts = row.split('\t')
            if (parts.size < 6) return@mapNotNull null
            val left = parts[1].toIntOrNull() ?: return@mapNotNull null
            val top = parts[2].toIntOrNull() ?: return@mapNotNull null
            val right = parts[3].toIntOrNull() ?: return@mapNotNull null
            val bottom = parts[4].toIntOrNull() ?: return@mapNotNull null
            OcrLine(
                text = unescape(parts[0]),
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                confidence = parts[5].toFloatOrNull(),
            )
        }
    }

    private fun escape(text: String): String = buildString(text.length) {
        text.forEach { character ->
            when (character) {
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(character)
            }
        }
    }

    private fun unescape(text: String): String = buildString(text.length) {
        var index = 0
        while (index < text.length) {
            val character = text[index]
            if (character == '\\' && index + 1 < text.length) {
                when (val next = text[index + 1]) {
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    '\\' -> append('\\')
                    else -> {
                        append('\\')
                        append(next)
                    }
                }
                index += 2
            } else {
                append(character)
                index++
            }
        }
    }
}
