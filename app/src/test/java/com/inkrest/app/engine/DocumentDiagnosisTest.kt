package com.inkrest.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentDiagnosisTest {

    @Test
    fun conditionsRoundTripThroughCodec() {
        val conditions = listOf(
            DetectedCondition(
                DiagnosisCondition.FADED_WRITING,
                DiagnosisConfidence.LIKELY,
                DiagnosisSeverity.MODERATE,
            ),
            DetectedCondition(
                DiagnosisCondition.SHADOWS,
                DiagnosisConfidence.POSSIBLE,
                DiagnosisSeverity.MILD,
            ),
        )
        val encoded = DiagnosisCodec.encodeConditions(conditions)
        assertEquals(conditions, DiagnosisCodec.decodeConditions(encoded))
    }

    @Test
    fun codecSkipsMalformedTokens() {
        val decoded = DiagnosisCodec.decodeConditions(
            "FADED_WRITING:LIKELY:MODERATE;broken;UNKNOWN:X:Y;BLUR:POSSIBLE:MILD",
        )
        assertEquals(2, decoded.size)
        assertEquals(DiagnosisCondition.BLUR, decoded[1].condition)
    }

    @Test
    fun pencilDiagnosisRaisesPencilTuning() {
        val diagnosis = DocumentDiagnosis(
            conditions = listOf(
                DetectedCondition(
                    DiagnosisCondition.PENCIL,
                    DiagnosisConfidence.LIKELY,
                    DiagnosisSeverity.MODERATE,
                ),
            ),
            recommendedVariant = RecoveryVariant.PENCIL_ENHANCED,
            reliability = DiagnosisReliability.GOOD,
        )
        val tuning = RecoveryTuning.fromDiagnosis(diagnosis)
        assertTrue(tuning.pencilClaheClip > RecoveryTuning.Default.pencilClaheClip)
        assertTrue(tuning.pencilAdaptiveWeight > RecoveryTuning.Default.pencilAdaptiveWeight)
        assertEquals(RecoveryTuning.Default.inkClaheClip, tuning.inkClaheClip, 0.0)
    }
}
