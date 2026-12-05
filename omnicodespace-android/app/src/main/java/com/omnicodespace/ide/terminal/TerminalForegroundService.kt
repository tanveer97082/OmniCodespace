package com.omnicodespace.ide.terminal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.app.NotificationCompat
import com.omnicodespace.ide.data.diagnostics.AppDiagnosticsLogger
import com.omnicodespace.ide.ui.WorkspaceActivity
import java.io.File

/**
 * Persistent ForegroundService keeping active Linux PTY terminal sessions
 * and long-running ARM64 toolchain installations alive while switching apps.
 */
class TerminalForegroundService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): TerminalForegroundService = this@TerminalForegroundService
    }

    private val binder = LocalBinder()
    private val serviceTypeFlags: Int
        get() = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
            (if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
    lateinit var sessionManager: TerminalSessionManager
        private set
    private var foregroundReady = false

    override fun onCreate() {
        super.onCreate()
        val workspaceDir = File(filesDir, "workspaces/local").apply { mkdirs() }
        sessionManager = TerminalSessionManager(applicationContext, workspaceDir)
        createNotificationChannel()
        foregroundReady = startForegroundCompat("OmniCodespace Shell Active", "Native PTY sessions running")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundReady) return START_NOT_STICKY
        if (intent?.action == ACTION_STOP_SERVICE) {
            sessionManager.shutdownAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        sessionManager.shutdownAll()
        super.onDestroy()
    }

    fun updateNotificationStatus(activeSessions: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(
                "OmniCodespace Terminal",
                "$activeSessions active shell session(s) · /files/usr/bin"
            )
        )
    }

    private fun startForegroundCompat(title: String, body: String): Boolean {
        val notification = buildNotification(title, body)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceTypeFlags)
            } else {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, 0)
            }
            true
        } catch (error: SecurityException) {
            AppDiagnosticsLogger.record(this, "SERVICE", "Terminal foreground service permission was denied.", error)
            stopSelf()
            false
        } catch (error: IllegalStateException) {
            AppDiagnosticsLogger.record(this, "SERVICE", "Terminal foreground service could not start.", error)
            stopSelf()
            false
        } catch (error: IllegalArgumentException) {
            AppDiagnosticsLogger.record(this, "SERVICE", "Terminal foreground service type is invalid.", error)
            stopSelf()
            false
        }
    }

    private fun buildNotification(title: String, body: String): Notification {
        val openIntent = Intent(this, WorkspaceActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "OmniCodespace Terminal & Toolchains",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "omni_terminal_service"
        const val NOTIFICATION_ID = 4021
        const val ACTION_STOP_SERVICE = "com.omnicodespace.ide.STOP_TERMINAL_SERVICE"
    }
}
