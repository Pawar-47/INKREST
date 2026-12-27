package com.inkrest.app.ui.advanced

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.R
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.data.ShareableImage
import com.inkrest.app.data.model.ModelAvailability
import com.inkrest.app.data.model.RestorationModelManifest
import com.inkrest.app.domain.AdvancedResultRecord
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.engine.RecoveryVariant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AdvancedModelUiState(
    val availability: ModelAvailability = ModelAvailability.NOT_INSTALLED,
    val isDownloading: Boolean = false,
    val progressPercent: Int? = null,
    val manifest: RestorationModelManifest? = null,
)

data class AdvancedUiState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
    val results: List<AdvancedResultRecord> = emptyList(),
    val selectedResultId: String? = null,
    val selectedResult: AdvancedResultRecord? = null,
    val showOriginal: Boolean = false,
    val baseVariant: RecoveryVariant = RecoveryVariant.INK_ENHANCED,
    val baseVariantOverridden: Boolean = false,
    val model: AdvancedModelUiState = AdvancedModelUiState(),
    val isRunning: Boolean = false,
    val isExporting: Boolean = false,
)

sealed interface AdvancedEvent {
    data class ShareImage(val image: ShareableImage) : AdvancedEvent
    data class ShowMessage(val messageRes: Int) : AdvancedEvent
}

private data class AdvancedDocumentState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
)

private data class AdvancedUiFlags(
    val selectedResultId: String? = null,
    val showOriginal: Boolean = false,
    val isRunning: Boolean = false,
    val isExporting: Boolean = false,
)

class AdvancedViewModel(
    private val documentId: String,
    private val repository: DocumentRepository,
) : ViewModel() {

    private val documentFlow = repository.observeDocument(documentId)
        .map { document -> AdvancedDocumentState(loaded = true, document = document) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AdvancedDocumentState(),
        )

    private val baseVariantOverride = MutableStateFlow<RecoveryVariant?>(null)
    private val modelState = MutableStateFlow(
        AdvancedModelUiState(
            availability = runCatching { repository.restorationModelAvailability() }
                .getOrDefault(ModelAvailability.NOT_INSTALLED),
            manifest = runCatching { repository.restorationModelManifest() }.getOrNull(),
        ),
    )
    private val flags = MutableStateFlow(AdvancedUiFlags())

    val uiState: StateFlow<AdvancedUiState> = combine(
        documentFlow,
        repository.observeAdvancedResults(documentId),
        baseVariantOverride,
        modelState,
        flags,
    ) { documentState, results, override, model, currentFlags ->
        val selected = currentFlags.selectedResultId
            ?.let { id -> results.firstOrNull { it.id == id } }
            ?: results.firstOrNull()
        val baseVariant = override
            ?: documentState.document?.diagnosis?.recommendedVariant
            ?: RecoveryVariant.INK_ENHANCED
        AdvancedUiState(
            loaded = documentState.loaded,
            document = documentState.document,
            results = results,
            selectedResultId = selected?.id,
            selectedResult = selected,
            showOriginal = currentFlags.showOriginal,
            baseVariant = baseVariant,
            baseVariantOverridden = override != null,
            model = model,
            isRunning = currentFlags.isRunning,
            isExporting = currentFlags.isExporting,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AdvancedUiState(),
    )

    private val eventChannel = Channel<AdvancedEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var downloadJob: Job? = null

    fun selectBaseVariant(variant: RecoveryVariant) {
        if (flags.value.isRunning) return
        baseVariantOverride.value = variant
    }

    fun selectResult(resultId: String) {
        flags.value = flags.value.copy(selectedResultId = resultId, showOriginal = false)
    }

    fun showOriginal(show: Boolean) {
        flags.value = flags.value.copy(showOriginal = show)
    }

    fun downloadModel() {
        if (modelState.value.isDownloading) return
        downloadJob = viewModelScope.launch {
            modelState.value = modelState.value.copy(
                isDownloading = true,
                progressPercent = 0,
            )
            val result = repository.downloadRestorationModel { downloaded, total ->
                val percent = if (total > 0L) {
                    ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                } else {
                    null
                }
                modelState.value = modelState.value.copy(progressPercent = percent)
            }
            modelState.value = modelState.value.copy(
                isDownloading = false,
                progressPercent = null,
                availability = runCatching { repository.restorationModelAvailability() }
                    .getOrDefault(ModelAvailability.NOT_INSTALLED),
            )
            result.onFailure { error ->
                if (error !is CancellationException) {
                    eventChannel.send(AdvancedEvent.ShowMessage(R.string.advanced_download_failed))
                }
            }
        }
    }

    fun cancelModelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        viewModelScope.launch {
            modelState.value = modelState.value.copy(
                isDownloading = false,
                progressPercent = null,
                availability = runCatching { repository.restorationModelAvailability() }
                    .getOrDefault(ModelAvailability.NOT_INSTALLED),
            )
            eventChannel.send(AdvancedEvent.ShowMessage(R.string.advanced_download_cancelled))
        }
    }

    fun removeModel() {
        if (flags.value.isRunning || modelState.value.isDownloading) return
        viewModelScope.launch {
            repository.removeRestorationModel()
            modelState.value = modelState.value.copy(
                availability = runCatching { repository.restorationModelAvailability() }
                    .getOrDefault(ModelAvailability.NOT_INSTALLED),
                progressPercent = null,
            )
        }
    }

    fun runAdvanced() {
        if (flags.value.isRunning) return
        val document = uiState.value.document ?: return
        val baseVariant = uiState.value.baseVariant
        viewModelScope.launch {
            flags.value = flags.value.copy(isRunning = true)
            val result = repository.runAdvancedEnhancement(document.id, baseVariant)
            flags.value = flags.value.copy(isRunning = false)
            result.onSuccess { resultId ->
                flags.value = flags.value.copy(
                    selectedResultId = resultId,
                    showOriginal = false,
                )
                eventChannel.send(AdvancedEvent.ShowMessage(R.string.advanced_complete))
            }.onFailure {
                eventChannel.send(AdvancedEvent.ShowMessage(R.string.advanced_failed))
            }
        }
    }

    fun exportSelected() {
        val document = uiState.value.document ?: return
        val result = uiState.value.selectedResult ?: return
        if (flags.value.isExporting) return
        viewModelScope.launch {
            flags.value = flags.value.copy(isExporting = true)
            val exported = repository.exportAdvancedForSharing(document, result)
            flags.value = flags.value.copy(isExporting = false)
            exported.onSuccess { image ->
                eventChannel.send(AdvancedEvent.ShareImage(image))
            }.onFailure {
                eventChannel.send(AdvancedEvent.ShowMessage(R.string.advanced_export_failed))
            }
        }
    }

    companion object {
        fun factory(
            documentId: String,
            repository: DocumentRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AdvancedViewModel(documentId, repository) }
        }
    }
}
