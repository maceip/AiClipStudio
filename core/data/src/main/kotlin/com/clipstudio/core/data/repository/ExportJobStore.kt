package com.clipstudio.core.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clipstudio.core.model.ExportJobRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The durable list of export jobs.
 *
 * The rebuilt export session writes one record per job here, so the Render queue can show active,
 * failed and completed work after a process death, and a notification or a cold launch can resolve
 * a job ID to the exact project, version and revision it belongs to.
 */
interface ExportJobStore {
  val jobs: Flow<List<ExportJobRecord>>

  /** Inserts or replaces one record. The record's own ID is the identity. */
  suspend fun upsert(record: ExportJobRecord)

  suspend fun get(jobId: String): ExportJobRecord?

  /** Removes one record. Cancelling a job and removing its record are different decisions. */
  suspend fun delete(jobId: String)

  suspend fun deleteForProject(projectId: String)
}

/** The in-memory store used by unit tests. */
class InMemoryExportJobStore(initial: List<ExportJobRecord> = emptyList()) : ExportJobStore {
  private val state = MutableStateFlow(initial)
  override val jobs: Flow<List<ExportJobRecord>> = state.asStateFlow()

  override suspend fun upsert(record: ExportJobRecord) {
    state.value = state.value.filterNot { it.id == record.id } + record
  }

  override suspend fun get(jobId: String): ExportJobRecord? = state.value.firstOrNull { it.id == jobId }

  override suspend fun delete(jobId: String) {
    state.value = state.value.filterNot { it.id == jobId }
  }

  override suspend fun deleteForProject(projectId: String) {
    state.value = state.value.filterNot { it.projectId == projectId }
  }
}

private val Context.exportJobDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "clip_studio_export_jobs",
)

@Singleton
class DataStoreExportJobStore @Inject constructor(
  @ApplicationContext context: Context,
  private val json: Json = Json { ignoreUnknownKeys = true },
) : ExportJobStore {

  private val store = context.exportJobDataStore

  private object Keys {
    val JOBS = stringPreferencesKey("jobs_json")
  }

  override val jobs: Flow<List<ExportJobRecord>> = store.data.map { prefs -> decode(prefs[Keys.JOBS]) }

  override suspend fun upsert(record: ExportJobRecord) {
    write { current -> current.filterNot { it.id == record.id } + record }
  }

  override suspend fun get(jobId: String): ExportJobRecord? = jobs.first().firstOrNull { it.id == jobId }

  override suspend fun delete(jobId: String) {
    write { current -> current.filterNot { it.id == jobId } }
  }

  override suspend fun deleteForProject(projectId: String) {
    write { current -> current.filterNot { it.projectId == projectId } }
  }

  private suspend fun write(block: (List<ExportJobRecord>) -> List<ExportJobRecord>) {
    store.edit { prefs ->
      prefs[Keys.JOBS] = json.encodeToString(block(decode(prefs[Keys.JOBS])))
    }
  }

  private fun decode(raw: String?): List<ExportJobRecord> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { json.decodeFromString<List<ExportJobRecord>>(raw) }.getOrDefault(emptyList())
  }
}
