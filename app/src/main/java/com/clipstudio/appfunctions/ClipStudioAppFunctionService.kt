package com.clipstudio.appfunctions

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import com.clipstudio.core.data.repository.ClipRepository
import com.clipstudio.core.ml.llm.LlmEngine
import com.clipstudio.core.ml.llm.SparkScriptParser
import com.clipstudio.core.model.ClipProject
import com.clipstudio.core.model.ClipStatus
import com.clipstudio.core.model.LlmTokenEvent
import com.clipstudio.core.model.TrimRange
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/**
 * Input parameters for creating a 4-beat Clip Studio news clip from a single-sentence idea.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class CreateSparkParams(
  /** A single-sentence news story pitch or headline idea to expand into 4 broadcast beats. */
  val idea: String,
  /** Optional newsroom desk category tag such as BREAKING, TECH BRIEF, LOCAL DESK, or CLIMATE. */
  val deskTag: String? = null,
)

/**
 * Summary of a newly generated and persisted 4-beat Spark clip in Clip Studio.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class CreatedSparkClip(
  /** Unique identifier of the newly created clip stored in Clip Studio's Room database. */
  val clipId: String,
  /** Generated broadcast title for the news clip. */
  val title: String,
  /** Newsroom desk category tag assigned to the clip. */
  val deskTag: String,
  /** Ordered list of the 4 generated story beat headlines (Hook, Context, Proof, Takeaway). */
  val beatHeadlines: List<String>,
  /** Total estimated runtime of the 4 beats in milliseconds. */
  val totalDurationMs: Long,
)

/**
 * Android 17 AppFunctions entry point exposing Clip Studio's on-device Spark generator to
 * system assistants and cross-app agent workflows via `androidx.appfunctions:1.0.0`.
 */
@RequiresApi(36)
@AndroidEntryPoint
@AppFunctionServiceEntryPoint(
  serviceName = "ClipStudioAppFunctionService",
  appFunctionXmlFileName = "clipstudio_app_function_service",
)
abstract class BaseClipStudioAppFunctionService : AppFunctionService() {

  @Inject
  internal lateinit var llmEngine: LlmEngine

  @Inject
  internal lateinit var clipRepository: ClipRepository

  /**
   * Creates a new 4-beat Clip Studio news clip from a single-sentence idea using the on-device
   * LiteRT-LM engine and saves it to the local Clip Studio library.
   *
   * @param params The story idea and optional newsroom desk category.
   * @return Metadata and the 4 generated broadcast beat headlines for the saved clip.
   */
  @AppFunctionDeclaration(isDescribedByKDoc = true)
  internal suspend fun createSparkFromIdea(
    params: CreateSparkParams,
  ): CreatedSparkClip = withContext(Dispatchers.IO) {
    val cleanIdea = params.idea.trim()
    if (cleanIdea.isBlank()) {
      throw AppFunctionInvalidArgumentException("Story idea must not be blank.")
    }
    val cleanDesk = params.deskTag?.trim()?.takeIf { it.isNotBlank() }?.uppercase() ?: "BREAKING"

    clipRepository.ensureSeeded()

    if (!llmEngine.state.value.isReady) {
      val loadResult = llmEngine.autoLoadInstalledModel()
      if (loadResult.isFailure) {
        throw AppFunctionAppUnknownException(
          loadResult.exceptionOrNull()?.message ?: "On-device writing model is not ready.",
        )
      }
    }

    val clipId = "clip_${UUID.randomUUID().toString().take(8)}"
    val collected = StringBuilder()
    var failureMessage: String? = null
    llmEngine.streamSparkBeats(cleanIdea).collect { event ->
      when (event) {
        is LlmTokenEvent.Delta -> collected.append(event.text)
        is LlmTokenEvent.Completed -> {
          if (event.fullText.isNotBlank()) {
            collected.clear()
            collected.append(event.fullText)
          }
        }
        is LlmTokenEvent.Failed -> {
          failureMessage = event.message
        }
      }
    }
    if (failureMessage != null || collected.isBlank()) {
      throw AppFunctionAppUnknownException(
        failureMessage ?: "Failed to generate Spark beats from idea.",
      )
    }

    val beats = SparkScriptParser.parseBeats(clipId, collected.toString())
    if (beats.size < 4) {
      throw AppFunctionAppUnknownException(
        "Failed to parse 4 complete story beats from model output (got ${beats.size}).",
      )
    }
    val totalDurationMs = beats.sumOf { it.durationMs }.coerceAtLeast(12_000L)
    val title = cleanIdea
      .split(Regex("\\s+"))
      .take(8)
      .joinToString(" ")
      .replaceFirstChar { it.uppercase() }

    val clip = ClipProject(
      id = clipId,
      title = title,
      ideaPrompt = cleanIdea,
      deskTag = cleanDesk,
      status = ClipStatus.SCRIPTED,
      beats = beats,
      trimRange = TrimRange(startMs = 0L, endMs = totalDurationMs),
      attachedOverlayIds = listOf("overlay-lower-third-breaking"),
      accentSeed = clipId.hashCode(),
    )
    clipRepository.saveClip(clip)

    CreatedSparkClip(
      clipId = clip.id,
      title = clip.title,
      deskTag = clip.deskTag,
      beatHeadlines = clip.beats.map { it.headline },
      totalDurationMs = totalDurationMs,
    )
  }
}
