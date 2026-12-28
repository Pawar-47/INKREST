package com.inkrest.app.ui.editor

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ChangeHistory
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.ORIGINAL_SELECTION
import com.inkrest.app.domain.RecoveryVersionRecord
import com.inkrest.app.engine.RecoveryControls
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.image.BitmapDecoder
import com.inkrest.app.ui.components.CircleGlassButton
import com.inkrest.app.ui.components.GlassCard
import com.inkrest.app.ui.components.InkrestBackground
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.components.OptionRow
import com.inkrest.app.ui.components.PillSegmentedControl
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class BitmapLoad(
    val bitmap: ImageBitmap? = null,
    val done: Boolean = false,
)

private val CLEAN_PRESET_CONTROLS = RecoveryControls(
    contrast = 0.68f,
    backgroundCleanup = 0.78f,
    sharpness = 0.45f,
    inkPencilEmphasis = 0.55f,
    recoveryIntensity = 0.6f,
)

private enum class RecoveryPreset(val label: String, val variant: RecoveryVariant) {
    NATURAL("Natural", RecoveryVariant.NATURAL),
    INK("Ink Enhance", RecoveryVariant.INK_ENHANCED),
    PENCIL("Pencil", RecoveryVariant.PENCIL_ENHANCED),
    CLEAN("Clean", RecoveryVariant.INK_ENHANCED),
}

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

    InkrestBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            val document = uiState.document
            when {
                !uiState.loaded -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }

                document == null -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    GlassCard(
                        shape = RoundedCornerShape(24.dp),
                        contentPadding = PaddingValues(20.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.document_missing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> EditorContent(
                    uiState = uiState,
                    document = document,
                    onBack = onBack,
                    onApplyPreset = viewModel::applyPreset,
                    onSelectSavedVersion = viewModel::selectSavedVersion,
                    onControlsChange = viewModel::updateControls,
                    onControlsFinished = viewModel::finishControlsChange,
                    onSaveVersion = viewModel::saveVersion,
                    onExport = viewModel::exportCurrent,
                    onExportValidation = viewModel::exportValidationSheet,
                    onUndo = viewModel::undo,
                    onRedo = viewModel::redo,
                    onOpenRecognition = { onOpenRecognition(document.id) },
                    onOpenAdvanced = { onOpenAdvanced(document.id) },
                    onOpenBatch = document.batchId?.let { batchId ->
                        { onOpenBatch(batchId) }
                    },
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
            )
        }
    }
}

@Composable
private fun EditorContent(
    uiState: EditorUiState,
    document: DocumentRecord,
    onBack: () -> Unit,
    onApplyPreset: (RecoveryVariant, RecoveryControls?) -> Unit,
    onSelectSavedVersion: (String) -> Unit,
    onControlsChange: (RecoveryControls) -> Unit,
    onControlsFinished: () -> Unit,
    onSaveVersion: () -> Unit,
    onExport: () -> Unit,
    onExportValidation: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenRecognition: () -> Unit,
    onOpenAdvanced: () -> Unit,
    onOpenBatch: (() -> Unit)?,
) {
    var showOptions by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var originalTabOverride by remember { mutableStateOf<Boolean?>(null) }
    val editingVariant = uiState.editingVariant
    val showOriginalOnly = originalTabOverride ?: (editingVariant == null)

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

    var originalLoad by remember(document.id) { mutableStateOf(BitmapLoad()) }
    LaunchedEffect(document.id) {
        originalLoad = BitmapLoad()
        val bitmap = withContext(Dispatchers.IO) {
            BitmapDecoder.decodeOriented(document.originalFile, PREVIEW_MAX_DIMENSION)
                ?.asImageBitmap()
        }
        originalLoad = BitmapLoad(bitmap = bitmap, done = true)
    }

    var recoveredLoad by remember(recoveredLoadKey) { mutableStateOf(BitmapLoad()) }
    LaunchedEffect(recoveredLoadKey) {
        recoveredLoad = BitmapLoad()
        val file = recoveredFile
        val bitmap = if (file == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                if (file.exists()) {
                    BitmapDecoder.decodeOriented(file, PREVIEW_MAX_DIMENSION)?.asImageBitmap()
                } else {
                    null
                }
            }
        }
        recoveredLoad = BitmapLoad(bitmap = bitmap, done = true)
    }

    val waitingForRecovered = editingVariant != null && !showOriginalOnly && (
        uiState.isPreviewing ||
            !recoveredLoad.done ||
            (uiState.isDraft && uiState.draftPreviewPath == null)
        )

    fun selectPreset(preset: RecoveryPreset) {
        originalTabOverride = false
        if (preset == RecoveryPreset.CLEAN) {
            onApplyPreset(preset.variant, CLEAN_PRESET_CONTROLS)
        } else {
            onApplyPreset(preset.variant, null)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        InkrestTopBar(
            title = "Recovery Result",
            onBack = onBack,
            actions = {
                Box {
                    CircleGlassButton(
                        icon = Icons.Filled.Tune,
                        contentDescription = "Recovery options",
                        primary = true,
                        onClick = { showOptions = true },
                    )
                    if (uiState.isDraft) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(11.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFFC24B))
                                .border(1.5.dp, Color.White, CircleShape),
                        )
                    }
                }
            },
        )

        PillSegmentedControl(
            options = listOf("Original", "Enhanced"),
            selectedIndex = if (showOriginalOnly) 0 else 1,
            onSelect = { index ->
                if (index == 0) {
                    originalTabOverride = true
                } else {
                    if (editingVariant == null) {
                        val preferred = document.diagnosis?.recommendedVariant
                            ?: RecoveryVariant.INK_ENHANCED
                        val available = document.versions
                        val target = available.firstOrNull { it.variant == preferred }?.variant
                            ?: available.firstOrNull()?.variant
                        if (target != null) {
                            onApplyPreset(target, null)
                        }
                    }
                    originalTabOverride = false
                }
            },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )

        GlassCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
            contentPadding = PaddingValues(8.dp),
        ) {
            val originalBitmap = originalLoad.bitmap
            when {
                !originalLoad.done -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }

                originalBitmap == null -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.image_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> SplitCompareViewer(
                    originalBitmap = originalBitmap,
                    recoveredBitmap = recoveredLoad.bitmap,
                    showRecovered = !showOriginalOnly && editingVariant != null,
                    waitingForRecovered = waitingForRecovered,
                    resetKey = "${document.id}:${editingVariant?.name}:${if (showOriginalOnly) "original" else "enhanced"}:${if (uiState.isDraft) "draft" else uiState.selectedVersionKey}",
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        val hasControls = editingVariant != null
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Adjust Enhancement",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.5.sp,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            if (hasControls) {
                                onControlsChange(RecoveryControls.Default)
                                onControlsFinished()
                                originalTabOverride = false
                            }
                        },
                        enabled = hasControls && uiState.controls != RecoveryControls.Default,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Reset adjustments",
                            tint = if (hasControls && uiState.controls != RecoveryControls.Default) {
                                MaterialTheme.colorScheme.onBackground
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            },
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }

                if (uiState.isPreviewing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    )
                }

                val controls = uiState.controls
                EnhancementSlider(
                    icon = Icons.Filled.WbSunny,
                    label = "Contrast",
                    value = controls.contrast,
                    onValueChange = { value ->
                        if (hasControls) {
                            onControlsChange(controls.copy(contrast = value))
                            originalTabOverride = false
                        }
                    },
                    onValueChangeFinished = onControlsFinished,
                )
                EnhancementSlider(
                    icon = Icons.Filled.WaterDrop,
                    label = "Cleanup",
                    value = controls.backgroundCleanup,
                    onValueChange = { value ->
                        if (hasControls) {
                            onControlsChange(controls.copy(backgroundCleanup = value))
                            originalTabOverride = false
                        }
                    },
                    onValueChangeFinished = onControlsFinished,
                )
                EnhancementSlider(
                    icon = Icons.Filled.ChangeHistory,
                    label = "Sharpness",
                    value = controls.sharpness,
                    onValueChange = { value ->
                        if (hasControls) {
                            onControlsChange(controls.copy(sharpness = value))
                            originalTabOverride = false
                        }
                    },
                    onValueChangeFinished = onControlsFinished,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RecoveryPreset.entries.forEach { preset ->
                        val selected = when (preset) {
                            RecoveryPreset.NATURAL -> editingVariant == RecoveryVariant.NATURAL
                            RecoveryPreset.INK -> editingVariant == RecoveryVariant.INK_ENHANCED &&
                                controls == RecoveryControls.Default
                            RecoveryPreset.PENCIL -> editingVariant == RecoveryVariant.PENCIL_ENHANCED
                            RecoveryPreset.CLEAN -> editingVariant == RecoveryVariant.INK_ENHANCED &&
                                controls == CLEAN_PRESET_CONTROLS
                        }
                        val thumbnailFile = latestVersionForVariant(document, preset.variant)?.file
                            ?: document.originalFile
                        PresetTile(
                            label = preset.label,
                            thumbnailFile = thumbnailFile,
                            selected = selected,
                            enabled = latestVersionForVariant(document, preset.variant) != null,
                            onClick = { selectPreset(preset) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    if (showOptions) {
        AlertDialog(
            onDismissRequest = { showOptions = false },
            title = { Text("Recovery options", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    OptionRow(
                        label = "Save version",
                        value = when {
                            uiState.isSaving -> "Saving…"
                            uiState.isDraft -> "Unsaved changes"
                            else -> "Saved version"
                        },
                        onClick = {
                            if (uiState.isDraft) onSaveVersion()
                            showOptions = false
                        },
                        showDivider = true,
                    )
                    OptionRow(
                        label = "Export image",
                        value = if (uiState.isExporting) "Preparing…" else "",
                        onClick = {
                            onExport()
                            showOptions = false
                        },
                        showDivider = true,
                    )
                    OptionRow(
                        label = "Undo",
                        value = if (uiState.canUndo) "" else "Unavailable",
                        onClick = {
                            onUndo()
                            showOptions = false
                        },
                        showDivider = true,
                    )
                    OptionRow(
                        label = "Redo",
                        value = if (uiState.canRedo) "" else "Unavailable",
                        onClick = {
                            onRedo()
                            showOptions = false
                        },
                        showDivider = true,
                    )
                    OptionRow(
                        label = "Validation sheet",
                        value = "compare all modes",
                        onClick = {
                            showOptions = false
                            onExportValidation()
                        },
                        showDivider = true,
                    )
                    OptionRow(
                        label = "Version history",
                        value = "${document.versions.size} saved",
                        onClick = {
                            showOptions = false
                            showHistory = true
                        },
                        showDivider = true,
                    )
                    OptionRow(
                        label = "Recognize text",
                        value = "",
                        onClick = {
                            showOptions = false
                            onOpenRecognition()
                        },
                        showDivider = true,
                    )
                    OptionRow(
                        label = "Advanced Enhancement",
                        value = "",
                        onClick = {
                            showOptions = false
                            onOpenAdvanced()
                        },
                        showDivider = onOpenBatch != null,
                    )
                    if (onOpenBatch != null) {
                        OptionRow(
                            label = "PDF pages",
                            value = "",
                            onClick = {
                                showOptions = false
                                onOpenBatch()
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showOptions = false }) { Text("Close") }
            },
        )
    }

    if (showHistory) {
        VersionHistoryDialog(
            versions = document.versions,
            selectedKey = uiState.selectedVersionKey,
            isDraft = uiState.isDraft,
            onSelect = { versionId ->
                onSelectSavedVersion(versionId)
                originalTabOverride = false
                showHistory = false
            },
            onDismiss = { showHistory = false },
        )
    }
}

@Composable
private fun EnhancementSlider(
    icon: ImageVector,
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.85f),
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(value.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = value.coerceIn(0f, 1f),
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp),
            )
        }
    }
}

@Composable
private fun PresetTile(
    label: String,
    thumbnailFile: File,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                },
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.White.copy(alpha = 0.8f)
                },
                shape = shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AsyncImage(
            model = thumbnailFile,
            contentDescription = label,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFEDF3FB)),
        )
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                fontSize = 10.5.sp,
            ),
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.9f else 0.45f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SplitCompareViewer(
    originalBitmap: ImageBitmap,
    recoveredBitmap: ImageBitmap?,
    showRecovered: Boolean,
    waitingForRecovered: Boolean,
    resetKey: String,
    modifier: Modifier = Modifier,
) {
    val hasRecovered = showRecovered && recoveredBitmap != null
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
        var split by remember(resetKey) { mutableFloatStateOf(0.48f) }

        Box(
            modifier = Modifier
                .size(displayWidth, displayHeight)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFFF3F6FA)),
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
                    contentDescription = "Original",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                if (hasRecovered && recoveredBitmap != null) {
                    Image(
                        bitmap = recoveredBitmap,
                        contentDescription = "Recovered result",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                clipRect(left = size.width * split) {
                                    this@drawWithContent.drawContent()
                                }
                            },
                    )
                }
            }

            if (waitingForRecovered) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x22FFFFFF)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(30.dp),
                        strokeWidth = 3.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (hasRecovered) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val x = size.width * split
                    drawLine(
                        color = Color.White,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 2.dp.toPx(),
                    )
                }

                val handleDescription = "Drag to compare original and enhanced"
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset {
                            IntOffset(
                                x = (imageWidthPx * split - handleSizePx / 2f).roundToInt(),
                                y = (imageHeightPx * 0.62f - handleSizePx / 2f).roundToInt(),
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
                    shape = CircleShape,
                    color = Color.White,
                    shadowElevation = 5.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ChevronLeft,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(15.dp),
                        )
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }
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
        title = { Text("Saved versions", fontWeight = FontWeight.Bold) },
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
                        "Default settings"
                    } else {
                        "Custom adjustments"
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(version.id) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        },
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = variantLabel(version.variant),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${formatVersionTime(version.createdAt)} · $settingsLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

private fun latestVersionForVariant(
    document: DocumentRecord,
    variant: RecoveryVariant,
): RecoveryVersionRecord? = document.versions
    .filter { it.variant == variant }
    .maxByOrNull { it.createdAt }

private fun variantLabel(variant: RecoveryVariant): String = when (variant) {
    RecoveryVariant.NATURAL -> "Natural"
    RecoveryVariant.INK_ENHANCED -> "Ink Enhanced"
    RecoveryVariant.PENCIL_ENHANCED -> "Pencil Enhanced"
}

private fun formatVersionTime(timestamp: Long): String {
    val formatter = DateTimeFormatter
        .ofPattern("MMM d, h:mm a", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
    return formatter.format(Instant.ofEpochMilli(timestamp))
}

private const val PREVIEW_MAX_DIMENSION = 1600
private const val MAX_ZOOM = 4f
private val HANDLE_SIZE = 42.dp
