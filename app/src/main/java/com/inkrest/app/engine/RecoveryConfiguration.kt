package com.inkrest.app.engine

/**
 * Complete, reproducible processing configuration stored with every saved version.
 * [tuning] is the base (condition-aware) tuning; [controls] are the user adjustments,
 * applied deterministically with [RecoveryControls.applyTo].
 */
data class RecoveryConfiguration(
    val controls: RecoveryControls = RecoveryControls.Default,
    val tuning: RecoveryTuning = RecoveryTuning.Default,
) {
    val effectiveTuning: RecoveryTuning
        get() = controls.applyTo(tuning)

    companion object {
        val Default = RecoveryConfiguration()
    }
}

object RecoveryConfigurationCodec {
    fun encode(configuration: RecoveryConfiguration): String {
        val c = configuration.controls.sanitized()
        val t = configuration.tuning
        return listOf(
            "contrast" to c.contrast.toString(),
            "cleanup" to c.backgroundCleanup.toString(),
            "sharpness" to c.sharpness.toString(),
            "emphasis" to c.inkPencilEmphasis.toString(),
            "intensity" to c.recoveryIntensity.toString(),
            "nc" to t.naturalClaheClip.toString(),
            "ic" to t.inkClaheClip.toString(),
            "pc" to t.pencilClaheClip.toString(),
            "ns" to t.naturalSharpenAmount.toString(),
            "is" to t.inkSharpenAmount.toString(),
            "ps" to t.pencilSharpenAmount.toString(),
            "idd" to t.inkDenoiseDiameter.toString(),
            "idc" to t.inkDenoiseColor.toString(),
            "pdd" to t.pencilDenoiseDiameter.toString(),
            "pds" to t.pencilDenoiseSigma.toString(),
            "il" to t.inkLow.toString(),
            "ih" to t.inkHigh.toString(),
            "pl" to t.pencilLow.toString(),
            "ph" to t.pencilHigh.toString(),
            "iw" to t.inkWhitenThreshold.toString(),
            "pw" to t.pencilWhitenThreshold.toString(),
            "nw" to t.naturalWhitenThreshold.toString(),
            "paw" to t.pencilAdaptiveWeight.toString(),
            "pac" to t.pencilAdaptiveC.toString(),
            "abd" to t.adaptiveBlockDivisor.toString(),
        ).joinToString(separator = ";") { (key, value) -> "$key=$value" }
    }

    fun decode(encoded: String): RecoveryConfiguration {
        if (encoded.isBlank()) return RecoveryConfiguration.Default
        val values = HashMap<String, String>()
        encoded.split(';').forEach { token ->
            val separator = token.indexOf('=')
            if (separator > 0) {
                values[token.substring(0, separator)] = token.substring(separator + 1)
            }
        }
        val defaults = RecoveryTuning.Default
        fun double(key: String, default: Double): Double =
            values[key]?.toDoubleOrNull() ?: default

        fun int(key: String, default: Int): Int = values[key]?.toIntOrNull() ?: default

        fun float(key: String, default: Float): Float =
            values[key]?.toFloatOrNull() ?: default

        return RecoveryConfiguration(
            controls = RecoveryControls(
                contrast = float("contrast", 0.5f),
                backgroundCleanup = float("cleanup", 0.5f),
                sharpness = float("sharpness", 0.5f),
                inkPencilEmphasis = float("emphasis", 0.5f),
                recoveryIntensity = float("intensity", 0.5f),
            ).sanitized(),
            tuning = RecoveryTuning(
                naturalClaheClip = double("nc", defaults.naturalClaheClip),
                inkClaheClip = double("ic", defaults.inkClaheClip),
                pencilClaheClip = double("pc", defaults.pencilClaheClip),
                naturalSharpenAmount = double("ns", defaults.naturalSharpenAmount),
                inkSharpenAmount = double("is", defaults.inkSharpenAmount),
                pencilSharpenAmount = double("ps", defaults.pencilSharpenAmount),
                inkDenoiseDiameter = int("idd", defaults.inkDenoiseDiameter),
                inkDenoiseColor = double("idc", defaults.inkDenoiseColor),
                pencilDenoiseDiameter = int("pdd", defaults.pencilDenoiseDiameter),
                pencilDenoiseSigma = double("pds", defaults.pencilDenoiseSigma),
                inkLow = double("il", defaults.inkLow),
                inkHigh = double("ih", defaults.inkHigh),
                pencilLow = double("pl", defaults.pencilLow),
                pencilHigh = double("ph", defaults.pencilHigh),
                inkWhitenThreshold = double("iw", defaults.inkWhitenThreshold),
                pencilWhitenThreshold = double("pw", defaults.pencilWhitenThreshold),
                naturalWhitenThreshold = double("nw", defaults.naturalWhitenThreshold),
                pencilAdaptiveWeight = double("paw", defaults.pencilAdaptiveWeight),
                pencilAdaptiveC = double("pac", defaults.pencilAdaptiveC),
                adaptiveBlockDivisor = int("abd", defaults.adaptiveBlockDivisor),
            ),
        )
    }
}
