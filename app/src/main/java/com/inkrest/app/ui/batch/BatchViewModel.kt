package com.inkrest.app.ui.batch

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.inkrest.app.R
import com.inkrest.app.data.DocumentRepository
import com.inkrest.app.data.ShareableImage
import com.inkrest.app.data.worker.RecoveryBatchWorker
import com.inkrest.app.domain.DocumentRecord
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class BatchWorkState {
    IDLE,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

data class BatchWorkStatus(
    val state: BatchWorkState = BatchWorkState.IDLE,
    val done: Int = 0,
    val total: Int = 0,
    val currentPage: Int = 0,
)

data class BatchUiState(
    val loaded: Boolean = false,
    val pages: List<DocumentRecord> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val work: BatchWorkStatus = BatchWorkStatus(),
    val isExporting: Boolean = false,
)

sealed interface BatchEvent {
    data class SharePdf(val image: ShareableImage) : BatchEvent
    data class ShowMessage(val messageRes: Int) : BatchEvent
}

class BatchViewModel(
    private val batchId: String,
    private val repository: DocumentRepository,
    private val workManager: WorkManager,
) : ViewModel() {

    private val workName = RecoveryBatchWorker.uniqueWorkName(batchId)
    private val pagesLoaded = MutableStateFlow(false)
    private val pages = MutableStateFlow<List<DocumentRecord>>(emptyList())
    private val selectedIds = MutableStateFlow<Set<String>>(emptySet())
    private val exporting = MutableStateFlow(false)
    private var selectionInitialized = false

    private val workStatus: StateFlow<BatchWorkStatus> =
        workManager.getWorkInfosForUniqueWorkFlow(workName)
            .map(::toWorkStatus)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = BatchWorkStatus(),
            )

    val uiState: StateFlow<BatchUiState> = combine(
        pagesLoaded,
        pages,
        selectedIds,
        workStatus,
        exporting,
    ) { loaded, pageList, selection, status, isExporting ->
        BatchUiState(
            loaded = loaded,
            pages = pageList,
            selectedIds = selection,
            work = status,
            isExporting = isExporting,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BatchUiState(),
    )

    private val eventChannel = Channel<BatchEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var previousWorkState = BatchWorkState.IDLE

    init {
        viewModelScope.launch {
            repository.observeBatch(batchId).collect { batchPages ->
                pages.value = batchPages
                pagesLoaded.value = true
                val ids = batchPages.map { it.id }.toSet()
                if (!selectionInitialized && ids.isNotEmpty()) {
                    selectionInitialized = true
                    selectedIds.value = ids
                } else {
                    selectedIds.value = selectedIds.value.intersect(ids)
                }
            }
        }
        viewModelScope.launch {
            workStatus.collect { status ->
                val previous = previousWorkState
                previousWorkState = status.state
                if (previous == BatchWorkState.RUNNING) {
                    when (status.state) {
                        BatchWorkState.SUCCEEDED -> eventChannel.send(
                            BatchEvent.ShowMessage(R.string.batch_complete),
                        )
                        BatchWorkState.FAILED -> eventChannel.send(
                            BatchEvent.ShowMessage(R.string.batch_partial_failure),
                        )
                        BatchWorkState.CANCELLED -> eventChannel.send(
                            BatchEvent.ShowMessage(R.string.batch_stopped),
                        )
                        else -> Unit
                    }
                }
            }
        }
    }

    fun toggleSelected(documentId: String, selected: Boolean) {
        selectedIds.value = if (selected) {
            selectedIds.value + documentId
        } else {
            selectedIds.value - documentId
        }
    }

    fun startRecovery() {
        val currentPages = pages.value
        val pending = currentPages.filter { it.versions.isEmpty() }
        if (pending.isEmpty()) {
            viewModelScope.launch {
                eventChannel.send(BatchEvent.ShowMessage(R.string.batch_already_recovered))
            }
            return
        }
        if (!repository.hasStorageForPages(pending.size)) {
            viewModelScope.launch {
                eventChannel.send(BatchEvent.ShowMessage(R.string.storage_low))
            }
            return
        }
        val request = OneTimeWorkRequestBuilder<RecoveryBatchWorker>()
            .setInputData(workDataOf(RecoveryBatchWorker.KEY_BATCH_ID to batchId))
            .build()
        workManager.enqueueUniqueWork(workName, ExistingWorkPolicy.KEEP, request)
    }

    fun cancelRecovery() {
        workManager.cancelUniqueWork(workName)
    }

    fun exportPdf() {
        if (exporting.value) return
        val selected = selectedIds.value
        if (selected.isEmpty()) {
            viewModelScope.launch {
                eventChannel.send(BatchEvent.ShowMessage(R.string.select_page_for_pdf))
            }
            return
        }
        val ordered = pages.value.filter { it.id in selected }.sortedBy { it.pageIndex }
        if (ordered.isEmpty()) {
            viewModelScope.launch {
                eventChannel.send(BatchEvent.ShowMessage(R.string.select_page_for_pdf))
            }
            return
        }
        viewModelScope.launch {
            exporting.value = true
            val result = repository.exportPagesAsPdf(
                batchId = batchId,
                pageIds = ordered.map { it.id },
                batchTitle = ordered.first().title,
            )
            exporting.value = false
            result.onSuccess { image ->
                eventChannel.send(BatchEvent.SharePdf(image))
            }.onFailure {
                eventChannel.send(BatchEvent.ShowMessage(R.string.pdf_export_failed))
            }
        }
    }

    private fun toWorkStatus(infos: List<WorkInfo>): BatchWorkStatus {
        val info = infos.lastOrNull() ?: return BatchWorkStatus()
        val state = when (info.state) {
            WorkInfo.State.SUCCEEDED -> BatchWorkState.SUCCEEDED
            WorkInfo.State.FAILED -> BatchWorkState.FAILED
            WorkInfo.State.CANCELLED -> BatchWorkState.CANCELLED
            WorkInfo.State.ENQUEUED,
            WorkInfo.State.RUNNING,
            WorkInfo.State.BLOCKED -> BatchWorkState.RUNNING
            else -> BatchWorkState.IDLE
        }
        val progress = info.progress
        return BatchWorkStatus(
            state = state,
            done = progress.getInt(RecoveryBatchWorker.KEY_PROGRESS_DONE, 0),
            total = progress.getInt(RecoveryBatchWorker.KEY_PROGRESS_TOTAL, 0),
            currentPage = progress.getInt(RecoveryBatchWorker.KEY_CURRENT_PAGE, 0),
        )
    }

    companion object {
        fun factory(
            batchId: String,
            application: Application,
            repository: DocumentRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                BatchViewModel(
                    batchId = batchId,
                    repository = repository,
                    workManager = WorkManager.getInstance(application),
                )
            }
        }
    }
}
