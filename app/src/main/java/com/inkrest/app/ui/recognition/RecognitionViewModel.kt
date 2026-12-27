package com.inkrest.app.ui.recognition

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.R
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.data.ShareableImage
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.ORIGINAL_SELECTION
import com.inkrest.app.domain.OcrResultRecord
import com.inkrest.app.engine.RecoveryVariant
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import kotlinx.coroutines.launch

data class OcrCandidate(
    val key: String,
    val variant: RecoveryVariant?,
    val file: File,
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

@OptIn(ExperimentalCoroutinesApi::class)
class RecognitionViewModel(
    private val documentId: String,
    private val repository: DocumentRepository,
) : ViewModel() {

    private val selectedKey = MutableStateFlow(ORIGINAL_SELECTION)
    private val operation = MutableStateFlow(OcrOperation())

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

    val uiState: StateFlow<RecognitionUiState> = combine(
        documentFlow,
        selectedKey,
        selectedResultFlow,
        repository.observeAllOcr(documentId),
        operation,
    ) { documentState, key, result, allResults, op ->
        RecognitionUiState(
            loaded = documentState.loaded,
            document = documentState.document,
            candidates = buildCandidates(documentState.document),
            selectedKey = key,
            result = result,
            allResults = allResults,
            isRecognizing = op.isRecognizing,
            isComparing = op.isComparing,
            processingKey = op.processingKey,
            isExporting = op.isExporting,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RecognitionUiState(),
    )

    private val eventChannel = Channel<RecognitionEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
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
                    val result = repository.recognizeCandidate(document.id, preferred.key)
                    operation.value = operation.value.copy(
                        isRecognizing = false,
                        processingKey = null,
                    )
                    if (result.isFailure) {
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

    fun recognizeSelected() {
        val op = operation.value
        if (op.isRecognizing || op.isComparing) return
        val key = selectedKey.value
        val document = uiState.value.document ?: return

        viewModelScope.launch {
            operation.value = op.copy(isRecognizing = true, processingKey = key)
            val result = repository.recognizeCandidate(document.id, key)
            operation.value = operation.value.copy(
                isRecognizing = false,
                processingKey = null,
            )
            result.onFailure {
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
            operation.value = op.copy(isRecognizing = true, isComparing = true)
            var failed = false
            for (candidate in candidates) {
                operation.value = operation.value.copy(processingKey = candidate.key)
                val result = repository.recognizeCandidate(document.id, candidate.key)
                if (result.isFailure) failed = true
            }
            operation.value = operation.value.copy(
                isRecognizing = false,
                isComparing = false,
                processingKey = null,
            )
            if (failed) {
                eventChannel.send(RecognitionEvent.ShowMessage(R.string.ocr_compare_partial))
            }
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
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { RecognitionViewModel(documentId, repository) }
        }
    }
}
