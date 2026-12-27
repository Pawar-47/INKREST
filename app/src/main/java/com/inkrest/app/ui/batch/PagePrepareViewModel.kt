package com.inkrest.app.ui.batch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.R
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.PageCrop
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PagePrepareUiState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
    val rotationQuarterTurns: Int = 0,
    val crop: PageCrop = PageCrop(),
    val isApplying: Boolean = false,
)

sealed interface PagePrepareEvent {
    data object Applied : PagePrepareEvent
    data class ShowMessage(val messageRes: Int) : PagePrepareEvent
}

class PagePrepareViewModel(
    private val documentId: String,
    private val repository: DocumentRepository,
) : ViewModel() {

    private val rotation = MutableStateFlow(0)
    private val crop = MutableStateFlow(PageCrop())
    private val applying = MutableStateFlow(false)

    val uiState: StateFlow<PagePrepareUiState> = combine(
        repository.observeDocument(documentId),
        rotation,
        crop,
        applying,
    ) { document, turns, currentCrop, isApplying ->
        PagePrepareUiState(
            loaded = true,
            document = document,
            rotationQuarterTurns = turns,
            crop = currentCrop,
            isApplying = isApplying,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PagePrepareUiState(),
    )

    private val eventChannel = Channel<PagePrepareEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    fun setRotation(turns: Int) {
        if (applying.value) return
        rotation.value = ((turns % 4) + 4) % 4
    }

    fun setCrop(newCrop: PageCrop) {
        if (applying.value) return
        crop.value = newCrop.sanitized()
    }

    fun applyChanges() {
        if (applying.value) return
        viewModelScope.launch {
            applying.value = true
            val result = repository.applyPageCorrection(
                documentId = documentId,
                rotationQuarterTurns = rotation.value,
                crop = crop.value,
            )
            applying.value = false
            result.onSuccess {
                eventChannel.send(PagePrepareEvent.Applied)
            }.onFailure {
                eventChannel.send(PagePrepareEvent.ShowMessage(R.string.page_prepare_failed))
            }
        }
    }

    companion object {
        fun factory(
            documentId: String,
            repository: DocumentRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { PagePrepareViewModel(documentId, repository) }
        }
    }
}
