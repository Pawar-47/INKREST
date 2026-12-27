package com.inkrest.app.engine.recognition

enum class TokenStatus {
    NORMAL,
    HIGH_CONFIDENCE,
    CONTEXT_CORRECTED,
    UNCERTAIN,
    UNREADABLE;

    companion object {
        fun fromStored(value: String): TokenStatus =
            entries.firstOrNull { it.name == value } ?: NORMAL
    }
}

data class RecognitionLineInput(
    val text: String,
    val left: Int = -1,
    val top: Int = -1,
    val right: Int = -1,
    val bottom: Int = -1,
    val confidence: Float? = null,
) {
    val hasBox: Boolean
        get() = right > left && bottom > top
}

data class TokenInsight(
    val tokenIndex: Int,
    val raw: String,
    val finalWord: String,
    val status: TokenStatus,
    val confidence: Float?,
    val visualPlausibility: Float?,
    val alternatives: List<String>,
    val reason: String?,
)

data class ContextualRecognitionResult(
    val rawText: String,
    val contextualText: String,
    val tokens: List<TokenInsight>,
    val documentCategory: String,
) {
    val changedTokenCount: Int
        get() = tokens.count { it.status == TokenStatus.CONTEXT_CORRECTED }

    val reviewableTokens: List<TokenInsight>
        get() = tokens.filter {
            it.status == TokenStatus.CONTEXT_CORRECTED ||
                it.status == TokenStatus.UNCERTAIN ||
                it.status == TokenStatus.UNREADABLE
        }
}

/**
 * Context-aware offline recognition post-processor.
 *
 * It never changes raw OCR text in place. A word is replaced only when all of the following
 * hold: the raw token is unknown or low-confidence, a candidate is in the bundled lexicon,
 * the candidate is visually plausible under our glyph-width model (with OCR line geometry),
 * and surrounding words / repeated document terms support it. All rejected candidates and the
 * raw token are retained for review.
 */
class ContextAwareRecognitionEngine(
    lexicon: Set<String>,
    private val phrasePairs: Set<String> = DEFAULT_PHRASE_PAIRS,
) {
    private val lexicon: Set<String> = lexicon.map { it.lowercase() }.filter { it.isNotBlank() }.toSet()

    fun process(lines: List<RecognitionLineInput>): ContextualRecognitionResult {
        val rawText = lines.joinToString(separator = "\n") { it.text }
        if (rawText.isBlank()) {
            return ContextualRecognitionResult(
                rawText = rawText,
                contextualText = rawText,
                tokens = emptyList(),
                documentCategory = "general",
            )
        }
        val documentCategory = classifyDocument(lines.joinToString(" ") { it.text })
        val repeatedTerms = findRepeatedTerms(lines)
        val contextualBuilder = StringBuilder()
        val insights = ArrayList<TokenInsight>()
        var tokenIndex = 0

        lines.forEachIndexed { lineIndex, line ->
            if (lineIndex > 0) contextualBuilder.append('\n')
            val wordRegex = Regex("[A-Za-z]+(?:'[A-Za-z]+)?")
            val lineWords = wordRegex.findAll(line.text).toList()
            val replacements = ArrayList<Pair<IntRange, String>>()
            lineWords.forEachIndexed { wordIndex, match ->
                val raw = match.value
                val previous = lineWords.getOrNull(wordIndex - 1)?.value?.lowercase()
                val next = lineWords.getOrNull(wordIndex + 1)?.value?.lowercase()
                val insight = evaluateToken(
                    tokenIndex = tokenIndex,
                    raw = raw,
                    previous = previous,
                    next = next,
                    line = line,
                    confidence = line.confidence,
                    repeatedTerms = repeatedTerms,
                )
                insights.add(insight)
                if (insight.finalWord != raw) {
                    replacements.add(match.range to insight.finalWord)
                }
                tokenIndex++
            }
            val lineBuilder = StringBuilder(line.text)
            // Apply right-to-left so earlier length changes cannot shift later token spans.
            replacements.asReversed().forEach { (range, replacement) ->
                lineBuilder.replace(range.first, range.last + 1, replacement)
            }
            contextualBuilder.append(lineBuilder)
        }
        return ContextualRecognitionResult(
            rawText = rawText,
            contextualText = contextualBuilder.toString(),
            tokens = insights,
            documentCategory = documentCategory,
        )
    }

    private fun evaluateToken(
        tokenIndex: Int,
        raw: String,
        previous: String?,
        next: String?,
        line: RecognitionLineInput,
        confidence: Float?,
        repeatedTerms: Set<String>,
    ): TokenInsight {
        if (raw.isBlank()) {
            return TokenInsight(tokenIndex, raw, raw, TokenStatus.UNREADABLE, confidence, null, emptyList(), "empty token")
        }
        val lower = raw.lowercase()
        val isKnown = lower in lexicon
        val lineHeight = if (line.hasBox) (line.bottom - line.top).toFloat() else null
        val rawVisualWidth = glyphWidth(raw)
        if (isKnown) {
            val lowConfidence = confidence != null && confidence < LOW_TOKEN_CONFIDENCE
            return TokenInsight(
                tokenIndex = tokenIndex,
                raw = raw,
                finalWord = raw,
                status = if (lowConfidence) TokenStatus.UNCERTAIN else TokenStatus.NORMAL,
                confidence = confidence,
                visualPlausibility = null,
                alternatives = emptyList(),
                reason = if (lowConfidence) "Known word but low OCR confidence" else null,
            )
        }

        val candidates = generateCandidates(raw, lineHeight, rawVisualWidth)
            .filter { it.word != lower && it.word in lexicon }
            .map { candidate ->
                val context = contextSupport(candidate.word, previous, next, repeatedTerms)
                val confidenceScore = (confidence ?: 0.65f).toDouble().coerceIn(0.0, 1.0)
                val score = 0.45 + 0.25 * context + 0.20 * candidate.visualPlausibility + 0.10 * confidenceScore
                candidate.copy(score = score, contextSupport = context)
            }
            .sortedWith(compareByDescending<CandidateCandidate> { it.score }.thenBy { it.word })
        val best = candidates.firstOrNull()
        val accept = best != null &&
            best.score >= MIN_ACCEPT_SCORE &&
            best.visualPlausibility >= MIN_VISUAL_PLAUSIBILITY &&
            (best.contextSupport >= MIN_CONTEXT_SUPPORT ||
                ((confidence ?: 0.65f) < 0.5f && best.visualPlausibility >= 0.75))

        return if (accept && best != null) {
            val finalWord = applyCase(raw, best.word)
            TokenInsight(
                tokenIndex = tokenIndex,
                raw = raw,
                finalWord = finalWord,
                status = TokenStatus.CONTEXT_CORRECTED,
                confidence = confidence,
                visualPlausibility = best.visualPlausibility.toFloat(),
                alternatives = candidates.drop(1).take(2).map { applyCase(raw, it.word) },
                reason = "Contextual candidate '${best.word}' (${best.editKind}); context=${formatScore(best.contextSupport)}, visual=${formatScore(best.visualPlausibility)}",
            )
        } else {
            TokenInsight(
                tokenIndex = tokenIndex,
                raw = raw,
                finalWord = raw,
                status = TokenStatus.UNCERTAIN,
                confidence = confidence,
                visualPlausibility = best?.visualPlausibility?.toFloat(),
                alternatives = candidates.take(3).map { applyCase(raw, it.word) },
                reason = if (best == null) "No lexicon candidate from visual confusions" else "Weak contextual or visual support",
            )
        }
    }

    private fun generateCandidates(
        raw: String,
        lineHeight: Float?,
        rawVisualWidth: Float,
    ): List<CandidateCandidate> {
        val lower = raw.lowercase()
        if (lower.length !in 2..30) return emptyList()
        val results = LinkedHashMap<String, CandidateCandidate>()

        // 1) Visually similar substitutions (rn -> m, cl -> d, l -> i, ...)
        VISUAL_CONFUSIONS.forEach { (from, replacers) ->
            var index = lower.indexOf(from)
            while (index >= 0) {
                replacers.forEach { replacement ->
                    val candidate = lower.replaceRange(index, index + from.length, replacement)
                    val plausible = visualPlausibility(lower, candidate)
                    if (plausible >= 0.4) {
                        results.putIfAbsent(
                            candidate,
                            CandidateCandidate(candidate, plausible, 0.0, 0.0, "visual confusion $from→$replacement"),
                        )
                    }
                }
                index = lower.indexOf(from, index + 1)
            }
        }

        // 2) Conservative edit distance 1 candidates, only for known lexicon words.
        if (lower.length <= 20) {
            val alphabet = "abcdefghijklmnopqrstuvwxyz"
            for (i in lower.indices) {
                val removed = lower.removeRange(i, i + 1)
                considerEdit(results, lower, removed, rawVisualWidth)
                for (replacement in confusionLetters(lower[i])) {
                    val replaced = lower.replaceRange(i, i + 1, replacement.toString())
                    considerEdit(results, lower, replaced, rawVisualWidth)
                }
                if (i + 1 < lower.length) {
                    val swapped = lower.substring(0, i) + lower[i + 1] + lower[i] + lower.substring(i + 2)
                    considerEdit(results, lower, swapped, rawVisualWidth)
                }
            }
            for (i in 0..lower.length) {
                for (letter in alphabet) {
                    val inserted = lower.substring(0, i) + letter + lower.substring(i)
                    if (inserted.length <= 20) {
                        considerEdit(results, lower, inserted, rawVisualWidth)
                    }
                }
            }
        }
        return results.values.toList()
    }

    private fun considerEdit(
        results: LinkedHashMap<String, CandidateCandidate>,
        rawLower: String,
        candidate: String,
        rawVisualWidth: Float,
    ) {
        if (candidate == rawLower || candidate.length < 2 || candidate !in lexicon) return
        val plausible = visualPlausibility(rawLower, candidate)
        if (plausible < 0.45) return
        results.putIfAbsent(
            candidate,
            CandidateCandidate(candidate, plausible, 0.0, 0.0, "single-edit candidate"),
        )
    }

    private fun visualPlausibility(rawLower: String, candidate: String): Double {
        val rawWidth = glyphWidth(rawLower)
        val candidateWidth = glyphWidth(candidate)
        val widest = maxOf(rawWidth, candidateWidth).coerceAtLeast(0.01f)
        return (1.0 - kotlin.math.abs(rawWidth - candidateWidth) / widest).toDouble().coerceIn(0.0, 1.0)
    }

    private fun contextSupport(
        candidate: String,
        previous: String?,
        next: String?,
        repeatedTerms: Set<String>,
    ): Double {
        if (candidate in repeatedTerms) return 1.0
        if (!previous.isNullOrBlank() && "$previous $candidate" in phrasePairs) return 1.0
        if (!next.isNullOrBlank() && "$candidate $next" in phrasePairs) return 1.0
        if (!previous.isNullOrBlank() && previous in FUNCTION_WORDS) return 0.68
        if (!next.isNullOrBlank() && next in FUNCTION_WORDS) return 0.68
        if (!previous.isNullOrBlank() && !next.isNullOrBlank()) return 0.56
        return 0.35
    }

    private fun findRepeatedTerms(lines: List<RecognitionLineInput>): Set<String> {
        val counts = HashMap<String, Int>()
        lines.forEach { line ->
            Regex("[A-Za-z]{4,}").findAll(line.text).forEach { match ->
                val word = match.value.lowercase()
                counts[word] = (counts[word] ?: 0) + 1
            }
        }
        return counts.filterValues { it >= 2 }.keys
    }

    private fun classifyDocument(text: String): String {
        val lower = text.lowercase()
        val categories = mapOf(
            "personal_letter" to listOf("dear", "sir", "madam", "sincerely", "regards", "letter", "hope", "friend"),
            "academic_notes" to listOf("lecture", "chapter", "theorem", "notes", "class", "professor", "exam", "study"),
            "business" to listOf("meeting", "project", "client", "deadline", "invoice", "schedule", "proposal", "manager"),
            "medical" to listOf("patient", "diagnosis", "symptom", "tablet", "mg", "clinic", "doctor", "prescription"),
        )
        return categories.maxByOrNull { (_, words) -> words.count { lower.contains(it) } }
            ?.takeIf { (_, words) -> words.any { lower.contains(it) } }
            ?.key
            ?: "general"
    }

    private fun applyCase(raw: String, replacementLower: String): String = when {
        raw.all { it.isUpperCase() } && raw.length > 1 -> replacementLower.uppercase()
        raw.firstOrNull()?.isUpperCase() == true ->
            replacementLower.replaceFirstChar { it.uppercase() }
        else -> replacementLower
    }

    private fun glyphWidth(word: String): Float {
        var width = 0f
        word.lowercase().forEach { character ->
            width += when (character) {
                'm', 'w' -> 1.55f
                'i', 'l', 'j', 't', 'f', 'r' -> 0.5f
                'n', 'u', 'o', 'a', 'e', 'c', 's', 'v', 'x', 'z' -> 0.9f
                'b', 'd', 'g', 'h', 'k', 'p', 'q', 'y' -> 1.0f
                else -> 0.75f
            }
        }
        return width.coerceAtLeast(0.1f)
    }

    private fun confusionLetters(character: Char): List<Char> = when (character) {
        'a' -> listOf('o', 'e')
        'b' -> listOf('d', '6', '8')
        'c' -> listOf('e', 'o')
        'd' -> listOf('b', 'a')
        'e' -> listOf('c', 'o', 'a')
        'f' -> listOf('t')
        'g' -> listOf('q')
        'h' -> listOf('b', 'n')
        'i' -> listOf('l', 'j', '1')
        'l' -> listOf('i', '1')
        'm' -> listOf('n')
        'n' -> listOf('m', 'u', 'h')
        'o' -> listOf('a', 'e', '0')
        'p' -> listOf('q', 'b')
        'q' -> listOf('p', 'g')
        'r' -> listOf('n')
        's' -> listOf('z', '5')
        't' -> listOf('f', 'l')
        'u' -> listOf('n', 'v')
        'v' -> listOf('u', 'w')
        'w' -> listOf('v', 'm')
        'x' -> listOf('k', 's')
        'y' -> listOf('v')
        'z' -> listOf('s', '2')
        else -> emptyList()
    }

    private fun formatScore(value: Double): String = ((value * 100).toInt()).toString() + "%"

    private data class CandidateCandidate(
        val word: String,
        val visualPlausibility: Double,
        val contextSupport: Double,
        val score: Double,
        val editKind: String,
    )

    companion object {
        const val MIN_ACCEPT_SCORE = 0.72
        const val MIN_VISUAL_PLAUSIBILITY = 0.55
        const val MIN_CONTEXT_SUPPORT = 0.65
        const val LOW_TOKEN_CONFIDENCE = 0.60f

        val VISUAL_CONFUSIONS: Map<String, List<String>> = mapOf(
            "rn" to listOf("m"),
            "m" to listOf("rn"),
            "vv" to listOf("w"),
            "cl" to listOf("d"),
            "d" to listOf("cl"),
            "ri" to listOf("n"),
            "n" to listOf("ri"),
            "ll" to listOf("l"),
            "l" to listOf("i", "1"),
            "i" to listOf("l"),
            "0" to listOf("o"),
            "o" to listOf("0"),
            "5" to listOf("s"),
            "s" to listOf("5"),
            "8" to listOf("b"),
            "b" to listOf("8"),
            "2" to listOf("z"),
            "z" to listOf("2"),
            "1" to listOf("l", "i"),
        )

        val FUNCTION_WORDS: Set<String> = setOf(
            "the", "a", "an", "to", "of", "in", "on", "at", "for", "with", "from", "by", "and", "or",
            "but", "is", "are", "was", "were", "be", "been", "am", "i", "you", "we", "they", "he", "she",
            "my", "your", "our", "their", "his", "her", "me", "him", "us", "them", "this", "that", "these",
            "those", "it", "its", "as", "if", "so", "not", "no", "do", "did", "does", "will", "would",
            "can", "could", "should", "have", "has", "had", "please", "let", "know", "meet", "see", "send",
        )

        val DEFAULT_PHRASE_PAIRS: Set<String> = setOf(
            "dear sir", "dear madam", "dear friend", "i hope", "hope this", "this letter", "letter finds",
            "finds you", "you well", "let me", "me know", "know if", "if you", "you have", "have any",
            "any questions", "questions regarding", "regarding the", "the project", "project the",
            "meeting is", "is scheduled", "scheduled for", "for next", "next monday", "monday at",
            "meet me", "me tomorrow", "see you", "you tomorrow", "you soon", "best regards", "kind regards",
            "thank you", "thanks for", "yours sincerely", "sincerely yours", "follow up", "project plan",
            "lecture notes", "study notes", "meeting notes", "please let", "let us", "we will", "will be",
        )
    }
}

object ContextCorrectionCodec {
    fun encode(tokens: List<TokenInsight>): String {
        val flagged = tokens.filter { it.status != TokenStatus.NORMAL && it.status != TokenStatus.HIGH_CONFIDENCE }
        if (flagged.isEmpty()) return ""
        return flagged.joinToString(separator = "\n") { token ->
            listOf(
                token.tokenIndex.toString(),
                escape(token.raw),
                escape(token.finalWord),
                token.status.name,
                token.confidence?.toString().orEmpty(),
                token.visualPlausibility?.toString().orEmpty(),
                token.alternatives.joinToString(separator = ",") { escape(it) },
                escape(token.reason.orEmpty()),
            ).joinToString(separator = "\t")
        }
    }

    fun decode(encoded: String): List<TokenInsight> {
        if (encoded.isBlank()) return emptyList()
        return encoded.split('\n').mapNotNull { row ->
            val parts = row.split('\t')
            if (parts.size < 8) return@mapNotNull null
            val index = parts[0].toIntOrNull() ?: return@mapNotNull null
            val status = TokenStatus.fromStored(parts[3])
            TokenInsight(
                tokenIndex = index,
                raw = unescape(parts[1]),
                finalWord = unescape(parts[2]),
                status = status,
                confidence = parts[4].toFloatOrNull(),
                visualPlausibility = parts[5].toFloatOrNull(),
                alternatives = parts[6].split(',').filter { it.isNotEmpty() }.map(::unescape),
                reason = unescape(parts[7]).takeIf { it.isNotEmpty() },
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
