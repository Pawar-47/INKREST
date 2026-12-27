package com.inkrest.app.ui.capture

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.data.ImportException
import com.inkrest.app.data.ImportOutcome
import com.inkrest.app.data.ImportFailure
import com.inkrest.app.domain.DocumentSource
import com.inkrest.app.ui.importFailureMessage
import java.io.File
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface CaptureEvent {
    data class OpenDocument(val documentId: String) : CaptureEvent
    data class ShowMessage(val messageRes: Int) : CaptureEvent
}

class CaptureViewModel(private val repository: DocumentRepository) : ViewModel() {

    private val busy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = busy.asStateFlow()

    private val eventChannel = Channel<CaptureEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    fun onImageCaptured(file: File) {
        if (busy.value) {
            file.delete()
            return
        }
        viewModelScope.launch {
            busy.value = true
            val result: Result<ImportOutcome> = try {
                repository.importFile(file, DocumentSource.CAMERA)
            } finally {
                busy.value = false
                file.delete()
            }
            result.onSuccess { outcome ->
                eventChannel.send(CaptureEvent.OpenDocument(outcome.documentId))
            }.onFailure { error ->
                val failure = (error as? ImportException)?.failure ?: ImportFailure.UNKNOWN
                eventChannel.send(CaptureEvent.ShowMessage(importFailureMessage(failure)))
            }
        }
    }

    companion object {
        fun factory(repository: DocumentRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { CaptureViewModel(repository) }
            }
    }
}
