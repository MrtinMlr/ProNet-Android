package com.pronet.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING, ERROR }

object VpnState {
    val state = MutableStateFlow(ConnState.DISCONNECTED)
    val activeConfigName = MutableStateFlow<String?>(null)
    val activeConfigId = MutableStateFlow<String?>(null)
    val errorMessage = MutableStateFlow<String?>(null)
    val connectedSince = MutableStateFlow(0L)
    val sessionRx = MutableStateFlow(0L)
    val sessionTx = MutableStateFlow(0L)
    val speedDown = MutableStateFlow(0L) // bytes/sec, real from TrafficStats
    val speedUp = MutableStateFlow(0L)
}

class ProNetVpnService : VpnService() {

    private var tunFd: ParcelFileDescriptor? = null
    private var controller: CoreController? = null
    private var statsJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                VpnState.state.value = ConnState.DISCONNECTING
                stopTunnel()
            }
            else -> {
                val configJson = intent?.getStringExtra(EXTRA_CONFIG) ?: return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_NAME) ?: "ProNet"
                val id = intent.getStringExtra(EXTRA_ID)
                startForeground(NOTIF_ID, buildNotification(name))
                scope.launch { startTunnel(configJson, name, id) }
            }
        }
        return START_STICKY
    }

    private fun startTunnel(configJson: String, name: String, id: String?) {
        VpnState.state.value = ConnState.CONNECTING
        VpnState.errorMessage.value = null
        try {
            runCatching { controller?.stopLoop() }
            runCatching { tunFd?.close() }
            val settings = Store.loadSettings(this)
            val builder = Builder()
                .setSession("ProNet")
                .setMtu(1500)
                .addDnsServer(settings.customDns.ifBlank { "1.1.1.1" })
            when (settings.ipVersion) {
                "ipv6" -> {
                    builder.addAddress("fdfe:dcba:9876::1", 126)
                    builder.addRoute("::", 0)
                }
                "ipv4" -> {
                    builder.addAddress("172.19.0.1", 30)
                    builder.addRoute("0.0.0.0", 0)
                }
                else -> { // dual stack: IPv6 endpoints work on IPv6-only networks
                    builder.addAddress("172.19.0.1", 30)
                    builder.addRoute("0.0.0.0", 0)
                    builder.addAddress("fdfe:dcba:9876::1", 126)
                    builder.addRoute("::", 0)
                }
            }
            if (settings.splitTunneling && settings.splitApps.isNotEmpty()) {
                // Only chosen apps enter the tunnel; ProNet itself stays out.
                settings.splitApps.filter { it != packageName }.forEach { pkg ->
                    runCatching { builder.addAllowedApplication(pkg) }
                }
            } else {
                // Keep ProNet's own traffic (the Xray outbound) outside the tunnel.
                runCatching { builder.addDisallowedApplication(packageName) }
            }
            val fd = builder.establish()
                ?: throw IllegalStateException("VPN permission was not granted")
            tunFd = fd

            Libv2ray.initCoreEnv(filesDir.absolutePath, "")
            val ctrl = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long = 0
                override fun shutdown(): Long = 0
                override fun onEmitStatus(code: Long, message: String?): Long = 0
            })
            controller = ctrl
            ctrl.startLoop(configJson, fd.fd)
            if (!ctrl.isRunning) throw IllegalStateException("Core did not start")

            VpnState.activeConfigName.value = name
            VpnState.activeConfigId.value = id
            VpnState.connectedSince.value = System.currentTimeMillis()
            VpnState.sessionRx.value = 0
            VpnState.sessionTx.value = 0
            VpnState.state.value = ConnState.CONNECTED
            Store.setLastConnectedAt(this, System.currentTimeMillis())
            Store.addSession(this, name, System.currentTimeMillis())
            startStats()
        } catch (e: Exception) {
            VpnState.errorMessage.value = e.message ?: "Connection failed"
            VpnState.state.value = ConnState.ERROR
            stopTunnel(keepError = true)
        }
    }

    /** Real per-second speed + session/today usage from this app's UID counters. */
    private fun startStats() {
        statsJob?.cancel()
        statsJob = scope.launch {
            var lastRx = TrafficStats.getUidRxBytes(Process.myUid())
            var lastTx = TrafficStats.getUidTxBytes(Process.myUid())
            var tick = 0
            while (true) {
                delay(1_000)
                val rx = TrafficStats.getUidRxBytes(Process.myUid())
                val tx = TrafficStats.getUidTxBytes(Process.myUid())
                if (rx >= 0 && tx >= 0 && lastRx >= 0 && lastTx >= 0) {
                    val dRx = (rx - lastRx).coerceAtLeast(0)
                    val dTx = (tx - lastTx).coerceAtLeast(0)
                    VpnState.speedDown.value = dRx
                    VpnState.speedUp.value = dTx
                    VpnState.sessionRx.value += dRx
                    VpnState.sessionTx.value += dTx
                    pendingUsage += dRx + dTx
                    if (++tick % 5 == 0) {
                        Store.addUsageBytes(this@ProNetVpnService, pendingUsage); pendingUsage = 0
                    }
                }
                lastRx = rx; lastTx = tx
            }
        }
    }

    private var pendingUsage = 0L

    private fun stopTunnel(keepError: Boolean = false) {
        statsJob?.cancel()
        if (pendingUsage > 0) { Store.addUsageBytes(this, pendingUsage); pendingUsage = 0 }
        runCatching { controller?.stopLoop() }
        controller = null
        runCatching { tunFd?.close() }
        tunFd = null
        VpnState.activeConfigName.value = null
        VpnState.activeConfigId.value = null
        VpnState.connectedSince.value = 0
        VpnState.speedDown.value = 0
        VpnState.speedUp.value = 0
        if (!keepError) VpnState.state.value = ConnState.DISCONNECTED
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        runCatching { controller?.stopLoop() }
        runCatching { tunFd?.close() }
        super.onDestroy()
    }

    private fun buildNotification(name: String): Notification {
        val channelId = "pronet_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(channelId, "ProNet VPN", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ProNetVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("ProNet")
            .setContentText(name)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", stopIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "com.pronet.android.START"
        const val ACTION_STOP = "com.pronet.android.STOP"
        const val EXTRA_CONFIG = "config"
        const val EXTRA_NAME = "name"
        const val EXTRA_ID = "id"
        private const val NOTIF_ID = 1001
    }
}
