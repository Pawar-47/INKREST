package com.inkrest.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.inkrest.app.InkrestApplication
import com.inkrest.app.data.settings.AppFontSize
import com.inkrest.app.data.settings.AppThemeChoice
import com.inkrest.app.data.settings.DefaultRecoveryMode
import com.inkrest.app.data.settings.EnhancementIntensity
import com.inkrest.app.data.settings.ImageQualitySetting
import com.inkrest.app.ui.components.CircleGlassButton
import com.inkrest.app.ui.components.GlassCard
import com.inkrest.app.ui.components.InkrestBackground
import com.inkrest.app.ui.components.OptionRow
import com.inkrest.app.ui.components.ScreenTitle

private data class SettingDialogState(
    val title: String,
    val options: List<Pair<String, Boolean>>,
    val onChoose: (Int) -> Unit,
)

private data class SettingsRow(
    val label: String,
    val value: String,
    val onClick: () -> Unit,
)

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val application = context.applicationContext as InkrestApplication
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(application.container.settingsRepository),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    var dialog by remember { mutableStateOf<SettingDialogState?>(null) }

    val normalizedQuery = uiState.query.trim()
    fun matches(label: String): Boolean =
        normalizedQuery.isEmpty() || label.contains(normalizedQuery, ignoreCase = true)

    val recoveryRows = listOf(
        SettingsRow("Default Mode", defaultModeLabel(settings.defaultMode)) {
            dialog = SettingDialogState(
                title = "Default Mode",
                options = listOf(
                    "Faithful Recovery" to (settings.defaultMode == DefaultRecoveryMode.FAITHFUL),
                    "Advanced Enhancement" to (settings.defaultMode == DefaultRecoveryMode.ADVANCED),
                ),
                onChoose = { index ->
                    viewModel.setDefaultMode(
                        if (index == 0) DefaultRecoveryMode.FAITHFUL else DefaultRecoveryMode.ADVANCED,
                    )
                    dialog = null
                },
            )
        },
        SettingsRow("Enhancement Intensity", intensityLabel(settings.intensity)) {
            dialog = SettingDialogState(
                title = "Enhancement Intensity",
                options = listOf(
                    "Low" to (settings.intensity == EnhancementIntensity.LOW),
                    "Balanced" to (settings.intensity == EnhancementIntensity.BALANCED),
                    "High" to (settings.intensity == EnhancementIntensity.HIGH),
                ),
                onChoose = { index ->
                    viewModel.setIntensity(
                        when (index) {
                            0 -> EnhancementIntensity.LOW
                            1 -> EnhancementIntensity.BALANCED
                            else -> EnhancementIntensity.HIGH
                        },
                    )
                    dialog = null
                },
            )
        },
        SettingsRow("Image Quality", qualityLabel(settings.imageQuality)) {
            dialog = SettingDialogState(
                title = "Image Quality",
                options = listOf(
                    "Auto" to (settings.imageQuality == ImageQualitySetting.AUTO),
                    "High Quality" to (settings.imageQuality == ImageQualitySetting.HIGH),
                    "Compact" to (settings.imageQuality == ImageQualitySetting.COMPACT),
                ),
                onChoose = { index ->
                    viewModel.setImageQuality(
                        when (index) {
                            0 -> ImageQualitySetting.AUTO
                            1 -> ImageQualitySetting.HIGH
                            else -> ImageQualitySetting.COMPACT
                        },
                    )
                    dialog = null
                },
            )
        },
    ).filter { matches(it.label) }

    val appearanceRows = listOf(
        SettingsRow("Theme", themeLabel(settings.theme)) {
            dialog = SettingDialogState(
                title = "Theme",
                options = listOf(
                    "System Default" to (settings.theme == AppThemeChoice.SYSTEM),
                    "Light" to (settings.theme == AppThemeChoice.LIGHT),
                    "Dark" to (settings.theme == AppThemeChoice.DARK),
                ),
                onChoose = { index ->
                    viewModel.setTheme(
                        when (index) {
                            0 -> AppThemeChoice.SYSTEM
                            1 -> AppThemeChoice.LIGHT
                            else -> AppThemeChoice.DARK
                        },
                    )
                    dialog = null
                },
            )
        },
        SettingsRow("Font Size", fontSizeLabel(settings.fontSize)) {
            dialog = SettingDialogState(
                title = "Font Size",
                options = listOf(
                    "Small" to (settings.fontSize == AppFontSize.SMALL),
                    "Normal" to (settings.fontSize == AppFontSize.NORMAL),
                    "Large" to (settings.fontSize == AppFontSize.LARGE),
                ),
                onChoose = { index ->
                    viewModel.setFontSize(
                        when (index) {
                            0 -> AppFontSize.SMALL
                            1 -> AppFontSize.NORMAL
                            else -> AppFontSize.LARGE
                        },
                    )
                    dialog = null
                },
            )
        },
    ).filter { matches(it.label) }

    val showLanguage = matches("Language")
    val showHandwriting = matches("Handwriting Recognition") || matches("Enable experimental model")
    val showOcrSection = showLanguage || showHandwriting

    InkrestBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            ScreenTitle(
                title = "Settings",
                trailing = {
                    CircleGlassButton(
                        icon = Icons.Filled.Search,
                        contentDescription = "Search settings",
                        onClick = viewModel::toggleSearch,
                    )
                },
            )
            if (uiState.searchVisible) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = uiState.query,
                    onValueChange = viewModel::setQuery,
                    placeholder = {
                        Text("Search settings", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.85f),
                        focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                        focusedTextColor = MaterialTheme.colorScheme.onBackground,
                        unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                        cursorColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (recoveryRows.isNotEmpty()) {
                SettingsSection(title = "Recovery Preferences") {
                    recoveryRows.forEachIndexed { index, row ->
                        OptionRow(
                            label = row.label,
                            value = row.value,
                            onClick = row.onClick,
                            showDivider = index < recoveryRows.lastIndex,
                        )
                    }
                }
            }

            if (showOcrSection) {
                SettingsSection(title = "OCR Settings") {
                    if (showLanguage) {
                        OptionRow(
                            label = "Language",
                            value = settings.language,
                            onClick = {
                                dialog = SettingDialogState(
                                    title = "Language",
                                    options = listOf("English" to true),
                                    onChoose = { dialog = null },
                                )
                            },
                            showDivider = showHandwriting,
                        )
                    }
                    if (showHandwriting) {
                        OcrSwitchRow(
                            title = "Handwriting Recognition",
                            subtitle = "Prefer downloaded TrOCR model in Text Recognition",
                            checked = settings.handwritingRecognition,
                            onCheckedChange = viewModel::setHandwritingRecognition,
                        )
                    }
                }
            }

            if (appearanceRows.isNotEmpty()) {
                SettingsSection(title = "Appearance") {
                    appearanceRows.forEachIndexed { index, row ->
                        OptionRow(
                            label = row.label,
                            value = row.value,
                            onClick = row.onClick,
                            showDivider = index < appearanceRows.lastIndex,
                        )
                    }
                }
            }
        }
    }

    dialog?.let { state ->
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(state.title, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    state.options.forEachIndexed { index, option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { state.onChoose(index) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = option.second,
                                onClick = { state.onChoose(index) },
                            )
                            Text(option.first, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { dialog = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
            ),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
        )
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
private fun OcrSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

private fun defaultModeLabel(mode: DefaultRecoveryMode): String = when (mode) {
    DefaultRecoveryMode.FAITHFUL -> "Faithful Recovery"
    DefaultRecoveryMode.ADVANCED -> "Advanced Enhancement"
}

private fun intensityLabel(value: EnhancementIntensity): String = when (value) {
    EnhancementIntensity.LOW -> "Low"
    EnhancementIntensity.BALANCED -> "Balanced"
    EnhancementIntensity.HIGH -> "High"
}

private fun qualityLabel(value: ImageQualitySetting): String = when (value) {
    ImageQualitySetting.AUTO -> "Auto"
    ImageQualitySetting.HIGH -> "High Quality"
    ImageQualitySetting.COMPACT -> "Compact"
}

private fun themeLabel(value: AppThemeChoice): String = when (value) {
    AppThemeChoice.SYSTEM -> "System Default"
    AppThemeChoice.LIGHT -> "Light"
    AppThemeChoice.DARK -> "Dark"
}

private fun fontSizeLabel(value: AppFontSize): String = when (value) {
    AppFontSize.SMALL -> "Small"
    AppFontSize.NORMAL -> "Normal"
    AppFontSize.LARGE -> "Large"
}
