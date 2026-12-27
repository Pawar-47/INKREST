package com.inkrest.app.engine.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrOcrTokenizerTest {
    private val tokenizerJson = """
        {
          "added_tokens": [
            {"id": 0, "content": "<s>", "special": true},
            {"id": 1, "content": "<pad>", "special": true},
            {"id": 2, "content": "</s>", "special": true},
            {"id": 3, "content": "<unk>", "special": true}
          ],
          "model": {
            "type": "Unigram",
            "vocab": [
              ["<s>", 0.0],
              ["<pad>", 0.0],
              ["</s>", 0.0],
              ["<unk>", 0.0],
              ["▁hello", -1.0],
              ["▁world", -1.0],
              ["▁caf", -1.0],
              ["<0xC3>", 0.0],
              ["<0xA9>", 0.0]
            ]
          }
        }
    """.trimIndent()

    @Test
    fun decodesSentencePieceBoundariesAndSkipsSpecials() {
        val tokenizer = TrOcrTokenizer.parse(tokenizerJson)
        assertEquals(9, tokenizer.size)
        assertEquals("hello world", tokenizer.decode(listOf(4, 5)))
        assertEquals("hello", tokenizer.decode(listOf(0, 4, 2)))
        assertEquals("hello world", tokenizer.decode(listOf(4, 1, 5, 2)))
    }

    @Test
    fun decodesByteFallbackPiecesAsUtf8() {
        val tokenizer = TrOcrTokenizer.parse(tokenizerJson)
        assertEquals("café", tokenizer.decode(listOf(6, 7, 8)))
    }

    @Test
    fun skipsUnknownIdsAndTrimsWhitespace() {
        val tokenizer = TrOcrTokenizer.parse(tokenizerJson)
        assertEquals("hello", tokenizer.decode(listOf(9999, 4, 123456)))
        assertEquals("", tokenizer.decode(listOf(2, 3)))
    }

    @Test
    fun rejectsVocabularyWithoutModelSection() {
        val result = runCatching { TrOcrTokenizer.parse("""{"added_tokens":[]}""") }
        assertTrue(result.isFailure)
    }
}
