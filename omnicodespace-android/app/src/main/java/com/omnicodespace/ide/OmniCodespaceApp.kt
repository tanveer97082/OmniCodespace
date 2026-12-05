package com.omnicodespace.ide

import android.app.Application
import com.omnicodespace.ide.data.diagnostics.AppDiagnosticsLogger
import com.omnicodespace.ide.data.local.LocalWorkspaceManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class OmniCodespaceApp : Application() {

    @Inject
    lateinit var localWorkspaceManager: LocalWorkspaceManager

    override fun onCreate() {
        super.onCreate()
        AppDiagnosticsLogger.installCrashHandler(this)
        AppDiagnosticsLogger.record(this, "APP", "Application started.")
        // Guarantee /files/workspaces/local/ and /files/usr/bin exist immediately on cold boot
        localWorkspaceManager.ensureWorkspaceStructure()
    }
}
