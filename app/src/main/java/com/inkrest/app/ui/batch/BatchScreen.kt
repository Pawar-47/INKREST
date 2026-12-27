package com.inkrest.app.ui.batch

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.ui.components.InkrestBackground
import com.inkrest.app.ui.components.InkrestTopBar

@Composable
fun BatchScreen(
    batchId: String,
    onBack: () -> Unit,
    onOpenPage: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val application = context.applicationContext as InkrestApplication
    val viewModel: BatchViewModel = viewModel(
        key = batchId,
        factory = BatchViewModel.factory(
            batchId = batchId,
            application = application,
            repository = application.container.documentRepository,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BatchEvent.SharePdf -> {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = event.image.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.image.uri)
                        clipData = ClipData.newUri(
                            context.contentResolver,
                            "INKREST PDF",
                            event.image.uri,
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(
                        sendIntent,
                        context.getString(R.string.share_pdf_title),
                    ).apply {
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                }
                is BatchEvent.ShowMessage -> {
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
                    title = stringResource(R.string.pdf_pages_title),
                    onBack = onBack,
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
        when {
            !uiState.loaded -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
            }

            uiState.pages.isEmpty() -> Box(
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

            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "controls") {
                    BatchControlsCard(
                        uiState = uiState,
                        onStart = viewModel::startRecovery,
                        onCancel = viewModel::cancelRecovery,
                        onExport = viewModel::exportPdf,
                    )
                }
                items(
                    items = uiState.pages,
                    key = { page -> page.id },
                ) { page ->
                    val recovered = page.versions.isNotEmpty()
                    BatchPageCard(
                        page = page,
                        selected = page.id in uiState.selectedIds,
                        workRunning = uiState.work.state == BatchWorkState.RUNNING,
                        onToggleSelected = { selected ->
                            viewModel.toggleSelected(page.id, selected)
                        },
                        onOpen = { onOpenPage(page.id, recovered) },
                    )
                }
                item(key = "note") {
                    Text(
                        text = stringResource(R.string.pdf_export_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun BatchControlsCard(
    uiState: BatchUiState,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onExport: () -> Unit,
) {
    val pendingCount = uiState.pages.count { it.versions.isEmpty() }
    val work = uiState.work
    val running = work.state == BatchWorkState.RUNNING

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.pdf_pages_count, uiState.pages.size),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (pendingCount == 0) {
                    stringResource(R.string.batch_complete)
                } else {
                    stringResource(R.string.batch_pending_pages, pendingCount)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (pendingCount == 0) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            if (running) {
                val progressText = if (work.total > 0) {
                    stringResource(
                        R.string.batch_progress,
                        work.currentPage.coerceIn(1, work.total),
                        work.total,
                    )
                } else {
                    stringResource(R.string.batch_starting)
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (work.total > 0) {
                    LinearProgressIndicator(
                        progress = (work.done.toFloat() / work.total.toFloat()).coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            if (running) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.stop_processing))
                }
            } else {
                Button(
                    onClick = onStart,
                    enabled = pendingCount > 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.recover_all_pages))
                }
            }

            Button(
                onClick = onExport,
                enabled = !uiState.isExporting && uiState.selectedIds.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                if (uiState.isExporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                }
                Text(
                    text = if (uiState.isExporting) {
                        stringResource(R.string.exporting_pdf)
                    } else {
                        stringResource(R.string.export_pdf)
                    },
                )
            }
        }
    }
}

@Composable
private fun BatchPageCard(
    page: DocumentRecord,
    selected: Boolean,
    workRunning: Boolean,
    onToggleSelected: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val recovered = page.versions.isNotEmpty()
    val selectDescription = stringResource(R.string.select_page_for_export, page.title)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = onToggleSelected,
                modifier = Modifier.semantics {
                    contentDescription = selectDescription
                },
            )
            AsyncImage(
                model = page.previewFile,
                contentDescription = stringResource(R.string.preview_of, page.title),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 58.dp, height = 76.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(enabled = recovered || !workRunning, onClick = onOpen),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (recovered) {
                        stringResource(R.string.batch_recovered)
                    } else {
                        stringResource(R.string.batch_not_recovered)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (recovered) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                TextButton(
                    onClick = onOpen,
                    enabled = recovered || !workRunning,
                    contentPadding = PaddingValues(horizontal = 0.dp),
                ) {
                    Text(
                        text = if (recovered) {
                            stringResource(R.string.batch_open_page)
                        } else {
                            stringResource(R.string.batch_adjust_page)
                        },
                    )
                }
            }
        }
    }
}
