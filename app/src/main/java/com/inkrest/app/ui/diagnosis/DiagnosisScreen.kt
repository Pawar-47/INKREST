package com.inkrest.app.ui.diagnosis

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.data.settings.DefaultRecoveryMode
import com.inkrest.app.data.settings.InkrestSettings
import com.inkrest.app.engine.DiagnosisCondition
import com.inkrest.app.engine.DiagnosisReliability
import com.inkrest.app.engine.DocumentDiagnosis
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.ui.components.CircleGlassButton
import com.inkrest.app.ui.components.GlassCard
import com.inkrest.app.ui.components.InkrestBackground
import com.inkrest.app.ui.components.InkrestGradientButton
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.theme.InkConfidenceCard
import com.inkrest.app.ui.theme.InkConfidenceGreen

@Composable
fun DiagnosisScreen(
    documentId: String,
    onBack: () -> Unit,
    onOpenEditor: (String, RecoveryVariant) -> Unit,
    onOpenAdvanced: (String) -> Unit,
) {
    val context = LocalContext.current
    val application = context.applicationContext as InkrestApplication
    val viewModel: DiagnosisViewModel = viewModel(
        key = documentId,
        factory = DiagnosisViewModel.factory(
            documentId = documentId,
            repository = application.container.documentRepository,
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by application.container.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = InkrestSettings())
    val snackbarHostState = remember { SnackbarHostState() }
    var advancedOverride by remember { mutableStateOf<Boolean?>(null) }
    val advancedMode = advancedOverride ?: (settings.defaultMode == DefaultRecoveryMode.ADVANCED)
    var showDetails by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DiagnosisEvent.OpenEditor -> onOpenEditor(event.documentId, event.preferredVariant)
                is DiagnosisEvent.OpenAdvanced -> onOpenAdvanced(event.documentId)
                is DiagnosisEvent.ShowMessage -> {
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
                            text = androidx.compose.ui.res.stringResource(R.string.document_missing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                ) {
                    InkrestTopBar(
                        title = "Document Preview",
                        onBack = onBack,
                        actions = {
                            CircleGlassButton(
                                icon = Icons.Filled.MoreHoriz,
                                contentDescription = "Page details",
                                onClick = { showDetails = true },
                            )
                        },
                    )

                    GlassCard(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                        contentPadding = PaddingValues(8.dp),
                    ) {
                        AsyncImage(
                            model = document.originalFile,
                            contentDescription = "Preview of ${document.title}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(22.dp)),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                            contentPadding = PaddingValues(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(InkConfidenceCard),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = InkConfidenceGreen,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (uiState.hasDiagnosis) {
                                            "Analysis Complete"
                                        } else {
                                            "Ready to Recover"
                                        },
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.5.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onBackground,
                                    )
                                    Text(
                                        text = diagnosisHeadline(document.diagnosis),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 11.5.sp,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Recovery Mode",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.sp,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RecoveryModeCard(
                                title = "Faithful Recovery",
                                subtitle = "Preserve original\nwriting",
                                icon = Icons.Filled.CheckCircle,
                                selected = !advancedMode,
                                onClick = {
                                    if (!uiState.isRecovering) advancedOverride = false
                                },
                                modifier = Modifier.weight(1f),
                            )
                            RecoveryModeCard(
                                title = "Advanced\nEnhancement",
                                subtitle = "Maximize\nreadability",
                                icon = Icons.Filled.AutoFixHigh,
                                selected = advancedMode,
                                onClick = {
                                    if (!uiState.isRecovering) advancedOverride = true
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        InkrestGradientButton(
                            text = if (uiState.isRecovering) "Recovering…" else "Start Recovery",
                            onClick = {
                                viewModel.startRecovery(
                                    useDiagnosisProfile = true,
                                    openAdvanced = advancedMode,
                                )
                            },
                            enabled = !uiState.isRecovering,
                            loading = uiState.isRecovering,
                            trailingArrow = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                        )
                    }
                }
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

    if (showDetails) {
        val diagnosis = uiState.document?.diagnosis
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text("Page details", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    uiState.document?.let { doc ->
                        Text(
                            text = doc.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "${doc.width} × ${doc.height} px",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (diagnosis == null) {
                        Text(
                            text = "This page could not be analysed. You can still recover it manually.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (diagnosis.conditions.isEmpty()) {
                        Text(
                            text = "No strong degradation was detected. A balanced cleanup is recommended.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        diagnosis.conditions.forEach { detected ->
                            Text(
                                text = "• ${conditionTitle(detected.condition)} — ${detected.confidence.name.lowercase()}, ${detected.severity.name.lowercase()}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        if (diagnosis.reliability == DiagnosisReliability.LIMITED) {
                            Text(
                                text = "Analysis confidence is limited for this image.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDetails = false }) {
                    Text("Close")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDetails = false
                        advancedOverride = false
                        viewModel.startRecovery(useDiagnosisProfile = false, openAdvanced = false)
                    },
                ) {
                    Text("Skip analysis & recover")
                }
            },
        )
    }
}

@Composable
private fun RecoveryModeCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier.height(122.dp),
        shape = RoundedCornerShape(22.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.58f)
        },
        borderColor = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.White.copy(alpha = 0.78f)
        },
        onClick = onClick,
        contentPadding = PaddingValues(10.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(19.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f)
                    },
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.height(7.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun diagnosisHeadline(diagnosis: DocumentDiagnosis?): String {
    if (diagnosis == null) return "Analysis unavailable · Manual recovery"
    if (diagnosis.conditions.isEmpty()) return "Clean Page · Balanced Contrast"
    if (diagnosis.conditions.any { it.condition == DiagnosisCondition.FADED_WRITING }) {
        return "Faded Ink · Low Contrast"
    }
    return diagnosis.conditions
        .take(2)
        .joinToString(" · ") { conditionTitle(it.condition) }
}

private fun conditionTitle(condition: DiagnosisCondition): String = when (condition) {
    DiagnosisCondition.FADED_WRITING -> "Faded Writing"
    DiagnosisCondition.PENCIL -> "Pencil Writing"
    DiagnosisCondition.UNEVEN_LIGHTING -> "Uneven Lighting"
    DiagnosisCondition.SHADOWS -> "Shadows"
    DiagnosisCondition.BLUR -> "Possible Blur"
    DiagnosisCondition.BACKGROUND_NOISE -> "Background Noise"
    DiagnosisCondition.PAPER_TEXTURE -> "Paper Texture"
    DiagnosisCondition.BLEED_THROUGH -> "Possible Bleed-Through"
}
