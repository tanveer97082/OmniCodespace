package com.omnicodespace.ide.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.omnicodespace.ide.R
import com.omnicodespace.ide.terminal.TerminalSessionManager
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/**
 * Dual Independent Web IDE Host Foreground Service:
 * 1) On-Device Chrome Host: binds NanoHTTPD strictly to 127.0.0.1:<port> with fresh hex session token.
 * 2) PC / Laptop LAN Host: binds independently to 0.0.0.0:<port> with a brand-new 6-digit Pairing PIN
 *    and fresh session token every single time it is started or refreshed.
 */
class WebIdeHostService : Service() {

    companion object {
        const val DEFAULT_PORT = 8080
        const val DEFAULT_LAN_PORT = 8081
        private const val CHANNEL_ID = "omni_web_ide_host_channel"
        private const val NOTIFICATION_ID = 3008
    }

    inner class LocalBinder : Binder() {
        fun getService(): WebIdeHostService = this@WebIdeHostService
    }

    private val binder = LocalBinder()
    private val secureRandom = SecureRandom()

    private var chromeServer: LocalWebIdeServer? = null
    private var lanServer: LocalWebIdeServer? = null

    var isChromeHostRunning: Boolean = false
        private set

    var chromePort: Int = DEFAULT_PORT
        private set

    var chromeSessionHex: String = ""
        private set

    var isLanHostRunning: Boolean = false
        private set

    var lanPort: Int = DEFAULT_LAN_PORT
        private set

    var lanSessionToken: String = ""
        private set

    var currentPin: String = ""
        private set

    val isHostRunning: Boolean
        get() = isChromeHostRunning || isLanHostRunning

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /**
     * Backward-compatible starter (starts On-Device Chrome Host).
     */
    fun startHost(terminalSessionManager: TerminalSessionManager, port: Int = DEFAULT_PORT): Boolean =
        startChromeHost(terminalSessionManager, port)

    fun startChromeHost(
        terminalSessionManager: TerminalSessionManager,
        preferredPort: Int = DEFAULT_PORT
    ): Boolean {
        stopChromeHost()
        val workspaceRoot = File(filesDir, "workspaces/local").apply { mkdirs() }
        val sessionHex = generateHexToken(8)
        val candidatePorts = listOf(preferredPort, preferredPort + 2, preferredPort + 4, 8090)

        for (port in candidatePorts) {
            val instance = LocalWebIdeServer(
                this,
                workspaceRoot,
                terminalSessionManager,
                "127.0.0.1",
                port,
                sessionHex
            )
            try {
                instance.start(0, false)
                chromeServer = instance
                chromePort = port
                chromeSessionHex = sessionHex
                isChromeHostRunning = true
                updateForegroundNotification()
                return true
            } catch (_: Exception) {
                runCatching { instance.stop() }
            }
        }
        return false
    }

    fun stopChromeHost() {
        runCatching { chromeServer?.stop() }
        chromeServer = null
        isChromeHostRunning = false
        chromeSessionHex = ""
        updateForegroundNotification()
    }

    fun startLanHost(
        terminalSessionManager: TerminalSessionManager,
        preferredPort: Int = DEFAULT_LAN_PORT
    ): Boolean {
        stopLanHost()
        val workspaceRoot = File(filesDir, "workspaces/local").apply { mkdirs() }
        val freshPin = generateSixDigitPin()
        val freshToken = generateHexToken(10)
        val candidatePorts = listOf(preferredPort, preferredPort + 2, preferredPort + 4, 8091)

        for (port in candidatePorts) {
            val instance = LocalWebIdeServer(
                this,
                workspaceRoot,
                terminalSessionManager,
                "0.0.0.0",
                port,
                freshPin
            )
            try {
                instance.start(0, false)
                lanServer = instance
                lanPort = port
                currentPin = freshPin
                lanSessionToken = freshToken
                isLanHostRunning = true
                updateForegroundNotification()
                return true
            } catch (_: Exception) {
                runCatching { instance.stop() }
            }
        }
        return false
    }

    fun stopLanHost() {
        runCatching { lanServer?.stop() }
        lanServer = null
        isLanHostRunning = false
        currentPin = ""
        lanSessionToken = ""
        updateForegroundNotification()
    }

    /**
     * Generates a brand-new 6-digit Pairing PIN and fresh session token while LAN host is running.
     */
    fun refreshLanSession(): Pair<String, String> {
        currentPin = generateSixDigitPin()
        lanSessionToken = generateHexToken(10)
        lanServer?.updatePairingPin(currentPin)
        updateForegroundNotification()
        return getLanUrl() to currentPin
    }

    fun rotatePin(): String = refreshLanSession().second

    fun stopAllHosts() {
        stopChromeHost()
        stopLanHost()
    }

    fun getLocalhostUrl(): String =
        if (isChromeHostRunning) "http://127.0.0.1:$chromePort/?session=$chromeSessionHex"
        else ""

    fun getLanUrl(): String =
        if (isLanHostRunning) "http://${resolveDeviceLanIp()}:$lanPort/?token=$lanSessionToken"
        else ""

    fun getQrPairingUrl(): String =
        if (isLanHostRunning) "${getLanUrl()}&pin=$currentPin"
        else ""

    fun resolveDeviceLanIp(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var fallbackIp: String? = null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val name = iface.name.lowercase()
                        if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                            return ip
                        }
                        if (fallbackIp == null) fallbackIp = ip
                    }
                }
            }
            fallbackIp ?: "192.168.1.100"
        } catch (_: Exception) {
            "192.168.1.100"
        }
    }

    override fun onDestroy() {
        stopAllHosts()
        super.onDestroy()
    }

    private fun generateSixDigitPin(): String =
        (100000 + secureRandom.nextInt(900000)).toString()

    private fun generateHexToken(length: Int): String {
        val bytes = ByteArray((length + 1) / 2).also(secureRandom::nextBytes)
        return bytes.joinToString("") { "%02x".format(it) }.take(length)
    }

    private fun updateForegroundNotification() {
        if (!isChromeHostRunning && !isLanHostRunning) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            return
        }
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "OmniCodespace Web IDE Host",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)

        val statusParts = buildList {
            if (isChromeHostRunning) add("Chrome: 127.0.0.1:$chromePort")
            if (isLanHostRunning) add("LAN: ${resolveDeviceLanIp()}:$lanPort (PIN $currentPin)")
        }

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("OmniCodespace Web IDE Host")
            .setContentText(statusParts.joinToString(" · "))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build()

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
}
