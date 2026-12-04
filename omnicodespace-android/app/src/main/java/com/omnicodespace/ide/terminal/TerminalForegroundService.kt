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
import androidx.core.app.NotificationCompat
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
    lateinit var sessionManager: TerminalSessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        val workspaceDir = File(filesDir, "workspaces/local").apply { mkdirs() }
        sessionManager = TerminalSessionManager(applicationContext, workspaceDir)
        createNotificationChannel()
        startForegroundCompat("OmniCodespace Shell Active", "Native PTY sessions running")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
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

    private fun startForegroundCompat(title: String, body: String) {
        val notification = buildNotification(title, body)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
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
