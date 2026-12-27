package com.inkrest.app.domain

import com.inkrest.app.engine.ocr.OcrLine
import com.inkrest.app.engine.recognition.TokenInsight
import com.inkrest.app.engine.recognition.TokenStatus

data class OcrResultRecord(
    val documentId: String,
    val candidateKey: String,
    val engine: String,
    val machineText: String,
    val correctedText: String?,
    val lines: List<OcrLine>,
    val meanConfidence: Float?,
    val imageWidth: Int,
    val imageHeight: Int,
    val createdAt: Long,
    val contextualText: String = "",
    val tokens: List<TokenInsight> = emptyList(),
) {
    /** Final editable/exported text: user correction, then context-aware text, then raw OCR. */
    val displayText: String
        get() = correctedText?.takeIf { it.isNotBlank() }
            ?: contextualText.takeIf { it.isNotBlank() }
            ?: machineText

    val lineCount: Int
        get() = lines.size

    val hasContextualChanges: Boolean
        get() = contextualText.isNotBlank() && contextualText != machineText

    val reviewableTokens: List<TokenInsight>
        get() = tokens.filter {
            it.status == TokenStatus.CONTEXT_CORRECTED ||
                it.status == TokenStatus.UNCERTAIN ||
                it.status == TokenStatus.UNREADABLE
        }
}
