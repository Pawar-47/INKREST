package com.inkrest.app.ui.editor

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
import com.inkrest.app.domain.RecoveryVersionRecord
import com.inkrest.app.engine.RecoveryControls
import com.inkrest.app.engine.RecoveryTuning
import com.inkrest.app.engine.RecoveryVariant
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EditorUiState(
    val loaded: Boolean = false,
    val document: DocumentRecord? = null,
    val selectedVersionKey: String = ORIGINAL_SELECTION,
    val editingVariant: RecoveryVariant? = null,
    val controls: RecoveryControls = RecoveryControls.Default,
    val isDraft: Boolean = false,
    val draftPreviewPath: String? = null,
    val previewRevision: Int = 0,
    val isPreviewing: Boolean = false,
    val isSaving: Boolean = false,
    val isExporting: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

sealed interface EditorEvent {
    data class Share(val image: ShareableImage) : EditorEvent
    data class ShowMessage(val messageRes: Int) : EditorEvent
}

private data class EditorSnapshot(
    val anchorVersionId: String,
    val variant: RecoveryVariant?,
    val controls: RecoveryControls,
    val tuning: RecoveryTuning,
    val isDraft: Boolean,
)

private data class WorkingState(
    val initialized: Boolean = false,
    val snapshot: EditorSnapshot? = null,
    val draftPreviewPath: String? = null,
    val previewRevision: Int = 0,
    val previewing: Boolean = false,
    val undoStack: List<EditorSnapshot> = emptyList(),
    val redoStack: List<EditorSnapshot> = emptyList(),
)

class EditorViewModel(
    private val documentId: String,
    private val repository: DocumentRepository,
    private val preferredVariant: RecoveryVariant? = null,
) : ViewModel() {

    private val document = MutableStateFlow<DocumentRecord?>(null)
    private val documentLoaded = MutableStateFlow(false)
    private val working = MutableStateFlow(WorkingState())
    private val saving = MutableStateFlow(false)
    private val exporting = MutableStateFlow(false)

    private val eventChannel = Channel<EditorEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    private var previewJob: Job? = null
    private var previewRequestId = 0L
    private var dragStartSnapshot: EditorSnapshot? = null

    val uiState: StateFlow<EditorUiState> = combine(
        documentLoaded,
        document,
        working,
        saving,
        exporting,
    ) { loaded, doc, work, isSaving, isExporting ->
        val snapshot = work.snapshot
        EditorUiState(
            loaded = loaded,
            document = doc,
            selectedVersionKey = snapshot?.anchorVersionId ?: ORIGINAL_SELECTION,
            editingVariant = snapshot?.variant,
            controls = snapshot?.controls ?: RecoveryControls.Default,
            isDraft = snapshot?.isDraft == true,
            draftPreviewPath = work.draftPreviewPath,
            previewRevision = work.previewRevision,
            isPreviewing = work.previewing,
            isSaving = isSaving,
            isExporting = isExporting,
            canUndo = work.undoStack.isNotEmpty(),
            canRedo = work.redoStack.isNotEmpty(),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = EditorUiState(),
    )

    init {
        viewModelScope.launch {
            repository.observeDocument(documentId).collect { doc ->
                document.value = doc
                documentLoaded.value = true
                if (!working.value.initialized && doc != null) {
                    working.value = WorkingState(
                        initialized = true,
                        snapshot = initialSnapshot(doc),
                    )
                }
            }
        }
    }

    fun selectVariant(variant: RecoveryVariant?) {
        val doc = document.value ?: return
        val current = working.value
        val currentSnapshot = current.snapshot ?: return
        val target = if (variant == null) {
            originalSnapshot(doc)
        } else {
            latestVersionForVariant(doc, variant)?.let(::snapshotOfVersion) ?: return
        }
        if (target.anchorVersionId == currentSnapshot.anchorVersionId && !currentSnapshot.isDraft) {
            return
        }
        pushAndApply(current, currentSnapshot, target)
    }

    fun applyPreset(
        variant: RecoveryVariant,
        controls: RecoveryControls? = null,
    ) {
        val doc = document.value ?: return
        val current = working.value
        val currentSnapshot = current.snapshot ?: return
        val version = latestVersionForVariant(doc, variant) ?: return
        val base = snapshotOfVersion(version)
        val target = if (controls != null) {
            base.copy(controls = controls.sanitized(), isDraft = true)
        } else {
            base
        }
        if (target.anchorVersionId == currentSnapshot.anchorVersionId &&
            target.isDraft == currentSnapshot.isDraft &&
            target.controls == currentSnapshot.controls
        ) {
            return
        }
        previewJob?.cancel()
        previewRequestId++
        dragStartSnapshot = null
        val needsPreview = target.isDraft && target.variant != null
        working.value = WorkingState(
            initialized = true,
            snapshot = target,
            previewRevision = current.previewRevision,
            previewing = needsPreview,
            undoStack = (current.undoStack + currentSnapshot).takeLast(MAX_HISTORY),
            redoStack = emptyList(),
        )
        if (needsPreview) {
            schedulePreview(delayMillis = 0L)
        }
    }

    fun selectSavedVersion(versionId: String) {
        val doc = document.value ?: return
        val current = working.value
        val currentSnapshot = current.snapshot ?: return
        val version = doc.versions.firstOrNull { it.id == versionId } ?: return
        if (version.id == currentSnapshot.anchorVersionId && !currentSnapshot.isDraft) return
        pushAndApply(current, currentSnapshot, snapshotOfVersion(version))
    }

    fun updateControls(newControls: RecoveryControls) {
        val current = working.value
        val snapshot = current.snapshot ?: return
        if (snapshot.variant == null) return
        val sanitized = newControls.sanitized()
        if (snapshot.controls == sanitized) return
        if (dragStartSnapshot == null) dragStartSnapshot = snapshot
        working.value = current.copy(
            snapshot = snapshot.copy(controls = sanitized, isDraft = true),
            redoStack = emptyList(),
        )
        schedulePreview()
    }

    fun finishControlsChange() {
        val start = dragStartSnapshot ?: return
        dragStartSnapshot = null
        val current = working.value
        val snapshot = current.snapshot ?: return
        if (snapshot.controls != start.controls) {
            working.value = current.copy(
                undoStack = (current.undoStack + start).takeLast(MAX_HISTORY),
            )
        }
    }

    fun undo() {
        val current = working.value
        val previous = current.undoStack.lastOrNull() ?: return
        val currentSnapshot = current.snapshot ?: return
        applyHistorySnapshot(
            snapshot = previous,
            undoStack = current.undoStack.dropLast(1),
            redoStack = (current.redoStack + currentSnapshot).takeLast(MAX_HISTORY),
        )
    }

    fun redo() {
        val current = working.value
        val next = current.redoStack.lastOrNull() ?: return
        val currentSnapshot = current.snapshot ?: return
        applyHistorySnapshot(
            snapshot = next,
            undoStack = (current.undoStack + currentSnapshot).takeLast(MAX_HISTORY),
            redoStack = current.redoStack.dropLast(1),
        )
    }

    fun saveVersion() {
        val current = working.value
        val snapshot = current.snapshot ?: return
        val variant = snapshot.variant ?: return
        if (!snapshot.isDraft || saving.value) return

        viewModelScope.launch {
            saving.value = true
            val result = repository.saveEditedVersion(
                documentId = documentId,
                variant = variant,
                controls = snapshot.controls,
                tuning = snapshot.tuning,
            )
            saving.value = false
            result.onSuccess { newVersionId ->
                previewJob?.cancel()
                previewRequestId++
                dragStartSnapshot = null
                val latest = working.value
                val latestSnapshot = latest.snapshot
                if (latestSnapshot != null &&
                    latestSnapshot.variant == variant &&
                    latestSnapshot.controls == snapshot.controls
                ) {
                    working.value = latest.copy(
                        snapshot = latestSnapshot.copy(
                            anchorVersionId = newVersionId,
                            isDraft = false,
                        ),
                        draftPreviewPath = null,
                        previewing = false,
                    )
                }
                eventChannel.send(EditorEvent.ShowMessage(R.string.version_saved))
            }.onFailure {
                eventChannel.send(EditorEvent.ShowMessage(R.string.save_failed))
            }
        }
    }

    fun exportValidationSheet() {
        val doc = document.value ?: return
        if (exporting.value) return
        viewModelScope.launch {
            exporting.value = true
            val result = repository.buildValidationSheet(doc.id)
            exporting.value = false
            result.onSuccess { image ->
                eventChannel.send(EditorEvent.Share(image))
            }.onFailure {
                eventChannel.send(EditorEvent.ShowMessage(R.string.validation_export_failed))
            }
        }
    }

    fun exportCurrent() {
        val doc = document.value ?: return
        if (exporting.value) return
        val snapshot = working.value.snapshot ?: return

        viewModelScope.launch {
            exporting.value = true
            val result = when {
                snapshot.variant == null -> repository.exportForSharing(doc, ORIGINAL_SELECTION)
                snapshot.isDraft -> repository.exportEditedForSharing(
                    documentId = documentId,
                    variant = snapshot.variant,
                    controls = snapshot.controls,
                    tuning = snapshot.tuning,
                )
                else -> repository.exportForSharing(doc, snapshot.anchorVersionId)
            }
            exporting.value = false
            result.onSuccess { image ->
                eventChannel.send(EditorEvent.Share(image))
            }.onFailure {
                eventChannel.send(EditorEvent.ShowMessage(R.string.export_failed))
            }
        }
    }

    private fun pushAndApply(
        current: WorkingState,
        currentSnapshot: EditorSnapshot,
        target: EditorSnapshot,
    ) {
        previewJob?.cancel()
        previewRequestId++
        dragStartSnapshot = null
        working.value = WorkingState(
            initialized = true,
            snapshot = target,
            previewRevision = current.previewRevision,
            previewing = false,
            undoStack = (current.undoStack + currentSnapshot).takeLast(MAX_HISTORY),
            redoStack = emptyList(),
        )
    }

    private fun applyHistorySnapshot(
        snapshot: EditorSnapshot,
        undoStack: List<EditorSnapshot>,
        redoStack: List<EditorSnapshot>,
    ) {
        previewJob?.cancel()
        previewRequestId++
        dragStartSnapshot = null
        val current = working.value
        val needsPreview = snapshot.isDraft && snapshot.variant != null
        working.value = WorkingState(
            initialized = true,
            snapshot = snapshot,
            previewRevision = current.previewRevision,
            previewing = needsPreview,
            undoStack = undoStack,
            redoStack = redoStack,
        )
        if (needsPreview) {
            schedulePreview(delayMillis = 0L)
        }
    }

    private fun schedulePreview(delayMillis: Long = PREVIEW_DEBOUNCE_MS) {
        val current = working.value
        val snapshot = current.snapshot ?: return
        val variant = snapshot.variant ?: return
        if (!snapshot.isDraft) return

        val requestId = ++previewRequestId
        previewJob?.cancel()
        working.value = current.copy(previewing = true)

        previewJob = viewModelScope.launch {
            delay(delayMillis)
            val result = repository.previewEditedVariant(
                documentId = documentId,
                variant = variant,
                controls = snapshot.controls,
                tuning = snapshot.tuning,
            )
            if (requestId != previewRequestId) return@launch
            val latest = working.value
            val latestSnapshot = latest.snapshot
            if (latestSnapshot == null ||
                latestSnapshot.variant != variant ||
                latestSnapshot.controls != snapshot.controls ||
                !latestSnapshot.isDraft
            ) {
                return@launch
            }
            result.onSuccess { file ->
                working.value = latest.copy(
                    draftPreviewPath = file.absolutePath,
                    previewRevision = latest.previewRevision + 1,
                    previewing = false,
                )
            }.onFailure {
                working.value = latest.copy(previewing = false)
                eventChannel.send(EditorEvent.ShowMessage(R.string.preview_failed))
            }
        }
    }

    private fun initialSnapshot(doc: DocumentRecord): EditorSnapshot {
        if (doc.versions.isEmpty()) return originalSnapshot(doc)
        val preferred = preferredVariant?.let { latestVersionForVariant(doc, it) }
            ?: doc.diagnosis?.recommendedVariant?.let { latestVersionForVariant(doc, it) }
            ?: latestVersionForVariant(doc, RecoveryVariant.INK_ENHANCED)
            ?: doc.versions.maxByOrNull { it.createdAt }
        return preferred?.let(::snapshotOfVersion) ?: originalSnapshot(doc)
    }

    private fun originalSnapshot(doc: DocumentRecord): EditorSnapshot = EditorSnapshot(
        anchorVersionId = ORIGINAL_SELECTION,
        variant = null,
        controls = RecoveryControls.Default,
        tuning = doc.diagnosis?.tuning ?: RecoveryTuning.Default,
        isDraft = false,
    )

    private fun snapshotOfVersion(version: RecoveryVersionRecord): EditorSnapshot =
        EditorSnapshot(
            anchorVersionId = version.id,
            variant = version.variant,
            controls = version.configuration.controls,
            tuning = version.configuration.tuning,
            isDraft = false,
        )

    private fun latestVersionForVariant(
        doc: DocumentRecord,
        variant: RecoveryVariant,
    ): RecoveryVersionRecord? = doc.versions
        .filter { it.variant == variant }
        .maxByOrNull { it.createdAt }

    companion object {
        private const val MAX_HISTORY = 30
        private const val PREVIEW_DEBOUNCE_MS = 140L

        fun factory(
            documentId: String,
            repository: DocumentRepository,
            preferredVariant: RecoveryVariant? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { EditorViewModel(documentId, repository, preferredVariant) }
        }
    }
}
