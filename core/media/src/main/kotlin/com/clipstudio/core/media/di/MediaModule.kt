package com.clipstudio.core.media.di

import com.clipstudio.core.media.avatar.DittoStudioAvatarFrameSynthesizer
import com.clipstudio.core.media.avatar.StudioAvatarFrameSynthesizer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MediaModule {
  @Binds
  @Singleton
  abstract fun bindStudioAvatarFrameSynthesizer(
    impl: DittoStudioAvatarFrameSynthesizer,
  ): StudioAvatarFrameSynthesizer
}
