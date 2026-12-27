package com.inkrest.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryControlsTest {

    @Test
    fun neutralControlsLeaveBaseTuningUnchanged() {
        val diagnosis = DocumentDiagnosis(
            conditions = listOf(
                DetectedCondition(
                    DiagnosisCondition.FADED_WRITING,
                    DiagnosisConfidence.LIKELY,
                    DiagnosisSeverity.MODERATE,
                ),
            ),
            recommendedVariant = RecoveryVariant.INK_ENHANCED,
            reliability = DiagnosisReliability.GOOD,
        )
        val base = RecoveryTuning.fromDiagnosis(diagnosis)
        assertEquals(base, RecoveryControls.Default.applyTo(base))
    }

    @Test
    fun controlsMoveMappedParametersInExpectedDirection() {
        val low = RecoveryControls(contrast = 0.1f, backgroundCleanup = 0.1f, sharpness = 0.1f)
            .applyTo(RecoveryTuning.Default)
        val high = RecoveryControls(contrast = 0.9f, backgroundCleanup = 0.9f, sharpness = 0.9f)
            .applyTo(RecoveryTuning.Default)
        assertTrue(high.inkClaheClip > low.inkClaheClip)
        assertTrue(high.inkSharpenAmount > low.inkSharpenAmount)
        assertTrue(high.inkWhitenThreshold < low.inkWhitenThreshold)
    }

    @Test
    fun configurationRoundTripsThroughCodec() {
        val configuration = RecoveryConfiguration(
            controls = RecoveryControls(
                contrast = 0.7f,
                backgroundCleanup = 0.6f,
                sharpness = 0.45f,
                inkPencilEmphasis = 0.55f,
                recoveryIntensity = 0.8f,
            ),
            tuning = RecoveryTuning.Default.copy(
                inkClaheClip = 3.1,
                pencilLow = 68.0,
                inkDenoiseDiameter = 7,
            ),
        )
        val encoded = RecoveryConfigurationCodec.encode(configuration)
        val decoded = RecoveryConfigurationCodec.decode(encoded)
        assertEquals(configuration.controls, decoded.controls)
        assertEquals(configuration.tuning, decoded.tuning)
    }

    @Test
    fun blankOrInvalidConfigurationFallsBackToDefaults() {
        assertEquals(RecoveryConfiguration.Default, RecoveryConfigurationCodec.decode(""))
        assertEquals(
            RecoveryConfiguration.Default,
            RecoveryConfigurationCodec.decode("contrast=bad;ic=nope"),
        )
    }
}
