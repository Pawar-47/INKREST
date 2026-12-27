package com.inkrest.app.engine.quality

data class TextQualityMetrics(
    val characterErrorRate: Double,
    val wordErrorRate: Double,
    val referenceCharacters: Int,
    val referenceWords: Int,
    val edits: Int,
)

/**
 * Deterministic CER/WER evaluator for verified reference transcripts. It lowercases and
 * normalizes whitespace before scoring, and never invents or estimates accuracy.
 */
object TextQualityEvaluator {
    fun evaluate(reference: String, hypothesis: String): TextQualityMetrics {
        val refChars = normalize(reference)
        val hypChars = normalize(hypothesis)
        val charEdits = levenshtein(refChars.toList(), hypChars.toList())
        val refWords = tokens(reference)
        val hypWords = tokens(hypothesis)
        val wordEdits = levenshtein(refWords, hypWords)
        return TextQualityMetrics(
            characterErrorRate = if (refChars.isEmpty()) {
                if (hypChars.isEmpty()) 0.0 else hypChars.length.toDouble()
            } else {
                charEdits.toDouble() / refChars.length.toDouble()
            },
            wordErrorRate = if (refWords.isEmpty()) {
                if (hypWords.isEmpty()) 0.0 else hypWords.size.toDouble()
            } else {
                wordEdits.toDouble() / refWords.size.toDouble()
            },
            referenceCharacters = refChars.length,
            referenceWords = refWords.size,
            edits = charEdits,
        )
    }

    fun normalize(text: String): String =
        text.lowercase().replace(Regex("\\s+"), " ").trim()

    fun tokens(text: String): List<String> =
        normalize(text).split(' ').filter { it.isNotEmpty() }

    private fun <T> levenshtein(reference: List<T>, hypothesis: List<T>): Int {
        if (reference.isEmpty()) return hypothesis.size
        if (hypothesis.isEmpty()) return reference.size
        var previous = IntArray(hypothesis.size + 1) { it }
        var current = IntArray(hypothesis.size + 1)
        for (i in 1..reference.size) {
            current[0] = i
            for (j in 1..hypothesis.size) {
                val cost = if (reference[i - 1] == hypothesis[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost,
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[hypothesis.size]
    }
}
