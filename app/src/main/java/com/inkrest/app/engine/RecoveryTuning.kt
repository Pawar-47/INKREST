package com.inkrest.app.engine

/**
 * Deterministic processing parameters derived from a diagnosis. Defaults reproduce the
 * original faithful pipeline; detected conditions nudge specific stages.
 */
data class RecoveryTuning(
    val naturalClaheClip: Double = 1.8,
    val inkClaheClip: Double = 2.6,
    val pencilClaheClip: Double = 3.0,
    val naturalSharpenAmount: Double = 0.25,
    val inkSharpenAmount: Double = 0.55,
    val pencilSharpenAmount: Double = 0.45,
    val inkDenoiseDiameter: Int = 5,
    val inkDenoiseColor: Double = 45.0,
    val pencilDenoiseDiameter: Int = 7,
    val pencilDenoiseSigma: Double = 50.0,
    val inkLow: Double = 60.0,
    val inkHigh: Double = 215.0,
    val pencilLow: Double = 78.0,
    val pencilHigh: Double = 220.0,
    val inkWhitenThreshold: Double = 232.0,
    val pencilWhitenThreshold: Double = 230.0,
    val naturalWhitenThreshold: Double = 248.0,
    val pencilAdaptiveWeight: Double = 0.28,
    val pencilAdaptiveC: Double = 11.0,
    val adaptiveBlockDivisor: Int = 40,
) {
    companion object {
        val Default = RecoveryTuning()

        fun fromDiagnosis(diagnosis: DocumentDiagnosis): RecoveryTuning {
            var tuning = Default
            fun has(condition: DiagnosisCondition): Boolean =
                diagnosis.conditions.any { it.condition == condition }

            fun severity(condition: DiagnosisCondition): DiagnosisSeverity? =
                diagnosis.conditions.firstOrNull { it.condition == condition }?.severity

            if (has(DiagnosisCondition.UNEVEN_LIGHTING) || has(DiagnosisCondition.SHADOWS)) {
                val strong = severity(DiagnosisCondition.UNEVEN_LIGHTING) == DiagnosisSeverity.STRONG ||
                    severity(DiagnosisCondition.SHADOWS) == DiagnosisSeverity.STRONG
                val bump = if (strong) 0.6 else 0.35
                tuning = tuning.copy(
                    naturalClaheClip = tuning.naturalClaheClip + bump,
                    inkClaheClip = tuning.inkClaheClip + bump,
                    pencilClaheClip = tuning.pencilClaheClip + bump,
                    naturalWhitenThreshold = (tuning.naturalWhitenThreshold - 3.0)
                        .coerceAtLeast(240.0),
                )
            }

            if (has(DiagnosisCondition.BACKGROUND_NOISE)) {
                tuning = tuning.copy(
                    inkDenoiseDiameter = tuning.inkDenoiseDiameter + 2,
                    inkDenoiseColor = tuning.inkDenoiseColor + 15.0,
                    pencilDenoiseDiameter = tuning.pencilDenoiseDiameter + 2,
                    pencilDenoiseSigma = tuning.pencilDenoiseSigma + 15.0,
                    pencilAdaptiveWeight = (tuning.pencilAdaptiveWeight - 0.04)
                        .coerceAtLeast(0.18),
                    pencilAdaptiveC = tuning.pencilAdaptiveC + 2.0,
                )
            }

            if (has(DiagnosisCondition.BLUR)) {
                tuning = tuning.copy(
                    naturalSharpenAmount = tuning.naturalSharpenAmount + 0.10,
                    inkSharpenAmount = tuning.inkSharpenAmount + 0.15,
                    pencilSharpenAmount = tuning.pencilSharpenAmount + 0.15,
                )
            }

            if (has(DiagnosisCondition.PENCIL)) {
                tuning = tuning.copy(
                    pencilClaheClip = tuning.pencilClaheClip + 0.5,
                    pencilLow = (tuning.pencilLow - 10.0).coerceAtLeast(50.0),
                    pencilHigh = (tuning.pencilHigh - 10.0).coerceAtLeast(190.0),
                    pencilAdaptiveWeight = (tuning.pencilAdaptiveWeight + 0.07)
                        .coerceAtMost(0.42),
                    pencilAdaptiveC = (tuning.pencilAdaptiveC - 2.5).coerceAtLeast(6.0),
                )
            }

            if (has(DiagnosisCondition.FADED_WRITING)) {
                tuning = tuning.copy(
                    inkClaheClip = tuning.inkClaheClip + 0.4,
                    inkLow = (tuning.inkLow - 10.0).coerceAtLeast(35.0),
                    inkHigh = (tuning.inkHigh - 10.0).coerceAtLeast(190.0),
                    inkSharpenAmount = tuning.inkSharpenAmount + 0.08,
                )
            }

            if (has(DiagnosisCondition.PAPER_TEXTURE)) {
                tuning = tuning.copy(
                    inkDenoiseDiameter = tuning.inkDenoiseDiameter + 2,
                    inkDenoiseColor = tuning.inkDenoiseColor + 14.0,
                    pencilDenoiseDiameter = tuning.pencilDenoiseDiameter + 2,
                    pencilDenoiseSigma = tuning.pencilDenoiseSigma + 12.0,
                    inkWhitenThreshold = (tuning.inkWhitenThreshold - 5.0).coerceAtLeast(215.0),
                    pencilWhitenThreshold = (tuning.pencilWhitenThreshold - 5.0)
                        .coerceAtLeast(215.0),
                    naturalWhitenThreshold = (tuning.naturalWhitenThreshold - 3.0)
                        .coerceAtLeast(240.0),
                )
            }

            if (has(DiagnosisCondition.BLEED_THROUGH)) {
                tuning = tuning.copy(
                    inkWhitenThreshold = (tuning.inkWhitenThreshold - 4.0).coerceAtLeast(215.0),
                    pencilWhitenThreshold = (tuning.pencilWhitenThreshold - 4.0)
                        .coerceAtLeast(215.0),
                    inkDenoiseColor = tuning.inkDenoiseColor + 6.0,
                    pencilDenoiseSigma = tuning.pencilDenoiseSigma + 8.0,
                )
            }

            return tuning
        }
    }
}
