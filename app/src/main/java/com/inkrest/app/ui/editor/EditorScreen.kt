package com.inkrest.app.ui.editor

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subject
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.ORIGINAL_SELECTION
import com.inkrest.app.domain.RecoveryVersionRecord
import com.inkrest.app.engine.RecoveryControls
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.image.BitmapDecoder
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.components.VariantChoiceChip
import com.inkrest.app.ui.components.recoveryVariantDescription
import com.inkrest.app.ui.components.recoveryVariantLabel
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PreviewLoad(
    val bitmap: ImageBitmap? = null,
    val done: Boolean = false,
)

@Composable
fun EditorScreen(
    documentId: String,
    onBack: () -> Unit,
    preferredVariant: RecoveryVariant? = null,
    onOpenBatch: (String) -> Unit = {},
    onOpenRecognition: (String) -> Unit = {},
    onOpenAdvanced: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val application = context.applicationContext as InkrestApplication
    val viewModel: EditorViewModel = viewModel(
        key = documentId,
        factory = EditorViewModel.factory(
            documentId = documentId,
            repository = application.container.documentRepository,
            preferredVariant = preferredVariant,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is EditorEvent.Share -> {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = event.image.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.image.uri)
                        clipData = ClipData.newUri(
                            context.contentResolver,
                            "INKREST image",
                            event.image.uri,
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        sendIntent,
                        context.getString(R.string.share_chooser_title),
                    ).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                }
                is EditorEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(context.getString(event.messageRes))
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            InkrestTopBar(
                title = uiState.document?.title ?: stringResource(R.string.recovery_title),
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = viewModel::undo,
                        enabled = uiState.canUndo,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Undo,
                            contentDescription = stringResource(R.string.undo),
                        )
                    }
                    IconButton(
                        onClick = viewModel::redo,
                        enabled = uiState.canRedo,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Redo,
                            contentDescription = stringResource(R.string.redo),
                        )
                    }
                    IconButton(
                        onClick = viewModel::exportCurrent,
                        enabled = uiState.document != null && !uiState.isExporting,
                    ) {
                        if (uiState.isExporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = stringResource(R.string.share_image),
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        val document = uiState.document
        when {
            !uiState.loaded -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                LoadingMessage(stringResource(R.string.document_loading))
            }

            document == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = stringResource(R.string.document_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }

            else -> EditorContent(
                uiState = uiState,
                document = document,
                onSelectVariant = viewModel::selectVariant,
                onSelectSavedVersion = viewModel::selectSavedVersion,
                onControlsChange = viewModel::updateControls,
                onControlsFinished = viewModel::finishControlsChange,
                onSaveVersion = viewModel::saveVersion,
                onOpenRecognition = { onOpenRecognition(document.id) },
                onOpenAdvanced = { onOpenAdvanced(document.id) },
                onOpenBatch = document.batchId?.let { batchId ->
                    { onOpenBatch(batchId) }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun EditorContent(
    uiState: EditorUiState,
    document: DocumentRecord,
    onSelectVariant: (RecoveryVariant?) -> Unit,
    onSelectSavedVersion: (String) -> Unit,
    onControlsChange: (RecoveryControls) -> Unit,
    onControlsFinished: () -> Unit,
    onSaveVersion: () -> Unit,
    onOpenRecognition: () -> Unit,
    onOpenAdvanced: () -> Unit,
    onOpenBatch: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var showHistory by remember { mutableStateOf(false) }
    val editingVariant = uiState.editingVariant

    val selectedSavedVersion = if (!uiState.isDraft && editingVariant != null) {
        document.versions.firstOrNull { it.id == uiState.selectedVersionKey }
    } else {
        null
    }
    val recoveredFile: File? = when {
        editingVariant == null -> null
        uiState.isDraft -> uiState.draftPreviewPath?.let(::File)
        else -> selectedSavedVersion?.file
    }
    val recoveredLoadKey = when {
        editingVariant == null -> "original-only"
        uiState.isDraft -> "draft:${uiState.draftPreviewPath.orEmpty()}:${uiState.previewRevision}"
        else -> "saved:${uiState.selectedVersionKey}"
    }

    val originalLoad by produceState<PreviewLoad>(
        initialValue = PreviewLoad(),
        key1 = document.id,
    ) {
        value = PreviewLoad()
        val bitmap = withContext(Dispatchers.IO) {
            BitmapDecoder.decodeOriented(document.originalFile, PREVIEW_MAX_DIMENSION)
                ?.asImageBitmap()
        }
        value = PreviewLoad(bitmap = bitmap, done = true)
    }

    val recoveredLoad by produceState<PreviewLoad>(
        initialValue = PreviewLoad(),
        key1 = recoveredLoadKey,
    ) {
        value = PreviewLoad()
        val file = recoveredFile
        val bitmap = if (file == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                if (file.exists()) {
                    BitmapDecoder.decodeOriented(file, PREVIEW_MAX_DIMENSION)
                        ?.asImageBitmap()
                } else {
                    null
                }
            }
        }
        value = PreviewLoad(bitmap = bitmap, done = true)
    }

    val waitingForRecovered = editingVariant != null && (
        uiState.isPreviewing ||
            !recoveredLoad.done ||
            (uiState.isDraft && uiState.draftPreviewPath == null)
        )
    val recoveredPreviewFailed = editingVariant != null &&
        !uiState.isDraft &&
        recoveredLoad.done &&
        recoveredLoad.bitmap == null &&
        selectedSavedVersion != null

    Column(modifier = modifier) {
        VariantSelector(
            document = document,
            editingVariant = editingVariant,
            onSelectVariant = onSelectVariant,
            onOpenHistory = { showHistory = true },
            onOpenRecognition = onOpenRecognition,
            onOpenAdvanced = onOpenAdvanced,
            onOpenBatch = onOpenBatch,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val originalBitmap = originalLoad.bitmap
            when {
                !originalLoad.done -> LoadingMessage(stringResource(R.string.document_loading))
                originalBitmap == null -> Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = stringResource(R.string.image_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                else -> RecoveryViewer(
                    originalBitmap = originalBitmap,
                    recoveredBitmap = recoveredLoad.bitmap,
                    comparing = editingVariant != null,
                    waitingForRecovered = waitingForRecovered,
                    resetKey = buildResetKey(document.id, editingVariant, uiState),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        ControlsPanel(
            uiState = uiState,
            document = document,
            recoveredPreviewFailed = recoveredPreviewFailed,
            onControlsChange = onControlsChange,
            onControlsFinished = onControlsFinished,
            onSaveVersion = onSaveVersion,
        )
    }

    if (showHistory) {
        VersionHistoryDialog(
            versions = document.versions,
            selectedKey = uiState.selectedVersionKey,
            isDraft = uiState.isDraft,
            onSelect = { versionId ->
                onSelectSavedVersion(versionId)
                showHistory = false
            },
            onDismiss = { showHistory = false },
        )
    }
}

private fun buildResetKey(
    documentId: String,
    editingVariant: RecoveryVariant?,
    uiState: EditorUiState,
): String {
    val anchor = if (uiState.isDraft) {
        "draft-${editingVariant?.name}"
    } else {
        uiState.selectedVersionKey
    }
    return "$documentId:${editingVariant?.name ?: ORIGINAL_SELECTION}:$anchor"
}

@Composable
private fun VariantSelector(
    document: DocumentRecord,
    editingVariant: RecoveryVariant?,
    onSelectVariant: (RecoveryVariant?) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenRecognition: () -> Unit,
    onOpenAdvanced: () -> Unit,
    onOpenBatch: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VariantChoiceChip(
            label = stringResource(R.string.original),
            selected = editingVariant == null,
            onClick = { onSelectVariant(null) },
        )
        RecoveryVariant.entries.forEach { variant ->
            if (document.versions.any { it.variant == variant }) {
                VariantChoiceChip(
                    label = recoveryVariantLabel(variant),
                    selected = editingVariant == variant,
                    onClick = { onSelectVariant(variant) },
                )
            }
        }
        if (document.versions.isNotEmpty()) {
            AssistChip(
                onClick = onOpenHistory,
                label = { Text(text = stringResource(R.string.version_history)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                colors = AssistChipDefaults.assistChipColors(
                    leadingIconContentColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
        AssistChip(
            onClick = onOpenRecognition,
            label = { Text(text = stringResource(R.string.ocr_recognize)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Subject,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            colors = AssistChipDefaults.assistChipColors(
                leadingIconContentColor = MaterialTheme.colorScheme.primary,
            ),
        )
        AssistChip(
            onClick = onOpenAdvanced,
            label = { Text(text = stringResource(R.string.advanced_chip)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.AutoFixHigh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            colors = AssistChipDefaults.assistChipColors(
                leadingIconContentColor = MaterialTheme.colorScheme.primary,
            ),
        )
        if (onOpenBatch != null) {
            AssistChip(
                onClick = onOpenBatch,
                label = { Text(text = stringResource(R.string.pdf_pages)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.PictureAsPdf,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                colors = AssistChipDefaults.assistChipColors(
                    leadingIconContentColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}

@Composable
private fun ControlsPanel(
    uiState: EditorUiState,
    document: DocumentRecord,
    recoveredPreviewFailed: Boolean,
    onControlsChange: (RecoveryControls) -> Unit,
    onControlsFinished: () -> Unit,
    onSaveVersion: () -> Unit,
) {
    val editingVariant = uiState.editingVariant
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (editingVariant == null) {
                            stringResource(R.string.original)
                        } else {
                            recoveryVariantLabel(editingVariant)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (editingVariant == null) {
                            stringResource(R.string.variant_desc_original)
                        } else {
                            recoveryVariantDescription(editingVariant)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (editingVariant != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = if (uiState.isDraft) {
                                stringResource(R.string.unsaved_changes)
                            } else {
                                stringResource(R.string.saved_state)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (editingVariant == null) {
                if (document.versions.isEmpty()) {
                    Text(
                        text = stringResource(R.string.recovery_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.derived_versions_saved, document.versions.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = stringResource(R.string.original_no_adjust),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.zoom_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                if (uiState.isPreviewing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                    Text(
                        text = stringResource(R.string.preview_refreshing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (recoveredPreviewFailed) {
                    Text(
                        text = stringResource(R.string.recovery_preview_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                val controls = uiState.controls
                ControlSlider(
                    label = stringResource(R.string.contrast),
                    value = controls.contrast,
                    onValueChange = { onControlsChange(controls.copy(contrast = it)) },
                    onValueChangeFinished = onControlsFinished,
                )
                ControlSlider(
                    label = stringResource(R.string.background_cleanup),
                    value = controls.backgroundCleanup,
                    onValueChange = { onControlsChange(controls.copy(backgroundCleanup = it)) },
                    onValueChangeFinished = onControlsFinished,
                )
                ControlSlider(
                    label = stringResource(R.string.sharpness),
                    value = controls.sharpness,
                    onValueChange = { onControlsChange(controls.copy(sharpness = it)) },
                    onValueChangeFinished = onControlsFinished,
                )
                ControlSlider(
                    label = stringResource(R.string.ink_pencil_emphasis),
                    value = controls.inkPencilEmphasis,
                    onValueChange = { onControlsChange(controls.copy(inkPencilEmphasis = it)) },
                    onValueChangeFinished = onControlsFinished,
                )
                ControlSlider(
                    label = stringResource(R.string.recovery_intensity),
                    value = controls.recoveryIntensity,
                    onValueChange = { onControlsChange(controls.copy(recoveryIntensity = it)) },
                    onValueChangeFinished = onControlsFinished,
                )

                Button(
                    onClick = onSaveVersion,
                    enabled = uiState.isDraft && !uiState.isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.size(10.dp))
                    }
                    Text(
                        text = if (uiState.isSaving) {
                            stringResource(R.string.saving_version)
                        } else {
                            stringResource(R.string.save_version)
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.derived_versions_saved, document.versions.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ControlSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${(value.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = 0f..1f,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun VersionHistoryDialog(
    versions: List<RecoveryVersionRecord>,
    selectedKey: String,
    isDraft: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.version_history_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                versions.sortedByDescending { it.createdAt }.forEach { version ->
                    val selected = version.id == selectedKey && !isDraft
                    val settingsLabel = if (version.configuration.controls == RecoveryControls.Default) {
                        stringResource(R.string.default_settings)
                    } else {
                        stringResource(R.string.custom_settings)
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics(mergeDescendants = true) { }
                            .clickable { onSelect(version.id) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = recoveryVariantLabel(version.variant),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = "${formatVersionTime(version.createdAt)} · $settingsLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun RecoveryViewer(
    originalBitmap: ImageBitmap,
    recoveredBitmap: ImageBitmap?,
    comparing: Boolean,
    waitingForRecovered: Boolean,
    resetKey: String,
    modifier: Modifier = Modifier,
) {
    val showRecovered = comparing && recoveredBitmap != null
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val aspectRatio = originalBitmap.width.toFloat() / originalBitmap.height.toFloat()
        val displayWidth = minOf(maxWidth, maxHeight * aspectRatio)
        val displayHeight = displayWidth / aspectRatio
        val imageWidthPx = with(density) { displayWidth.toPx() }
        val imageHeightPx = with(density) { displayHeight.toPx() }
        val handleSizePx = with(density) { HANDLE_SIZE.toPx() }

        var scale by remember(resetKey) { mutableFloatStateOf(1f) }
        var panOffset by remember(resetKey) { mutableStateOf(Offset.Zero) }
        var split by remember(resetKey) { mutableFloatStateOf(0.5f) }

        Box(
            modifier = Modifier
                .size(displayWidth, displayHeight)
                .clip(MaterialTheme.shapes.large),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = panOffset.x
                        translationY = panOffset.y
                    }
                    .pointerInput(resetKey, imageWidthPx, imageHeightPx) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                            val maxX = imageWidthPx * (newScale - 1f) / 2f
                            val maxY = imageHeightPx * (newScale - 1f) / 2f
                            scale = newScale
                            panOffset = if (newScale <= 1f) {
                                Offset.Zero
                            } else {
                                Offset(
                                    (panOffset.x + pan.x).coerceIn(-maxX, maxX),
                                    (panOffset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                            }
                        }
                    },
            ) {
                Image(
                    bitmap = originalBitmap,
                    contentDescription = stringResource(R.string.original),
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
                if (showRecovered && recoveredBitmap != null) {
                    Image(
                        bitmap = recoveredBitmap,
                        contentDescription = stringResource(R.string.recovered_page),
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .matchParentSize()
                            .drawWithContent {
                                clipRect(left = size.width * split) {
                                    this@drawWithContent.drawContent()
                                }
                            },
                    )
                }
            }

            if (waitingForRecovered) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (showRecovered) {
                val dividerColor = MaterialTheme.colorScheme.primary
                Canvas(modifier = Modifier.matchParentSize()) {
                    val x = size.width * split
                    drawLine(
                        color = dividerColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 2.dp.toPx(),
                    )
                }

                CompareBadge(
                    text = stringResource(R.string.before),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                )
                CompareBadge(
                    text = stringResource(R.string.after),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                )

                val handleDescription = stringResource(R.string.compare_handle_description)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset {
                            IntOffset(
                                x = (imageWidthPx * split - handleSizePx / 2f).roundToInt(),
                                y = (imageHeightPx / 2f - handleSizePx / 2f).roundToInt(),
                            )
                        }
                        .size(HANDLE_SIZE)
                        .semantics { contentDescription = handleDescription }
                        .pointerInput(resetKey, imageWidthPx) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                split = (split + dragAmount.x / imageWidthPx)
                                    .coerceIn(0.02f, 0.98f)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        tonalElevation = 4.dp,
                        modifier = Modifier.size(HANDLE_SIZE),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.CompareArrows,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            if (scale > 1.01f) {
                AssistChip(
                    onClick = {
                        scale = 1f
                        panOffset = Offset.Zero
                    },
                    label = { Text(text = stringResource(R.string.reset_view)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        leadingIconContentColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun CompareBadge(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primary,
        tonalElevation = 3.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun LoadingMessage(text: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatVersionTime(timestamp: Long): String {
    val formatter = DateTimeFormatter
        .ofPattern("MMM d, h:mm a", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
    return formatter.format(Instant.ofEpochMilli(timestamp))
}

private const val PREVIEW_MAX_DIMENSION = 1600
private const val MAX_ZOOM = 5f
private val HANDLE_SIZE = 48.dp
