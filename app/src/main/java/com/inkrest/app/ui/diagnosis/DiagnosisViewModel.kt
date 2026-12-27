package com.inkrest.app.ui.diagnosis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.R
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.engine.RecoveryVariant
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DiagnosisUiState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
    val selectedVariant: RecoveryVariant = RecoveryVariant.NATURAL,
    val isManualSelection: Boolean = false,
    val hasDiagnosis: Boolean = false,
    val isRecovering: Boolean = false,
)

sealed interface DiagnosisEvent {
    data class OpenEditor(
        val documentId: String,
        val preferredVariant: RecoveryVariant,
    ) : DiagnosisEvent

    data class OpenAdvanced(val documentId: String) : DiagnosisEvent

    data class ShowMessage(val messageRes: Int) : DiagnosisEvent
}

class DiagnosisViewModel(
    private val documentId: String,
    private val repository: DocumentRepository,
) : ViewModel() {

    private val selectedOverride = MutableStateFlow<RecoveryVariant?>(null)
    private val recovering = MutableStateFlow(false)

    val uiState: StateFlow<DiagnosisUiState> = combine(
        repository.observeDocument(documentId),
        selectedOverride,
        recovering,
    ) { document, override, isRecovering ->
        val recommended = document?.diagnosis?.recommendedVariant
        DiagnosisUiState(
            loaded = true,
            document = document,
            selectedVariant = override ?: recommended ?: RecoveryVariant.NATURAL,
            isManualSelection = override != null && override != recommended,
            hasDiagnosis = document?.diagnosis != null,
            isRecovering = isRecovering,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DiagnosisUiState(),
    )

    private val eventChannel = Channel<DiagnosisEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    fun chooseVariant(variant: RecoveryVariant) {
        if (recovering.value) return
        selectedOverride.value = variant
    }

    fun startRecovery(
        useDiagnosisProfile: Boolean,
        openAdvanced: Boolean = false,
    ) {
        if (recovering.value) return
        val state = uiState.value
        if (state.document == null) return
        val useDiagnosis = useDiagnosisProfile && state.hasDiagnosis
        val preferred = if (useDiagnosisProfile) state.selectedVariant else RecoveryVariant.NATURAL

        viewModelScope.launch {
            recovering.value = true
            val result = repository.recoverDocument(
                documentId = documentId,
                useDiagnosisProfile = useDiagnosis,
            )
            recovering.value = false
            result.onSuccess {
                if (openAdvanced) {
                    eventChannel.send(DiagnosisEvent.OpenAdvanced(documentId))
                } else {
                    eventChannel.send(DiagnosisEvent.OpenEditor(documentId, preferred))
                }
            }.onFailure {
                eventChannel.send(DiagnosisEvent.ShowMessage(R.string.recovery_failed))
            }
        }
    }

    companion object {
        fun factory(
            documentId: String,
            repository: DocumentRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { DiagnosisViewModel(documentId, repository) }
        }
    }
}
