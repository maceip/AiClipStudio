package com.clipstudio.core.data.di

import android.content.Context
import android.os.Build
import androidx.room3.Room
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.clipstudio.core.data.db.BrollAssetDao
import com.clipstudio.core.data.db.ClipProjectDao
import com.clipstudio.core.data.db.ClipStudioDatabase
import com.clipstudio.core.data.db.LlmModelDao
import com.clipstudio.core.data.db.RenderJobDao
import com.clipstudio.core.data.repository.CreatorCloneRepository
import com.clipstudio.core.data.repository.CreatorCloneStore
import com.clipstudio.core.data.repository.DataStoreExportJobStore
import com.clipstudio.core.data.repository.DataStoreSessionCheckpointStore
import com.clipstudio.core.data.repository.ExportJobStore
import com.clipstudio.core.data.repository.SessionCheckpointStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
  private fun selectSqliteDriver(): SQLiteDriver {
    if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
      return AndroidSQLiteDriver()
    }
    return runCatching {
      System.loadLibrary("sqliteJni")
      BundledSQLiteDriver()
    }.getOrElse {
      AndroidSQLiteDriver()
    }
  }

  @Provides
  @Singleton
  fun provideClipStudioDatabase(
    @ApplicationContext context: Context,
  ): ClipStudioDatabase {
    val dbFile = context.getDatabasePath("clip_studio.db")
    dbFile.parentFile?.mkdirs()
    return Room.databaseBuilder<ClipStudioDatabase>(
      context = context,
      name = dbFile.absolutePath,
    )
      .setDriver(selectSqliteDriver())
      .setQueryCoroutineContext(Dispatchers.IO)
      .fallbackToDestructiveMigration(dropAllTables = true)
      .build()
  }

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

  /**
   * The one JSON codec the durable stores share.
   *
   * Unknown keys are ignored so a record written by a newer build is still readable.
   */
  @Provides
  @Singleton
  fun provideJson(): Json = Json { ignoreUnknownKeys = true }

  @Provides
  @Singleton
  fun provideExportJobStore(impl: DataStoreExportJobStore): ExportJobStore = impl

  @Provides
  @Singleton
  fun provideSessionCheckpointStore(impl: DataStoreSessionCheckpointStore): SessionCheckpointStore = impl
}
