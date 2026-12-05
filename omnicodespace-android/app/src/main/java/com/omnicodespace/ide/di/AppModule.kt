package com.omnicodespace.ide.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omnicodespace.ide.data.diagnostics.AppDiagnosticsLogger
import com.omnicodespace.ide.data.git.GitSyncEngine
import com.omnicodespace.ide.data.local.AiSessionDao
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
import com.omnicodespace.ide.data.local.OmniDatabase
import com.omnicodespace.ide.data.local.ProjectDao
import com.omnicodespace.ide.data.local.SymbolDao
import com.omnicodespace.ide.data.local.ToolchainDao
import com.omnicodespace.ide.data.supabase.SupabaseClientProvider
import com.omnicodespace.ide.security.SecureTokenVault
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.jan.supabase.SupabaseClient
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ai_sessions (
                id TEXT NOT NULL,
                title TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                updatedAt INTEGER NOT NULL,
                isArchived INTEGER NOT NULL,
                reasoningMode TEXT NOT NULL,
                PRIMARY KEY(id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ai_messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                sessionId TEXT NOT NULL,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                elapsedMs INTEGER NOT NULL,
                promptTokens INTEGER NOT NULL,
                completionTokens INTEGER NOT NULL,
                tokensPerSecond REAL NOT NULL,
                FOREIGN KEY(sessionId) REFERENCES ai_sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS index_ai_messages_sessionId_createdAt ON ai_messages(sessionId, createdAt)"
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideOmniDatabase(@ApplicationContext context: Context): OmniDatabase =
        Room.databaseBuilder(
            context,
            OmniDatabase::class.java,
            "omnicodespace_local.db"
        )
            .addMigrations(MIGRATION_2_3)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideProjectDao(db: OmniDatabase): ProjectDao = db.projectDao()

    @Provides
    fun provideToolchainDao(db: OmniDatabase): ToolchainDao = db.toolchainDao()

    @Provides
    fun provideSymbolDao(db: OmniDatabase): SymbolDao = db.symbolDao()

    @Provides
    fun provideAiSessionDao(db: OmniDatabase): AiSessionDao = db.aiSessionDao()

    @Provides
    @Singleton
    fun provideSecureTokenVault(@ApplicationContext context: Context): SecureTokenVault =
        SecureTokenVault(context)

    @Provides
    @Singleton
    fun provideLocalWorkspaceManager(
        @ApplicationContext context: Context,
        projectDao: ProjectDao
    ): LocalWorkspaceManager = LocalWorkspaceManager(context, projectDao)

    @Provides
    @Singleton
    fun provideSupabaseClient(): SupabaseClient = SupabaseClientProvider.client

    @Provides
    @Singleton
    fun provideOkHttpClient(@ApplicationContext context: Context): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                try {
                    val response = chain.proceed(chain.request())
                    if (!response.isSuccessful) {
                        AppDiagnosticsLogger.record(
                            context,
                            "NETWORK",
                            "${chain.request().method} ${chain.request().url.host} returned HTTP ${response.code}."
                        )
                    }
                    response
                } catch (error: java.io.IOException) {
                    AppDiagnosticsLogger.record(
                        context,
                        "NETWORK",
                        "${chain.request().method} ${chain.request().url.host} failed (${error.javaClass.simpleName}).",
                        error
                    )
                    throw error
                }
            }
            .build()

    @Provides
    @Singleton
    fun provideGitSyncEngine(tokenVault: SecureTokenVault): GitSyncEngine =
        GitSyncEngine(tokenVault)
}
