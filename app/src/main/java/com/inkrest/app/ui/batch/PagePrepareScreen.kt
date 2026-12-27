package com.inkrest.app.ui.batch

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import com.inkrest.app.domain.PageCrop
import com.inkrest.app.image.BitmapDecoder
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.components.VariantChoiceChip
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PreparePreview(
    val bitmap: ImageBitmap? = null,
    val done: Boolean = false,
)

@Composable
fun PagePrepareScreen(
    documentId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val application = context.applicationContext as InkrestApplication
    val viewModel: PagePrepareViewModel = viewModel(
        key = documentId,
        factory = PagePrepareViewModel.factory(
            documentId = documentId,
            repository = application.container.documentRepository,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                PagePrepareEvent.Applied -> onBack()
                is PagePrepareEvent.ShowMessage -> {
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
                title = stringResource(R.string.page_prepare_title),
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

            else -> PagePrepareContent(
                uiState = uiState,
                sourceFile = document.originalFile,
                sourceVersionKey = "${document.id}:${document.byteSize}:${document.width}:${document.height}",
                onRotationChange = viewModel::setRotation,
                onCropChange = viewModel::setCrop,
                onApply = viewModel::applyChanges,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun PagePrepareContent(
    uiState: PagePrepareUiState,
    sourceFile: File,
    sourceVersionKey: String,
    onRotationChange: (Int) -> Unit,
    onCropChange: (PageCrop) -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rotation = uiState.rotationQuarterTurns
    val crop = uiState.crop
    val previewKey = "$sourceVersionKey:$rotation:$crop"
    var previewLoad by remember(previewKey) { mutableStateOf(PreparePreview()) }
    LaunchedEffect(previewKey) {
        previewLoad = PreparePreview()
        val bitmap = withContext(Dispatchers.IO) {
            buildAdjustedPreview(sourceFile, rotation, crop)
        }
        previewLoad = PreparePreview(bitmap, done = true)
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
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
                    else -> Image(
                        bitmap = previewBitmap,
                        contentDescription = stringResource(R.string.page_preview_description),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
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
                Text(
                    text = stringResource(R.string.rotation_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (turns in 0..3) {
                        VariantChoiceChip(
                            label = stringResource(R.string.rotation_degrees, turns * 90),
                            selected = rotation == turns,
                            onClick = { onRotationChange(turns) },
                            modifier = Modifier.semantics {
                                if (rotation == turns) liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                }

                TrimSlider(
                    label = stringResource(R.string.crop_left),
                    value = crop.trimLeft,
                    onValueChange = { onCropChange(crop.copy(trimLeft = it)) },
                )
                TrimSlider(
                    label = stringResource(R.string.crop_top),
                    value = crop.trimTop,
                    onValueChange = { onCropChange(crop.copy(trimTop = it)) },
                )
                TrimSlider(
                    label = stringResource(R.string.crop_right),
                    value = crop.trimRight,
                    onValueChange = { onCropChange(crop.copy(trimRight = it)) },
                )
                TrimSlider(
                    label = stringResource(R.string.crop_bottom),
                    value = crop.trimBottom,
                    onValueChange = { onCropChange(crop.copy(trimBottom = it)) },
                )

                Text(
                    text = stringResource(R.string.page_prepare_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Button(
                    onClick = onApply,
                    enabled = !uiState.isApplying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    if (uiState.isApplying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.size(10.dp))
                    }
                    Text(
                        text = if (uiState.isApplying) {
                            stringResource(R.string.applying_changes)
                        } else {
                            stringResource(R.string.apply_changes)
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun TrimSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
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
                text = "${(value.coerceIn(0f, 0.4f) * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(0f, 0.4f),
            onValueChange = onValueChange,
            valueRange = 0f..0.4f,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun buildAdjustedPreview(
    file: File,
    rotationQuarterTurns: Int,
    crop: PageCrop,
): ImageBitmap? {
    val decoded = BitmapDecoder.decodeOriented(file, PREVIEW_MAX_DIMENSION) ?: return null
    var working = decoded
    try {
        val turns = ((rotationQuarterTurns % 4) + 4) % 4
        if (turns != 0) {
            val matrix = Matrix().apply { postRotate(90f * turns) }
            val rotated = Bitmap.createBitmap(
                decoded,
                0,
                0,
                decoded.width,
                decoded.height,
                matrix,
                true,
            )
            if (rotated !== decoded) decoded.recycle()
            working = rotated
        }

        val cleanCrop = crop.sanitized()
        val left = (cleanCrop.trimLeft * working.width).roundToInt()
            .coerceIn(0, working.width - 1)
        val top = (cleanCrop.trimTop * working.height).roundToInt()
            .coerceIn(0, working.height - 1)
        val right = (working.width * (1f - cleanCrop.trimRight)).roundToInt()
            .coerceIn(left + 1, working.width)
        val bottom = (working.height * (1f - cleanCrop.trimBottom)).roundToInt()
            .coerceIn(top + 1, working.height)

        if (left == 0 && top == 0 && right == working.width && bottom == working.height) {
            return working.asImageBitmap()
        }
        val cropped = Bitmap.createBitmap(working, left, top, right - left, bottom - top)
        if (cropped !== working) working.recycle()
        return cropped.asImageBitmap()
    } catch (error: Exception) {
        if (!working.isRecycled) working.recycle()
        return null
    }
}

private const val PREVIEW_MAX_DIMENSION = 1200
