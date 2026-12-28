package com.inkrest.app.ui.advanced

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.data.model.ModelAvailability
import com.inkrest.app.domain.AdvancedResultRecord
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.engine.advanced.AdvancedFallbackReason
import com.inkrest.app.engine.advanced.AdvancedResultKind
import com.inkrest.app.engine.advanced.ArtifactFinding
import com.inkrest.app.image.BitmapDecoder
import com.inkrest.app.ui.components.InkrestBackground
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.components.VariantChoiceChip
import com.inkrest.app.ui.components.recoveryVariantLabel
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class AdvancedPreviewLoad(
    val bitmap: ImageBitmap? = null,
    val done: Boolean = false,
)

@Composable
fun AdvancedScreen(
    documentId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val application = context.applicationContext as InkrestApplication
    val viewModel: AdvancedViewModel = viewModel(
        key = documentId,
        factory = AdvancedViewModel.factory(
            documentId = documentId,
            repository = application.container.documentRepository,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is AdvancedEvent.ShareImage -> {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = event.image.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.image.uri)
                        clipData = ClipData.newUri(
                            context.contentResolver,
                            "INKREST advanced result",
                            event.image.uri,
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        sendIntent,
                        context.getString(R.string.advanced_share_title),
                    ).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                }
                is AdvancedEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(context.getString(event.messageRes))
                }
            }
        }
    }

    InkrestBackground {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            topBar = {
                InkrestTopBar(
                    title = stringResource(R.string.advanced_title),
                    onBack = onBack,
                    actions = {
                        IconButton(
                            onClick = viewModel::exportSelected,
                            enabled = uiState.selectedResult != null && !uiState.isExporting,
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
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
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

            else -> AdvancedContent(
                uiState = uiState,
                originalFile = document.originalFile,
                documentTitle = document.title,
                onSelectBaseVariant = viewModel::selectBaseVariant,
                onDownloadModel = viewModel::downloadModel,
                onCancelDownload = viewModel::cancelModelDownload,
                onRemoveModel = viewModel::removeModel,
                onRun = viewModel::runAdvanced,
                onShowOriginal = viewModel::showOriginal,
                onSelectResult = viewModel::selectResult,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
        }
    }
}

@Composable
private fun AdvancedContent(
    uiState: AdvancedUiState,
    originalFile: File,
    documentTitle: String,
    onSelectBaseVariant: (RecoveryVariant) -> Unit,
    onDownloadModel: () -> Unit,
    onCancelDownload: () -> Unit,
    onRemoveModel: () -> Unit,
    onRun: () -> Unit,
    onShowOriginal: (Boolean) -> Unit,
    onSelectResult: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "intro") {
            Text(
                text = stringResource(R.string.advanced_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        item(key = "model") {
            ModelCard(
                model = uiState.model,
                busy = uiState.isRunning,
                onDownload = onDownloadModel,
                onCancelDownload = onCancelDownload,
                onRemove = onRemoveModel,
            )
        }

        item(key = "base-variant") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.advanced_base_variant),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.advanced_base_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RecoveryVariant.entries.forEach { variant ->
                            VariantChoiceChip(
                                label = recoveryVariantLabel(variant),
                                selected = uiState.baseVariant == variant,
                                onClick = { onSelectBaseVariant(variant) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "run") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onRun,
                        enabled = !uiState.isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        if (uiState.isRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.size(10.dp))
                        }
                        Text(
                            text = if (uiState.isRunning) {
                                stringResource(R.string.advanced_running)
                            } else {
                                stringResource(R.string.advanced_run)
                            },
                            modifier = Modifier.semantics {
                                if (uiState.isRunning) {
                                    liveRegion = LiveRegionMode.Polite
                                }
                            },
                        )
                    }
                    Text(
                        text = stringResource(R.string.advanced_run_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (uiState.selectedResult == null && !uiState.isRunning) {
                        Text(
                            text = stringResource(R.string.advanced_no_result),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        val selectedResult = uiState.selectedResult
        if (selectedResult != null) {
            item(key = "result") {
                AdvancedResultCard(
                    result = selectedResult,
                    originalFile = originalFile,
                    documentTitle = documentTitle,
                    showOriginal = uiState.showOriginal,
                    onShowOriginal = onShowOriginal,
                )
            }
        }

        if (uiState.results.size > 1) {
            item(key = "history") {
                AdvancedHistoryCard(
                    results = uiState.results,
                    selectedId = selectedResult?.id,
                    onSelectResult = onSelectResult,
                )
            }
        }

        item(key = "bottom-space") {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ModelCard(
    model: AdvancedModelUiState,
    busy: Boolean,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    val manifest = model.manifest
    val sizeMb = manifest?.let { ((it.sizeBytes + 524_288L) / 1_048_576L).toInt() } ?: 0
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.advanced_model_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (manifest != null) {
                Text(
                    text = stringResource(
                        R.string.advanced_model_meta,
                        manifest.displayName,
                        manifest.version,
                        sizeMb,
                        manifest.license,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (model.isDownloading) {
                val progress = model.progressPercent
                Text(
                    text = if (progress != null) {
                        stringResource(R.string.advanced_model_downloading, progress)
                    } else {
                        stringResource(R.string.advanced_model_unknown_size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = (progress / 100f).coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            } else {
                val (statusText, statusColor) = when (model.availability) {
                    ModelAvailability.READY -> stringResource(R.string.advanced_model_ready) to
                        MaterialTheme.colorScheme.primary
                    ModelAvailability.INVALID -> stringResource(R.string.advanced_model_invalid) to
                        MaterialTheme.colorScheme.error
                    ModelAvailability.NOT_INSTALLED ->
                        stringResource(R.string.advanced_model_not_installed) to
                            MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor,
                )
            }

            when {
                model.isDownloading -> OutlinedButton(
                    onClick = onCancelDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.advanced_model_cancel))
                }
                model.availability == ModelAvailability.READY -> OutlinedButton(
                    onClick = onRemove,
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.advanced_model_remove))
                }
                else -> Button(
                    onClick = onDownload,
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.advanced_model_download, sizeMb))
                }
            }

            Text(
                text = stringResource(R.string.advanced_model_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (manifest != null) {
                Text(
                    text = manifest.attribution,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AdvancedResultCard(
    result: AdvancedResultRecord,
    originalFile: File,
    documentTitle: String,
    showOriginal: Boolean,
    onShowOriginal: (Boolean) -> Unit,
) {
    val previewFile = if (showOriginal) originalFile else result.file
    var previewLoad by remember(previewFile.absolutePath) { mutableStateOf(AdvancedPreviewLoad()) }
    LaunchedEffect(previewFile.absolutePath) {
        previewLoad = AdvancedPreviewLoad()
        val bitmap = withContext(Dispatchers.IO) {
            if (previewFile.exists()) {
                BitmapDecoder.decodeOriented(previewFile, ADVANCED_PREVIEW_MAX_DIMENSION)
                    ?.asImageBitmap()
            } else {
                null
            }
        }
        previewLoad = AdvancedPreviewLoad(bitmap = bitmap, done = true)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VariantChoiceChip(
                    label = stringResource(R.string.advanced_result_tab),
                    selected = !showOriginal,
                    onClick = { onShowOriginal(false) },
                )
                VariantChoiceChip(
                    label = stringResource(R.string.advanced_original_tab),
                    selected = showOriginal,
                    onClick = { onShowOriginal(true) },
                )
            }

            if (showOriginal) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.original),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            } else {
                val (labelRes, container, content) = when (result.kind) {
                    AdvancedResultKind.MODEL_ENHANCED -> Triple(
                        R.string.advanced_label_model,
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    AdvancedResultKind.CLASSICAL_FALLBACK -> Triple(
                        R.string.advanced_label_classical,
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    AdvancedResultKind.FAITHFUL_FALLBACK -> Triple(
                        R.string.advanced_label_faithful,
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = container,
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelLarge,
                        color = content,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(310.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bitmap = previewLoad.bitmap
                    when {
                        !previewLoad.done -> CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp,
                        )
                        bitmap == null -> Text(
                            text = stringResource(R.string.image_unavailable),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> Image(
                            bitmap = bitmap,
                            contentDescription = stringResource(R.string.preview_of, documentTitle),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            if (showOriginal) {
                Text(
                    text = stringResource(R.string.advanced_original_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.advanced_base_meta,
                        recoveryVariantLabel(result.baseVariant),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = artifactSummary(result),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun artifactSummary(result: AdvancedResultRecord): String {
    val parts = ArrayList<String>()
    if (result.fallbackReason == AdvancedFallbackReason.MODEL_RUNTIME_FAILURE) {
        parts.add(stringResource(R.string.advanced_fallback_model_runtime))
    }
    if (result.fallbackReason == AdvancedFallbackReason.MODEL_NOT_INSTALLED &&
        result.kind != AdvancedResultKind.MODEL_ENHANCED
    ) {
        parts.add(stringResource(R.string.advanced_fallback_model_missing))
    }
    when (result.artifactFinding) {
        ArtifactFinding.PASSED -> {
            val preservation = result.strokePreservation
            parts.add(
                if (preservation != null) {
                    stringResource(
                        R.string.advanced_artifact_passed,
                        (preservation.coerceIn(0f, 1f) * 100f).roundToInt(),
                    )
                } else {
                    stringResource(R.string.advanced_artifact_passed_no_retention)
                },
            )
        }
        ArtifactFinding.STROKE_LOSS -> parts.add(
            stringResource(R.string.advanced_artifact_stroke_loss),
        )
        ArtifactFinding.DARK_ARTIFACT_INCREASE -> parts.add(
            stringResource(R.string.advanced_artifact_dark),
        )
        ArtifactFinding.BACKGROUND_ARTIFACT -> parts.add(
            stringResource(R.string.advanced_artifact_background),
        )
        ArtifactFinding.LARGE_APPEARANCE_CHANGE -> parts.add(
            stringResource(R.string.advanced_artifact_large_change),
        )
        ArtifactFinding.BLANK_RESULT -> parts.add(
            stringResource(R.string.advanced_artifact_blank),
        )
        ArtifactFinding.NOT_CHECKED -> if (parts.isEmpty()) {
            parts.add(stringResource(R.string.advanced_artifact_not_checked))
        }
    }
    val preservation = result.strokePreservation
    val precision = result.strokePrecision
    val areaRatio = result.inkAreaRatio
    if (preservation != null && precision != null && areaRatio != null) {
        parts.add(
            stringResource(
                R.string.advanced_metrics_strokes,
                (preservation.coerceIn(0f, 1f) * 100f).roundToInt(),
                (precision.coerceIn(0f, 1f) * 100f).roundToInt(),
                (areaRatio.coerceIn(0f, 3f) * 100f).roundToInt(),
            ),
        )
    }
    result.backgroundTextureChange?.let { change ->
        parts.add(
            when {
                change <= -0.03f -> stringResource(
                    R.string.advanced_metrics_texture_reduced,
                    (-change * 100f).roundToInt(),
                )
                change >= 0.03f -> stringResource(
                    R.string.advanced_metrics_texture_increased,
                    (change * 100f).roundToInt(),
                )
                else -> stringResource(R.string.advanced_metrics_texture_unchanged)
            },
        )
    }
    result.paperLumaStdChange?.let { change ->
        parts.add(
            when {
                change <= -0.03f -> stringResource(
                    R.string.advanced_metrics_paper_uneven_reduced,
                    (-change * 100f).roundToInt(),
                )
                change >= 0.03f -> stringResource(
                    R.string.advanced_metrics_paper_uneven_increased,
                    (change * 100f).roundToInt(),
                )
                else -> stringResource(R.string.advanced_metrics_paper_uneven_unchanged)
            },
        )
    }
    return parts.joinToString(separator = "\n")
}

@Composable
private fun AdvancedHistoryCard(
    results: List<AdvancedResultRecord>,
    selectedId: String?,
    onSelectResult: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.advanced_history_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            results.take(8).forEach { result ->
                val selected = result.id == selectedId
                val labelRes = when (result.kind) {
                    AdvancedResultKind.MODEL_ENHANCED -> R.string.advanced_label_model
                    AdvancedResultKind.CLASSICAL_FALLBACK -> R.string.advanced_label_classical
                    AdvancedResultKind.FAITHFUL_FALLBACK -> R.string.advanced_label_faithful
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) { }
                        .clickable { onSelectResult(result.id) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        Text(
                            text = formatAdvancedTime(result.createdAt),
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
    }
}

private fun formatAdvancedTime(timestamp: Long): String {
    val formatter = DateTimeFormatter
        .ofPattern("MMM d, h:mm a", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
    return formatter.format(Instant.ofEpochMilli(timestamp))
}

private const val ADVANCED_PREVIEW_MAX_DIMENSION = 1400
