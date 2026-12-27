package com.inkrest.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.data.settings.AppFontSize
import com.inkrest.app.data.settings.AppThemeChoice
import com.inkrest.app.data.settings.DefaultRecoveryMode
import com.inkrest.app.data.settings.EnhancementIntensity
import com.inkrest.app.data.settings.ImageQualitySetting
import com.inkrest.app.data.settings.InkrestSettings
import com.inkrest.app.data.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: InkrestSettings = InkrestSettings(),
    val query: String = "",
    val searchVisible: Boolean = false,
)

class SettingsViewModel(private val repository: SettingsRepository) : ViewModel() {
    private val query = MutableStateFlow("")
    private val searchVisible = MutableStateFlow(false)

    val uiState: StateFlow<SettingsUiState> = combine(
        repository.settings,
        query,
        searchVisible,
    ) { settings, searchQuery, isSearchVisible ->
        SettingsUiState(settings, searchQuery, isSearchVisible)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun setQuery(value: String) {
        query.value = value
    }

    fun toggleSearch() {
        searchVisible.value = !searchVisible.value
        if (!searchVisible.value) query.value = ""
    }

    fun setDefaultMode(value: DefaultRecoveryMode) {
        viewModelScope.launch { repository.setDefaultMode(value) }
    }

    fun setIntensity(value: EnhancementIntensity) {
        viewModelScope.launch { repository.setIntensity(value) }
    }

    fun setImageQuality(value: ImageQualitySetting) {
        viewModelScope.launch { repository.setImageQuality(value) }
    }

    fun setHandwritingRecognition(enabled: Boolean) {
        viewModelScope.launch { repository.setHandwritingRecognition(enabled) }
    }

    fun setTheme(value: AppThemeChoice) {
        viewModelScope.launch { repository.setTheme(value) }
    }

    fun setFontSize(value: AppFontSize) {
        viewModelScope.launch { repository.setFontSize(value) }
    }

    companion object {
        fun factory(repository: SettingsRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { SettingsViewModel(repository) }
            }
    }
}
