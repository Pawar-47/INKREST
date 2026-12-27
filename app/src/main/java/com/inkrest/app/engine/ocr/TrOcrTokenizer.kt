package com.inkrest.app.engine.ocr

import org.json.JSONArray
import org.json.JSONObject

/**
 * Minimal decoder for the bundled XLMRoberta/Unigram TrOCR tokenizer.
 *
 * Only id-to-text decoding is supported because TrOCR consumes a cropped line image, not text
 * tokens. SentencePiece boundary markers become spaces, byte-fallback pieces (<0xHH>) are
 * accumulated and decoded as UTF-8, and added special tokens are skipped.
 */
class TrOcrTokenizer private constructor(
    private val pieces: Array<String?>,
    private val specialIds: Set<Int>,
) {
    val size: Int
        get() = pieces.size

    fun decode(ids: List<Int>): String {
        val output = StringBuilder()
        val byteBuffer = java.io.ByteArrayOutputStream()
        fun flushBytes() {
            if (byteBuffer.size() == 0) return
            output.append(String(byteBuffer.toByteArray(), Charsets.UTF_8))
            byteBuffer.reset()
        }
        ids.forEach { id ->
            if (id in specialIds) {
                flushBytes()
                return@forEach
            }
            val piece = pieces.getOrNull(id) ?: return@forEach
            if (piece.isEmpty()) return@forEach
            val byteMatch = BYTE_TOKEN.matchEntire(piece)
            if (byteMatch != null) {
                val value = byteMatch.groupValues[1].toIntOrNull(radix = 16)
                if (value != null) byteBuffer.write(value)
                return@forEach
            }
            flushBytes()
            output.append(piece)
        }
        flushBytes()
        return output.toString()
            .replace(SENTENCEPIECE_SPACE, ' ')
            .replace(Regex("[ \\t]+"), " ")
            .trim()
    }

    companion object {
        private const val SENTENCEPIECE_SPACE = '\u2581'
        private val BYTE_TOKEN = Regex("<0x([0-9A-Fa-f]{2})>")

        fun parse(json: String): TrOcrTokenizer {
            val root = JSONObject(json)
            val entries = HashMap<Int, String>()
            val specials = HashSet<Int>()
            var maxAddedId = -1
            val added = root.optJSONArray("added_tokens")
            if (added != null) {
                for (index in 0 until added.length()) {
                    val token = added.optJSONObject(index) ?: continue
                    val id = token.optInt("id", -1)
                    if (id < 0) continue
                    val content = token.optString("content", "")
                    entries[id] = content
                    if (token.optBoolean("special", false)) specials.add(id)
                    if (id > maxAddedId) maxAddedId = id
                }
            }
            val vocab = root.optJSONObject("model")?.optJSONArray("vocab")
                ?: throw IllegalArgumentException("Tokenizer is missing model.vocab")
            val vocabSize = vocab.length()
            val total = maxOf(vocabSize, maxAddedId + 1)
            if (total <= 0) throw IllegalArgumentException("Tokenizer vocabulary is empty")
            val pieces = arrayOfNulls<String>(total)
            for (index in 0 until vocabSize) {
                val raw = vocab.opt(index)
                val piece = when (raw) {
                    is JSONArray -> if (raw.length() > 0) raw.optString(0, "") else null
                    is String -> raw
                    else -> null
                }
                if (!piece.isNullOrEmpty()) pieces[index] = piece
            }
            entries.forEach { (id, content) ->
                if (id in pieces.indices) pieces[id] = content
            }
            val defaultSpecialTokens = setOf("<s>", "<pad>", "</s>", "<unk>")
            for (id in 0 until minOf(8, pieces.size)) {
                val piece = pieces[id]
                if (piece != null && piece in defaultSpecialTokens) specials.add(id)
            }
            if (pieces.none { !it.isNullOrEmpty() }) {
                throw IllegalArgumentException("Tokenizer vocabulary is empty")
            }
            return TrOcrTokenizer(pieces, specials)
        }
    }
}
