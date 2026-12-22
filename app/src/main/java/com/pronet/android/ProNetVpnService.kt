package com.pronet.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import org.json.JSONObject

enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING, DISCONNECTING, ERROR }

object VpnState {
    val state = MutableStateFlow(ConnState.DISCONNECTED)
    val activeConfigName = MutableStateFlow<String?>(null)
    val activeConfigId = MutableStateFlow<String?>(null)
    val errorMessage = MutableStateFlow<String?>(null)

    /** Failure stage for UI copy: "parser" | "dns" | "tls" | "core" |
     *  "permission" | "network", or null when there is no error. */
    val errorStage = MutableStateFlow<String?>(null)
    val connectedSince = MutableStateFlow(0L)
    val sessionRx = MutableStateFlow(0L)
    val sessionTx = MutableStateFlow(0L)
    val speedDown = MutableStateFlow(0L) // bytes/sec
    val speedUp = MutableStateFlow(0L)

    /** Packages from the split-tunnel list that could not be added
     *  (not installed / invalid), instead of silently dropping them. */
    val splitWarnings = MutableStateFlow<List<String>>(emptyList())

    /** Where session/speed counters come from: "xray" (core outbound
     *  counters), "uid-estimate" (TrafficStats fallback), or "none". */
    val trafficSource = MutableStateFlow("none")
}

/**
 * VPN tunnel service.
 *
 * All start/stop/reconnect work is serialized through [ConnectionStateMachine]
 * with a generation counter, so a stop cancels a pending start and a
 * network-triggered restart can never race a user action.
 *
 * Kill switch: Android gives a normal VPN app no true kill switch (that is
 * the system "Block connections without VPN" setting). The settings flag is
 * kept for UI guidance only; nothing here pretends to enforce it. The tunnel
 * fd is kept open across underlying-network loss until the restart, so
 * traffic blackholes rather than leaking during that window, but that is
 * not a guarantee and is not labelled as one.
 */
class ProNetVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateMachine = ConnectionStateMachine()

    @Volatile private var tunFd: ParcelFileDescriptor? = null
    @Volatile private var controller: CoreController? = null
    @Volatile private var statsJob: Job? = null
    private val resourceLock = Any()

    // Last explicit start, reused for network-change restarts.
    @Volatile private var lastConfigJson: String? = null
    @Volatile private var lastConfigName: String = "ProNet"
    @Volatile private var lastConfigId: String? = null
    @Volatile private var wantConnected = false
    @Volatile private var latestStartId = 0

    // Usage not yet flushed to Store; guarded by usageLock.
    private val usageLock = Any()
    private var pendingUsage = 0L
    private var pendingUsageServerId: String? = null

    // Underlying-network tracking for restart-on-change.
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val networkLock = Any()
    private val underlyingNetworks = mutableSetOf<Network>()
    private var networkBaselineReady = false
    private var networkLost = false
    private var callbackRegisteredAt = 0L
    private var lastReconnectAt = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (intent?.action) {
            ACTION_STOP -> {
                wantConnected = false
                val gen = stateMachine.invalidate() // cancels any pending start
                if (VpnState.state.value != ConnState.DISCONNECTED) {
                    VpnState.state.value = ConnState.DISCONNECTING
                }
                scope.launch {
                    stateMachine.serialized {
                        // A newer start supersedes this stop: leave it alone.
                        if (!stateMachine.isCurrent(gen)) return@serialized
                        cleanupTunnel()
                        resetVpnState()
                        VpnState.state.value = ConnState.DISCONNECTED
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
                return START_NOT_STICKY
            }
            else -> {
                val configJson = intent?.getStringExtra(EXTRA_CONFIG) ?: return START_NOT_STICKY
                val name = intent.getStringExtra(EXTRA_NAME) ?: "ProNet"
                val id = intent.getStringExtra(EXTRA_ID)
                lastConfigJson = configJson
                lastConfigName = name
                lastConfigId = id
                wantConnected = true
                val gen = stateMachine.nextGeneration()
                // Foreground immediately: startForegroundService has a deadline.
                startForeground(NOTIF_ID, buildNotification(name))
                VpnState.state.value = ConnState.CONNECTING
                scope.launch {
                    stateMachine.serialized {
                        if (!stateMachine.isCurrent(gen)) return@serialized
                        startTunnelLocked(gen, configJson, name, id, isReconnect = false)
                    }
                }
                return START_STICKY
            }
        }
    }

    /**
     * Starts (or restarts) the tunnel. Must be called inside
     * [ConnectionStateMachine.serialized]. [gen] is re-checked after every
     * blocking step; a superseded start tears itself down quietly.
     */
    private fun startTunnelLocked(
        gen: Long,
        configJson: String,
        name: String,
        id: String?,
        isReconnect: Boolean,
    ) {
        VpnState.state.value = if (isReconnect) ConnState.RECONNECTING else ConnState.CONNECTING
        VpnState.errorMessage.value = null
        VpnState.errorStage.value = null
        VpnState.splitWarnings.value = emptyList()
        var stage = "core"
        try {
            cleanupTunnel() // flush usage, stop old core, close old fd
            val settings = Store.loadSettings(this)
            val builder = Builder()
                .setSession("ProNet")
                .setMtu(1500)
            stage = "dns"
            try {
                builder.addDnsServer(settings.customDns.ifBlank { "1.1.1.1" })
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("Invalid DNS server: ${settings.customDns}", e)
            }
            stage = "core"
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
            applySplitTunneling(builder, settings)
            stage = "permission"
            val fd = builder.establish()
                ?: throw IllegalStateException("VPN permission was not granted")
            synchronized(resourceLock) { tunFd = fd }
            if (!stateMachine.isCurrent(gen)) { cleanupTunnel(); return }

            stage = "parser"
            val effectiveConfig = withStatsEnabled(configJson)
            stage = "core"
            Libv2ray.initCoreEnv(filesDir.absolutePath, "")
            val ctrl = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long = 0
                override fun shutdown(): Long = 0
                override fun onEmitStatus(code: Long, message: String?): Long = 0
            })
            synchronized(resourceLock) { controller = ctrl }
            ctrl.startLoop(effectiveConfig, fd.fd)
            if (!ctrl.isRunning) throw IllegalStateException("Core did not start")
            if (!stateMachine.isCurrent(gen)) { cleanupTunnel(); return }

            VpnState.activeConfigName.value = name
            VpnState.activeConfigId.value = id
            if (!isReconnect || VpnState.connectedSince.value == 0L) {
                VpnState.connectedSince.value = System.currentTimeMillis()
                VpnState.sessionRx.value = 0
                VpnState.sessionTx.value = 0
            }
            // On reconnect session totals keep accumulating across the restart.
            VpnState.trafficSource.value = "xray"
            VpnState.state.value = ConnState.CONNECTED
            if (!isReconnect) {
                Store.setLastConnectedAt(this, System.currentTimeMillis())
                Store.addSession(this, name, System.currentTimeMillis())
            }
            registerNetworkCallback()
            startStats(gen)
        } catch (e: Exception) {
            cleanupTunnel()
            if (!stateMachine.isCurrent(gen)) return // superseded; newer op owns state
            VpnState.errorMessage.value = e.message ?: "Connection failed"
            VpnState.errorStage.value = classifyStage(stage, e)
            resetVpnState(keepError = true)
            VpnState.state.value = ConnState.ERROR
            stopForeground(STOP_FOREGROUND_REMOVE)
            // stopSelf(latestStartId): a newer queued start keeps the service.
            stopSelf(latestStartId)
        }
    }

    /**
     * Predictable split tunneling:
     * - enabled + empty list: ALL apps use the tunnel except ProNet itself
     *   (its Xray outbound must stay outside). An empty selection therefore
     *   behaves like split tunneling off, never like "nothing is tunneled".
     * - enabled + non-empty: only the listed apps (minus ProNet) enter.
     *   Packages that cannot be added are reported in
     *   [VpnState.splitWarnings]; if none could be added we fail closed
     *   instead of silently tunneling everything.
     * - disabled: all apps except ProNet.
     */
    private fun applySplitTunneling(builder: Builder, settings: Settings) {
        if (!settings.splitTunneling || settings.splitApps.isEmpty()) {
            runCatching { builder.addDisallowedApplication(packageName) }
            return
        }
        val warnings = mutableListOf<String>()
        var added = 0
        settings.splitApps.filter { it != packageName }.forEach { pkg ->
            try {
                builder.addAllowedApplication(pkg)
                added++
            } catch (e: PackageManager.NameNotFoundException) {
                warnings += pkg
            } catch (e: Exception) {
                warnings += pkg
            }
        }
        VpnState.splitWarnings.value = warnings
        if (added == 0) {
            throw IllegalStateException(
                "Split tunneling: none of the selected apps could be added"
            )
        }
    }

    /**
     * Injects Xray stats + outbound traffic policy into the generated config
     * so CoreController.queryAllOutboundTrafficStats() has counters to read.
     * Existing stats/policy sections are preserved and merged.
     */
    private fun withStatsEnabled(configJson: String): String {
        val root = try {
            JSONObject(configJson)
        } catch (e: Exception) {
            throw IllegalStateException("Invalid core config: ${e.message}", e)
        }
        if (!root.has("stats")) root.put("stats", JSONObject())
        val policy = root.optJSONObject("policy") ?: JSONObject().also { root.put("policy", it) }
        val system = policy.optJSONObject("system") ?: JSONObject().also { policy.put("system", it) }
        system.put("statsOutboundUplink", true)
        system.put("statsOutboundDownlink", true)
        return root.toString()
    }

    private fun classifyStage(stage: String, e: Exception): String {
        val msg = (e.message ?: "").lowercase()
        return when {
            stage == "dns" || stage == "parser" || stage == "permission" -> stage
            "tls" in msg || "ssl" in msg || "certificate" in msg || "handshake" in msg -> "tls"
            "dns" in msg || "resolve" in msg || "no such host" in msg -> "dns"
            "parse" in msg || "invalid config" in msg || "unknown" in msg && "protocol" in msg -> "parser"
            "network" in msg || "unreachable" in msg || "timed out" in msg || "timeout" in msg -> "network"
            else -> stage
        }
    }

    /**
     * Per-second speed + session/today/per-server usage.
     *
     * Primary source is the Xray core: queryAllOutboundTrafficStats()
     * returns "tag,direction,value;..." and resets the counters, so each
     * value is already the delta since the last query. Only the "proxy"
     * outbound is counted when present (direct/dns-out/block/fragment would
     * double-count or count non-server traffic); otherwise all outbounds
     * except fragment/block/dns-out are summed.
     *
     * Fallback: if the core counters stay empty while this app's UID clearly
     * moved traffic (stats unsupported in this core build), switch once to
     * TrafficStats UID counters. That is an estimate: it includes ProNet's
     * own non-tunnel traffic and protocol overhead, hence "uid-estimate" in
     * [VpnState.trafficSource]. The switch never goes back within a session,
     * so the two sources are never double-counted.
     */
    private fun startStats(gen: Long) {
        statsJob?.cancel()
        statsJob = scope.launch {
            var useXray = true
            var tick = 0
            var uidMovedSinceStart = 0L
            var lastRx = TrafficStats.getUidRxBytes(Process.myUid())
            var lastTx = TrafficStats.getUidTxBytes(Process.myUid())
            while (isActive && stateMachine.isCurrent(gen)) {
                delay(1_000)
                if (!stateMachine.isCurrent(gen)) break
                tick++
                val rx = TrafficStats.getUidRxBytes(Process.myUid())
                val tx = TrafficStats.getUidTxBytes(Process.myUid())
                val uidDRx = if (rx >= 0 && lastRx >= 0) (rx - lastRx).coerceAtLeast(0) else 0L
                val uidDTx = if (tx >= 0 && lastTx >= 0) (tx - lastTx).coerceAtLeast(0) else 0L
                lastRx = rx; lastTx = tx
                uidMovedSinceStart += uidDRx + uidDTx

                var dRx = 0L
                var dTx = 0L
                if (useXray) {
                    val parsed = runCatching { queryXrayDeltas() }.getOrNull()
                    when {
                        parsed == null -> {
                            // Core API failed outright: fall back for the session.
                            useXray = false
                            VpnState.trafficSource.value = "uid-estimate"
                            dRx = uidDRx; dTx = uidDTx
                        }
                        parsed.first + parsed.second > 0 -> {
                            dRx = parsed.first; dTx = parsed.second
                        }
                        tick >= 5 && uidMovedSinceStart > 64 * 1024L -> {
                            // Counters exist in the API but never report: this
                            // core build is not counting. Switch once; traffic
                            // from these first seconds is not retro-counted.
                            useXray = false
                            VpnState.trafficSource.value = "uid-estimate"
                            dRx = uidDRx; dTx = uidDTx
                        }
                        // else: genuinely idle so far, keep waiting on Xray.
                    }
                } else {
                    dRx = uidDRx; dTx = uidDTx
                }

                VpnState.speedDown.value = dRx
                VpnState.speedUp.value = dTx
                VpnState.sessionRx.value += dRx
                VpnState.sessionTx.value += dTx
                if (dRx + dTx > 0) {
                    synchronized(usageLock) {
                        if (pendingUsageServerId == null) {
                            pendingUsageServerId = VpnState.activeConfigId.value
                        }
                        pendingUsage += dRx + dTx
                    }
                }
                if (tick % 5 == 0) flushPendingUsage()
            }
        }
    }

    /** Returns (downlink, uplink) byte deltas, or null if the query failed. */
    private fun queryXrayDeltas(): Pair<Long, Long>? {
        val ctrl = controller ?: return null
        val raw = ctrl.queryAllOutboundTrafficStats() ?: return null
        var proxyRx = 0L; var proxyTx = 0L; var proxySeen = false
        var otherRx = 0L; var otherTx = 0L
        raw.split(';').forEach { entry ->
            val parts = entry.split(',')
            if (parts.size != 3) return@forEach
            val tag = parts[0].trim()
            val direction = parts[1].trim()
            val value = parts[2].trim().toLongOrNull() ?: return@forEach
            if (value <= 0) return@forEach
            when {
                tag == "proxy" -> {
                    proxySeen = true
                    if (direction == "downlink") proxyRx += value else proxyTx += value
                }
                tag == "fragment" || tag == "block" || tag == "dns-out" -> Unit
                else -> if (direction == "downlink") otherRx += value else otherTx += value
            }
        }
        return if (proxySeen) proxyRx to proxyTx else otherRx to otherTx
    }

    /** Flushes accumulated usage to today + per-server counters. Idempotent. */
    private fun flushPendingUsage() {
        val bytes: Long
        val serverId: String?
        synchronized(usageLock) {
            bytes = pendingUsage
            serverId = pendingUsageServerId
            pendingUsage = 0L
            pendingUsageServerId = null
        }
        if (bytes > 0) {
            Store.addUsageBytes(this, bytes)
            serverId?.let { Store.addServerUsage(this, it, bytes) }
        }
    }

    /**
     * Single teardown path, used before reconnect, on stop, on error,
     * onRevoke and onDestroy: cancel stats, flush usage, unregister the
     * network callback, stop the core, close the TUN fd. Safe to call from
     * any thread and more than once; controller/fd are claimed atomically so
     * a racing start that gets superseded cannot double-close.
     */
    private fun cleanupTunnel() {
        statsJob?.cancel()
        statsJob = null
        flushPendingUsage()
        unregisterNetworkCallback()
        val ctrl: CoreController?
        val fd: ParcelFileDescriptor?
        synchronized(resourceLock) {
            ctrl = controller; controller = null
            fd = tunFd; tunFd = null
        }
        runCatching { ctrl?.stopLoop() }
        runCatching { fd?.close() }
    }

    private fun resetVpnState(keepError: Boolean = false) {
        VpnState.activeConfigName.value = null
        VpnState.activeConfigId.value = null
        VpnState.connectedSince.value = 0
        VpnState.speedDown.value = 0
        VpnState.speedUp.value = 0
        VpnState.trafficSource.value = "none"
        if (!keepError) {
            VpnState.errorMessage.value = null
            VpnState.errorStage.value = null
        }
    }

    // ---- Underlying network changes -------------------------------------

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        synchronized(networkLock) {
            underlyingNetworks.clear()
            networkBaselineReady = false
            networkLost = false
            callbackRegisteredAt = System.currentTimeMillis()
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (isVpnNetwork(cm, network)) return
                var shouldRestart = false
                synchronized(networkLock) {
                    val isNew = underlyingNetworks.add(network)
                    val now = System.currentTimeMillis()
                    when {
                        networkLost -> {
                            networkLost = false
                            networkBaselineReady = true
                            shouldRestart = true
                        }
                        // Callbacks right after registration describe the
                        // networks we already connected through: baseline,
                        // never a restart. Baseline ends after the grace
                        // window (or at the first late callback).
                        !networkBaselineReady -> {
                            if (now - callbackRegisteredAt >= BASELINE_GRACE_MS) {
                                networkBaselineReady = true
                            }
                        }
                        isNew -> shouldRestart = true // e.g. Wi-Fi -> cellular
                    }
                }
                if (shouldRestart) scheduleReconnect("network available")
            }

            override fun onLost(network: Network) {
                synchronized(networkLock) {
                    underlyingNetworks.remove(network)
                    if (underlyingNetworks.isEmpty()) networkLost = true
                }
                // Tunnel fd stays open: traffic blackholes until the restart
                // on the next available network instead of leaking.
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
            .onSuccess { networkCallback = callback }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { cm?.unregisterNetworkCallback(callback) }
        synchronized(networkLock) {
            underlyingNetworks.clear()
            networkBaselineReady = false
            networkLost = false
        }
    }

    private fun isVpnNetwork(cm: ConnectivityManager, network: Network): Boolean {
        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }

    /** Debounced, serialized restart with the last explicit config. */
    private fun scheduleReconnect(reason: String) {
        if (!wantConnected) return
        val configJson = lastConfigJson ?: return
        synchronized(networkLock) {
            val now = System.currentTimeMillis()
            if (now - lastReconnectAt < RECONNECT_DEBOUNCE_MS) return
            lastReconnectAt = now
        }
        val gen = stateMachine.nextGeneration()
        val name = lastConfigName
        val id = lastConfigId
        scope.launch {
            stateMachine.serialized {
                // User stopped (or a newer start arrived) while we queued.
                if (!wantConnected || !stateMachine.isCurrent(gen)) return@serialized
                startForeground(NOTIF_ID, buildNotification(name))
                startTunnelLocked(gen, configJson, name, id, isReconnect = true)
            }
        }
    }

    override fun onRevoke() {
        wantConnected = false
        stateMachine.invalidate()
        cleanupTunnel()
        resetVpnState()
        VpnState.state.value = ConnState.DISCONNECTED
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(latestStartId)
        super.onRevoke()
    }

    override fun onDestroy() {
        wantConnected = false
        stateMachine.invalidate()
        cleanupTunnel() // flushes pending usage even when killed by the system
        if (VpnState.state.value != ConnState.ERROR) {
            resetVpnState()
            VpnState.state.value = ConnState.DISCONNECTED
        } else {
            // Keep the error visible in the UI after the service is gone.
            VpnState.speedDown.value = 0
            VpnState.speedUp.value = 0
            VpnState.trafficSource.value = "none"
        }
        scope.cancel()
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
        private const val BASELINE_GRACE_MS = 5_000L
        private const val RECONNECT_DEBOUNCE_MS = 3_000L
    }
}
