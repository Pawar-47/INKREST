package com.inkrest.app.ui.diagnosis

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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.inkrest.app.InkrestApplication
import com.inkrest.app.R
import com.inkrest.app.domain.DocumentRecord
import com.inkrest.app.engine.DetectedCondition
import com.inkrest.app.engine.DiagnosisCondition
import com.inkrest.app.engine.DiagnosisConfidence
import com.inkrest.app.engine.DiagnosisReliability
import com.inkrest.app.engine.DiagnosisSeverity
import com.inkrest.app.engine.DocumentDiagnosis
import com.inkrest.app.engine.RecoveryVariant
import com.inkrest.app.ui.components.InkrestTopBar
import com.inkrest.app.ui.components.VariantChoiceChip
import com.inkrest.app.ui.components.recoveryVariantDescription
import com.inkrest.app.ui.components.recoveryVariantLabel

@Composable
fun DiagnosisScreen(
    documentId: String,
    onBack: () -> Unit,
    onOpenEditor: (String, RecoveryVariant) -> Unit,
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
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DiagnosisEvent.OpenEditor -> onOpenEditor(event.documentId, event.preferredVariant)
                is DiagnosisEvent.ShowMessage -> {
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
                title = stringResource(R.string.page_analysis_title),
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
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.diagnosis_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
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

            else -> DiagnosisContent(
                document = document,
                selectedVariant = uiState.selectedVariant,
                isManualSelection = uiState.isManualSelection,
                hasDiagnosis = uiState.hasDiagnosis,
                isRecovering = uiState.isRecovering,
                onChooseVariant = viewModel::chooseVariant,
                onStartRecovery = { viewModel.startRecovery(useDiagnosisProfile = true) },
                onSkipAnalysis = { viewModel.startRecovery(useDiagnosisProfile = false) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

@Composable
private fun DiagnosisContent(
    document: DocumentRecord,
    selectedVariant: RecoveryVariant,
    isManualSelection: Boolean,
    hasDiagnosis: Boolean,
    isRecovering: Boolean,
    onChooseVariant: (RecoveryVariant) -> Unit,
    onStartRecovery: () -> Unit,
    onSkipAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "preview") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                AsyncImage(
                    model = document.originalFile,
                    contentDescription = stringResource(R.string.preview_of, document.title),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 150.dp, max = 240.dp)
                        .padding(10.dp),
                )
            }
        }

        item(key = "diagnosis") {
            DiagnosisSummaryCard(diagnosis = document.diagnosis)
        }

        item(key = "profile") {
            ProfileCard(
                selectedVariant = selectedVariant,
                isManualSelection = isManualSelection,
                hasDiagnosis = hasDiagnosis,
                onChooseVariant = onChooseVariant,
            )
        }

        item(key = "actions") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = onStartRecovery,
                    enabled = !isRecovering,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    if (isRecovering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.size(10.dp))
                    }
                    Text(
                        text = if (isRecovering) {
                            stringResource(R.string.import_recovering)
                        } else {
                            stringResource(R.string.start_recovery)
                        },
                        modifier = Modifier.semantics {
                            if (isRecovering) liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
                TextButton(
                    onClick = onSkipAnalysis,
                    enabled = !isRecovering,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.skip_analysis_recover))
                }
            }
        }

        item(key = "bottom-space") {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DiagnosisSummaryCard(diagnosis: DocumentDiagnosis?) {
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
                text = stringResource(R.string.page_analysis_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            when {
                diagnosis == null -> Text(
                    text = stringResource(R.string.diagnosis_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                diagnosis.conditions.isEmpty() -> Text(
                    text = stringResource(R.string.diagnosis_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                else -> {
                    diagnosis.conditions.forEach { detected ->
                        ConditionRow(detected)
                    }
                    if (diagnosis.reliability == DiagnosisReliability.LIMITED) {
                        Text(
                            text = stringResource(R.string.diagnosis_reliability_limited),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConditionRow(detected: DetectedCondition) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(8.dp),
        ) {}
        Text(
            text = stringResource(
                R.string.condition_line,
                conditionLabel(detected.condition),
                confidenceLabel(detected.confidence),
                severityLabel(detected.severity),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ProfileCard(
    selectedVariant: RecoveryVariant,
    isManualSelection: Boolean,
    hasDiagnosis: Boolean,
    onChooseVariant: (RecoveryVariant) -> Unit,
) {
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
                text = stringResource(R.string.recovery_profile_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (hasDiagnosis && !isManualSelection) {
                    stringResource(R.string.profile_recommended)
                } else {
                    stringResource(R.string.profile_manual)
                },
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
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
                        selected = variant == selectedVariant,
                        onClick = { onChooseVariant(variant) },
                    )
                }
            }
            Text(
                text = recoveryVariantDescription(selectedVariant),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasDiagnosis && !isManualSelection) {
                Text(
                    text = stringResource(R.string.profile_adaptive_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun conditionLabel(condition: DiagnosisCondition): String = stringResource(
    when (condition) {
        DiagnosisCondition.FADED_WRITING -> R.string.condition_faded_writing
        DiagnosisCondition.PENCIL -> R.string.condition_pencil
        DiagnosisCondition.UNEVEN_LIGHTING -> R.string.condition_uneven_lighting
        DiagnosisCondition.SHADOWS -> R.string.condition_shadows
        DiagnosisCondition.BLUR -> R.string.condition_blur
        DiagnosisCondition.BACKGROUND_NOISE -> R.string.condition_background_noise
    },
)

@Composable
private fun confidenceLabel(confidence: DiagnosisConfidence): String = stringResource(
    when (confidence) {
        DiagnosisConfidence.LIKELY -> R.string.confidence_likely
        DiagnosisConfidence.POSSIBLE -> R.string.confidence_possible
        DiagnosisConfidence.UNCERTAIN -> R.string.confidence_uncertain
    },
)

@Composable
private fun severityLabel(severity: DiagnosisSeverity): String = stringResource(
    when (severity) {
        DiagnosisSeverity.MILD -> R.string.severity_mild
        DiagnosisSeverity.MODERATE -> R.string.severity_moderate
        DiagnosisSeverity.STRONG -> R.string.severity_strong
    },
)
