package com.inkrest.app.domain

import com.inkrest.app.engine.DocumentDiagnosis
import com.inkrest.app.engine.RecoveryConfiguration
import com.inkrest.app.engine.RecoveryVariant
import java.io.File

const val ORIGINAL_SELECTION = "original"

enum class DocumentSource {
    IMPORT,
    CAMERA,
    PDF,
}

data class PageCrop(
    val trimLeft: Float = 0f,
    val trimTop: Float = 0f,
    val trimRight: Float = 0f,
    val trimBottom: Float = 0f,
) {
    fun sanitized(): PageCrop = copy(
        trimLeft = trimLeft.coerceIn(0f, 0.4f),
        trimTop = trimTop.coerceIn(0f, 0.4f),
        trimRight = trimRight.coerceIn(0f, 0.4f),
        trimBottom = trimBottom.coerceIn(0f, 0.4f),
    )
}

data class RecoveryVersionRecord(
    val id: String,
    val documentId: String,
    val variant: RecoveryVariant,
    val file: File,
    val width: Int,
    val height: Int,
    val createdAt: Long,
    val configuration: RecoveryConfiguration = RecoveryConfiguration.Default,
)

data class DocumentRecord(
    val id: String,
    val title: String,
    val originalFile: File,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val byteSize: Long,
    val importedAt: Long,
    val source: DocumentSource,
    val versions: List<RecoveryVersionRecord>,
    val diagnosis: DocumentDiagnosis? = null,
    val batchId: String? = null,
    val pageIndex: Int = -1,
) {
    val previewFile: File
        get() = versions.firstOrNull { it.variant == RecoveryVariant.INK_ENHANCED }?.file
            ?: versions.firstOrNull()?.file
            ?: originalFile
}
