package com.inkrest.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Transaction
    @Query("SELECT * FROM documents ORDER BY importedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DocumentWithVersions>>

    @Transaction
    @Query("SELECT * FROM documents ORDER BY importedAt DESC")
    fun observeAll(): Flow<List<DocumentWithVersions>>

    @Query("SELECT DISTINCT documentId FROM ocr_results")
    fun observeOcrDocumentIds(): Flow<List<String>>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :id")
    fun observeDocument(id: String): Flow<DocumentWithVersions?>

    @Transaction
    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocument(id: String): DocumentWithVersions?

    @Transaction
    @Query("SELECT * FROM documents WHERE batchId = :batchId ORDER BY pageIndex ASC")
    fun observeBatch(batchId: String): Flow<List<DocumentWithVersions>>

    @Transaction
    @Query("SELECT * FROM documents WHERE batchId = :batchId ORDER BY pageIndex ASC")
    suspend fun getBatch(batchId: String): List<DocumentWithVersions>

    @Query("UPDATE documents SET width = :width, height = :height, byteSize = :byteSize WHERE id = :id")
    suspend fun updateDocumentGeometry(id: String, width: Int, height: Int, byteSize: Long)

    @Query("DELETE FROM documents WHERE batchId = :batchId")
    suspend fun deleteBatch(batchId: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDocument(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVersions(versions: List<RecoveryVersionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDiagnosis(diagnosis: DiagnosisEntity)

    @Query("SELECT * FROM ocr_results WHERE documentId = :documentId AND candidateKey = :candidateKey")
    fun observeOcr(documentId: String, candidateKey: String): Flow<OcrResultEntity?>

    @Query("SELECT * FROM ocr_results WHERE documentId = :documentId")
    fun observeAllOcr(documentId: String): Flow<List<OcrResultEntity>>

    @Query("SELECT * FROM ocr_results WHERE documentId = :documentId AND candidateKey = :candidateKey")
    suspend fun getOcr(documentId: String, candidateKey: String): OcrResultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOcr(result: OcrResultEntity)

    @Query(
        "UPDATE ocr_results SET correctedText = :correctedText " +
            "WHERE documentId = :documentId AND candidateKey = :candidateKey",
    )
    suspend fun updateOcrCorrection(
        documentId: String,
        candidateKey: String,
        correctedText: String?,
    )

    @Query("SELECT * FROM advanced_results WHERE documentId = :documentId ORDER BY createdAt DESC")
    fun observeAdvanced(documentId: String): Flow<List<AdvancedResultEntity>>

    @Query("SELECT * FROM advanced_results WHERE id = :id")
    suspend fun getAdvanced(id: String): AdvancedResultEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAdvanced(result: AdvancedResultEntity)
}
