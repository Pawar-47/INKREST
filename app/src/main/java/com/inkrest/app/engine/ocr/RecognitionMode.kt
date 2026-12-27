package com.inkrest.app.engine.ocr

enum class RecognitionEngine {
    PRINTED,
    HANDWRITING,
}

enum class HandwritingFallbackReason {
    MODEL_NOT_INSTALLED,
    MODEL_RUNTIME_FAILURE,
}

data class RecognitionOutcome(
    val engineVersion: String,
    val usedHandwriting: Boolean,
    val fallbackReason: HandwritingFallbackReason? = null,
)
