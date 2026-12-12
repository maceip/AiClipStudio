package com.clipstudio.core.ml.di

import android.app.ActivityManager
import android.content.Context
import com.clipstudio.core.ml.audio.AudioGenEngine
import com.clipstudio.core.ml.audio.LiteRtAudioGenHarness
import com.clipstudio.core.ml.avatar.AnimatedAvatarFrameRenderer
import com.clipstudio.core.ml.avatar.AvatarLipSyncPipeline
import com.clipstudio.core.ml.avatar.DittoAvatarHarness
import com.clipstudio.core.ml.avatar.LiteRtAnimatedAvatarFrameRenderer
import com.clipstudio.core.ml.avatar.LiteRtAvatarLipSyncPipeline
import com.clipstudio.core.ml.avatar.LiteRtDittoAvatarHarness
import com.clipstudio.core.ml.harness.MemoryBudgetOrchestrator
import com.clipstudio.core.ml.llm.LiteRtLlmEngine
import com.clipstudio.core.ml.llm.LlmEngine
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MlBindingsModule {
  @Binds
  @Singleton
  abstract fun bindLlmEngine(impl: LiteRtLlmEngine): LlmEngine

  @Binds
  @Singleton
  abstract fun bindAvatarPipeline(impl: LiteRtAvatarLipSyncPipeline): AvatarLipSyncPipeline

  @Binds
  @Singleton
  abstract fun bindAudioGenEngine(impl: LiteRtAudioGenHarness): AudioGenEngine

  @Binds
  @Singleton
  abstract fun bindDittoAvatarHarness(impl: LiteRtDittoAvatarHarness): DittoAvatarHarness

  @Binds
  @Singleton
  abstract fun bindAnimatedAvatarFrameRenderer(
    impl: LiteRtAnimatedAvatarFrameRenderer,
  ): AnimatedAvatarFrameRenderer
}

@Module
@InstallIn(SingletonComponent::class)
object MlNetworkModule {
  @Provides
  @Singleton
  fun provideMemoryBudgetOrchestrator(
    @ApplicationContext context: Context,
  ): MemoryBudgetOrchestrator {
    val totalBytes = runCatching {
      val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
      val info = ActivityManager.MemoryInfo()
      am?.getMemoryInfo(info)
      info.totalMem
    }.getOrDefault(0L)
    return MemoryBudgetOrchestrator(
      allowCoResidentTextAndVoice = totalBytes >= MemoryBudgetOrchestrator.CO_RESIDENT_MIN_RAM_BYTES,
    )
  }

  @Provides
  @Singleton
  fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()
}
