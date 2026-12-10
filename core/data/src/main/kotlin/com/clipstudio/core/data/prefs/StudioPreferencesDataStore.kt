package com.clipstudio.core.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.StudioSettings
import com.clipstudio.core.model.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "clip_studio_preferences",
)

@Singleton
class StudioPreferencesDataStore @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
    val MOTION_PREFERENCE = stringPreferencesKey("motion_preference")
    val PREFERRED_BACKEND = stringPreferencesKey("preferred_backend")
    val DEFAULT_RESOLUTION = stringPreferencesKey("default_resolution")
    val DEFAULT_FRAME_RATE = stringPreferencesKey("default_frame_rate")
    val AUTO_CAPTIONS = booleanPreferencesKey("auto_captions")
    val BURN_IN_LOWER_THIRD = booleanPreferencesKey("burn_in_lower_third")
  }

  val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
    StudioSettings(
      themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
        ?: ThemeMode.SYSTEM,
      dynamicColorEnabled = prefs[Keys.DYNAMIC_COLOR] ?: false,
      motionPreference = prefs[Keys.MOTION_PREFERENCE]?.let {
        runCatching { MotionPreference.valueOf(it) }.getOrNull()
      } ?: MotionPreference.EXPRESSIVE,
      preferredBackend = prefs[Keys.PREFERRED_BACKEND]?.let {
        runCatching { LlmBackend.valueOf(it) }.getOrNull()
      } ?: LlmBackend.GPU,
      defaultResolution = prefs[Keys.DEFAULT_RESOLUTION]?.let {
        runCatching { ExportResolution.valueOf(it) }.getOrNull()
      } ?: ExportResolution.HD_1080_VERTICAL,
      defaultFrameRate = prefs[Keys.DEFAULT_FRAME_RATE]?.let {
        runCatching { ExportFrameRate.valueOf(it) }.getOrNull()
      } ?: ExportFrameRate.FPS_30,
      autoCaptionsEnabled = prefs[Keys.AUTO_CAPTIONS] ?: true,
      burnInLowerThird = prefs[Keys.BURN_IN_LOWER_THIRD] ?: true,
    )
  }

  suspend fun updateThemeMode(mode: ThemeMode) {
    context.studioDataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun updateDynamicColor(enabled: Boolean) {
    context.studioDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
  }

  suspend fun updateMotionPreference(pref: MotionPreference) {
    context.studioDataStore.edit { it[Keys.MOTION_PREFERENCE] = pref.name }
  }

  suspend fun updatePreferredBackend(backend: LlmBackend) {
    context.studioDataStore.edit { it[Keys.PREFERRED_BACKEND] = backend.name }
  }

  suspend fun updateDefaultResolution(resolution: ExportResolution) {
    context.studioDataStore.edit { it[Keys.DEFAULT_RESOLUTION] = resolution.name }
  }

  suspend fun updateDefaultFrameRate(frameRate: ExportFrameRate) {
    context.studioDataStore.edit { it[Keys.DEFAULT_FRAME_RATE] = frameRate.name }
  }

  suspend fun updateAutoCaptions(enabled: Boolean) {
    context.studioDataStore.edit { it[Keys.AUTO_CAPTIONS] = enabled }
  }

  suspend fun updateBurnInLowerThird(enabled: Boolean) {
    context.studioDataStore.edit { it[Keys.BURN_IN_LOWER_THIRD] = enabled }
  }
}
