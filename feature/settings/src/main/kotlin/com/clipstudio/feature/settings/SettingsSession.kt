package com.clipstudio.feature.settings

import com.clipstudio.core.model.ExportResolution
import com.clipstudio.core.model.OperationAction
import com.clipstudio.core.model.OperationPhase
import com.clipstudio.core.model.OperationRecord
import com.clipstudio.core.model.ReturnRequest
import com.clipstudio.core.model.SpeechEnginePreference

/**
 * Entry 082 of the view directory: change a default.
 *
 * This file owns the rules of the Settings surface. It is pure: no Android, no Compose, no
 * repository. The screen renders the state this file produces, and the host persists it.
 *
 * The rules it owns:
 *
 * * a standalone Settings returns to the tab it came from with the query and the scroll intact,
 *   and it never invents a project;
 * * a project request returns to its exact selection;
 * * changing a default affects future work only; it is applied to the current clip only when the
 *   person asks for it explicitly;
 * * a newly selected default can never rewrite a saved performance;
 * * every detour names its return.
 */

/** Where Settings was opened from. */
enum class SettingsOrigin {
  /** Settings was opened on its own, from the gear. */
  STANDALONE,

  /** Settings was opened by a clip that needs a decision. */
  PROJECT,
}

/**
 * The place Settings has to return to.
 *
 * The origin route, the query and the scroll are the return context of a standalone entry. The
 * project, the revision and the selected text are the return context of a project entry.
 */
data class SettingsEntryContext(
  val origin: SettingsOrigin,
  val originRoute: String,
  val returnLabel: String,
  /** The search the origin had. A standalone entry keeps it. */
  val query: String? = null,
  val scrollIndex: Int? = null,
  val scrollOffsetPx: Int? = null,
  /** The clip that asked. Null for a standalone entry: Settings never invents a project. */
  val projectId: String? = null,
  val revisionId: String? = null,
  val selectionStart: Int? = null,
  val selectionEnd: Int? = null,
) {
  init {
    // A detour always names its return, even when a gesture also works.
    require(returnLabel.isNotBlank()) { "A Settings detour must name its return." }
    // A standalone entry never invents a project.
    require(origin == SettingsOrigin.PROJECT || projectId == null) {
      "A standalone Settings entry never carries a project."
    }
  }

  val isStandalone: Boolean get() = origin == SettingsOrigin.STANDALONE
  val isProject: Boolean get() = origin == SettingsOrigin.PROJECT

  companion object {
    /** Settings opened on its own: it returns to the tab it came from. */
    fun standalone(
      originRoute: String = "home",
      returnLabel: String = "Back to Home",
      query: String? = null,
      scrollIndex: Int? = null,
      scrollOffsetPx: Int? = null,
    ): SettingsEntryContext = SettingsEntryContext(
      origin = SettingsOrigin.STANDALONE,
      originRoute = originRoute,
      returnLabel = returnLabel,
      query = query,
      scrollIndex = scrollIndex,
      scrollOffsetPx = scrollOffsetPx,
    )

    /** Settings opened by a clip: it returns to that exact selection. */
    fun forProject(
      projectId: String,
      revisionId: String,
      returnLabel: String = "Return to the clip",
      selectionStart: Int? = null,
      selectionEnd: Int? = null,
      scrollIndex: Int? = null,
      scrollOffsetPx: Int? = null,
    ): SettingsEntryContext = SettingsEntryContext(
      origin = SettingsOrigin.PROJECT,
      originRoute = "editor/" + projectId,
      returnLabel = returnLabel,
      projectId = projectId,
      revisionId = revisionId,
      selectionStart = selectionStart,
      selectionEnd = selectionEnd,
      scrollIndex = scrollIndex,
      scrollOffsetPx = scrollOffsetPx,
    )
  }
}

/**
 * A performance that was already saved for a clip.
 *
 * A saved voiceover is work the person did. A new default never rewrites it.
 */
data class SavedPerformance(
  val projectId: String,
  val revisionId: String,
  val beatId: String,
  val voiceoverPath: String,
)

/**
 * What the origin receives when Settings returns.
 *
 * A standalone entry gets its tab, its query and its scroll back. A project entry gets its
 * project, its revision and its selected text back.
 */
data class SettingsReturn(
  val originRoute: String,
  val query: String?,
  val scrollIndex: Int?,
  val scrollOffsetPx: Int?,
  val projectId: String?,
  val revisionId: String?,
  val selectionStart: Int?,
  val selectionEnd: Int?,
)

/**
 * The Settings state machine.
 *
 * Every default the person can change lives here, together with the rule that a default is for
 * future work until it is explicitly applied to the clip in front of them.
 */
data class SettingsSession(
  val entry: SettingsEntryContext = SettingsEntryContext.standalone(),
  val choice: SpeechChoice = SpeechChoice.of(SpeechEnginePreference.MING_3_0),
  val captionsEnabled: Boolean = true,
  val aspectRatio: ExportResolution = ExportResolution.HD_1080_VERTICAL,
  /** The performance that is already saved for the clip in front of the person. */
  val savedPerformance: SavedPerformance? = null,
  val operation: OperationRecord? = null,
  val message: String? = null,
) {
  val isStandalone: Boolean get() = entry.isStandalone
  val isProject: Boolean get() = entry.isProject

  /**
   * A default may be applied to the clip only when the clip has no saved performance yet.
   */
  val canApplyToClip: Boolean get() = isProject && savedPerformance == null

  /**
   * Changes the default engine.
   *
   * The change is for future work. The clip in front of the person and every saved performance
   * stay exactly as they are.
   */
  fun changeSpeechEngine(engine: SpeechEnginePreference): SettingsSession = copy(
    choice = SpeechChoice.of(engine),
    operation = null,
    message = "Future work will use " + engine.label + ". The clip in front of you is unchanged.",
  )

  /**
   * Applies the engine to the clip in front of the person.
   *
   * This is the only way a default reaches the current clip, and it is explicit. A clip that
   * already has a saved performance keeps it: a new default never rewrites saved work.
   */
  fun applySpeechEngineToClip(engine: SpeechEnginePreference): SettingsSession {
    if (savedPerformance != null) {
      return copy(
        operation = null,
        message = "This clip already has a saved voice. " + engine.label + " applies to future work only.",
      )
    }
    return copy(
      choice = SpeechChoice.of(engine),
      operation = OperationRecord(
        id = "settings-apply-" + engine.name.lowercase(),
        targetRevision = entry.revisionId ?: entry.projectId ?: "future",
        phase = OperationPhase.PENDING,
        verb = "Applying " + engine.label + " to this clip…",
        allowedActions = setOf(OperationAction.LEAVE),
        recoveryDestination = entry.originRoute,
      ),
      message = null,
    )
  }

  /** The apply worked. The clip now uses the engine that was chosen. */
  fun applySucceeded(): SettingsSession = copy(
    operation = operation?.copy(
      phase = OperationPhase.READY,
      message = "This clip will use " + choice.engine.label + ".",
      allowedActions = setOf(OperationAction.DISMISS),
    ),
    message = "This clip will use " + choice.engine.label + ".",
  )

  /** The apply failed. The previous choice of the clip stays. */
  fun applyFailed(reason: String): SettingsSession = copy(
    operation = operation?.copy(
      phase = OperationPhase.FAILED,
      message = reason,
      allowedActions = setOf(OperationAction.RETRY, OperationAction.DISMISS),
    ),
    message = reason,
  )

  /** The captions default. It is for future work, like every other default. */
  fun setCaptions(enabled: Boolean): SettingsSession = copy(
    captionsEnabled = enabled,
    message = if (enabled) {
      "Future clips will carry captions."
    } else {
      "Future clips will not carry captions."
    },
  )

  /** The aspect ratio default. It is for future work, like every other default. */
  fun setAspectRatio(resolution: ExportResolution): SettingsSession = copy(
    aspectRatio = resolution,
    message = "Future clips will use " + aspectLabel(resolution) + ".",
  )

  /** The operation is dismissed. The error is gone, the values stay. */
  fun dismissOperation(): SettingsSession = copy(operation = null, message = null)

  /**
   * The return request of this entry.
   *
   * A standalone entry returns to its tab and carries no project at all. A project entry returns
   * to its project, its revision and its selection.
   */
  fun returnRequest(requestId: String = "settings-return"): ReturnRequest = ReturnRequest(
    id = requestId,
    originRoute = entry.originRoute,
    returnLabel = entry.returnLabel,
    projectId = entry.projectId,
    revisionId = entry.revisionId,
    selectionStart = entry.selectionStart,
    selectionEnd = entry.selectionEnd,
    scrollIndex = entry.scrollIndex,
    scrollOffsetPx = entry.scrollOffsetPx,
    durable = true,
  )

  /** What the origin gets back when Settings returns. */
  fun returnContext(): SettingsReturn = SettingsReturn(
    originRoute = entry.originRoute,
    query = entry.query,
    scrollIndex = entry.scrollIndex,
    scrollOffsetPx = entry.scrollOffsetPx,
    projectId = entry.projectId,
    revisionId = entry.revisionId,
    selectionStart = entry.selectionStart,
    selectionEnd = entry.selectionEnd,
  )

  companion object {
    /** The short aspect labels of the style guide. */
    fun aspectLabel(resolution: ExportResolution): String = when (resolution) {
      ExportResolution.HD_1080_VERTICAL -> "9:16"
      ExportResolution.HD_1080_LANDSCAPE -> "16:9"
      ExportResolution.SQUARE_1080 -> "1:1"
    }
  }
}
