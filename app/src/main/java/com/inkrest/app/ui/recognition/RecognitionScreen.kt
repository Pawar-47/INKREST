package com.inkrest.app.ui.recognition

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.domain.OcrResultRecord
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.image.BitmapDecoder
import com.inkrest.app.ui.components.CircleGlassButton
import com.inkrest.app.ui.components.GlassCard
import com.inkrest.app.ui.components.GlassChip
import com.inkrest.app.ui.components.InkrestBackground
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.components.PillSegmentedControl
import com.inkrest.app.ui.theme.InkConfidenceCard
import com.inkrest.app.ui.theme.InkConfidenceGreen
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

                else -> RecognitionContent(
                    uiState = uiState,
                    snackbarHostState = snackbarHostState,
                    onBack = onBack,
                    onSelectCandidate = viewModel::selectCandidate,
                    onRecognize = viewModel::recognizeSelected,
                    onCompareAll = viewModel::compareAllVariants,
                    onSaveCorrection = viewModel::saveCorrection,
                    onExportText = viewModel::exportText,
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
private fun RecognitionContent(
    uiState: RecognitionUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectCandidate: (String) -> Unit,
    onRecognize: () -> Unit,
    onCompareAll: () -> Unit,
    onSaveCorrection: (String) -> Unit,
    onExportText: (String) -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(0) }
    var highlightedLine by remember { mutableIntStateOf(-1) }
    var showEditDialog by remember { mutableStateOf(false) }
    var editText by remember { mutableStateOf("") }

    val result = uiState.result
    val displayText = result?.displayText.orEmpty()
    val candidateForImage = uiState.candidates.firstOrNull { it.key == uiState.selectedKey }

    LaunchedEffect(uiState.selectedKey, result?.createdAt) {
        highlightedLine = -1
    }

    fun copyText() {
        if (displayText.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("INKREST transcription", displayText))
        coroutineScope.launch {
            snackbarHostState.showSnackbar("Text copied to clipboard")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        InkrestTopBar(
            title = "Text Recognition",
            onBack = onBack,
            actions = {
                CircleGlassButton(
                    icon = Icons.Filled.ContentCopy,
                    contentDescription = "Copy text",
                    onClick = { copyText() },
                    enabled = displayText.isNotBlank(),
                )
            },
        )

        PillSegmentedControl(
            options = listOf("Recognized Text", "Original Image"),
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )

        if (selectedTab == 0) {
            RecognizedTextTab(
                uiState = uiState,
                displayText = displayText,
                onLineClick = { index ->
                    highlightedLine = index
                    selectedTab = 1
                },
                onRecognize = onRecognize,
                onCopy = { copyText() },
                onExport = { onExportText(displayText) },
                onEdit = {
                    editText = displayText
                    showEditDialog = true
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            OriginalImageTab(
                uiState = uiState,
                imageFile = candidateForImage?.file,
                highlightedLine = highlightedLine,
                onSelectCandidate = onSelectCandidate,
                onRecognize = onRecognize,
                onCompareAll = onCompareAll,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    if (showEditDialog) {
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text("Edit Text", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { editText = it },
                        minLines = 7,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Machine output is kept separately from your edits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveCorrection(editText)
                        showEditDialog = false
                    },
                ) {
                    Text("Save correction", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun RecognizedTextTab(
    uiState: RecognitionUiState,
    displayText: String,
    onLineClick: (Int) -> Unit,
    onRecognize: () -> Unit,
    onCopy: () -> Unit,
    onExport: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val result = uiState.result
    val isBusy = uiState.isRecognizing || uiState.isComparing
    val hasText = displayText.isNotBlank()

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(modifier = Modifier.height(6.dp))

        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 310.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        ) {
            when {
                result == null && isBusy -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 274.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Recognizing text…",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                result == null -> Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "No text has been recognized for this image yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    GlassCard(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        onClick = onRecognize,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = "Recognize Text",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }

                result.lines.isEmpty() || result.machineText.isBlank() -> Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "No reliable text was recognized on this image. Try another variant or keep the recovered image.",
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 16.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    if (result.machineText.isNotBlank()) {
                        Text(
                            text = result.machineText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Recognize again",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(enabled = !isBusy, onClick = onRecognize)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }

                else -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (result.correctedText != null) {
                        Text(
                            text = "Correction saved",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        Text(
                            text = result.correctedText,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 17.sp,
                                lineHeight = 26.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    } else {
                        result.lines.forEachIndexed { index, line ->
                            if (line.text.isBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                            } else {
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 17.sp,
                                        lineHeight = 26.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onLineClick(index) }
                                        .padding(vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        ConfidenceCard(result = result, isBusy = isBusy)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OcrActionButton(
                icon = Icons.Filled.ContentCopy,
                label = "Copy Text",
                enabled = hasText,
                onClick = onCopy,
                modifier = Modifier.weight(1f),
            )
            OcrActionButton(
                icon = Icons.Filled.IosShare,
                label = if (uiState.isExporting) "Preparing…" else "Export Text",
                enabled = hasText && !uiState.isExporting,
                onClick = onExport,
                modifier = Modifier.weight(1f),
            )
        }

        OcrActionButton(
            icon = Icons.Filled.Edit,
            label = "Edit Text",
            enabled = result != null,
            onClick = onEdit,
            modifier = Modifier.fillMaxWidth(),
            horizontal = true,
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ConfidenceCard(
    result: OcrResultRecord?,
    isBusy: Boolean,
) {
    val hasReliableText = result != null && result.lines.isNotEmpty() && result.machineText.isNotBlank()
    val confidence = result?.meanConfidence
    val (label, detail, cardColor, accent) = when {
        result == null && isBusy -> Quadruple(
            "Checking Confidence",
            "Recognition in progress",
            MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
            MaterialTheme.colorScheme.primary,
        )
        result == null -> Quadruple(
            "No Result Yet",
            "Tap Recognize Text to scan this page",
            MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
            MaterialTheme.colorScheme.primary,
        )
        !hasReliableText || confidence == null -> Quadruple(
            "Review Suggested",
            "Confidence unavailable — check the text",
            Color(0xFFFFF1D6),
            Color(0xFFC07A12),
        )
        else -> {
            val pct = (confidence.coerceIn(0f, 1f) * 100f).roundToInt()
            when {
                pct >= 85 -> Quadruple(
                    "High Confidence",
                    "$pct% Accuracy",
                    InkConfidenceCard,
                    InkConfidenceGreen,
                )
                pct >= 65 -> Quadruple(
                    "Medium Confidence",
                    "$pct% Accuracy",
                    Color(0xFFFFF1D6),
                    Color(0xFFC07A12),
                )
                else -> Quadruple(
                    "Low Confidence",
                    "$pct% Accuracy",
                    Color(0xFFFFE4E0),
                    Color(0xFFC0483D),
                )
            }
        }
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = cardColor,
        borderColor = Color.White.copy(alpha = 0.7f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (hasReliableText) {
                        Icons.Filled.CheckCircle
                    } else {
                        Icons.Filled.Info
                    },
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                    ),
                    color = accent,
                )
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)

@Composable
private fun OcrActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
) {
    GlassCard(
        modifier = modifier.height(if (horizontal) 54.dp else 74.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (enabled) 0.82f else 0.5f),
        onClick = if (enabled) onClick else null,
    ) {
        if (horizontal) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.9f else 0.4f),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.95f else 0.4f),
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.9f else 0.4f),
                    modifier = Modifier.size(23.dp),
                )
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.95f else 0.4f),
                )
            }
        }
    }
}

@Composable
private fun OriginalImageTab(
    uiState: RecognitionUiState,
    imageFile: File?,
    highlightedLine: Int,
    onSelectCandidate: (String) -> Unit,
    onRecognize: () -> Unit,
    onCompareAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val busy = uiState.isRecognizing || uiState.isComparing
    Column(
        modifier = modifier.padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            uiState.candidates.forEach { candidate ->
                GlassChip(
                    label = candidateLabel(candidate.variant),
                    selected = candidate.key == uiState.selectedKey,
                    onClick = { onSelectCandidate(candidate.key) },
                )
            }
        }

        GlassCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
            contentPadding = PaddingValues(8.dp),
        ) {
            if (imageFile != null) {
                SourceImageWithBoxes(
                    file = imageFile,
                    result = uiState.result,
                    highlightedLine = highlightedLine,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.image_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TinyActionPill(
                label = when {
                    uiState.isComparing -> "Comparing…"
                    busy -> "Recognizing…"
                    uiState.result == null -> "Recognize This Variant"
                    else -> "Recognize Again"
                },
                onClick = onRecognize,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
            TinyActionPill(
                label = "Compare All Variants",
                onClick = onCompareAll,
                enabled = !busy,
                modifier = Modifier.weight(1f),
            )
        }

        if (uiState.allResults.isNotEmpty()) {
            val resultsByKey = uiState.allResults.associateBy { it.candidateKey }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                uiState.candidates.forEach { candidate ->
                    val candidateResult = resultsByKey[candidate.key] ?: return@forEach
                    val confidence = candidateResult.meanConfidence
                    val short = if (confidence != null) {
                        "${(confidence.coerceIn(0f, 1f) * 100f).roundToInt()}%"
                    } else {
                        "—"
                    }
                    GlassChip(
                        label = "${candidateLabel(candidate.variant)} · ${candidateResult.lineCount} lines · $short",
                        selected = candidate.key == uiState.selectedKey,
                        onClick = { onSelectCandidate(candidate.key) },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun TinyActionPill(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier.height(46.dp),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = if (enabled) 0.84f else 0.5f),
        onClick = if (enabled) onClick else null,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                ),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.95f else 0.45f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SourceImageWithBoxes(
    file: File,
    result: OcrResultRecord?,
    highlightedLine: Int,
    modifier: Modifier = Modifier,
) {
    var previewLoad by remember(file.absolutePath) { mutableStateOf(OcrPreviewLoad()) }
    LaunchedEffect(file.absolutePath) {
        previewLoad = OcrPreviewLoad()
        val bitmap = withContext(Dispatchers.IO) {
            if (file.exists()) {
                BitmapDecoder.decodeOriented(file, OCR_PREVIEW_MAX_DIMENSION)?.asImageBitmap()
            } else {
                null
            }
        }
        previewLoad = OcrPreviewLoad(bitmap = bitmap, done = true)
    }

    BoxWithConstraints(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFFF3F6FA)),
        contentAlignment = Alignment.Center,
    ) {
        val previewBitmap = previewLoad.bitmap
        when {
            !previewLoad.done -> CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 3.dp,
                color = MaterialTheme.colorScheme.primary,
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
                        .clip(RoundedCornerShape(18.dp)),
                ) {
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "Source image",
                        contentScale = ContentScale.Fit,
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
                                            color = lineColor.copy(alpha = 0.22f),
                                            topLeft = topLeft,
                                            size = regionSize,
                                        )
                                    }
                                    drawRect(
                                        color = lineColor.copy(alpha = if (selected) 1f else 0.42f),
                                        topLeft = topLeft,
                                        size = regionSize,
                                        style = Stroke(
                                            width = if (selected) 3.dp.toPx() else 1.5.dp.toPx(),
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

@Composable
private fun candidateLabel(variant: RecoveryVariant?): String = when (variant) {
    null -> "Original"
    RecoveryVariant.NATURAL -> "Natural"
    RecoveryVariant.INK_ENHANCED -> "Ink Enhance"
    RecoveryVariant.PENCIL_ENHANCED -> "Pencil"
}

private const val OCR_PREVIEW_MAX_DIMENSION = 1400
