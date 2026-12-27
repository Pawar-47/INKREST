package com.inkrest.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "inkrest_settings",
)

enum class DefaultRecoveryMode {
    FAITHFUL,
    ADVANCED,
}

enum class EnhancementIntensity {
    LOW,
    BALANCED,
    HIGH,
}

enum class ImageQualitySetting {
    AUTO,
    HIGH,
    COMPACT,
}

enum class AppThemeChoice {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppFontSize {
    SMALL,
    NORMAL,
    LARGE,
}

data class InkrestSettings(
    val defaultMode: DefaultRecoveryMode = DefaultRecoveryMode.FAITHFUL,
    val intensity: EnhancementIntensity = EnhancementIntensity.BALANCED,
    val imageQuality: ImageQualitySetting = ImageQualitySetting.AUTO,
    val language: String = "English",
    val handwritingRecognition: Boolean = false,
    val theme: AppThemeChoice = AppThemeChoice.SYSTEM,
    val fontSize: AppFontSize = AppFontSize.NORMAL,
)

class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext

    val settings: Flow<InkrestSettings> = appContext.settingsDataStore.data.map { prefs ->
        InkrestSettings(
            defaultMode = prefs[KEY_DEFAULT_MODE].toEnum(DefaultRecoveryMode.FAITHFUL),
            intensity = prefs[KEY_INTENSITY].toEnum(EnhancementIntensity.BALANCED),
            imageQuality = prefs[KEY_IMAGE_QUALITY].toEnum(ImageQualitySetting.AUTO),
            language = prefs[KEY_LANGUAGE] ?: "English",
            handwritingRecognition = prefs[KEY_HANDWRITING] ?: false,
            theme = prefs[KEY_THEME].toEnum(AppThemeChoice.SYSTEM),
            fontSize = prefs[KEY_FONT_SIZE].toEnum(AppFontSize.NORMAL),
        )
    }

    suspend fun setDefaultMode(value: DefaultRecoveryMode) = putString(KEY_DEFAULT_MODE, value.name)

    suspend fun setIntensity(value: EnhancementIntensity) = putString(KEY_INTENSITY, value.name)

    suspend fun setImageQuality(value: ImageQualitySetting) = putString(KEY_IMAGE_QUALITY, value.name)

    suspend fun setLanguage(value: String) = putString(KEY_LANGUAGE, value)

    suspend fun setHandwritingRecognition(enabled: Boolean) {
        appContext.settingsDataStore.edit { prefs ->
            prefs[KEY_HANDWRITING] = enabled
        }
    }

    suspend fun setTheme(value: AppThemeChoice) = putString(KEY_THEME, value.name)

    suspend fun setFontSize(value: AppFontSize) = putString(KEY_FONT_SIZE, value.name)

    private suspend fun putString(key: Preferences.Key<String>, value: String) {
        appContext.settingsDataStore.edit { prefs -> prefs[key] = value }
    }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        this?.let { stored -> enumValues<T>().firstOrNull { it.name == stored } } ?: default

    private companion object {
        val KEY_DEFAULT_MODE = stringPreferencesKey("default_mode")
        val KEY_INTENSITY = stringPreferencesKey("intensity")
        val KEY_IMAGE_QUALITY = stringPreferencesKey("image_quality")
        val KEY_LANGUAGE = stringPreferencesKey("language")
        val KEY_HANDWRITING = booleanPreferencesKey("handwriting")
        val KEY_THEME = stringPreferencesKey("theme")
        val KEY_FONT_SIZE = stringPreferencesKey("font_size")
    }
}
