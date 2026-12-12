package com.clipstudio.navigation

/**
 * The System Back order the super story fixes:
 * dismiss keyboard -> dismiss temporary selection -> dismiss sheet -> pop one caller -> leave root.
 *
 * The resolver is pure so the order can be verified exhaustively in unit tests. Screens publish the
 * state they own through [StudioBackContext]; the shell asks for the next step and performs it.
 */
enum class BackStep {
  DISMISS_KEYBOARD,
  DISMISS_TEMPORARY_SELECTION,
  DISMISS_SHEET,
  POP_ONE_CALLER,
  LEAVE_ROOT,
}

/** What the current screen currently owns. Every flag defaults to false. */
data class BackContext(
  val keyboardOpen: Boolean = false,
  val temporarySelection: Boolean = false,
  val sheetOpen: Boolean = false,
  val canPopCaller: Boolean = false,
)

/** The first applicable step, in the fixed order. */
fun nextBackStep(context: BackContext): BackStep = when {
  context.keyboardOpen -> BackStep.DISMISS_KEYBOARD
  context.temporarySelection -> BackStep.DISMISS_TEMPORARY_SELECTION
  context.sheetOpen -> BackStep.DISMISS_SHEET
  context.canPopCaller -> BackStep.POP_ONE_CALLER
  else -> BackStep.LEAVE_ROOT
}
