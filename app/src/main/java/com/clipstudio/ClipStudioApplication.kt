package com.clipstudio

import android.app.Application
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.clipstudio.core.ml.llm.ModelDownloadManager
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class ClipStudioApplication : Application(), Configuration.Provider {

  @Inject
  lateinit var workerFactory: HiltWorkerFactory

  @Inject
  lateinit var modelDownloadManager: ModelDownloadManager

  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override val workManagerConfiguration: Configuration
    get() = Configuration.Builder()
      .setWorkerFactory(workerFactory)
      .build()

  override fun onCreate() {
    super.onCreate()
    if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
      applicationScope.launch {
        runCatching { modelDownloadManager.enqueueRequiredDeviceModelsOnLaunch() }
      }
    }
  }
}
