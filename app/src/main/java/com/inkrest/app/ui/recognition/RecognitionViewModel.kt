package com.inkrest.app.ui.recognition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.R
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.data.ShareableImage
import com.inkrest.app.data.model.ModelAvailability
import com.inkrest.app.data.model.TrOcrModelManifest
import com.inkrest.app.data.settings.SettingsRepository
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.ORIGINAL_SELECTION
import com.inkrest.app.domain.OcrResultRecord
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.engine.ocr.HandwritingFallbackReason
import com.inkrest.app.engine.ocr.RecognitionEngine
import com.inkrest.app.engine.ocr.TextDetectionResult
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OcrCandidate(
    val key: String,
    val variant: RecoveryVariant?,
    val file: File,
)

data class HandwritingModelUiState(
    val availability: ModelAvailability = ModelAvailability.NOT_INSTALLED,
    val manifest: TrOcrModelManifest? = null,
    val isDownloading: Boolean = false,
    val progressPercent: Int? = null,
)

data class RecognitionUiState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
    val candidates: List<OcrCandidate> = emptyList(),
    val selectedKey: String = ORIGINAL_SELECTION,
    val result: OcrResultRecord? = null,
    val allResults: List<OcrResultRecord> = emptyList(),
    val isRecognizing: Boolean = false,
    val isComparing: Boolean = false,
    val processingKey: String? = null,
    val isExporting: Boolean = false,
    val engine: RecognitionEngine = RecognitionEngine.PRINTED,
    val handwritingModel: HandwritingModelUiState = HandwritingModelUiState(),
    val detection: TextDetectionResult? = null,
    val isDetectingLines: Boolean = false,
)

sealed interface RecognitionEvent {
    data class ShareText(val image: ShareableImage, val documentTitle: String) : RecognitionEvent
    data class ShowMessage(val messageRes: Int) : RecognitionEvent
}

private data class OcrOperation(
    val isRecognizing: Boolean = false,
    val isComparing: Boolean = false,
    val processingKey: String? = null,
    val isExporting: Boolean = false,
)

private data class RecognitionDocumentState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
)

private data class RecognitionCoreState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
    val selectedKey: String = ORIGINAL_SELECTION,
    val result: OcrResultRecord? = null,
    val allResults: List<OcrResultRecord> = emptyList(),
)

private data class EngineUiState(
    val engine: RecognitionEngine = RecognitionEngine.PRINTED,
    val model: HandwritingModelUiState = HandwritingModelUiState(),
)

private data class DetectionUiState(
    val candidateKey: String? = null,
    val result: TextDetectionResult? = null,
    val isDetecting: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class RecognitionViewModel(
    private val documentId: String,
    private val repository: DocumentRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val selectedKey = MutableStateFlow(ORIGINAL_SELECTION)
    private val operation = MutableStateFlow(OcrOperation())
    private val detectionState = MutableStateFlow(DetectionUiState())
    private val engineState = MutableStateFlow(
        EngineUiState(
            model = HandwritingModelUiState(
                availability = runCatching { repository.handwritingModelAvailability() }
                    .getOrDefault(ModelAvailability.NOT_INSTALLED),
                manifest = runCatching { repository.handwritingModelManifest() }.getOrNull(),
            ),
        ),
    )

    private val documentFlow = repository.observeDocument(documentId)
        .map { document -> RecognitionDocumentState(loaded = true, document = document) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RecognitionDocumentState(),
        )

    private val selectedResultFlow = selectedKey.flatMapLatest { key ->
        repository.observeOcr(documentId, key)
    }

    private val coreFlow = combine(
        documentFlow,
        selectedKey,
        selectedResultFlow,
        repository.observeAllOcr(documentId),
    ) { documentState, key, result, allResults ->
        RecognitionCoreState(
            loaded = documentState.loaded,
            document = documentState.document,
            selectedKey = key,
            result = result,
            allResults = allResults,
        )
    }

    val uiState: StateFlow<RecognitionUiState> = combine(
        coreFlow,
        operation,
        engineState,
        detectionState,
    ) { core, op, engine, detection ->
        RecognitionUiState(
            loaded = core.loaded,
            document = core.document,
            candidates = buildCandidates(core.document),
            selectedKey = core.selectedKey,
            result = core.result,
            allResults = core.allResults,
            isRecognizing = op.isRecognizing,
            isComparing = op.isComparing,
            processingKey = op.processingKey,
            isExporting = op.isExporting,
            engine = engine.engine,
            handwritingModel = engine.model,
            detection = if (detection.candidateKey == core.selectedKey) {
                detection.result
            } else {
                null
            },
            isDetectingLines = detection.isDetecting,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RecognitionUiState(),
    )

    private val eventChannel = Channel<RecognitionEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            val settings = runCatching { settingsRepository.settings.first() }.getOrNull()
            if (settings?.handwritingRecognition == true) {
                val availability = runCatching { repository.handwritingModelAvailability() }
                    .getOrDefault(ModelAvailability.NOT_INSTALLED)
                if (availability == ModelAvailability.READY) {
                    engineState.update { it.copy(engine = RecognitionEngine.HANDWRITING) }
                }
            }
            val document = repository.observeDocument(documentId).filterNotNull().first()
            val candidates = buildCandidates(document)
            val recommended = document.diagnosis?.recommendedVariant
            val preferred = candidates.firstOrNull { it.variant == recommended }
                ?: candidates.firstOrNull { it.variant == RecoveryVariant.INK_ENHANCED }
                ?: candidates.getOrNull(1)
                ?: candidates.firstOrNull()
            if (preferred != null) {
                selectedKey.value = preferred.key
                val existing = repository.observeOcr(documentId, preferred.key).first()
                if (existing == null) {
                    operation.value = operation.value.copy(
                        isRecognizing = true,
                        processingKey = preferred.key,
                    )
                    val result = repository.recognizeCandidate(
                        documentId = document.id,
                        candidateKey = preferred.key,
                        engine = engineState.value.engine,
                    )
                    operation.value = operation.value.copy(
                        isRecognizing = false,
                        processingKey = null,
                    )
                    result.onSuccess { outcome ->
                        reportFallback(outcome.fallbackReason)
                    }.onFailure {
                        eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_failed))
                    }
                }
            }
        }
    }

    fun selectCandidate(key: String) {
        val op = operation.value
        if (op.isRecognizing || op.isComparing) return
        if (uiState.value.candidates.any { it.key == key }) {
            selectedKey.value = key
        }
    }

    fun selectEngine(engine: RecognitionEngine) {
        val op = operation.value
        if (op.isRecognizing || op.isComparing) return
        engineState.update { current ->
            if (current.engine == engine) current else current.copy(engine = engine)
        }
    }

    fun recognizeSelected() {
        val op = operation.value
        if (op.isRecognizing || op.isComparing) return
        val key = selectedKey.value
        val document = uiState.value.document ?: return

        viewModelScope.launch {
            val engine = engineState.value.engine
            operation.value = op.copy(isRecognizing = true, processingKey = key)
            val result = repository.recognizeCandidate(document.id, key, engine)
            operation.value = operation.value.copy(
                isRecognizing = false,
                processingKey = null,
            )
            result.onSuccess { outcome ->
                reportFallback(outcome.fallbackReason)
            }.onFailure {
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_failed))
            }
        }
    }

    fun compareAllVariants() {
        val op = operation.value
        if (op.isRecognizing || op.isComparing) return
        val document = uiState.value.document ?: return
        val candidates = buildCandidates(document)
        if (candidates.isEmpty()) return

        viewModelScope.launch {
            val engine = engineState.value.engine
            operation.value = op.copy(isRecognizing = true, isComparing = true)
            var failed = false
            var fallbackReason: HandwritingFallbackReason? = null
            for (candidate in candidates) {
                operation.value = operation.value.copy(processingKey = candidate.key)
                val result = repository.recognizeCandidate(document.id, candidate.key, engine)
                if (result.isFailure) {
                    failed = true
                } else if (fallbackReason == null) {
                    fallbackReason = result.getOrNull()?.fallbackReason
                }
            }
            operation.value = operation.value.copy(
                isRecognizing = false,
                isComparing = false,
                processingKey = null,
            )
            if (failed) {
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_compare_partial))
            } else {
                reportFallback(fallbackReason)
            }
        }
    }

    fun detectLines() {
        val key = selectedKey.value
        val document = uiState.value.document ?: return
        if (detectionState.value.isDetecting) return
        viewModelScope.launch {
            val kept = detectionState.value.result.takeIf { detectionState.value.candidateKey == key }
            detectionState.value = DetectionUiState(
                candidateKey = key,
                result = kept,
                isDetecting = true,
            )
            val result = repository.detectCandidateLines(document.id, key)
            result.onSuccess { detection ->
                detectionState.value = DetectionUiState(
                    candidateKey = key,
                    result = detection,
                    isDetecting = false,
                )
            }.onFailure {
                detectionState.value = detectionState.value.copy(isDetecting = false)
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_detect_lines_failed))
            }
        }
    }

    fun downloadHandwritingModel() {
        if (engineState.value.model.isDownloading) return
        downloadJob = viewModelScope.launch {
            updateModelState { it.copy(isDownloading = true, progressPercent = 0) }
            val result = repository.downloadHandwritingModel { downloaded, total ->
                val percent = if (total > 0L) {
                    ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                } else {
                    null
                }
                updateModelState { it.copy(progressPercent = percent) }
            }
            updateModelState {
                it.copy(
                    isDownloading = false,
                    progressPercent = null,
                    availability = runCatching { repository.handwritingModelAvailability() }
                        .getOrDefault(ModelAvailability.NOT_INSTALLED),
                )
            }
            result.onSuccess {
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_handwriting_download_complete))
            }.onFailure { error ->
                if (error !is CancellationException) {
                    eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_handwriting_download_failed))
                }
            }
        }
    }

    fun cancelHandwritingModelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        viewModelScope.launch {
            updateModelState {
                it.copy(
                    isDownloading = false,
                    progressPercent = null,
                    availability = runCatching { repository.handwritingModelAvailability() }
                        .getOrDefault(ModelAvailability.NOT_INSTALLED),
                )
            }
            eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_handwriting_download_cancelled))
        }
    }

    fun removeHandwritingModel() {
        val op = operation.value
        if (op.isRecognizing || op.isComparing || engineState.value.model.isDownloading) return
        viewModelScope.launch {
            runCatching { repository.removeHandwritingModel() }
            updateModelState {
                it.copy(
                    availability = runCatching { repository.handwritingModelAvailability() }
                        .getOrDefault(ModelAvailability.NOT_INSTALLED),
                    progressPercent = null,
                )
            }
            eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_handwriting_model_removed))
        }
    }

    fun saveCorrection(text: String) {
        val key = selectedKey.value
        viewModelScope.launch {
            val result = repository.saveOcrCorrection(documentId, key, text)
            result.onSuccess {
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_correction_saved))
            }.onFailure {
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_correction_failed))
            }
        }
    }

    fun exportText(text: String) {
        val document = uiState.value.document ?: return
        if (operation.value.isExporting) return
        viewModelScope.launch {
            operation.value = operation.value.copy(isExporting = true)
            val result = repository.exportTextForSharing(document, text)
            operation.value = operation.value.copy(isExporting = false)
            result.onSuccess { image ->
                eventChannel.send(RecognitionEvent.ShareText(image, document.title))
            }.onFailure {
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_export_failed))
            }
        }
    }

    private fun updateModelState(transform: (HandwritingModelUiState) -> HandwritingModelUiState) {
        engineState.update { current ->
            current.copy(model = transform(current.model))
        }
    }

    private suspend fun reportFallback(reason: HandwritingFallbackReason?) {
        when (reason) {
            HandwritingFallbackReason.MODEL_NOT_INSTALLED -> eventChannel.send(
                RecognitionEvent.ShowMessage(R.string.ocr_handwriting_fallback_not_installed),
            )
            HandwritingFallbackReason.MODEL_RUNTIME_FAILURE -> eventChannel.send(
                RecognitionEvent.ShowMessage(R.string.ocr_handwriting_fallback_failed),
            )
            null -> Unit
        }
    }

    private fun buildCandidates(document: DocumentRecord?): List<OcrCandidate> {
        if (document == null) return emptyList()
        val candidates = ArrayList<OcrCandidate>()
        candidates.add(
            OcrCandidate(
                key = ORIGINAL_SELECTION,
                variant = null,
                file = document.originalFile,
            ),
        )
        RecoveryVariant.entries.forEach { variant ->
            val latest = document.versions
                .filter { it.variant == variant }
                .maxByOrNull { it.createdAt }
            if (latest != null) {
                candidates.add(
                    OcrCandidate(
                        key = latest.id,
                        variant = variant,
                        file = latest.file,
                    ),
                )
            }
        }
        return candidates
    }

    companion object {
        fun factory(
            documentId: String,
            repository: DocumentRepository,
            settingsRepository: SettingsRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { RecognitionViewModel(documentId, repository, settingsRepository) }
        }
    }
}
