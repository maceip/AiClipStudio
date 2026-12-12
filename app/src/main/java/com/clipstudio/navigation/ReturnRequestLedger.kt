package com.clipstudio.navigation

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.RequestState
import com.clipstudio.core.model.ReturnRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * The durable record of every open detour.
 *
 * The owner of a detour persists its request here before it leaves, so the promise survives
 * process death. A request that is not durable must never claim that the person may go.
 */
interface ReturnRequestLedger {
  val requests: Flow<List<ReturnRequest>>

  /** Persists [request] and returns it marked durable. Call before the navigation happens. */
  suspend fun open(request: ReturnRequest): ReturnRequest

  /** Records a stable route reference this request opened. */
  suspend fun recordOpenedRoute(requestId: String, route: String): ReturnRequest?

  /** Marks the request resolved by a named return or System Back. */
  suspend fun resolve(requestId: String): ReturnRequest?

  /**
   * A task finished after the person had already left. The origin is updated; nothing navigates.
   */
  suspend fun completeAfterLeaving(requestId: String, outcome: OperationRecord?): ReturnRequest?

  suspend fun request(requestId: String): ReturnRequest?

  /** Rebuilds the ledger after process death. */
  suspend fun rehydrate()
}

class InMemoryReturnRequestLedger(
  initial: List<ReturnRequest> = emptyList(),
) : ReturnRequestLedger {
  private val state = MutableStateFlow(initial)
  override val requests: Flow<List<ReturnRequest>> = state.asStateFlow()

  override suspend fun open(request: ReturnRequest): ReturnRequest {
    val durable = request.durableCopy()
    state.value = state.value.filterNot { it.id == durable.id } + durable
    return durable
  }

  override suspend fun recordOpenedRoute(requestId: String, route: String): ReturnRequest? =
    update(requestId) { it.withOpenedRoute(route) }

  override suspend fun resolve(requestId: String): ReturnRequest? =
    update(requestId) { it.resolved() }

  override suspend fun completeAfterLeaving(
    requestId: String,
    outcome: OperationRecord?,
  ): ReturnRequest? = update(requestId) { request ->
    // A stale completion is ignored: the outcome only applies to the revision it targeted.
    if (outcome != null && request.revisionId != null && outcome.targetRevision != request.revisionId) {
      request
    } else {
      request.completed()
    }
  }

  override suspend fun request(requestId: String): ReturnRequest? =
    state.value.firstOrNull { it.id == requestId }

  override suspend fun rehydrate() = Unit

  private fun update(requestId: String, block: (ReturnRequest) -> ReturnRequest): ReturnRequest? {
    val existing = state.value.firstOrNull { it.id == requestId } ?: return null
    val updated = block(existing)
    state.value = state.value.map { if (it.id == requestId) updated else it }
    return updated
  }
}

private val Context.returnRequestDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "clip_studio_return_requests",
)

/**
 * The on-device ledger. Requests are stored as one JSON document so a cold start can rebuild the
 * exact return path, including the entries each request opened.
 */
class DataStoreReturnRequestLedger(
  context: Context,
  private val json: Json = Json { ignoreUnknownKeys = true },
) : ReturnRequestLedger {
  private val store = context.returnRequestDataStore

  private object Keys {
    val REQUESTS = stringPreferencesKey("requests_json")
  }

  override val requests: Flow<List<ReturnRequest>> =
    store.data.map { prefs -> decode(prefs[Keys.REQUESTS]) }

  override suspend fun open(request: ReturnRequest): ReturnRequest {
    val durable = request.durableCopy()
    write { current -> current.filterNot { it.id == durable.id } + durable }
    return durable
  }

  override suspend fun recordOpenedRoute(requestId: String, route: String): ReturnRequest? =
    update(requestId) { it.withOpenedRoute(route) }

  override suspend fun resolve(requestId: String): ReturnRequest? =
    update(requestId) { it.resolved() }

  override suspend fun completeAfterLeaving(
    requestId: String,
    outcome: OperationRecord?,
  ): ReturnRequest? = update(requestId) { request ->
    if (outcome != null && request.revisionId != null && outcome.targetRevision != request.revisionId) {
      request
    } else {
      request.completed()
    }
  }

  override suspend fun request(requestId: String): ReturnRequest? =
    requests.first().firstOrNull { it.id == requestId }

  override suspend fun rehydrate() {
    // Reading the flow is enough: the store is the source of truth after process death.
    requests.first()
  }

  private suspend fun update(
    requestId: String,
    block: (ReturnRequest) -> ReturnRequest,
  ): ReturnRequest? {
    var updated: ReturnRequest? = null
    write { current ->
      val existing = current.firstOrNull { it.id == requestId } ?: return@write current
      val next = block(existing)
      updated = next
      current.map { if (it.id == requestId) next else it }
    }
    return updated
  }

  private suspend fun write(block: (List<ReturnRequest>) -> List<ReturnRequest>) {
    store.edit { prefs ->
      val next = block(decode(prefs[Keys.REQUESTS]))
      prefs[Keys.REQUESTS] = json.encodeToString(next)
    }
  }

  private fun decode(raw: String?): List<ReturnRequest> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { json.decodeFromString<List<ReturnRequest>>(raw) }.getOrDefault(emptyList())
  }
}

/** Convenience: the requests that are still open, oldest first. */
fun List<ReturnRequest>.openRequests(): List<ReturnRequest> =
  filter { it.state == RequestState.OPEN }
