package com.clipstudio.core.media.di

import com.clipstudio.core.media.avatar.AvatarFrameTrackRenderer
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * The export asks for a talking-head renderer but does not own one: the avatar model lives in
 * another module. Until a renderer is bound, the export shows the creator's still portrait.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class AvatarFrameTrackModule {
  @BindsOptionalOf
  abstract fun avatarFrameTrackRenderer(): AvatarFrameTrackRenderer
}
