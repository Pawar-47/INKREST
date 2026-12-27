package com.inkrest.app.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.data.ImportException
import com.inkrest.app.data.ImportFailure
import com.inkrest.app.data.PdfImportOutcome
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.ui.importFailureMessage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val documents: List<DocumentRecord> = emptyList(),
    val isBusy: Boolean = false,
)

sealed interface HomeEvent {
    data class OpenDocument(val documentId: String) : HomeEvent
    data class OpenBatch(val batchId: String) : HomeEvent
    data class ShowMessage(val messageRes: Int) : HomeEvent
}

class HomeViewModel(private val repository: DocumentRepository) : ViewModel() {

    private val busy = MutableStateFlow(false)

    val uiState: StateFlow<HomeUiState> = combine(
        repository.recentDocuments,
        busy,
    ) { documents, isBusy ->
        HomeUiState(documents = documents, isBusy = isBusy)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(),
    )

    private val eventChannel = Channel<HomeEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    fun importFromUri(uri: Uri) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            val result = try {
                repository.importFromUri(uri)
            } finally {
                busy.value = false
            }
            result.onSuccess { outcome ->
                eventChannel.send(HomeEvent.OpenDocument(outcome.documentId))
            }.onFailure { error ->
                val failure = (error as? ImportException)?.failure ?: ImportFailure.UNKNOWN
                eventChannel.send(HomeEvent.ShowMessage(importFailureMessage(failure)))
            }
        }
    }

    fun importPdf(uri: Uri) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            val result: Result<PdfImportOutcome> = try {
                repository.importPdf(uri)
            } finally {
                busy.value = false
            }
            result.onSuccess { outcome ->
                eventChannel.send(HomeEvent.OpenBatch(outcome.batchId))
            }.onFailure { error ->
                val failure = (error as? ImportException)?.failure ?: ImportFailure.UNKNOWN
                eventChannel.send(HomeEvent.ShowMessage(importFailureMessage(failure)))
            }
        }
    }

    companion object {
        fun factory(repository: DocumentRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { HomeViewModel(repository) }
            }
    }
}
