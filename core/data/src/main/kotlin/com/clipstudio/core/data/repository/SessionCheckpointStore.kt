package com.clipstudio.core.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clipstudio.core.model.SessionCheckpoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** The durable checkpoint of the working session. */
interface SessionCheckpointStore {
  val checkpoint: Flow<SessionCheckpoint?>

  suspend fun save(checkpoint: SessionCheckpoint)

  suspend fun read(): SessionCheckpoint?

  suspend fun clear()
}

/** The in-memory store used by unit tests. */
class InMemorySessionCheckpointStore(initial: SessionCheckpoint? = null) : SessionCheckpointStore {
  private val state = MutableStateFlow(initial)
  override val checkpoint: Flow<SessionCheckpoint?> = state.asStateFlow()

  override suspend fun save(checkpoint: SessionCheckpoint) {
    state.value = checkpoint
  }

  override suspend fun read(): SessionCheckpoint? = state.value

  override suspend fun clear() {
    state.value = null
  }
}

private val Context.sessionCheckpointDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "clip_studio_session_checkpoint",
)

@Singleton
class DataStoreSessionCheckpointStore @Inject constructor(
  @ApplicationContext context: Context,
  private val json: Json = Json { ignoreUnknownKeys = true },
) : SessionCheckpointStore {

  private val store = context.sessionCheckpointDataStore

  private object Keys {
    val CHECKPOINT = stringPreferencesKey("checkpoint_json")
  }

  override val checkpoint: Flow<SessionCheckpoint?> = store.data.map { prefs -> decode(prefs[Keys.CHECKPOINT]) }

  override suspend fun save(checkpoint: SessionCheckpoint) {
    store.edit { prefs -> prefs[Keys.CHECKPOINT] = json.encodeToString(checkpoint) }
  }

  override suspend fun read(): SessionCheckpoint? = checkpoint.first()

  override suspend fun clear() {
    store.edit { prefs -> prefs.remove(Keys.CHECKPOINT) }
  }

  private fun decode(raw: String?): SessionCheckpoint? {
    if (raw.isNullOrBlank()) return null
    return runCatching { json.decodeFromString<SessionCheckpoint>(raw) }.getOrNull()
  }
}
