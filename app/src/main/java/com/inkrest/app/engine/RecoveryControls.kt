package com.inkrest.app.engine

import kotlin.math.roundToInt

/**
 * User-facing adjustment values in the 0..1 range. 0.5 is neutral: applying the
 * controls leaves the base tuning untouched, so every slider has a predictable,
 * calibrated relationship to the processing stages.
 */
data class RecoveryControls(
    val contrast: Float = 0.5f,
    val backgroundCleanup: Float = 0.5f,
    val sharpness: Float = 0.5f,
    val inkPencilEmphasis: Float = 0.5f,
    val recoveryIntensity: Float = 0.5f,
) {
    fun sanitized(): RecoveryControls = copy(
        contrast = contrast.coerceIn(0f, 1f),
        backgroundCleanup = backgroundCleanup.coerceIn(0f, 1f),
        sharpness = sharpness.coerceIn(0f, 1f),
        inkPencilEmphasis = inkPencilEmphasis.coerceIn(0f, 1f),
        recoveryIntensity = recoveryIntensity.coerceIn(0f, 1f),
    )

    fun applyTo(base: RecoveryTuning): RecoveryTuning {
        val clean = sanitized()
        val contrastDelta = (clean.contrast - 0.5f) * 2.0
        val cleanupDelta = (clean.backgroundCleanup - 0.5f) * 2.0
        val sharpDelta = (clean.sharpness - 0.5f) * 2.0
        val emphasisDelta = (clean.inkPencilEmphasis - 0.5f) * 2.0
        val intensityDelta = (clean.recoveryIntensity - 0.5f) * 2.0

        val tuning = base.copy(
            naturalClaheClip = (base.naturalClaheClip + contrastDelta * 0.8).coerceAtLeast(0.5),
            inkClaheClip = (base.inkClaheClip + contrastDelta * 1.4).coerceAtLeast(0.6),
            pencilClaheClip = (base.pencilClaheClip + contrastDelta * 1.6).coerceAtLeast(0.6),
            naturalWhitenThreshold = (base.naturalWhitenThreshold - cleanupDelta * 10.0)
                .coerceIn(236.0, 252.0),
            inkWhitenThreshold = (base.inkWhitenThreshold - cleanupDelta * 24.0)
                .coerceIn(215.0, 252.0),
            pencilWhitenThreshold = (base.pencilWhitenThreshold - cleanupDelta * 24.0)
                .coerceIn(215.0, 252.0),
            inkHigh = (base.inkHigh - cleanupDelta * 15.0).coerceIn(190.0, 235.0),
            pencilHigh = (base.pencilHigh - cleanupDelta * 20.0).coerceIn(190.0, 240.0),
            naturalSharpenAmount = (base.naturalSharpenAmount + sharpDelta * 0.25)
                .coerceIn(0.0, 0.6),
            inkSharpenAmount = (base.inkSharpenAmount + sharpDelta * 0.5)
                .coerceIn(0.05, 1.2),
            pencilSharpenAmount = (base.pencilSharpenAmount + sharpDelta * 0.45)
                .coerceIn(0.05, 1.0),
            inkLow = (base.inkLow - emphasisDelta * 25.0 - intensityDelta * 15.0)
                .coerceIn(25.0, 90.0),
            pencilLow = (base.pencilLow - emphasisDelta * 12.0 - intensityDelta * 15.0)
                .coerceIn(40.0, 100.0),
            pencilAdaptiveWeight = (base.pencilAdaptiveWeight + emphasisDelta * 0.16)
                .coerceIn(0.10, 0.45),
            pencilAdaptiveC = (base.pencilAdaptiveC - emphasisDelta * 3.0)
                .coerceIn(6.0, 16.0),
            inkDenoiseDiameter = (base.inkDenoiseDiameter + intensityDelta * 2.0)
                .roundToInt().coerceIn(3, 9),
            inkDenoiseColor = (base.inkDenoiseColor + intensityDelta * 20.0)
                .coerceIn(25.0, 80.0),
            pencilDenoiseDiameter = (base.pencilDenoiseDiameter + intensityDelta * 2.0)
                .roundToInt().coerceIn(5, 11),
            pencilDenoiseSigma = (base.pencilDenoiseSigma + intensityDelta * 20.0)
                .coerceIn(30.0, 90.0),
        )
        return tuning
    }

    companion object {
        val Default = RecoveryControls()
    }
}
