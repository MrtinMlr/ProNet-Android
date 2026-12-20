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

enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

object VpnState {
    val state = MutableStateFlow(ConnState.DISCONNECTED)
    val activeConfigName = MutableStateFlow<String?>(null)
    val errorMessage = MutableStateFlow<String?>(null)
}

class ProNetVpnService : VpnService() {

    private var tunFd: ParcelFileDescriptor? = null
    private var controller: CoreController? = null
    private var usageJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel()
            else -> {
                val configJson = intent?.getStringExtra(EXTRA_CONFIG) ?: return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_NAME) ?: "ProNet"
                startForeground(NOTIF_ID, buildNotification(name))
                scope.launch { startTunnel(configJson, name) }
            }
        }
        return START_STICKY
    }

    private fun startTunnel(configJson: String, name: String) {
        VpnState.state.value = ConnState.CONNECTING
        VpnState.errorMessage.value = null
        try {
            val settings = Store.loadSettings(this)
            val builder = Builder()
                .setSession("ProNet")
                .setMtu(1500)
                .addAddress("172.19.0.1", 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(settings.customDns.ifBlank { "1.1.1.1" })
            if (settings.ipv6) {
                builder.addAddress("fdfe:dcba:9876::1", 126)
                builder.addRoute("::", 0)
            }
            // Keep ProNet's own traffic (the Xray outbound) outside the tunnel,
            // otherwise the core would route its uplink back into itself.
            runCatching { builder.addDisallowedApplication(packageName) }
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
            VpnState.state.value = ConnState.CONNECTED
            startUsageCounting()
        } catch (e: Exception) {
            VpnState.errorMessage.value = e.message ?: "Connection failed"
            VpnState.state.value = ConnState.ERROR
            stopTunnel(keepError = true)
        }
    }

    /** Local daily usage counting (free-limit display). Server-side accounting comes later. */
    private fun startUsageCounting() {
        usageJob?.cancel()
        usageJob = scope.launch {
            var lastRx = TrafficStats.getUidRxBytes(Process.myUid())
            var lastTx = TrafficStats.getUidTxBytes(Process.myUid())
            while (true) {
                delay(5_000)
                val rx = TrafficStats.getUidRxBytes(Process.myUid())
                val tx = TrafficStats.getUidTxBytes(Process.myUid())
                if (rx >= 0 && tx >= 0 && lastRx >= 0 && lastTx >= 0) {
                    Store.addUsageBytes(this@ProNetVpnService, (rx - lastRx) + (tx - lastTx))
                }
                lastRx = rx; lastTx = tx
            }
        }
    }

    private fun stopTunnel(keepError: Boolean = false) {
        usageJob?.cancel()
        runCatching { controller?.stopLoop() }
        controller = null
        runCatching { tunFd?.close() }
        tunFd = null
        VpnState.activeConfigName.value = null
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
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("ProNet وصل است")
            .setContentText(name)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "com.pronet.android.START"
        const val ACTION_STOP = "com.pronet.android.STOP"
        const val EXTRA_CONFIG = "config"
        const val EXTRA_NAME = "name"
        private const val NOTIF_ID = 1001
    }
}
