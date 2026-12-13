package com.clipstudio.core.ml.avatar

import android.graphics.Bitmap
import com.clipstudio.core.model.AvatarAccelerator
import com.clipstudio.core.model.AvatarEnrollmentProfile
import com.clipstudio.core.model.DittoSubgraphStatus
import com.clipstudio.core.model.VideoAvatarHarnessState
import kotlinx.coroutines.flow.StateFlow

/**
 * 2-phase on-device Ditto TalkingHead LiteRT harness (Enrollment vs Runtime) adhering to
 * Tensor G6 12 GB unified RAM separation:
 *  - Enrollment loads ONLY `appearance_extractor` + `motion_extractor` -> saves `f_ref/m_ref/c_ref` -> `.close()`
 *  - Runtime loads `hubert_streaming` on CPU (XNNPACK) and `lmdm_step` + `warp_network_2d_sliced`
 *    + `decoder_stitch` on GPU (with automatic CPU fallback).
 */
interface DittoAvatarHarness {
  val state: StateFlow<VideoAvatarHarnessState>

  suspend fun inspectSubgraphs(): List<DittoSubgraphStatus>

  suspend fun enrollPortrait(
    croppedPortraitRgba256: Bitmap,
    profileId: String = "anchor_default",
    accelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  ): Result<AvatarEnrollmentProfile>

  suspend fun enrollCapture(
    croppedPortraitRgba256: Bitmap,
    profileId: String,
    accelerator: AvatarAccelerator,
    source: PortraitSource,
  ): Result<AvatarEnrollmentProfile> = enrollPortrait(croppedPortraitRgba256, profileId, accelerator)

  suspend fun loadRuntimeSubgraphs(
    accelerator: AvatarAccelerator = AvatarAccelerator.GPU,
  ): Result<Unit>

  suspend fun driveAudioWindow(
    pcm16kWindow6400: FloatArray,
    profile: AvatarEnrollmentProfile,
  ): Result<Bitmap>

  suspend fun driveAudioWindowFrames(
    pcm16kWindow6400: FloatArray,
    profile: AvatarEnrollmentProfile,
  ): Result<List<Bitmap>> = driveAudioWindow(pcm16kWindow6400, profile).map { listOf(it) }

  suspend fun unloadRuntime()
}
