package com.omnicodespace.ide.di

import android.content.Context
import androidx.room.Room
import com.omnicodespace.ide.data.git.GitSyncEngine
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
        ).fallbackToDestructiveMigration().build()

    @Provides
    fun provideProjectDao(db: OmniDatabase): ProjectDao = db.projectDao()

    @Provides
    fun provideToolchainDao(db: OmniDatabase): ToolchainDao = db.toolchainDao()

    @Provides
    fun provideSymbolDao(db: OmniDatabase): SymbolDao = db.symbolDao()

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
    fun provideOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    fun provideGitSyncEngine(tokenVault: SecureTokenVault): GitSyncEngine =
        GitSyncEngine(tokenVault)
}
