package com.clipstudio.core.data.di

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipStudioDatabase
import com.clipstudio.core.data.db.LlmModelDao
import com.clipstudio.core.data.db.RenderJobDao
import com.clipstudio.core.data.repository.CreatorCloneRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
  @Provides
  @Singleton
  fun provideClipStudioDatabase(
    @ApplicationContext context: Context,
  ): ClipStudioDatabase = Room.databaseBuilder<ClipStudioDatabase>(
    context = context,
    name = context.getDatabasePath("clip_studio.db").absolutePath,
  )
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .fallbackToDestructiveMigration(dropAllTables = true)
    .build()

  @Provides
  fun provideClipProjectDao(db: ClipStudioDatabase): ClipProjectDao = db.clipProjectDao()

  @Provides
  fun provideBrollAssetDao(db: ClipStudioDatabase): BrollAssetDao = db.brollAssetDao()

  @Provides
  fun provideRenderJobDao(db: ClipStudioDatabase): RenderJobDao = db.renderJobDao()

  @Provides
  fun provideLlmModelDao(db: ClipStudioDatabase): LlmModelDao = db.llmModelDao()

  @Provides
  @Singleton
  fun provideCreatorCloneStore(impl: CreatorCloneRepository): CreatorCloneStore = impl
}
