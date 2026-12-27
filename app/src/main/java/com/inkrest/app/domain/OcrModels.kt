package com.inkrest.app.domain

import com.inkrest.app.engine.ocr.OcrLine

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
) {
    /** Text a person would edit or export: saved correction if present, otherwise machine text. */
    val displayText: String
        get() = correctedText ?: machineText

    val lineCount: Int
        get() = lines.size
}
