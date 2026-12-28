package com.inkrest.app.engine

enum class DiagnosisCondition {
    FADED_WRITING,
    PENCIL,
    UNEVEN_LIGHTING,
    SHADOWS,
    BLUR,
    BACKGROUND_NOISE,
    PAPER_TEXTURE,
    BLEED_THROUGH;

    companion object {
        fun fromStored(value: String): DiagnosisCondition? = entries.firstOrNull { it.name == value }
    }
}

enum class DiagnosisConfidence {
    LIKELY,
    POSSIBLE,
    UNCERTAIN;

    companion object {
        fun fromStored(value: String): DiagnosisConfidence? = entries.firstOrNull { it.name == value }
    }
}

enum class DiagnosisSeverity {
    MILD,
    MODERATE,
    STRONG;

    companion object {
        fun fromStored(value: String): DiagnosisSeverity? = entries.firstOrNull { it.name == value }
    }
}

enum class DiagnosisReliability {
    GOOD,
    LIMITED;

    companion object {
        fun fromStored(value: String): DiagnosisReliability? = entries.firstOrNull { it.name == value }
    }
}

data class DetectedCondition(
    val condition: DiagnosisCondition,
    val confidence: DiagnosisConfidence,
    val severity: DiagnosisSeverity,
)

data class DocumentDiagnosis(
    val conditions: List<DetectedCondition>,
    val recommendedVariant: RecoveryVariant,
    val reliability: DiagnosisReliability,
    val createdAt: Long = 0L,
) {
    val tuning: RecoveryTuning
        get() = RecoveryTuning.fromDiagnosis(this)
}

object DiagnosisCodec {
    fun encodeConditions(conditions: List<DetectedCondition>): String =
        conditions.joinToString(separator = ";") { detected ->
            "${detected.condition.name}:${detected.confidence.name}:${detected.severity.name}"
        }

    fun decodeConditions(encoded: String): List<DetectedCondition> =
        encoded.split(';').mapNotNull { token ->
            val parts = token.split(':')
            if (parts.size != 3) return@mapNotNull null
            val condition = DiagnosisCondition.fromStored(parts[0]) ?: return@mapNotNull null
            val confidence = DiagnosisConfidence.fromStored(parts[1]) ?: return@mapNotNull null
            val severity = DiagnosisSeverity.fromStored(parts[2]) ?: return@mapNotNull null
            DetectedCondition(condition, confidence, severity)
        }
}
