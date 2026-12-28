package com.inkrest.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.inkrest.app.R
import com.inkrest.app.data.local.AdvancedResultEntity
import com.inkrest.app.data.local.DiagnosisEntity
import com.inkrest.app.data.local.DocumentDao
import com.inkrest.app.data.local.DocumentEntity
import com.inkrest.app.data.local.DocumentWithVersions
import com.inkrest.app.data.local.OcrResultEntity
import com.inkrest.app.data.local.RecoveryVersionEntity
import com.inkrest.app.data.model.ModelAvailability
import com.inkrest.app.data.model.RestorationModelManager
import com.inkrest.app.data.model.RestorationModelManifest
import com.inkrest.app.data.model.TrOcrModelManager
import com.inkrest.app.data.model.TrOcrModelManifest
import com.inkrest.app.domain.AdvancedResultRecord
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.DocumentSource
import com.inkrest.app.domain.ORIGINAL_SELECTION
import com.inkrest.app.domain.OcrResultRecord
import com.inkrest.app.domain.PageCrop
import com.inkrest.app.domain.RecoveryVersionRecord
import com.inkrest.app.engine.DiagnosisCodec
import com.inkrest.app.engine.DiagnosisReliability
import com.inkrest.app.engine.DocumentDiagnosis
import com.inkrest.app.engine.DocumentDiagnosisEngine
import com.inkrest.app.engine.FaithfulRecoveryPipeline
import com.inkrest.app.engine.ImageFormatDetector
import com.inkrest.app.engine.RecoveryConfiguration
import com.inkrest.app.engine.RecoveryConfigurationCodec
import com.inkrest.app.engine.RecoveryControls
import com.inkrest.app.engine.RecoveryTuning
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.engine.advanced.AdvancedFallbackReason
import com.inkrest.app.engine.advanced.AdvancedRestorationEngine
import com.inkrest.app.engine.advanced.AdvancedResultKind
import com.inkrest.app.engine.advanced.ArtifactFinding
import com.inkrest.app.engine.ocr.HandwritingFallbackReason
import com.inkrest.app.engine.ocr.HandwritingRecognitionEngine
import com.inkrest.app.engine.ocr.OcrCodec
import com.inkrest.app.engine.ocr.RecognitionEngine
import com.inkrest.app.engine.ocr.RecognitionOutcome
import com.inkrest.app.engine.ocr.TextDetectionResult
import com.inkrest.app.engine.ocr.TextLineDetector
import com.inkrest.app.engine.ocr.TextRecognitionEngine
import com.inkrest.app.engine.quality.RecoveryQualityEvaluator
import com.inkrest.app.engine.recognition.ContextAwareRecognitionEngine
import com.inkrest.app.engine.recognition.ContextCorrectionCodec
import com.inkrest.app.engine.recognition.RecognitionLineInput
import com.inkrest.app.engine.recognition.VisualWordEvidenceExtractor
import com.inkrest.app.engine.validation.ValidationSheetComposer
import com.inkrest.app.engine.validation.ValidationTile
import com.inkrest.app.image.BitmapDecoder
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

enum class ImportFailure {
    UNSUPPORTED_FORMAT,
    CORRUPT_IMAGE,
    UNKNOWN,
}

class ImportException(
    val failure: ImportFailure,
    cause: Throwable? = null,
) : Exception(cause)

data class ImportOutcome(
    val documentId: String,
)

data class PdfImportOutcome(
    val batchId: String,
    val documentIds: List<String>,
)

data class ShareableImage(
    val uri: Uri,
    val mimeType: String,
)

class DocumentRepository(
    context: Context,
    private val dao: DocumentDao,
    private val pipeline: FaithfulRecoveryPipeline,
    private val diagnosisEngine: DocumentDiagnosisEngine,
    private val textRecognitionEngine: TextRecognitionEngine,
    private val advancedEngine: AdvancedRestorationEngine,
    private val modelManager: RestorationModelManager,
    private val contextAwareEngine: ContextAwareRecognitionEngine,
    private val handwritingModelManager: TrOcrModelManager,
    private val handwritingEngine: HandwritingRecognitionEngine,
) {
    private val appContext = context.applicationContext
    private val filesDir: File = appContext.filesDir
    private val libraryRoot = File(filesDir, LIBRARY_DIR)
    private val lineDetector = TextLineDetector()
    private val visualEvidenceExtractor = VisualWordEvidenceExtractor()

    val recentDocuments: Flow<List<DocumentRecord>> =
        dao.observeRecent(RECENT_LIMIT).map { rows -> rows.map { it.toRecord() } }

    val libraryDocuments: Flow<List<DocumentRecord>> =
        dao.observeAll().map { rows -> rows.map { it.toRecord() } }

    val ocrDocumentIds: Flow<Set<String>> =
        dao.observeOcrDocumentIds().map { ids -> ids.toSet() }

    fun observeDocument(id: String): Flow<DocumentRecord?> =
        dao.observeDocument(id).map { row -> row?.toRecord() }

    fun observeBatch(batchId: String): Flow<List<DocumentRecord>> =
        dao.observeBatch(batchId).map { rows -> rows.map { it.toRecord() } }

    suspend fun getBatchDocuments(batchId: String): List<DocumentRecord> =
        withContext(Dispatchers.IO) {
            dao.getBatch(batchId).map { it.toRecord() }
        }

    fun hasStorageForPages(pageCount: Int): Boolean =
        filesDir.usableSpace >= pageCount.coerceAtLeast(0) * ESTIMATED_PAGE_BYTES

    fun observeOcr(documentId: String, candidateKey: String): Flow<OcrResultRecord?> =
        dao.observeOcr(documentId, candidateKey).map { row -> row?.toDomain() }

    fun observeAllOcr(documentId: String): Flow<List<OcrResultRecord>> =
        dao.observeAllOcr(documentId).map { rows -> rows.map { it.toDomain() } }

    suspend fun recognizeCandidate(
        documentId: String,
        candidateKey: String,
        engine: RecognitionEngine = RecognitionEngine.PRINTED,
    ): Result<RecognitionOutcome> = withContext(Dispatchers.IO) {
        try {
            val row = dao.getDocument(documentId)
                ?: throw IOException("Document not found")
            val sourceFile = if (candidateKey == ORIGINAL_SELECTION) {
                File(filesDir, row.document.originalRelativePath)
            } else {
                row.versions.firstOrNull { it.id == candidateKey }
                    ?.let { File(filesDir, it.relativePath) }
                    ?: throw IOException("Candidate image not found")
            }
            if (!sourceFile.exists()) throw IOException("Candidate image missing")

            val bitmap = BitmapDecoder.decodeOriented(sourceFile, OCR_MAX_DIMENSION)
                ?: throw IOException("Could not decode candidate image")
            try {
                val printedResult = textRecognitionEngine.recognize(bitmap)
                var rawResult = printedResult
                var usedHandwriting = false
                var fallbackReason: HandwritingFallbackReason? = null
                if (engine == RecognitionEngine.HANDWRITING) {
                    val modelReady = runCatching {
                        handwritingModelManager.availability() == ModelAvailability.READY
                    }.getOrDefault(false)
                    if (!modelReady) {
                        fallbackReason = HandwritingFallbackReason.MODEL_NOT_INSTALLED
                    } else {
                        val handwritingResult = try {
                            handwritingEngine.recognize(bitmap, printedResult)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Throwable) {
                            handwritingEngine.close()
                            null
                        }
                        if (handwritingResult != null &&
                            handwritingResult.lines.any { it.text.isNotBlank() }
                        ) {
                            rawResult = handwritingResult
                            usedHandwriting = true
                        } else {
                            handwritingEngine.close()
                            fallbackReason = HandwritingFallbackReason.MODEL_RUNTIME_FAILURE
                        }
                    }
                }
                val result = rawResult
                val visualEvidence = runCatching {
                    visualEvidenceExtractor.extract(bitmap, result.lines)
                }.getOrDefault(emptyList())
                val contextResult = contextAwareEngine.process(
                    result.lines.mapIndexed { index, line ->
                        RecognitionLineInput(
                            text = line.text,
                            left = line.left,
                            top = line.top,
                            right = line.right,
                            bottom = line.bottom,
                            confidence = line.confidence,
                            visualEvidence = visualEvidence.getOrNull(index),
                        )
                    },
                )
                val machineText = contextResult.rawText.trim()
                val contextualText = contextResult.contextualText.trim()
                val existing = dao.getOcr(documentId, candidateKey)
                val preservedCorrection = if (
                    existing != null && existing.machineText == machineText
                ) {
                    existing.correctedText
                } else {
                    null
                }
                val confidences = result.lines.mapNotNull { it.confidence }
                val meanConfidence = if (confidences.isEmpty()) {
                    null
                } else {
                    confidences.average().toFloat()
                }
                dao.upsertOcr(
                    OcrResultEntity(
                        documentId = documentId,
                        candidateKey = candidateKey,
                        engine = result.engineVersion,
                        machineText = machineText,
                        correctedText = preservedCorrection,
                        linesJson = OcrCodec.encode(result.lines),
                        lineCount = result.lines.size,
                        meanConfidence = meanConfidence,
                        imageWidth = result.imageWidth,
                        imageHeight = result.imageHeight,
                        createdAt = System.currentTimeMillis(),
                        contextualText = contextualText,
                        correctionsJson = ContextCorrectionCodec.encode(contextResult.tokens),
                    ),
                )
                Result.success(
                    RecognitionOutcome(
                        engineVersion = result.engineVersion,
                        usedHandwriting = usedHandwriting,
                        fallbackReason = fallbackReason,
                    ),
                )
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun detectCandidateLines(
        documentId: String,
        candidateKey: String,
    ): Result<TextDetectionResult> = withContext(Dispatchers.IO) {
        try {
            val row = dao.getDocument(documentId)
                ?: throw IOException("Document not found")
            val sourceFile = if (candidateKey == ORIGINAL_SELECTION) {
                File(filesDir, row.document.originalRelativePath)
            } else {
                row.versions.firstOrNull { it.id == candidateKey }
                    ?.let { File(filesDir, it.relativePath) }
                    ?: throw IOException("Candidate image not found")
            }
            if (!sourceFile.exists()) throw IOException("Candidate image missing")
            val bitmap = BitmapDecoder.decodeOriented(sourceFile, OCR_MAX_DIMENSION)
                ?: throw IOException("Could not decode candidate image")
            try {
                Result.success(lineDetector.detect(bitmap))
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun saveOcrCorrection(
        documentId: String,
        candidateKey: String,
        correctedText: String?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val existing = dao.getOcr(documentId, candidateKey)
                ?: throw IOException("No recognition result to correct")
            val normalized = correctedText?.trim()?.takeIf { it.isNotEmpty() }
            dao.updateOcrCorrection(documentId, candidateKey, normalized)
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun exportTextForSharing(
        document: DocumentRecord,
        text: String,
    ): Result<ShareableImage> = withContext(Dispatchers.IO) {
        try {
            val exportsDir = File(appContext.cacheDir, EXPORTS_DIR).apply { mkdirs() }
            val exportFile = File(exportsDir, "${document.id}_transcription.txt")
            exportFile.writeText(text, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                exportFile,
            )
            Result.success(ShareableImage(uri, "text/plain"))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    fun restorationModelManifest(): RestorationModelManifest = modelManager.manifest

    fun restorationModelAvailability(): ModelAvailability = modelManager.availability()

    suspend fun downloadRestorationModel(
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<Unit> = modelManager.download(onProgress)

    fun removeRestorationModel() {
        modelManager.remove()
    }

    fun handwritingModelManifest(): TrOcrModelManifest = handwritingModelManager.manifest

    fun handwritingModelAvailability(): ModelAvailability = handwritingModelManager.availability()

    suspend fun downloadHandwritingModel(
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<Unit> = handwritingModelManager.download(onProgress)

    fun removeHandwritingModel() {
        handwritingEngine.close()
        handwritingModelManager.remove()
    }

    fun observeAdvancedResults(documentId: String): Flow<List<AdvancedResultRecord>> =
        dao.observeAdvanced(documentId).map { rows -> rows.map { it.toDomain() } }

    suspend fun runAdvancedEnhancement(
        documentId: String,
        baseVariant: RecoveryVariant,
    ): Result<String> = withContext(Dispatchers.IO) {
        var sourceBitmap: Bitmap? = null
        try {
            val row = dao.getDocument(documentId)
                ?: throw IOException("Document not found")
            val originalFile = File(filesDir, row.document.originalRelativePath)
            val decoded = BitmapDecoder.decodeOriented(originalFile, ADVANCED_MAX_DIMENSION)
                ?: throw IOException("Could not decode source image")
            sourceBitmap = decoded
            val tuning = row.diagnosis.firstOrNull()?.toDomain()?.tuning
                ?: RecoveryTuning.Default
            val modelReady = modelManager.availability() == ModelAvailability.READY

            val outcome = try {
                if (modelReady) {
                    advancedEngine.restoreWithModel(
                        source = decoded,
                        modelFile = modelManager.modelFile(),
                        baseVariant = baseVariant,
                        tuning = tuning,
                    )
                } else {
                    advancedEngine.restoreClassical(decoded, baseVariant, tuning)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                advancedEngine.faithfulFallback(
                    source = decoded,
                    baseVariant = baseVariant,
                    tuning = tuning,
                    reason = if (modelReady) {
                        AdvancedFallbackReason.MODEL_RUNTIME_FAILURE
                    } else {
                        AdvancedFallbackReason.MODEL_NOT_INSTALLED
                    },
                )
            }

            try {
                val resultId = UUID.randomUUID().toString()
                val derivedDir = File(File(libraryRoot, documentId), DERIVED_DIR).apply { mkdirs() }
                val outputFile = File(derivedDir, "advanced-${resultId.take(8)}.jpg")
                FileOutputStream(outputFile).use { output ->
                    if (!outcome.bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                        throw IOException("Could not write advanced result")
                    }
                }
                val usesModel = outcome.kind == AdvancedResultKind.MODEL_ENHANCED
                val metrics = outcome.artifact.metrics
                val entity = AdvancedResultEntity(
                    id = resultId,
                    documentId = documentId,
                    baseVariant = outcome.baseVariant.name,
                    kind = outcome.kind.name,
                    relativePath = outputFile.relativeTo(filesDir).path,
                    width = outcome.bitmap.width,
                    height = outcome.bitmap.height,
                    modelId = if (usesModel) modelManager.manifest.id else null,
                    modelVersion = if (usesModel) modelManager.manifest.version else null,
                    artifactFinding = outcome.artifact.finding.name,
                    strokeRetention = null,
                    fallbackReason = outcome.fallbackReason.takeIf {
                        it != AdvancedFallbackReason.NONE
                    }?.name,
                    createdAt = System.currentTimeMillis(),
                    strokePreservation = metrics?.strokePreservation,
                    strokePrecision = metrics?.strokePrecision,
                    inkAreaRatio = metrics?.inkAreaRatio,
                    backgroundTextureChange = metrics?.backgroundTextureChange,
                    paperLumaStdChange = metrics?.paperLumaStdChange,
                )
                dao.insertAdvanced(entity)
                Result.success(resultId)
            } finally {
                if (!outcome.bitmap.isRecycled) outcome.bitmap.recycle()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Result.failure(IllegalStateException("Advanced restoration failed", error))
        } finally {
            sourceBitmap?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    suspend fun exportAdvancedForSharing(
        document: DocumentRecord,
        result: AdvancedResultRecord,
    ): Result<ShareableImage> = withContext(Dispatchers.IO) {
        try {
            if (!result.file.exists()) throw IOException("Advanced result file is missing")
            val exportsDir = File(appContext.cacheDir, EXPORTS_DIR).apply { mkdirs() }
            val exportFile = File(
                exportsDir,
                "${document.id}_advanced_${result.id.take(8)}.jpg",
            )
            result.file.copyTo(exportFile, overwrite = true)
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                exportFile,
            )
            Result.success(ShareableImage(uri, "image/jpeg"))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun importFromUri(uri: Uri): Result<ImportOutcome> = withContext(Dispatchers.IO) {
        try {
            val title = resolveTitle(uri)
            val input = appContext.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(
                    ImportException(ImportFailure.UNSUPPORTED_FORMAT),
                )
            input.use { stream ->
                importStream(stream, title, DocumentSource.IMPORT)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: ImportException) {
            Result.failure(error)
        } catch (error: Exception) {
            Result.failure(ImportException(ImportFailure.UNKNOWN, error))
        }
    }

    suspend fun importFile(file: File, source: DocumentSource): Result<ImportOutcome> =
        withContext(Dispatchers.IO) {
            if (!file.exists()) {
                return@withContext Result.failure(
                    ImportException(ImportFailure.CORRUPT_IMAGE),
                )
            }
            try {
                val title = if (source == DocumentSource.CAMERA) {
                    appContext.getString(R.string.captured_document_title)
                } else {
                    titleFromName(file.name, appContext.getString(R.string.default_document_title))
                }
                file.inputStream().use { stream ->
                    importStream(stream, title, source)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: ImportException) {
                Result.failure(error)
            } catch (error: Exception) {
                Result.failure(ImportException(ImportFailure.UNKNOWN, error))
            }
        }

    suspend fun importPdf(uri: Uri): Result<PdfImportOutcome> = withContext(Dispatchers.IO) {
        val batchId = UUID.randomUUID().toString()
        val tempPdf = File(appContext.cacheDir, "pdf-import-$batchId.pdf")
        try {
            val displayName = resolveDisplayName(uri)
            val baseTitle = titleFromName(
                displayName,
                appContext.getString(R.string.pdf_default_title),
            )
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw ImportException(ImportFailure.UNSUPPORTED_FORMAT)
            input.use { source ->
                tempPdf.outputStream().use { destination -> source.copyTo(destination) }
            }

            val descriptor = ParcelFileDescriptor.open(
                tempPdf,
                ParcelFileDescriptor.MODE_READ_ONLY,
            )
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (error: Exception) {
                runCatching { descriptor.close() }
                throw ImportException(ImportFailure.CORRUPT_IMAGE, error)
            }

            val documentIds = ArrayList<String>()
            try {
                val pageCount = renderer.pageCount
                if (pageCount <= 0) throw ImportException(ImportFailure.CORRUPT_IMAGE)

                for (index in 0 until pageCount) {
                    val page = renderer.openPage(index)
                    val pageFile = File(appContext.cacheDir, "pdf-$batchId-$index.png")
                    try {
                        val pageWidth = page.width
                        val pageHeight = page.height
                        if (pageWidth <= 0 || pageHeight <= 0) {
                            throw ImportException(ImportFailure.CORRUPT_IMAGE)
                        }
                        val longest = maxOf(pageWidth, pageHeight).toFloat()
                        val scale = (PDF_TARGET_MAX_DIMENSION.toFloat() / longest)
                            .coerceAtMost(3f)
                        val targetWidth = (pageWidth * scale).roundToInt().coerceAtLeast(1)
                        val targetHeight = (pageHeight * scale).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(
                            targetWidth,
                            targetHeight,
                            Bitmap.Config.ARGB_8888,
                        )
                        try {
                            bitmap.eraseColor(Color.WHITE)
                            val matrix = Matrix().apply { postScale(scale, scale) }
                            page.render(
                                bitmap,
                                null,
                                matrix,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                            )
                            pageFile.outputStream().use { output ->
                                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                                    throw IOException("Could not write rendered PDF page")
                                }
                            }
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    } finally {
                        page.close()
                    }

                    val title = appContext.getString(
                        R.string.pdf_page_title,
                        baseTitle,
                        index + 1,
                    )
                    val outcome = try {
                        pageFile.inputStream().use { stream ->
                            importStream(
                                input = stream,
                                title = title,
                                source = DocumentSource.PDF,
                                batchId = batchId,
                                pageIndex = index,
                            )
                        }
                    } finally {
                        pageFile.delete()
                    }
                    documentIds.add(outcome.getOrThrow().documentId)
                }
            } finally {
                runCatching { renderer.close() }
                runCatching { descriptor.close() }
            }

            if (documentIds.isEmpty()) throw ImportException(ImportFailure.UNKNOWN)
            tempPdf.delete()
            Result.success(PdfImportOutcome(batchId, documentIds))
        } catch (error: CancellationException) {
            withContext(NonCancellable) { cleanupBatch(batchId) }
            tempPdf.delete()
            throw error
        } catch (error: ImportException) {
            cleanupBatch(batchId)
            tempPdf.delete()
            Result.failure(error)
        } catch (error: Exception) {
            cleanupBatch(batchId)
            tempPdf.delete()
            Result.failure(ImportException(ImportFailure.UNKNOWN, error))
        }
    }

    suspend fun applyPageCorrection(
        documentId: String,
        rotationQuarterTurns: Int,
        crop: PageCrop,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val row = dao.getDocument(documentId)
                ?: throw IOException("Document not found")
            if (row.versions.isNotEmpty()) {
                throw IllegalStateException("A recovered page cannot be re-prepared")
            }
            val document = row.document
            if (document.source != DocumentSource.PDF.name) {
                throw IllegalStateException("Only PDF pages can be rotated or cropped here")
            }

            val originalFile = File(filesDir, document.originalRelativePath)
            val decoded = BitmapDecoder.decodeOriented(originalFile, PAGE_CORRECTION_MAX_DIMENSION)
                ?: throw IOException("Could not decode PDF page")
            var working = decoded
            try {
                val turns = ((rotationQuarterTurns % 4) + 4) % 4
                if (turns != 0) {
                    val matrix = Matrix().apply { postRotate(90f * turns) }
                    val rotated = Bitmap.createBitmap(
                        decoded,
                        0,
                        0,
                        decoded.width,
                        decoded.height,
                        matrix,
                        true,
                    )
                    if (rotated !== decoded) decoded.recycle()
                    working = rotated
                }

                val cleanCrop = crop.sanitized()
                val left = (cleanCrop.trimLeft * working.width).roundToInt()
                    .coerceIn(0, working.width - 1)
                val top = (cleanCrop.trimTop * working.height).roundToInt()
                    .coerceIn(0, working.height - 1)
                val right = (working.width * (1f - cleanCrop.trimRight)).roundToInt()
                    .coerceIn(left + 1, working.width)
                val bottom = (working.height * (1f - cleanCrop.trimBottom)).roundToInt()
                    .coerceIn(top + 1, working.height)

                if (left != 0 || top != 0 || right != working.width || bottom != working.height) {
                    val cropped = Bitmap.createBitmap(
                        working,
                        left,
                        top,
                        right - left,
                        bottom - top,
                    )
                    if (cropped !== working) working.recycle()
                    working = cropped
                }

                val width = working.width
                val height = working.height
                val tempFile = File(originalFile.parentFile, "original-corrected.png")
                try {
                    FileOutputStream(tempFile).use { output ->
                        if (!working.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                            throw IOException("Could not write corrected PDF page")
                        }
                    }
                    if (originalFile.exists() && !originalFile.delete()) {
                        throw IOException("Could not replace PDF page")
                    }
                    if (!tempFile.renameTo(originalFile)) {
                        tempFile.copyTo(originalFile, overwrite = true)
                        tempFile.delete()
                    }
                } catch (error: Exception) {
                    tempFile.delete()
                    throw error
                }

                dao.updateDocumentGeometry(
                    id = documentId,
                    width = width,
                    height = height,
                    byteSize = originalFile.length(),
                )
                val diagnosis = diagnoseFile(documentId, originalFile)
                if (diagnosis != null) dao.upsertDiagnosis(diagnosis)
                Result.success(Unit)
            } finally {
                if (!working.isRecycled) working.recycle()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun exportPagesAsPdf(
        batchId: String,
        pageIds: List<String>,
        batchTitle: String,
    ): Result<ShareableImage> = withContext(Dispatchers.IO) {
        var pdf: PdfDocument? = null
        try {
            val selected = pageIds.toSet()
            val pages = dao.getBatch(batchId)
                .map { it.toRecord() }
                .filter { it.id in selected }
                .sortedBy { it.pageIndex }
            if (pages.isEmpty()) throw IOException("No pages selected")

            val document = PdfDocument()
            pdf = document
            pages.forEachIndexed { index, pageRecord ->
                val sourceFile = pageRecord.versions
                    .firstOrNull { it.variant == RecoveryVariant.INK_ENHANCED }
                    ?.file
                    ?: pageRecord.versions.firstOrNull()?.file
                    ?: pageRecord.originalFile
                val bitmap = BitmapDecoder.decodeOriented(sourceFile, PDF_EXPORT_MAX_DIMENSION)
                    ?: throw IOException("Could not decode page for PDF export")
                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(
                        bitmap.width,
                        bitmap.height,
                        index,
                    ).create()
                    val page = document.startPage(pageInfo)
                    try {
                        page.canvas.drawColor(Color.WHITE)
                        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    } finally {
                        document.finishPage(page)
                    }
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }

            val exportsDir = File(appContext.cacheDir, EXPORTS_DIR).apply { mkdirs() }
            val safeName = titleFromName(batchTitle, appContext.getString(R.string.pdf_default_title))
                .replace(Regex("[^A-Za-z0-9 _-]"), "")
                .trim()
                .replace(' ', '_')
                .ifBlank { "INKREST" }
                .take(40)
            val exportFile = File(
                exportsDir,
                "${safeName}_${pages.size}_pages.pdf",
            )
            FileOutputStream(exportFile).use { output -> document.writeTo(output) }
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                exportFile,
            )
            Result.success(ShareableImage(uri, "application/pdf"))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            runCatching { pdf?.close() }
        }
    }

    suspend fun recoverDocument(
        documentId: String,
        useDiagnosisProfile: Boolean = true,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val row = dao.getDocument(documentId)
                ?: return@withContext Result.failure(IllegalStateException("Document not found"))
            if (row.versions.isNotEmpty()) {
                return@withContext Result.success(Unit)
            }

            val diagnosis = row.diagnosis.firstOrNull()?.toDomain()
            val tuning = if (useDiagnosisProfile && diagnosis != null) {
                diagnosis.tuning
            } else {
                RecoveryTuning.Default
            }
            val originalFile = File(filesDir, row.document.originalRelativePath)
            val sourceBitmap = BitmapDecoder.decodeOriented(originalFile, WORKING_MAX_DIMENSION)
                ?: throw IOException("Could not decode source image")
            val recovered = try {
                pipeline.recover(sourceBitmap, tuning)
            } finally {
                sourceBitmap.recycle()
            }
            saveRecoveredVersions(
                documentId = row.document.id,
                recovered = recovered,
                configuration = RecoveryConfiguration(
                    controls = RecoveryControls.Default,
                    tuning = tuning,
                ),
            )
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun previewEditedVariant(
        documentId: String,
        variant: RecoveryVariant,
        controls: RecoveryControls,
        tuning: RecoveryTuning,
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val document = dao.getDocument(documentId)?.document
                ?: throw IOException("Document not found")
            val bitmap = renderVariant(document, variant, controls, tuning)
            try {
                val previewsDir = File(appContext.cacheDir, PREVIEW_DIR).apply { mkdirs() }
                val prefix = "${documentId}_${variant.fileStem}_"
                previewsDir.listFiles()
                    ?.filter { it.name.startsWith(prefix) }
                    ?.forEach { it.delete() }
                val outputFile = File(previewsDir, "$prefix${UUID.randomUUID().toString().take(8)}.jpg")
                FileOutputStream(outputFile).use { output ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) {
                        throw IOException("Could not write preview image")
                    }
                }
                Result.success(outputFile)
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun saveEditedVersion(
        documentId: String,
        variant: RecoveryVariant,
        controls: RecoveryControls,
        tuning: RecoveryTuning,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val document = dao.getDocument(documentId)?.document
                ?: throw IOException("Document not found")
            val cleanControls = controls.sanitized()
            val bitmap = renderVariant(document, variant, cleanControls, tuning)
            val versionId = UUID.randomUUID().toString()
            val derivedDir = File(File(libraryRoot, documentId), DERIVED_DIR).apply { mkdirs() }
            val outputFile = File(
                derivedDir,
                "${variant.fileStem}-${versionId.take(8)}.jpg",
            )
            try {
                FileOutputStream(outputFile).use { output ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                        throw IOException("Could not write recovered image")
                    }
                }
                val configuration = RecoveryConfiguration(cleanControls, tuning)
                val entity = RecoveryVersionEntity(
                    id = versionId,
                    documentId = documentId,
                    variant = variant.name,
                    relativePath = outputFile.relativeTo(filesDir).path,
                    width = bitmap.width,
                    height = bitmap.height,
                    createdAt = System.currentTimeMillis(),
                    config = RecoveryConfigurationCodec.encode(configuration),
                )
                dao.insertVersions(listOf(entity))
                Result.success(versionId)
            } catch (error: Exception) {
                outputFile.delete()
                throw error
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun exportEditedForSharing(
        documentId: String,
        variant: RecoveryVariant,
        controls: RecoveryControls,
        tuning: RecoveryTuning,
    ): Result<ShareableImage> = withContext(Dispatchers.IO) {
        try {
            val document = dao.getDocument(documentId)?.document
                ?: throw IOException("Document not found")
            val bitmap = renderVariant(document, variant, controls, tuning)
            try {
                val exportsDir = File(appContext.cacheDir, EXPORTS_DIR).apply { mkdirs() }
                val exportFile = File(
                    exportsDir,
                    "${documentId}_draft_${variant.fileStem}_${System.currentTimeMillis()}.jpg",
                )
                FileOutputStream(exportFile).use { output ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                        throw IOException("Could not write export image")
                    }
                }
                val uri = FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    exportFile,
                )
                Result.success(ShareableImage(uri, "image/jpeg"))
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun buildValidationSheet(documentId: String): Result<ShareableImage> =
        withContext(Dispatchers.IO) {
            var originalBitmap: Bitmap? = null
            var backgroundBitmap: Bitmap? = null
            var recovered: Map<RecoveryVariant, Bitmap>? = null
            var advancedBitmap: Bitmap? = null
            try {
                val row = dao.getDocument(documentId)
                    ?: throw IOException("Document not found")
                val tuning = row.diagnosis.firstOrNull()?.toDomain()?.tuning
                    ?: RecoveryTuning.Default
                val originalFile = File(filesDir, row.document.originalRelativePath)
                val original = BitmapDecoder.decodeOriented(originalFile, WORKING_MAX_DIMENSION)
                    ?: throw IOException("Could not decode source image")
                originalBitmap = original
                val background = pipeline.backgroundCorrected(original)
                backgroundBitmap = background
                val variants = pipeline.recover(original, tuning)
                recovered = variants

                val latestAdvanced = runCatching {
                    dao.observeAdvanced(documentId).first().firstOrNull()
                }.getOrNull()
                val advanced = latestAdvanced?.let { entity ->
                    val file = File(filesDir, entity.relativePath)
                    if (file.exists()) {
                        BitmapDecoder.decodeOriented(file, WORKING_MAX_DIMENSION)
                    } else {
                        null
                    }
                }
                advancedBitmap = advanced

                val validationDir = File(
                    File(libraryRoot, documentId),
                    "validation/${System.currentTimeMillis()}",
                ).apply { mkdirs() }
                savePng(original, File(validationDir, "00_original.png"))
                savePng(background, File(validationDir, "01_background_corrected.png"))
                val natural = variants[RecoveryVariant.NATURAL]
                val ink = variants[RecoveryVariant.INK_ENHANCED]
                val pencil = variants[RecoveryVariant.PENCIL_ENHANCED]
                natural?.let { savePng(it, File(validationDir, "02_natural.png")) }
                ink?.let { savePng(it, File(validationDir, "03_ink_enhanced.png")) }
                pencil?.let { savePng(it, File(validationDir, "04_pencil_enhanced.png")) }
                advanced?.let { savePng(it, File(validationDir, "05_advanced_neural.png")) }

                val tiles = ArrayList<ValidationTile>()
                tiles.add(
                    ValidationTile(
                        label = "Original",
                        bitmap = original,
                        detailLine = "Source image · ${original.width} × ${original.height} px",
                    ),
                )
                tiles.add(
                    ValidationTile(
                        label = "Background corrected (shared stage)",
                        bitmap = background,
                        detailLine = qualityDetail("vs original", original, background),
                    ),
                )
                natural?.let {
                    tiles.add(
                        ValidationTile(
                            label = "Natural (faithful recovery)",
                            bitmap = it,
                            detailLine = qualityDetail("vs background-corrected", background, it),
                        ),
                    )
                }
                ink?.let {
                    tiles.add(
                        ValidationTile(
                            label = "Ink Enhanced",
                            bitmap = it,
                            detailLine = qualityDetail("vs background-corrected", background, it),
                        ),
                    )
                }
                pencil?.let {
                    tiles.add(
                        ValidationTile(
                            label = "Pencil Enhanced",
                            bitmap = it,
                            detailLine = qualityDetail("vs background-corrected", background, it),
                        ),
                    )
                }
                advanced?.let {
                    tiles.add(
                        ValidationTile(
                            label = "Advanced neural (latest saved result)",
                            bitmap = it,
                            detailLine = qualityDetail("vs background-corrected", background, it),
                        ),
                    )
                }

                val report = buildString {
                    appendLine("INKREST validation bundle")
                    appendLine("document: ${row.document.title}")
                    appendLine("date: ${System.currentTimeMillis()}")
                    appendLine("working size: ${original.width} x ${original.height}")
                    appendLine("note: image metrics are descriptive, not proof of readability; review the saved PNGs and run OCR benchmarks on verified transcripts.")
                    tiles.forEach { tile ->
                        appendLine()
                        appendLine(tile.label)
                        tile.detailLine?.let { appendLine(it) }
                    }
                }
                File(validationDir, "metrics.txt").writeText(report, Charsets.UTF_8)

                val sheet = ValidationSheetComposer().compose(tiles)
                try {
                    val exportsDir = File(appContext.cacheDir, EXPORTS_DIR).apply { mkdirs() }
                    val exportFile = File(exportsDir, "${documentId}_validation_sheet.jpg")
                    FileOutputStream(exportFile).use { output ->
                        if (!sheet.compress(Bitmap.CompressFormat.JPEG, 92, output)) {
                            throw IOException("Could not write validation sheet")
                        }
                    }
                    val uri = FileProvider.getUriForFile(
                        appContext,
                        "${appContext.packageName}.fileprovider",
                        exportFile,
                    )
                    Result.success(ShareableImage(uri, "image/jpeg"))
                } finally {
                    if (!sheet.isRecycled) sheet.recycle()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            } finally {
                originalBitmap?.takeIf { !it.isRecycled }?.recycle()
                backgroundBitmap?.takeIf { !it.isRecycled }?.recycle()
                advancedBitmap?.takeIf { !it.isRecycled }?.recycle()
                recovered?.values?.forEach { bitmap ->
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
        }

    private fun savePng(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw IOException("Could not write validation image")
            }
        }
    }

    private fun qualityDetail(
        relativeTo: String,
        reference: Bitmap,
        candidate: Bitmap,
    ): String {
        val referenceSmall = Bitmap.createScaledBitmap(reference, VALIDATION_EVAL_SIZE, VALIDATION_EVAL_SIZE, true)
        val candidateSmall = Bitmap.createScaledBitmap(candidate, VALIDATION_EVAL_SIZE, VALIDATION_EVAL_SIZE, true)
        try {
            val referencePixels = IntArray(VALIDATION_EVAL_SIZE * VALIDATION_EVAL_SIZE)
            val candidatePixels = IntArray(VALIDATION_EVAL_SIZE * VALIDATION_EVAL_SIZE)
            referenceSmall.getPixels(
                referencePixels,
                0,
                VALIDATION_EVAL_SIZE,
                0,
                0,
                VALIDATION_EVAL_SIZE,
                VALIDATION_EVAL_SIZE,
            )
            candidateSmall.getPixels(
                candidatePixels,
                0,
                VALIDATION_EVAL_SIZE,
                0,
                0,
                VALIDATION_EVAL_SIZE,
                VALIDATION_EVAL_SIZE,
            )
            val metrics = RecoveryQualityEvaluator.evaluate(referencePixels, candidatePixels)
            val preserve = (metrics.strokePreservation.coerceIn(0f, 1f) * 100f).roundToInt()
            val precision = (metrics.strokePrecision.coerceIn(0f, 1f) * 100f).roundToInt()
            val area = (metrics.inkAreaRatio.coerceIn(0f, 3f) * 100f).roundToInt()
            return "$relativeTo · preserve $preserve% · precision $precision% · " +
                "ink area $area% · texture ${signedPercent(metrics.backgroundTextureChange)} · " +
                "paper tone ${signedPercent(metrics.paperLumaStdChange)}"
        } finally {
            if (referenceSmall !== reference) referenceSmall.recycle()
            if (candidateSmall !== candidate) candidateSmall.recycle()
        }
    }

    private fun signedPercent(change: Float): String {
        val percent = (change * 100f).roundToInt()
        return if (percent > 0) "+$percent%" else "$percent%"
    }

    suspend fun exportForSharing(
        document: DocumentRecord,
        selectionKey: String,
    ): Result<ShareableImage> = withContext(Dispatchers.IO) {
        try {
            val version = if (selectionKey == ORIGINAL_SELECTION) {
                null
            } else {
                document.versions.firstOrNull { it.id == selectionKey }
            }
            val sourceFile = version?.file ?: document.originalFile
            if (!sourceFile.exists()) throw IOException("Missing source image")

            val mimeType = if (version != null) "image/jpeg" else document.mimeType
            val extension = if (version != null) {
                "jpg"
            } else {
                sourceFile.extension.ifBlank { "jpg" }
            }
            val exportsDir = File(appContext.cacheDir, EXPORTS_DIR).apply { mkdirs() }
            val exportFile = File(
                exportsDir,
                "${document.id}_$selectionKey.$extension",
            )
            sourceFile.copyTo(exportFile, overwrite = true)
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                exportFile,
            )
            Result.success(ShareableImage(uri, mimeType))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private suspend fun importStream(
        input: InputStream,
        title: String,
        source: DocumentSource,
        batchId: String? = null,
        pageIndex: Int = -1,
    ): Result<ImportOutcome> {
        val documentId = UUID.randomUUID().toString()
        val documentDir = File(libraryRoot, documentId)
        var documentInserted = false

        try {
            if (!documentDir.mkdirs() && !documentDir.isDirectory) {
                throw IOException("Could not create document directory")
            }

            val header = ByteArray(ImageFormatDetector.HEADER_SIZE)
            val headerRead = readHeader(input, header)
            val format = ImageFormatDetector.detect(header, headerRead)
                ?: throw ImportException(ImportFailure.UNSUPPORTED_FORMAT)

            val originalFile = File(documentDir, "original.${format.extension}")
            try {
                originalFile.outputStream().use { output ->
                    output.write(header, 0, headerRead)
                    input.copyTo(output)
                }
            } catch (error: IOException) {
                throw ImportException(ImportFailure.CORRUPT_IMAGE, error)
            }

            val dimensions = BitmapDecoder.orientedDimensions(originalFile)
                ?: throw ImportException(ImportFailure.CORRUPT_IMAGE)

            val document = DocumentEntity(
                id = documentId,
                title = title,
                originalRelativePath = originalFile.relativeTo(filesDir).path,
                mimeType = format.mimeType,
                width = dimensions.first,
                height = dimensions.second,
                byteSize = originalFile.length(),
                importedAt = System.currentTimeMillis(),
                source = source.name,
                batchId = batchId,
                pageIndex = pageIndex,
            )
            dao.insertDocument(document)
            documentInserted = true

            try {
                val diagnosis = diagnoseFile(documentId, originalFile)
                if (diagnosis != null) dao.upsertDiagnosis(diagnosis)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The original remains usable even if diagnosis could not run.
            }

            return Result.success(ImportOutcome(documentId))
        } catch (error: CancellationException) {
            if (!documentInserted) documentDir.deleteRecursively()
            throw error
        } catch (error: ImportException) {
            if (!documentInserted) documentDir.deleteRecursively()
            return Result.failure(error)
        } catch (error: IOException) {
            if (!documentInserted) documentDir.deleteRecursively()
            return Result.failure(ImportException(ImportFailure.CORRUPT_IMAGE, error))
        } catch (error: Exception) {
            if (!documentInserted) documentDir.deleteRecursively()
            return Result.failure(ImportException(ImportFailure.UNKNOWN, error))
        }
    }

    private fun diagnoseFile(documentId: String, originalFile: File): DiagnosisEntity? {
        val bitmap = BitmapDecoder.decodeOriented(originalFile, DIAGNOSIS_MAX_DIMENSION)
            ?: return null
        return try {
            val diagnosis = diagnosisEngine.diagnose(bitmap)
            DiagnosisEntity(
                documentId = documentId,
                conditions = DiagnosisCodec.encodeConditions(diagnosis.conditions),
                recommendedVariant = diagnosis.recommendedVariant.name,
                reliability = diagnosis.reliability.name,
                createdAt = diagnosis.createdAt,
            )
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private suspend fun saveRecoveredVersions(
        documentId: String,
        recovered: Map<RecoveryVariant, Bitmap>,
        configuration: RecoveryConfiguration,
    ) {
        val derivedDir = File(File(libraryRoot, documentId), DERIVED_DIR).apply { mkdirs() }
        var versionsInserted = false
        val encodedConfiguration = RecoveryConfigurationCodec.encode(configuration)
        try {
            val timestamp = System.currentTimeMillis()
            val entities = ArrayList<RecoveryVersionEntity>(recovered.size)

            recovered.entries.forEachIndexed { index, (variant, bitmap) ->
                val versionId = UUID.randomUUID().toString()
                val outputFile = File(
                    derivedDir,
                    "${variant.fileStem}-${versionId.take(8)}.jpg",
                )
                FileOutputStream(outputFile).use { output ->
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                        throw IOException("Could not write recovered image")
                    }
                }
                entities.add(
                    RecoveryVersionEntity(
                        id = versionId,
                        documentId = documentId,
                        variant = variant.name,
                        relativePath = outputFile.relativeTo(filesDir).path,
                        width = bitmap.width,
                        height = bitmap.height,
                        createdAt = timestamp + index,
                        config = encodedConfiguration,
                    ),
                )
            }
            dao.insertVersions(entities)
            versionsInserted = true
        } finally {
            recovered.values.forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            if (!versionsInserted) derivedDir.deleteRecursively()
        }
    }

    private fun DocumentWithVersions.toRecord(): DocumentRecord = DocumentRecord(
        id = document.id,
        title = document.title,
        originalFile = File(filesDir, document.originalRelativePath),
        mimeType = document.mimeType,
        width = document.width,
        height = document.height,
        byteSize = document.byteSize,
        importedAt = document.importedAt,
        source = runCatching { DocumentSource.valueOf(document.source) }
            .getOrDefault(DocumentSource.IMPORT),
        versions = versions.mapNotNull { version ->
            RecoveryVariant.fromStored(version.variant)?.let { variant ->
                RecoveryVersionRecord(
                    id = version.id,
                    documentId = version.documentId,
                    variant = variant,
                    file = File(filesDir, version.relativePath),
                    width = version.width,
                    height = version.height,
                    createdAt = version.createdAt,
                    configuration = RecoveryConfigurationCodec.decode(version.config),
                )
            }
        }.sortedBy { it.createdAt },
        diagnosis = diagnosis.firstOrNull()?.toDomain(),
        batchId = document.batchId,
        pageIndex = document.pageIndex,
    )

    private suspend fun cleanupBatch(batchId: String) {
        val rows = runCatching { dao.getBatch(batchId) }.getOrDefault(emptyList())
        rows.forEach { row ->
            File(libraryRoot, row.document.id).deleteRecursively()
        }
        runCatching { dao.deleteBatch(batchId) }
    }

    private suspend fun renderVariant(
        document: DocumentEntity,
        variant: RecoveryVariant,
        controls: RecoveryControls,
        tuning: RecoveryTuning,
    ): Bitmap = withContext(Dispatchers.Default) {
        val originalFile = File(filesDir, document.originalRelativePath)
        val sourceBitmap = BitmapDecoder.decodeOriented(originalFile, WORKING_MAX_DIMENSION)
            ?: throw IOException("Could not decode source image")
        try {
            val effectiveTuning = controls.sanitized().applyTo(tuning)
            pipeline.recoverVariant(sourceBitmap, variant, effectiveTuning)
        } finally {
            sourceBitmap.recycle()
        }
    }

    private fun DiagnosisEntity.toDomain(): DocumentDiagnosis = DocumentDiagnosis(
        conditions = DiagnosisCodec.decodeConditions(conditions),
        recommendedVariant = RecoveryVariant.fromStored(recommendedVariant)
            ?: RecoveryVariant.NATURAL,
        reliability = DiagnosisReliability.fromStored(reliability)
            ?: DiagnosisReliability.LIMITED,
        createdAt = createdAt,
    )

    private fun OcrResultEntity.toDomain(): OcrResultRecord = OcrResultRecord(
        documentId = documentId,
        candidateKey = candidateKey,
        engine = engine,
        machineText = machineText,
        correctedText = correctedText,
        lines = OcrCodec.decode(linesJson),
        meanConfidence = meanConfidence,
        imageWidth = imageWidth,
        imageHeight = imageHeight,
        createdAt = createdAt,
        contextualText = contextualText,
        tokens = ContextCorrectionCodec.decode(correctionsJson),
    )

    private fun AdvancedResultEntity.toDomain(): AdvancedResultRecord = AdvancedResultRecord(
        id = id,
        documentId = documentId,
        baseVariant = RecoveryVariant.fromStored(baseVariant) ?: RecoveryVariant.INK_ENHANCED,
        kind = AdvancedResultKind.fromStored(kind) ?: AdvancedResultKind.FAITHFUL_FALLBACK,
        file = File(filesDir, relativePath),
        width = width,
        height = height,
        modelId = modelId,
        modelVersion = modelVersion,
        artifactFinding = ArtifactFinding.fromStored(artifactFinding),
        strokeRetention = strokeRetention,
        fallbackReason = AdvancedFallbackReason.fromStored(fallbackReason),
        createdAt = createdAt,
        strokePreservation = strokePreservation,
        strokePrecision = strokePrecision,
        inkAreaRatio = inkAreaRatio,
        backgroundTextureChange = backgroundTextureChange,
        paperLumaStdChange = paperLumaStdChange,
    )

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun resolveTitle(uri: Uri): String {
        val fallback = appContext.getString(R.string.default_document_title)
        return titleFromName(resolveDisplayName(uri), fallback)
    }

    private fun titleFromName(name: String?, fallback: String): String {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isEmpty()) return fallback
        val withoutExtension = trimmed.substringBeforeLast('.').trim()
        return (withoutExtension.ifBlank { trimmed }).take(80).ifBlank { fallback }
    }

    private fun readHeader(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private companion object {
        const val LIBRARY_DIR = "library"
        const val DERIVED_DIR = "derived"
        const val EXPORTS_DIR = "exports"
        const val PREVIEW_DIR = "edit_previews"
        const val RECENT_LIMIT = 30
        const val WORKING_MAX_DIMENSION = 1600
        const val DIAGNOSIS_MAX_DIMENSION = 1024
        const val PDF_TARGET_MAX_DIMENSION = 1600
        const val PDF_EXPORT_MAX_DIMENSION = 2000
        const val PAGE_CORRECTION_MAX_DIMENSION = 2048
        const val OCR_MAX_DIMENSION = 1600
        const val ADVANCED_MAX_DIMENSION = 1280
        const val VALIDATION_EVAL_SIZE = 256
        const val ESTIMATED_PAGE_BYTES = 8L * 1024L * 1024L
    }
}
