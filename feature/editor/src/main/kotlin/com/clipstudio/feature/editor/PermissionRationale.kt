package com.clipstudio.feature.editor

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.core.app.ActivityCompat

/**
 * True when Android says this permission may still be asked for.
 *
 * The answer belongs to the Activity, so the wrapper chain is unwrapped to find it. A Context that
 * is not hosted by an Activity cannot answer, and then the permission counts as permanently denied
 * rather than as one that may be asked for again.
 */
internal fun Context.canAskForPermissionAgain(permission: String): Boolean {
  var current: Context? = this
  while (current is ContextWrapper) {
    if (current is Activity) {
      return ActivityCompat.shouldShowRequestPermissionRationale(current, permission)
    }
    current = current.baseContext
  }
  val activity = current as? Activity ?: return false
  return ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
}
