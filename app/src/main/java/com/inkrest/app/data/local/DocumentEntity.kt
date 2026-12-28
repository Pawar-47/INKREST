package com.inkrest.app.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Relation
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val originalRelativePath: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val byteSize: Long,
    val importedAt: Long,
    val source: String,
    val batchId: String? = null,
    val pageIndex: Int = -1,
)

@Entity(
    tableName = "recovery_versions",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class RecoveryVersionEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val variant: String,
    val relativePath: String,
    val width: Int,
    val height: Int,
    val createdAt: Long,
    val config: String,
)

@Entity(
    tableName = "diagnosis_results",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class DiagnosisEntity(
    @PrimaryKey val documentId: String,
    val conditions: String,
    val recommendedVariant: String,
    val reliability: String,
    val createdAt: Long,
)

@Entity(
    tableName = "ocr_results",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    primaryKeys = ["documentId", "candidateKey"],
)
data class OcrResultEntity(
    val documentId: String,
    val candidateKey: String,
    val engine: String,
    val machineText: String,
    val correctedText: String?,
    val linesJson: String,
    val lineCount: Int,
    val meanConfidence: Float?,
    val imageWidth: Int,
    val imageHeight: Int,
    val createdAt: Long,
    val contextualText: String = "",
    val correctionsJson: String = "",
)

@Entity(
    tableName = "advanced_results",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class AdvancedResultEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val baseVariant: String,
    val kind: String,
    val relativePath: String,
    val width: Int,
    val height: Int,
    val modelId: String?,
    val modelVersion: String?,
    val artifactFinding: String,
    val strokeRetention: Float?,
    val fallbackReason: String?,
    val createdAt: Long,
    val strokePreservation: Float? = null,
    val strokePrecision: Float? = null,
    val inkAreaRatio: Float? = null,
    val backgroundTextureChange: Float? = null,
    val paperLumaStdChange: Float? = null,
)

data class DocumentWithVersions(
    @Embedded val document: DocumentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "documentId",
    )
    val versions: List<RecoveryVersionEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "documentId",
    )
    val diagnosis: List<DiagnosisEntity>,
)
