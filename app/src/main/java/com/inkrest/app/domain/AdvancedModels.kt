package com.inkrest.app.domain

import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.engine.advanced.AdvancedFallbackReason
import com.inkrest.app.engine.advanced.AdvancedResultKind
import com.inkrest.app.engine.advanced.ArtifactFinding
import java.io.File

data class AdvancedResultRecord(
    val id: String,
    val documentId: String,
    val baseVariant: RecoveryVariant,
    val kind: AdvancedResultKind,
    val file: File,
    val width: Int,
    val height: Int,
    val modelId: String?,
    val modelVersion: String?,
    val artifactFinding: ArtifactFinding,
    val strokeRetention: Float?,
    val fallbackReason: AdvancedFallbackReason,
    val createdAt: Long,
    val strokePreservation: Float? = null,
    val strokePrecision: Float? = null,
    val inkAreaRatio: Float? = null,
    val backgroundTextureChange: Float? = null,
    val paperLumaStdChange: Float? = null,
) {
    val isModelEnhanced: Boolean
        get() = kind == AdvancedResultKind.MODEL_ENHANCED
}
