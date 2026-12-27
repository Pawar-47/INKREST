package com.inkrest.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.inkrest.app.data.settings.AppFontSize
import com.inkrest.app.data.settings.AppThemeChoice
import com.inkrest.app.data.settings.InkrestSettings
import com.inkrest.app.data.settings.SettingsRepository
import com.inkrest.app.ui.InkrestApp
import com.inkrest.app.ui.theme.InkrestTheme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsRepository = (application as InkrestApplication)
            .container
            .settingsRepository
        setContent {
            val settingsViewModel: RootSettingsViewModel = viewModel(
                factory = RootSettingsViewModel.factory(settingsRepository),
            )
            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (settings.theme) {
                AppThemeChoice.SYSTEM -> systemDark
                AppThemeChoice.LIGHT -> false
                AppThemeChoice.DARK -> true
            }
            val fontScale = when (settings.fontSize) {
                AppFontSize.SMALL -> 0.9f
                AppFontSize.NORMAL -> 1f
                AppFontSize.LARGE -> 1.12f
            }
            InkrestTheme(darkTheme = darkTheme, fontScale = fontScale) {
                InkrestApp()
            }
        }
    }
}

class RootSettingsViewModel(repository: SettingsRepository) : ViewModel() {
    val settings: StateFlow<InkrestSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = InkrestSettings(),
    )

    companion object {
        fun factory(repository: SettingsRepository): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { RootSettingsViewModel(repository) }
            }
    }
}
