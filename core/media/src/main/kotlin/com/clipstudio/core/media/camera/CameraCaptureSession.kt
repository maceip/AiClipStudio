package com.clipstudio.core.media.camera

import android.annotation.SuppressLint
import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File

class CameraCaptureSession(
  private val context: Context,
) {
  private var videoCapture: VideoCapture<Recorder>? = null
  private var imageCapture: ImageCapture? = null
  private var activeRecording: Recording? = null
  private var cameraProvider: ProcessCameraProvider? = null
  private var isUnbound: Boolean = false

  fun bindToLifecycle(
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    onError: (String) -> Unit,
  ) {
    isUnbound = false
    val providerFuture = ProcessCameraProvider.getInstance(context)
    providerFuture.addListener(
      {
        if (isUnbound) return@addListener
        try {
          val provider = providerFuture.get()
          if (isUnbound) return@addListener
          cameraProvider = provider
          val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
          }
          val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.HD))
            .build()
          val capture = VideoCapture.withOutput(recorder)
          videoCapture = capture
          imageCapture = null

          val selector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()

          provider.unbindAll()
          provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
        } catch (e: Exception) {
          onError(e.message ?: "CameraX failed to bind preview")
        }
      },
      ContextCompat.getMainExecutor(context),
    )
  }

  fun bindPhotoCaptureToLifecycle(
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    lensFacing: Int = CameraSelector.LENS_FACING_FRONT,
    onError: (String) -> Unit,
  ) {
    isUnbound = false
    val providerFuture = ProcessCameraProvider.getInstance(context)
    providerFuture.addListener(
      {
        if (isUnbound) return@addListener
        try {
          val provider = providerFuture.get()
          if (isUnbound) return@addListener
          cameraProvider = provider
          val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
          }
          val imgCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
          imageCapture = imgCapture
          videoCapture = null

          val preferredSelector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()
          val fallbackSelector = CameraSelector.Builder()
            .requireLensFacing(CameraSelector.LENS_FACING_BACK)
            .build()
          val selector = if (runCatching { provider.hasCamera(preferredSelector) }.getOrDefault(false)) {
            preferredSelector
          } else {
            fallbackSelector
          }

          provider.unbindAll()
          provider.bindToLifecycle(lifecycleOwner, selector, preview, imgCapture)
        } catch (e: Exception) {
          onError(e.message ?: "CameraX failed to bind photo preview")
        }
      },
      ContextCompat.getMainExecutor(context),
    )
  }

  fun captureSelfiePhoto(
    outputFile: File,
    onCaptured: (Result<File>) -> Unit,
  ) {
    val capture = imageCapture ?: run {
      onCaptured(Result.failure(IllegalStateException("Selfie camera is not ready yet")))
      return
    }
    outputFile.parentFile?.mkdirs()
    val outputOptions = ImageCapture.OutputFileOptions.Builder(outputFile).build()
    capture.takePicture(
      outputOptions,
      ContextCompat.getMainExecutor(context),
      object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
          onCaptured(Result.success(outputFile))
        }

        override fun onError(exception: ImageCaptureException) {
          onCaptured(Result.failure(exception))
        }
      },
    )
  }

  @SuppressLint("MissingPermission")
  fun startVideoCapture(
    clipId: String,
    withAudio: Boolean,
    avatarScan: Boolean = false,
    onRecordedMs: (Long) -> Unit = {},
    onFinalized: (Result<File>) -> Unit,
  ) {
    val capture = videoCapture ?: run {
      onFinalized(Result.failure(IllegalStateException("Camera not bound")))
      return
    }
    val dir = if (avatarScan) {
      File(context.cacheDir, "avatar-scans").apply { mkdirs() }
    } else {
      File(context.filesDir, "broll").apply { mkdirs() }
    }
    val outFile = File(dir, "capture_${clipId}_${System.currentTimeMillis()}.mp4")
    val outputBuilder = FileOutputOptions.Builder(outFile)
    if (avatarScan) outputBuilder.setDurationLimitMillis(6000L)
    val outputOptions = outputBuilder.build()

    var pending = capture.output.prepareRecording(context, outputOptions)
    if (withAudio) {
      pending = pending.withAudioEnabled()
    }

    try {
      var startedRecording: Recording? = null
      startedRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
        if (event is VideoRecordEvent.Status) onRecordedMs(event.recordingStats.recordedDurationNanos / 1000000L)
        if (event is VideoRecordEvent.Finalize) {
          if (activeRecording === startedRecording) {
            activeRecording = null
          }
          val durationLimitReached = event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
          if (event.hasError() && !(durationLimitReached && outFile.isFile && outFile.length() > 0L)) {
            runCatching { outFile.delete() }
            onFinalized(Result.failure(IllegalStateException("Capture error code ${event.error}")))
          } else {
            onFinalized(Result.success(outFile))
          }
        }
      }
      activeRecording = startedRecording
    } catch (e: Exception) {
      runCatching { outFile.delete() }
      onFinalized(Result.failure(e))
    }
  }

  fun stopVideoCapture() {
    runCatching { activeRecording?.stop() }
  }

  fun unbind() {
    isUnbound = true
    stopVideoCapture()
    activeRecording = null
    imageCapture = null
    videoCapture = null
    cameraProvider?.unbindAll()
  }
}
