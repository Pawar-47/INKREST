package com.inkrest.app.ui.recognition

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.domain.OcrResultRecord
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.engine.ocr.OcrLine
import com.inkrest.app.image.BitmapDecoder
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.components.VariantChoiceChip
import com.inkrest.app.ui.components.recoveryVariantLabel
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class OcrPreviewLoad(
    val bitmap: ImageBitmap? = null,
    val done: Boolean = false,
)

@Composable
fun RecognitionScreen(
    documentId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val application = context.applicationContext as InkrestApplication
    val viewModel: RecognitionViewModel = viewModel(
        key = documentId,
        factory = RecognitionViewModel.factory(
            documentId = documentId,
            repository = application.container.documentRepository,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RecognitionEvent.ShareText -> {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = event.image.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.image.uri)
                        putExtra(Intent.EXTRA_SUBJECT, event.documentTitle)
                        clipData = ClipData.newUri(
                            context.contentResolver,
                            "INKREST transcription",
                            event.image.uri,
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        sendIntent,
                        context.getString(R.string.ocr_share_title),
                    ).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                }
                is RecognitionEvent.ShowMessage -> {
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
                title = stringResource(R.string.recognition_title),
                onBack = onBack,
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

            else -> RecognitionContent(
                uiState = uiState,
                document = document,
                onSelectCandidate = viewModel::selectCandidate,
                onRecognize = viewModel::recognizeSelected,
                onCompareAll = viewModel::compareAllVariants,
                onSaveCorrection = viewModel::saveCorrection,
                onExportText = viewModel::exportText,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun RecognitionContent(
    uiState: RecognitionUiState,
    document: DocumentRecord,
    onSelectCandidate: (String) -> Unit,
    onRecognize: () -> Unit,
    onCompareAll: () -> Unit,
    onSaveCorrection: (String) -> Unit,
    onExportText: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var highlightedLine by remember { mutableStateOf(-1) }
    val selectedCandidate = uiState.candidates.firstOrNull { it.key == uiState.selectedKey }
    val result = uiState.result
    val baselineText = result?.displayText.orEmpty()
    var editedText by remember(result?.candidateKey, result?.machineText, result?.correctedText) {
        mutableStateOf(baselineText)
    }

    LaunchedEffect(uiState.selectedKey, result?.createdAt) {
        highlightedLine = -1
    }

    val isBusy = uiState.isRecognizing || uiState.isComparing
    val processingCandidate = uiState.candidates.firstOrNull { it.key == uiState.processingKey }
    val processingLabel = if (processingCandidate != null) {
        candidateLabel(processingCandidate.variant)
    } else {
        null
    }
    val busyText = when {
        uiState.isComparing && processingLabel != null -> stringResource(
            R.string.ocr_comparing_candidate,
            processingLabel,
        )
        uiState.isRecognizing -> stringResource(R.string.ocr_recognizing)
        else -> null
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "candidates") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                uiState.candidates.forEach { candidate ->
                    VariantChoiceChip(
                        label = candidateLabel(candidate.variant),
                        selected = candidate.key == uiState.selectedKey,
                        onClick = { onSelectCandidate(candidate.key) },
                    )
                }
            }
        }

        item(key = "actions") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (busyText != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = busyText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.semantics {
                                    liveRegion = LiveRegionMode.Polite
                                },
                            )
                        }
                    }
                    Button(
                        onClick = onRecognize,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = if (result == null) {
                                stringResource(R.string.ocr_recognize)
                            } else {
                                stringResource(R.string.ocr_recognize_again)
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = onCompareAll,
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.ocr_compare_all))
                    }
                }
            }
        }

        item(key = "source-image") {
            if (selectedCandidate != null) {
                SourceImageWithRegions(
                    file = selectedCandidate.file,
                    result = result,
                    highlightedLine = highlightedLine,
                    contentDescription = stringResource(R.string.preview_of, document.title),
                )
            }
        }

        item(key = "status") {
            OcrStatusCard(result = result)
        }

        if (result != null && result.lines.isNotEmpty()) {
            itemsIndexed(
                items = result.lines,
                key = { index, _ -> "line-${result.createdAt}-$index" },
            ) { index, line ->
                RecognizedLineRow(
                    index = index,
                    line = line,
                    highlighted = index == highlightedLine,
                    onClick = {
                        highlightedLine = index
                        coroutineScope.launch {
                            listState.animateScrollToItem(2)
                        }
                    },
                )
            }
        }

        if (result != null) {
            item(key = "transcription") {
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.ocr_transcription_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (result.correctedText != null) {
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ocr_corrected_tag),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = editedText,
                            onValueChange = { editedText = it },
                            label = { Text(text = stringResource(R.string.ocr_transcription_label)) },
                            minLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = stringResource(R.string.ocr_machine_separate),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onSaveCorrection(editedText) },
                                enabled = editedText != baselineText &&
                                    editedText.isNotBlank() &&
                                    !isBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.ocr_save_correction),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OutlinedButton(
                                onClick = { onExportText(editedText) },
                                enabled = editedText.isNotBlank() && !uiState.isExporting,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                if (uiState.isExporting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                }
                                Text(
                                    text = if (uiState.isExporting) {
                                        stringResource(R.string.ocr_exporting_text)
                                    } else {
                                        stringResource(R.string.ocr_export_text)
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (uiState.allResults.isNotEmpty()) {
            item(key = "comparison") {
                ComparisonCard(
                    candidates = uiState.candidates,
                    results = uiState.allResults,
                    selectedKey = uiState.selectedKey,
                    onSelectCandidate = onSelectCandidate,
                )
            }
        }
    }
}

@Composable
private fun SourceImageWithRegions(
    file: File,
    result: OcrResultRecord?,
    highlightedLine: Int,
    contentDescription: String,
) {
    val previewLoad by produceState<OcrPreviewLoad>(
        initialValue = OcrPreviewLoad(),
        key1 = file.absolutePath,
    ) {
        value = OcrPreviewLoad()
        val bitmap = withContext(Dispatchers.IO) {
            if (file.exists()) {
                BitmapDecoder.decodeOriented(file, OCR_PREVIEW_MAX_DIMENSION)?.asImageBitmap()
            } else {
                null
            }
        }
        value = OcrPreviewLoad(bitmap = bitmap, done = true)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(290.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val previewBitmap = previewLoad.bitmap
            when {
                !previewLoad.done -> CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                )
                previewBitmap == null -> Text(
                    text = stringResource(R.string.image_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    val aspectRatio = previewBitmap.width.toFloat() / previewBitmap.height.toFloat()
                    val displayWidth = minOf(maxWidth, maxHeight * aspectRatio)
                    val displayHeight = displayWidth / aspectRatio
                    val lineColor = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .size(displayWidth, displayHeight)
                            .clip(MaterialTheme.shapes.medium),
                    ) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = contentDescription,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (result != null && result.imageWidth > 0 && result.imageHeight > 0) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val scaleX = size.width / result.imageWidth.toFloat()
                                val scaleY = size.height / result.imageHeight.toFloat()
                                result.lines.forEachIndexed { index, line ->
                                    if (line.hasRegion) {
                                        val topLeft = Offset(line.left * scaleX, line.top * scaleY)
                                        val regionSize = Size(
                                            (line.right - line.left) * scaleX,
                                            (line.bottom - line.top) * scaleY,
                                        )
                                        val selected = index == highlightedLine
                                        if (selected) {
                                            drawRect(
                                                color = lineColor.copy(alpha = 0.20f),
                                                topLeft = topLeft,
                                                size = regionSize,
                                            )
                                        }
                                        drawRect(
                                            color = lineColor.copy(alpha = if (selected) 1f else 0.42f),
                                            topLeft = topLeft,
                                            size = regionSize,
                                            style = Stroke(
                                                width = if (selected) {
                                                    3.dp.toPx()
                                                } else {
                                                    1.5.dp.toPx()
                                                },
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OcrStatusCard(result: OcrResultRecord?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                result == null -> Text(
                    text = stringResource(R.string.ocr_no_result_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                result.lines.isEmpty() || result.machineText.isBlank() -> Text(
                    text = stringResource(R.string.ocr_no_text),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    Text(
                        text = stringResource(R.string.ocr_result_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val confidence = result.meanConfidence
                    Text(
                        text = if (confidence != null) {
                            stringResource(
                                R.string.ocr_confidence,
                                (confidence.coerceIn(0f, 1f) * 100f).roundToInt(),
                            )
                        } else {
                            stringResource(R.string.ocr_confidence_unavailable)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (confidence != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = pluralStringResource(
                            R.plurals.ocr_lines,
                            result.lineCount,
                            result.lineCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.ocr_tap_to_locate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecognizedLineRow(
    index: Int,
    line: OcrLine,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { }
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = if (highlighted) 0.dp else 1.dp,
    ) {
        Text(
            text = line.text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (highlighted) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun ComparisonCard(
    candidates: List<OcrCandidate>,
    results: List<OcrResultRecord>,
    selectedKey: String,
    onSelectCandidate: (String) -> Unit,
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
                text = stringResource(R.string.ocr_comparison_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            candidates.forEach { candidate ->
                val candidateResult = results.firstOrNull { it.candidateKey == candidate.key }
                    ?: return@forEach
                val selected = candidate.key == selectedKey
                val confidence = candidateResult.meanConfidence
                val confidenceText = if (confidence != null) {
                    stringResource(
                        R.string.ocr_confidence_short,
                        (confidence.coerceIn(0f, 1f) * 100f).roundToInt(),
                    )
                } else {
                    stringResource(R.string.ocr_confidence_short_unavailable)
                }
                val detail = stringResource(
                    R.string.ocr_comparison_detail,
                    candidateResult.lineCount,
                    confidenceText,
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) { }
                        .clickable { onSelectCandidate(candidate.key) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = candidateLabel(candidate.variant),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                text = detail,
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
}

@Composable
private fun candidateLabel(variant: RecoveryVariant?): String = if (variant == null) {
    stringResource(R.string.original)
} else {
    recoveryVariantLabel(variant)
}

private const val OCR_PREVIEW_MAX_DIMENSION = 1400
