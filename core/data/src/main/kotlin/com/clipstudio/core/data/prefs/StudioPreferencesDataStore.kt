package com.clipstudio.core.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clipstudio.core.model.CreatorCloneProfile
import com.clipstudio.core.model.ExportFrameRate
import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.LlmBackend
import com.clipstudio.core.model.MotionPreference
import com.clipstudio.core.model.SpeechEnginePreference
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
    val SPEECH_ENGINE = stringPreferencesKey("speech_engine")
    val SELECTED_VOICE_BUNDLE_ID = stringPreferencesKey("selected_voice_bundle_id")

    val VOICE_PROFILE_ID = stringPreferencesKey("clone_voice_profile_id")
    val VOICE_DISPLAY_NAME = stringPreferencesKey("clone_voice_display_name")
    val VOICE_REF_WAV_PATH = stringPreferencesKey("clone_voice_ref_wav_path")
    val VOICE_SPEAKER_BIN_PATH = stringPreferencesKey("clone_voice_speaker_bin_path")
    val VOICE_REF_TRANSCRIPT = stringPreferencesKey("clone_voice_ref_transcript")
    val VOICE_REF_DURATION_MS = longPreferencesKey("clone_voice_ref_duration_ms")
    val VOICE_USES_NEURAL_ENCODER = booleanPreferencesKey("clone_voice_uses_neural_encoder")
    val VOICE_ENROLLED_AT_MS = longPreferencesKey("clone_voice_enrolled_at_ms")

    val AVATAR_PROFILE_ID = stringPreferencesKey("clone_avatar_profile_id")
    val AVATAR_DISPLAY_NAME = stringPreferencesKey("clone_avatar_display_name")
    val AVATAR_PORTRAIT_PNG_PATH = stringPreferencesKey("clone_avatar_portrait_png_path")
    val AVATAR_F_REF_PATH = stringPreferencesKey("clone_avatar_f_ref_path")
    val AVATAR_M_REF_PATH = stringPreferencesKey("clone_avatar_m_ref_path")
    val AVATAR_C_REF_PATH = stringPreferencesKey("clone_avatar_c_ref_path")
    val AVATAR_FACE_DETECTED = booleanPreferencesKey("clone_avatar_face_detected")
    val AVATAR_ENROLLED_AT_MS = longPreferencesKey("clone_avatar_enrolled_at_ms")
  }

  val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
    StudioSettings(
      themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
        ?: ThemeMode.DARK,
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
      speechEngine = prefs[Keys.SPEECH_ENGINE]?.let {
        runCatching { SpeechEnginePreference.valueOf(it) }.getOrNull()
      }?.let { engine ->
        // Non-cloning Qwen3-TTS 0.6B is disabled; automatically migrate legacy prefs to Ming-3.0 voice cloning.
        if (engine == SpeechEnginePreference.QWEN3_TTS) SpeechEnginePreference.MING_3_0 else engine
      } ?: SpeechEnginePreference.MING_3_0,
      selectedVoiceBundleId = prefs[Keys.SELECTED_VOICE_BUNDLE_ID]?.takeIf { it.isNotBlank() }?.let { id ->
        if (id == "audio-tts-qwen3-0.6b") "audio-tts-ming" else id
      } ?: "audio-tts-ming",
    )
  }

  val creatorCloneFlow: Flow<CreatorCloneProfile> = context.studioDataStore.data.map { prefs ->
    CreatorCloneProfile(
      voiceProfileId = prefs[Keys.VOICE_PROFILE_ID] ?: CreatorCloneProfile.DEFAULT_PROFILE_ID,
      voiceDisplayName = prefs[Keys.VOICE_DISPLAY_NAME] ?: "My Voice Clone",
      voiceRefWavPath = prefs[Keys.VOICE_REF_WAV_PATH],
      voiceSpeakerBinPath = prefs[Keys.VOICE_SPEAKER_BIN_PATH],
      voiceRefTranscript = prefs[Keys.VOICE_REF_TRANSCRIPT] ?: "",
      voiceRefDurationMs = prefs[Keys.VOICE_REF_DURATION_MS] ?: 0L,
      voiceUsesNeuralEncoder = prefs[Keys.VOICE_USES_NEURAL_ENCODER] ?: false,
      voiceEnrolledAtMs = prefs[Keys.VOICE_ENROLLED_AT_MS] ?: 0L,
      avatarProfileId = prefs[Keys.AVATAR_PROFILE_ID] ?: CreatorCloneProfile.DEFAULT_PROFILE_ID,
      avatarDisplayName = prefs[Keys.AVATAR_DISPLAY_NAME] ?: "My Video Clone",
      avatarPortraitPngPath = prefs[Keys.AVATAR_PORTRAIT_PNG_PATH],
      avatarFRefPath = prefs[Keys.AVATAR_F_REF_PATH],
      avatarMRefPath = prefs[Keys.AVATAR_M_REF_PATH],
      avatarCRefPath = prefs[Keys.AVATAR_C_REF_PATH],
      avatarFaceDetected = prefs[Keys.AVATAR_FACE_DETECTED] ?: false,
      avatarEnrolledAtMs = prefs[Keys.AVATAR_ENROLLED_AT_MS] ?: 0L,
    )
  }

  suspend fun saveVoiceClone(
    profileId: String,
    displayName: String,
    refWavPath: String,
    speakerBinPath: String,
    transcript: String,
    durationMs: Long,
    usesNeuralEncoder: Boolean,
    enrolledAtMs: Long,
  ) {
    context.studioDataStore.edit { prefs ->
      prefs[Keys.VOICE_PROFILE_ID] = profileId
      prefs[Keys.VOICE_DISPLAY_NAME] = displayName
      prefs[Keys.VOICE_REF_WAV_PATH] = refWavPath
      prefs[Keys.VOICE_SPEAKER_BIN_PATH] = speakerBinPath
      prefs[Keys.VOICE_REF_TRANSCRIPT] = transcript
      prefs[Keys.VOICE_REF_DURATION_MS] = durationMs
      prefs[Keys.VOICE_USES_NEURAL_ENCODER] = usesNeuralEncoder
      prefs[Keys.VOICE_ENROLLED_AT_MS] = enrolledAtMs
    }
  }

  suspend fun updateVoiceDisplayName(displayName: String) {
    context.studioDataStore.edit { prefs ->
      prefs[Keys.VOICE_DISPLAY_NAME] = displayName
    }
  }

  suspend fun clearVoiceClone() {
    context.studioDataStore.edit { prefs ->
      prefs.remove(Keys.VOICE_PROFILE_ID)
      prefs.remove(Keys.VOICE_DISPLAY_NAME)
      prefs.remove(Keys.VOICE_REF_WAV_PATH)
      prefs.remove(Keys.VOICE_SPEAKER_BIN_PATH)
      prefs.remove(Keys.VOICE_REF_TRANSCRIPT)
      prefs.remove(Keys.VOICE_REF_DURATION_MS)
      prefs.remove(Keys.VOICE_USES_NEURAL_ENCODER)
      prefs.remove(Keys.VOICE_ENROLLED_AT_MS)
    }
  }

  suspend fun saveAvatarClone(
    profileId: String,
    displayName: String,
    portraitPngPath: String,
    fRefPath: String,
    mRefPath: String,
    cRefPath: String,
    faceDetected: Boolean,
    enrolledAtMs: Long,
  ) {
    context.studioDataStore.edit { prefs ->
      prefs[Keys.AVATAR_PROFILE_ID] = profileId
      prefs[Keys.AVATAR_DISPLAY_NAME] = displayName
      prefs[Keys.AVATAR_PORTRAIT_PNG_PATH] = portraitPngPath
      prefs[Keys.AVATAR_F_REF_PATH] = fRefPath
      prefs[Keys.AVATAR_M_REF_PATH] = mRefPath
      prefs[Keys.AVATAR_C_REF_PATH] = cRefPath
      prefs[Keys.AVATAR_FACE_DETECTED] = faceDetected
      prefs[Keys.AVATAR_ENROLLED_AT_MS] = enrolledAtMs
    }
  }

  suspend fun clearAvatarClone() {
    context.studioDataStore.edit { prefs ->
      prefs.remove(Keys.AVATAR_PROFILE_ID)
      prefs.remove(Keys.AVATAR_DISPLAY_NAME)
      prefs.remove(Keys.AVATAR_PORTRAIT_PNG_PATH)
      prefs.remove(Keys.AVATAR_F_REF_PATH)
      prefs.remove(Keys.AVATAR_M_REF_PATH)
      prefs.remove(Keys.AVATAR_C_REF_PATH)
      prefs.remove(Keys.AVATAR_FACE_DETECTED)
      prefs.remove(Keys.AVATAR_ENROLLED_AT_MS)
    }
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

  suspend fun updateSpeechEngine(engine: SpeechEnginePreference) {
    val resolvedEngine = if (engine == SpeechEnginePreference.QWEN3_TTS) {
      SpeechEnginePreference.MING_3_0
    } else {
      engine
    }
    context.studioDataStore.edit { prefs ->
      prefs[Keys.SPEECH_ENGINE] = resolvedEngine.name
      prefs[Keys.SELECTED_VOICE_BUNDLE_ID] = when (resolvedEngine) {
        SpeechEnginePreference.SYSTEM_TTS -> "system-tts"
        SpeechEnginePreference.MING_3_0,
        SpeechEnginePreference.QWEN3_TTS,
        -> "audio-tts-ming"
      }
    }
  }

  suspend fun updateSelectedVoiceBundleId(bundleId: String) {
    val normalizedId = if (bundleId == "audio-tts-qwen3-0.6b") "audio-tts-ming" else bundleId
    context.studioDataStore.edit { prefs ->
      prefs[Keys.SELECTED_VOICE_BUNDLE_ID] = normalizedId
      val syncedEngine = when {
        normalizedId == "system-tts" -> SpeechEnginePreference.SYSTEM_TTS
        normalizedId == "audio-tts-ming" -> SpeechEnginePreference.MING_3_0
        normalizedId.contains("qwen3", ignoreCase = true) -> SpeechEnginePreference.MING_3_0
        else -> null
      }
      if (syncedEngine != null) {
        prefs[Keys.SPEECH_ENGINE] = syncedEngine.name
      }
    }
  }
}
