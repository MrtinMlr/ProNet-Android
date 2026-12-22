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
import android.os.PowerManager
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
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.BitmapFactory
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED, RECONNECTING, DISCONNECTING, ERROR }

object VpnState {
    val state = MutableStateFlow(ConnState.DISCONNECTED)
    val activeConfigName = MutableStateFlow<String?>(null)
    val activeConfigId = MutableStateFlow<String?>(null)
    val errorMessage = MutableStateFlow<String?>(null)

    /**
     * Id of the connect attempt that owns the current state. The UI
     * generates it, passes it as EXTRA_REQUEST_ID, and waits for
     * requestId == its id together with CONNECTED/ERROR — matching the
     * state alone races a stale CONNECTED/ERROR from a previous attempt
     * (the failover loop then "fails" instantly on the old error).
     */
    val requestId = MutableStateFlow<String?>(null)

    /** Generation of the current start/reconnect operation. */
    val generation = MutableStateFlow(0L)

    /** Failure stage for UI copy: "parser" | "dns" | "tls" | "auth" |
     *  "core" | "timeout" | "permission" | "network" | "cap" | "split",
     *  or null when there is no error. */
    val errorStage = MutableStateFlow<String?>(null)

    /**
     * Redacted diagnostic ring buffer (newest last, max 50): stage-tagged
     * lines safe to display or paste into a bug report. Credentials,
     * UUIDs and tokens are stripped by [Diagnostics.redact].
     */
    val diagnostics = MutableStateFlow<List<String>>(emptyList())
    private val diagnosticsBuffer = DiagnosticsRingBuffer(capacity = 50)

    fun addDiagnostic(stage: String, message: String) {
        diagnostics.value = diagnosticsBuffer.add(stage, message)
    }

    fun clearDiagnostics() {
        diagnosticsBuffer.clear()
        diagnostics.value = emptyList()
    }

    /**
     * Local SOCKS5 endpoint of the running tunnel, for tools that must go
     * through the tunnel (the app itself is excluded from the VPN).
     * Port is random per session and password-authenticated; all three
     * reset to 0/null when the tunnel stops. Tools must read them at use
     * time, never cache across sessions.
     */
    val socksPort = MutableStateFlow(0)
    val socksUser = MutableStateFlow<String?>(null)
    val socksPass = MutableStateFlow<String?>(null)

    /** Resets session counters/speeds (session-reset action). */
    fun resetSessionCounters() {
        sessionRx.value = 0
        sessionTx.value = 0
        speedDown.value = 0
        speedUp.value = 0
        connectedSince.value = 0
    }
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

    /**
     * Pause contract: true while the tunnel is paused. The service and
     * foreground notification stay up and [state] stays CONNECTED, but the
     * TUN carries no routes, so traffic bypasses the VPN (direct). Resume
     * rebuilds the routed TUN and restarts the core. UI must show paused
     * distinctly from connected: paused traffic is NOT protected.
     */
    val paused = MutableStateFlow(false)

    /** True while the running (or paused) session is proxy-only: Xray core
     *  with a fixed loopback SOCKS inbound, no TUN, no VPN permission. */
    val proxyOnly = MutableStateFlow(false)

    /** Config ids currently quarantined after repeated core crashes
     *  (see [ConfigQuarantine]); auto-selection must skip these. */
    val quarantinedIds = MutableStateFlow<Set<String>>(emptySet())
}

/**
 * Persisted crash quarantine. A config whose core crashes/fails to start
 * (or connects with no traffic path) [MAX_CRASHES] times in a row is
 * quarantined for [QUARANTINE_MS]: auto paths (switch-next, reconnect
 * retries) skip/stop for it, while an explicit user tap may still try it.
 * A successful probed connect clears the count. Exposed for candidate
 * selection outside the service: ConnectCandidates.select should filter
 * `ConfigQuarantine.isQuarantined(context, it.id)` from failover/auto
 * candidates (keeping an explicitly tapped config allowed).
 */
object ConfigQuarantine {
    const val MAX_CRASHES = 3
    const val QUARANTINE_MS = 30 * 60_000L
    private const val PREFS = "pronet_quarantine"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isQuarantined(ctx: Context, id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        val until = prefs(ctx).getLong("until_$id", 0L)
        if (until <= 0L) return false
        if (System.currentTimeMillis() < until) return true
        // Expired: clear so the config gets a clean slate.
        prefs(ctx).edit().remove("until_$id").remove("count_$id").apply()
        return false
    }

    fun quarantinedIds(ctx: Context): Set<String> {
        val now = System.currentTimeMillis()
        return prefs(ctx).all.entries
            .filter { it.key.startsWith("until_") && (it.value as? Long ?: 0L) > now }
            .map { it.key.removePrefix("until_") }
            .toSet()
    }

    fun crashCount(ctx: Context, id: String?): Int =
        if (id.isNullOrBlank()) 0 else prefs(ctx).getInt("count_$id", 0)

    /** Records one crash; returns true if the config is now quarantined. */
    fun recordCrash(ctx: Context, id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        if (isQuarantined(ctx, id)) return true
        val count = crashCount(ctx, id) + 1
        val edit = prefs(ctx).edit().putInt("count_$id", count)
        val quarantined = count >= MAX_CRASHES
        if (quarantined) {
            edit.putLong("until_$id", System.currentTimeMillis() + QUARANTINE_MS)
        }
        edit.apply()
        return quarantined
    }

    fun recordSuccess(ctx: Context, id: String?) {
        if (id.isNullOrBlank()) return
        prefs(ctx).edit().remove("count_$id").remove("until_$id").apply()
    }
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        CrashLog.record(this, "vpn-scope", e)
        VpnState.errorMessage.value = e.message ?: e.javaClass.simpleName
        VpnState.errorStage.value = "core"
        VpnState.state.value = ConnState.ERROR
    })
    private val stateMachine = ConnectionStateMachine()

    @Volatile private var tunFd: ParcelFileDescriptor? = null
    @Volatile private var controller: CoreController? = null
    @Volatile private var statsJob: Job? = null
    private val resourceLock = Any()

    // Last explicit start, reused for network-change restarts.
    @Volatile private var lastConfigJson: String? = null
    @Volatile private var lastConfigLink: String? = null
    @Volatile private var lastConfigName: String = "ProNet"
    @Volatile private var lastConfigId: String? = null
    @Volatile private var wantConnected = false
    /** Mode of the last explicit start; resume/switch/reconnect keep it. */
    @Volatile private var lastProxyOnly = false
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
    private var defaultNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var defaultNetwork: Network? = null
    @Volatile private var lastMtu = 1500
    // Reconnect backoff state; attempt resets on a probed success or any
    // explicit user start/stop/switch/resume.
    @Volatile private var reconnectAttempt = 0
    @Volatile private var reconnectJob: Job? = null
    private var lastNotificationKey: String? = null
    private var largeIconBitmap: android.graphics.Bitmap? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CrashLog.install(this)
        return try { onStartCommandGuarded(intent, flags, startId) } catch (e: Throwable) {
            CrashLog.record(this, "onStartCommand", e)
            VpnState.errorMessage.value = e.message ?: e.javaClass.simpleName
            VpnState.errorStage.value = "core"
            VpnState.state.value = ConnState.ERROR
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            runCatching { stopSelf(startId) }
            START_NOT_STICKY
        }
    }

    private fun onStartCommandGuarded(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        VpnState.quarantinedIds.value = ConfigQuarantine.quarantinedIds(this)
        when (intent?.action) {
            ACTION_PAUSE -> {
                if (VpnState.state.value != ConnState.CONNECTED || VpnState.paused.value) {
                    VpnState.addDiagnostic("pause", "ignored: not connected or already paused")
                    if (VpnState.state.value == ConnState.DISCONNECTED) {
                        // Satisfy a possible startForegroundService deadline.
                        runCatching { startForegroundSafe("ProNet") }
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                        return START_NOT_STICKY
                    }
                    return START_STICKY
                }
                // Supersede any pending reconnect/stats watchdog generation.
                cancelReconnect()
                val gen = stateMachine.nextGeneration()
                VpnState.generation.value = gen
                scope.launch {
                    stateMachine.serialized {
                        if (stateMachine.isCurrent(gen)) pauseLocked()
                    }
                }
                return START_STICKY
            }
            ACTION_RESUME -> {
                if (!VpnState.paused.value || lastConfigJson == null) {
                    VpnState.addDiagnostic("pause", "resume ignored: not paused")
                    if (VpnState.state.value == ConnState.DISCONNECTED) {
                        runCatching { startForegroundSafe("ProNet") }
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                        return START_NOT_STICKY
                    }
                    return START_STICKY
                }
                cancelReconnect()
                reconnectAttempt = 0
                val gen = stateMachine.nextGeneration()
                VpnState.generation.value = gen
                val configJson = lastConfigJson!!
                val name = lastConfigName
                val id = lastConfigId
                startForegroundSafe(name)
                VpnState.state.value = ConnState.RECONNECTING
                scope.launch {
                    stateMachine.serialized {
                        if (!stateMachine.isCurrent(gen)) return@serialized
                        startTunnelLocked(gen, configJson, name, id, isReconnect = true,
                            proxyOnly = lastProxyOnly)
                    }
                }
                return START_STICKY
            }
            ACTION_SWITCH_NEXT -> {
                // Notification "Switch server": next best known config,
                // no ping sweep, same serialized start path as connect.
                val settings = Store.loadSettings(this)
                val configs = Store.loadConfigs(this)
                val next = ConnectCandidates.select(
                    configs, null, null, settings.smartFast,
                    wireguardOnly = settings.protocol == "wireguard",
                ).firstOrNull {
                    it.id != lastConfigId && !ConfigQuarantine.isQuarantined(this, it.id)
                }
                val json = next?.let {
                    XrayConfig.buildForLink(
                        it.link, settings.customDns,
                        ipv6 = settings.ipVersion != "ipv4",
                        sniffing = settings.sniffing, mux = settings.mux,
                        fragment = settings.fragment,
                        bypassLan = settings.routingMode == "bypassLan",
                    )
                }
                if (next == null || json == null) {
                    VpnState.addDiagnostic("switch", "no other server available")
                    return START_STICKY
                }
                lastConfigJson = json; lastConfigLink = next.link
                lastConfigName = next.name; lastConfigId = next.id
                wantConnected = true
                cancelReconnect(); reconnectAttempt = 0
                val gen = stateMachine.nextGeneration()
                VpnState.generation.value = gen
                VpnState.requestId.value = stateMachine.adoptRequestId(null)
                startForegroundSafe(next.name)
                VpnState.state.value = ConnState.CONNECTING
                scope.launch {
                    stateMachine.serialized {
                        if (!stateMachine.isCurrent(gen)) return@serialized
                        startTunnelLocked(gen, json, next.name, next.id, isReconnect = false,
                            proxyOnly = lastProxyOnly)
                    }
                }
                return START_STICKY
            }
            ACTION_STOP -> {
                wantConnected = false
                cancelReconnect(); reconnectAttempt = 0
                // Promptly drop the foreground notification; serialized
                // cleanup below still tears the tunnel down in order. A
                // newer start re-foregrounds itself.
                if (VpnState.state.value != ConnState.DISCONNECTED) {
                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                }
                val gen = stateMachine.invalidate() // cancels any pending start
                VpnState.generation.value = gen
                VpnState.addDiagnostic("stop", "stop requested")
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
                val configJson = intent?.getStringExtra(EXTRA_CONFIG)
                if (configJson == null) {
                    // System restart with a null intent (or a start without
                    // config): satisfy the foreground deadline, then stop
                    // cleanly instead of crashing / hanging in foreground.
                    runCatching { startForegroundSafe("ProNet") }
                    wantConnected = false
                    stateMachine.invalidate()
                    scope.launch {
                        stateMachine.serialized {
                            cleanupTunnel()
                            resetVpnState()
                            VpnState.state.value = ConnState.DISCONNECTED
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf(startId)
                        }
                    }
                    return START_NOT_STICKY
                }
                val proxyOnly = intent.action == ACTION_PROXY_START
                val name = intent.getStringExtra(EXTRA_NAME) ?: "ProNet"
                val id = intent.getStringExtra(EXTRA_ID)
                lastProxyOnly = proxyOnly
                lastConfigJson = configJson
                lastConfigLink = intent.getStringExtra(EXTRA_LINK)
                lastConfigName = name
                lastConfigId = id
                wantConnected = true
                cancelReconnect(); reconnectAttempt = 0
                if (ConfigQuarantine.isQuarantined(this, id)) {
                    // Explicit user choice overrides quarantine; auto paths skip it.
                    VpnState.addDiagnostic("quarantine", "explicit connect to quarantined config allowed")
                }
                val gen = stateMachine.nextGeneration()
                // Adopt the caller's request id (or mint one) and publish
                // CONNECTING for *this* attempt synchronously, so a waiter
                // matching requestId+state can never see a stale result.
                val requestId = stateMachine.adoptRequestId(
                    intent.getStringExtra(EXTRA_REQUEST_ID)
                        ?: intent.getLongExtra(EXTRA_REQUEST_ID, 0L)
                            .takeIf { it > 0 }?.toString()
                )
                VpnState.requestId.value = requestId
                VpnState.generation.value = gen
                VpnState.errorMessage.value = null
                VpnState.errorStage.value = null
                VpnState.addDiagnostic("stage1-permission",
                    if (proxyOnly) "proxy-only start (no VPN permission), attempt ${requestId.take(8)}"
                    else "vpn permission granted, attempt ${requestId.take(8)}")
                // Foreground immediately: startForegroundService has a deadline.
                VpnState.addDiagnostic("stage2-foreground", "starting foreground service")
                startForegroundSafe(name)
                VpnState.addDiagnostic("stage3-notification", "notification shown")
                VpnState.state.value = ConnState.CONNECTING
                scope.launch {
                    stateMachine.serialized {
                        if (!stateMachine.isCurrent(gen)) return@serialized
                        startTunnelLocked(gen, configJson, name, id, isReconnect = false,
                            proxyOnly = proxyOnly)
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
        proxyOnly: Boolean = false,
    ) {
        lastProxyOnly = proxyOnly
        VpnState.proxyOnly.value = proxyOnly
        VpnState.state.value = if (isReconnect) ConnState.RECONNECTING else ConnState.CONNECTING
        VpnState.paused.value = false
        VpnState.errorMessage.value = null
        VpnState.errorStage.value = null
        VpnState.splitWarnings.value = emptyList()
        var stage = "core"
        try {
            cleanupTunnel() // flush usage, stop old core, close old fd
            val settings = Store.loadSettings(this)
            // Per-config DNS/MTU carried by the link win over global settings.
            val mtu = (lastConfigLink?.let { ConfigParser.mtuOf(it) }
                ?: settings.mtu).coerceIn(576, 9000)
            val perConfigDns = lastConfigLink?.let { ConfigParser.dnsOf(it) }
                .orEmpty()
            val dnsServers = perConfigDns.ifEmpty { settings.dnsServers() }
            // Proxy-only: no TUN, no Builder, no VPN permission at all.
            // The core runs with fd 0 and only its loopback SOCKS (and
            // optional HTTP) inbounds; other apps opt in by address.
            var fd: ParcelFileDescriptor? = null
            if (!proxyOnly) {
                val builder = Builder()
                    .setSession("ProNet")
                    .setMtu(mtu)
                stage = "dns"
                try {
                    builder.addDnsServer(DnsConfig.builderDnsServer(dnsServers))
                    dnsServers.firstOrNull {
                        DnsConfig.isIpAddress(it) &&
                            it != DnsConfig.builderDnsServer(dnsServers)
                    }?.let { builder.addDnsServer(it.removeSurrounding("[", "]")) }
                } catch (e: IllegalArgumentException) {
                    throw IllegalStateException(
                        "Invalid DNS server: ${dnsServers.joinToString()}", e)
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
                stage = "split"
                applySplitTunneling(builder, settings)
                stage = "permission"
                VpnState.addDiagnostic("stage4-tun", "establishing TUN mtu=$mtu")
                fd = builder.establish()
                    ?: throw IllegalStateException("VPN permission was not granted")
                synchronized(resourceLock) { tunFd = fd }
                lastMtu = mtu
                if (!stateMachine.isCurrent(gen)) { cleanupTunnel(); return }
                VpnState.addDiagnostic("tun", "established mtu=$mtu dns=${dnsServers.joinToString()}")
            } else {
                VpnState.addDiagnostic("stage4-tun",
                    "proxy-only: no TUN; SOCKS 127.0.0.1:${settings.socksProxyPort.coerceIn(1024, 65535)}" +
                        if (settings.httpProxy) " HTTP 127.0.0.1:${settings.httpProxyPort.coerceIn(1024, 65535)}" else "")
            }
            // Register before the core starts so setUnderlyingNetworks is
            // correct from the first packet and handover during connect is
            // tracked (reconnect scheduling itself is gated on CONNECTED).
            registerNetworkCallback()

            // Core start with SOCKS port-race mitigation: the port is held
            // reserved by a bound ServerSocket until the instant before
            // startLoop, and a bind conflict (or a SOCKS inbound that never
            // listens) retries the whole core start on a fresh port.
            var prepared: PreparedConfig? = null
            var coreAttempt = 0
            while (true) {
                coreAttempt++
                stage = "parser"
                VpnState.addDiagnostic("stage5-config", "validating xray json (attempt $coreAttempt)")
                val prep = prepareConfig(configJson, settings, mtu, dnsServers, proxyOnly)
                prepared = prep
                VpnState.addDiagnostic("stage6-core-prep", "config prepared ${prep.outboundSummary}")
                stage = "core"
                VpnState.addDiagnostic("stage7-initCoreEnv", "initializing core env")
                GeoData.ensure(this)
                Libv2ray.initCoreEnv(filesDir.absolutePath, "")
                VpnState.addDiagnostic("stage8-controller", "creating core controller")
                val ctrl = Libv2ray.newCoreController(object : CoreCallbackHandler {
                    override fun startup(): Long = 0
                    override fun shutdown(): Long = 0
                    override fun onEmitStatus(code: Long, message: String?): Long {
                        if (!message.isNullOrBlank()) {
                            VpnState.addDiagnostic("core", message)
                        }
                        return 0
                    }
                })
                synchronized(resourceLock) { controller = ctrl }
                try {
                    // Release the reservation only now: the race window is
                    // the gap between this close and the core's bind.
                    runCatching { prep.portReservation?.close() }
                    // Watchdog: a hung startLoop must not hold the connection
                    // mutex (and the user's stop tap) hostage forever.
                    VpnState.addDiagnostic("stage9-startLoop", "starting core loop")
                    Watchdog.runBlockingWithTimeout(START_TIMEOUT_MS, "core-start") {
                        ctrl.startLoop(prep.json, fd?.fd ?: 0)
                    }
                } catch (e: TimeoutException) {
                    stage = "timeout"
                    runCatching { ctrl.stopLoop() }
                    throw IllegalStateException(
                        "Core start timed out after ${START_TIMEOUT_MS / 1000}s", e)
                } catch (e: Throwable) {
                    runCatching { ctrl.stopLoop() }
                    if (isPortConflict(e) && coreAttempt < MAX_CORE_ATTEMPTS &&
                        stateMachine.isCurrent(gen)
                    ) {
                        VpnState.addDiagnostic(
                            "core",
                            "port conflict on ${prep.socksPort}, retrying on a fresh port",
                        )
                        synchronized(resourceLock) {
                            if (controller === ctrl) controller = null
                        }
                        // Proxy mode retries the same fixed port: give a
                        // just-stopped core a moment to release it.
                        if (proxyOnly) Thread.sleep(400)
                        continue
                    }
                    throw e
                }
                // isRunning can lag startLoop's return; poll briefly instead
                // of declaring failure on the first false.
                var running = ctrl.isRunning
                var waitedMs = 0L
                while (!running && waitedMs < RUNNING_POLL_MS) {
                    Thread.sleep(100)
                    waitedMs += 100
                    running = ctrl.isRunning
                }
                VpnState.addDiagnostic("stage10-isRunning", "isRunning=$running waited=${waitedMs}ms")
                if (!running) throw IllegalStateException("Core did not start")
                if (!stateMachine.isCurrent(gen)) { cleanupTunnel(); return }

                // False-connect detection: the core claiming to run is not
                // enough. Probe real traffic through the tunnel's SOCKS
                // inbound; no traffic path means ERROR (failover can move
                // on), never a fake CONNECTED.
                stage = "network"
                val probeStart = System.currentTimeMillis()
                when (probeThroughTunnel(prep.socksPort, prep.socksUser, prep.socksPass)) {
                    ProbeResult.OK -> VpnState.addDiagnostic(
                        "probe",
                        "traffic path verified in ${System.currentTimeMillis() - probeStart}ms",
                    )
                    ProbeResult.SOCKS_UNREACHABLE -> {
                        runCatching { ctrl.stopLoop() }
                        if (coreAttempt < MAX_CORE_ATTEMPTS && stateMachine.isCurrent(gen)) {
                            VpnState.addDiagnostic(
                                "core",
                                "socks inbound not listening on ${prep.socksPort} " +
                                    "(port race?), retrying on a fresh port",
                            )
                            synchronized(resourceLock) {
                                if (controller === ctrl) controller = null
                            }
                            if (proxyOnly) Thread.sleep(400)
                            continue
                        }
                        throw ProbeFailedException(
                            if (proxyOnly)
                                "Core started but SOCKS 127.0.0.1:${prep.socksPort} never listened " +
                                    "(port already in use?)"
                            else "Core started but its local proxy never listened")
                    }
                    ProbeResult.NO_PATH -> throw ProbeFailedException(
                        "No traffic path through the tunnel (probe failed); " +
                            "the server may be down or blocking traffic")
                }
                if (!stateMachine.isCurrent(gen)) { cleanupTunnel(); return }
                break
            }
            val prep = prepared!!

            VpnState.socksPort.value = prep.socksPort
            VpnState.socksUser.value = prep.socksUser
            VpnState.socksPass.value = prep.socksPass
            VpnState.activeConfigName.value = name
            VpnState.activeConfigId.value = id
            if (!isReconnect || VpnState.connectedSince.value == 0L) {
                VpnState.connectedSince.value = System.currentTimeMillis()
                VpnState.sessionRx.value = 0
                VpnState.sessionTx.value = 0
            }
            // On reconnect session totals keep accumulating across the restart.
            VpnState.trafficSource.value = "xray"
            reconnectAttempt = 0
            ConfigQuarantine.recordSuccess(this, id)
            VpnState.quarantinedIds.value = ConfigQuarantine.quarantinedIds(this)
            VpnState.addDiagnostic("stage11-traffic", "core running, socks 127.0.0.1:${prep.socksPort}")
            VpnState.state.value = ConnState.CONNECTED
            VpnState.addDiagnostic("stage12-connected", "CONNECTED")
            VpnState.addDiagnostic(
                "connected",
                "'$name' via ${prep.outboundSummary}; socks 127.0.0.1:${prep.socksPort}",
            )
            if (!isReconnect) {
                Store.setLastConnectedAt(this, System.currentTimeMillis())
                Store.addSession(this, name, System.currentTimeMillis())
                id?.let { Store.recordHealth(this, it, success = true) }
            }
            updateNotification(force = true)
            startStats(gen)
        } catch (e: Throwable) {
            CrashLog.record(this, "startTunnel:$stage", e)
            runCatching { cleanupTunnel() }
            if (!stateMachine.isCurrent(gen)) return // superseded; newer op owns state
            val classified = classifyStage(stage, e)
            VpnState.addDiagnostic(classified, "connect failed: ${e.message ?: e.javaClass.simpleName}")
            id?.let { Store.recordHealth(this, it, success = false, errorStage = classified) }
            // Repeated core crashes / dead traffic paths quarantine the
            // config so auto-selection stops retrying a broken server.
            val countsTowardQuarantine = classified in setOf("core", "timeout") ||
                e is ProbeFailedException
            val nowQuarantined = countsTowardQuarantine &&
                ConfigQuarantine.recordCrash(this, id)
            if (countsTowardQuarantine) {
                VpnState.quarantinedIds.value = ConfigQuarantine.quarantinedIds(this)
                if (nowQuarantined) {
                    VpnState.addDiagnostic(
                        "quarantine",
                        "config quarantined for ${ConfigQuarantine.QUARANTINE_MS / 60_000} min " +
                            "after ${ConfigQuarantine.MAX_CRASHES} core failures",
                    )
                }
            }
            // A failed reconnect (network handover, resume, core crash)
            // retries with exponential backoff + jitter instead of dropping
            // straight to ERROR, until attempts run out or quarantine hits.
            if (isReconnect && wantConnected && !nowQuarantined &&
                reconnectAttempt < MAX_RECONNECT_ATTEMPTS
            ) {
                VpnState.socksPort.value = 0
                VpnState.socksUser.value = null
                VpnState.socksPass.value = null
                VpnState.speedDown.value = 0
                VpnState.speedUp.value = 0
                VpnState.state.value = ConnState.RECONNECTING
                updateNotification(force = true)
                scheduleReconnect("retry after $classified failure", force = true)
                return
            }
            VpnState.errorMessage.value = when {
                nowQuarantined ->
                    "${e.message ?: "Connection failed"} (server quarantined after repeated core failures)"
                else -> e.message ?: "Connection failed"
            }
            VpnState.errorStage.value = classified
            resetVpnState(keepError = true)
            VpnState.state.value = ConnState.ERROR
            stopForeground(STOP_FOREGROUND_REMOVE)
            // stopSelf(latestStartId): a newer queued start keeps the service.
            stopSelf(latestStartId)
        }
    }

    private data class PreparedConfig(
        val json: String,
        val socksPort: Int,
        /** Null in proxy-only mode: fixed documented port, no auth. */
        val socksUser: String?,
        val socksPass: String?,
        val outboundSummary: String,
        /** Bound socket holding [socksPort] until just before core start. */
        val portReservation: ServerSocket?,
    )

    private class ProbeFailedException(message: String) : IllegalStateException(message)

    private enum class ProbeResult { OK, SOCKS_UNREACHABLE, NO_PATH }

    private fun isPortConflict(e: Throwable): Boolean {
        val msg = (e.message ?: "").lowercase()
        return "address already in use" in msg ||
            ("bind" in msg && ("already" in msg || "in use" in msg || "failed" in msg)) ||
            "listen tcp" in msg
    }

    /**
     * Makes the UI-built config safe and complete before the core sees it:
     * stats/policy injection, dangling chain references stripped (with a
     * diagnostic), a non-local sendThrough dropped (desktop configs carry
     * LAN addresses that cannot bind on the phone), TUN MTU and DNS synced
     * with settings, non-loopback inbounds forced to loopback, and the
     * SOCKS inbound moved to a random authenticated port for tools.
     * When EXTRA_LINK carried a full config, its chained outbounds are
     * restored if the built config lost them.
     */
    private fun prepareConfig(
        configJson: String,
        settings: Settings,
        mtu: Int,
        dnsServers: List<String>,
        proxyOnly: Boolean = false,
    ): PreparedConfig {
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

        // DNS: settings are authoritative (DoH/custom/secondary).
        val dns = root.optJSONObject("dns") ?: JSONObject().also { root.put("dns", it) }
        dns.put("servers", JSONArray(dnsServers))
        dns.put("queryStrategy", if (settings.ipVersion == "ipv4") "UseIPv4" else "UseIP")

        // Restore chained outbounds from the original link when present.
        val outbounds = root.optJSONArray("outbounds") ?: JSONArray().also {
            root.put("outbounds", it)
        }
        lastConfigLink?.let { link ->
            val existingTags = (0 until outbounds.length()).mapNotNull {
                outbounds.optJSONObject(it)?.optString("tag")
            }.toSet()
            ConfigParser.toOutboundChain(link).drop(1).forEach { dependency ->
                if (dependency.optString("tag") !in existingTags) {
                    outbounds.put(dependency)
                    VpnState.addDiagnostic(
                        "parser",
                        "restored chained outbound '${dependency.optString("tag")}'",
                    )
                }
            }
        }
        ConfigParser.stripDanglingReferences(outbounds).forEach {
            VpnState.addDiagnostic("parser", it)
        }
        stripNonLocalSendThrough(outbounds)

        // Inbounds: sync TUN MTU, force loopback, random SOCKS port+auth.
        val inbounds = root.optJSONArray("inbounds") ?: JSONArray().also {
            root.put("inbounds", it)
        }
        var socksInbound: JSONObject? = null
        var httpInbound: JSONObject? = null
        // Proxy-only: strip every TUN inbound (core gets fd 0; a tun
        // inbound would try to create a device it has no permission for).
        if (proxyOnly) {
            for (i in inbounds.length() - 1 downTo 0) {
                if (inbounds.optJSONObject(i)?.optString("protocol") == "tun") {
                    inbounds.remove(i)
                }
            }
        }
        for (i in 0 until inbounds.length()) {
            val inbound = inbounds.optJSONObject(i) ?: continue
            when (inbound.optString("protocol")) {
                "tun" -> {
                    val tunSettings = inbound.optJSONObject("settings")
                        ?: JSONObject().also { inbound.put("settings", it) }
                    tunSettings.put("mtu", mtu)
                }
                "socks" -> if (socksInbound == null) socksInbound = inbound
                "http" -> if (httpInbound == null) httpInbound = inbound
                else -> {
                    val listen = inbound.optString("listen")
                    if (listen.isNotBlank() && listen != "127.0.0.1" && listen != "::1") {
                        inbound.put("listen", "127.0.0.1")
                        VpnState.addDiagnostic(
                            "parser",
                            "inbound '${inbound.optString("tag")}' forced to loopback",
                        )
                    }
                }
            }
        }
        if (socksInbound == null) {
            socksInbound = JSONObject().apply {
                put("tag", "socks-in")
                put("protocol", "socks")
            }
            inbounds.put(socksInbound)
        }
        // Optional HTTP inbound, settings-authoritative in proxy mode:
        // created/normalized when enabled, removed when disabled. (In VPN
        // mode the built config already carries it iff enabled.)
        if (proxyOnly) {
            if (settings.httpProxy) {
                val httpPort = settings.httpProxyPort.coerceIn(1024, 65535)
                val socksWanted = settings.socksProxyPort.coerceIn(1024, 65535)
                if (httpPort == socksWanted) throw IllegalStateException(
                    "HTTP proxy port $httpPort conflicts with the SOCKS port; change one in Settings")
                if (httpInbound == null) {
                    httpInbound = JSONObject().apply {
                        put("tag", "http-in"); put("protocol", "http")
                    }
                    inbounds.put(httpInbound)
                }
                httpInbound.put("listen", "127.0.0.1")
                httpInbound.put("port", httpPort)
                httpInbound.put("settings",
                    JSONObject().put("allowTransparent", false))
                httpInbound.put("sniffing", JSONObject().apply {
                    put("enabled", settings.sniffing)
                    put("destOverride", JSONArray(listOf("http", "tls", "quic")))
                })
            } else if (httpInbound != null) {
                for (i in inbounds.length() - 1 downTo 0) {
                    if (inbounds.optJSONObject(i)?.optString("protocol") == "http") {
                        inbounds.remove(i)
                    }
                }
            }
        } else if (httpInbound != null) {
            httpInbound.put("listen", "127.0.0.1")
        }
        // Reserve the port by holding it bound; released immediately
        // before startLoop so another process cannot snatch it in between
        // (the old probe-close-reuse pattern raced exactly that way).
        // Proxy-only uses the fixed documented port with no auth, so
        // other apps can point at 127.0.0.1:<port> directly; a busy port
        // is a clear error, never a silent move to a random port.
        val socksPort: Int
        val portReservation: ServerSocket?
        val socksUser: String?
        val socksPass: String?
        if (proxyOnly) {
            socksPort = settings.socksProxyPort.coerceIn(1024, 65535)
            portReservation = reserveFixedLoopbackPort(socksPort)
            socksUser = null
            socksPass = null
        } else {
            val reserved = reserveLoopbackPort()
            socksPort = reserved.first
            portReservation = reserved.second
            socksUser = randomToken(8)
            socksPass = randomToken(16)
        }
        socksInbound.put("listen", "127.0.0.1")
        socksInbound.put("port", socksPort)
        socksInbound.put("settings", JSONObject().apply {
            put("udp", true)
            if (socksUser == null) {
                put("auth", "noauth")
            } else {
                put("auth", "password")
                put("accounts", JSONArray().put(JSONObject().apply {
                    put("user", socksUser)
                    put("pass", socksPass ?: "")
                }))
            }
        })
        if (proxyOnly) {
            // No TUN sniffing in proxy mode; sniff on the SOCKS inbound so
            // domain routing rules still see http/tls/quic destinations.
            socksInbound.put("sniffing", JSONObject().apply {
                put("enabled", settings.sniffing)
                // bittorrent is not a valid destOverride value; it is
                // sniffed separately for the routing protocol rule.
                put("destOverride", JSONArray(listOf("http", "tls", "quic")))
            })
        }

        return PreparedConfig(
            json = XrayConfig.sanitize(root).toString(),
            socksPort = socksPort,
            socksUser = socksUser,
            socksPass = socksPass,
            outboundSummary = outboundSummary(outbounds),
            portReservation = portReservation,
        )
    }

    /** "http de.example.com:8443 tls auth" — never credentials. */
    private fun outboundSummary(outbounds: JSONArray): String {
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            if (outbound.optString("tag") != "proxy") continue
            val protocol = outbound.optString("protocol").ifBlank { "unknown" }
            val host = ConfigParser.outboundHost(outbound)
            val stream = outbound.optJSONObject("streamSettings")
            val security = stream?.optString("security") ?: ""
            val settings = outbound.optJSONObject("settings")
            val hasAuth = settings?.optJSONArray("servers")?.optJSONObject(0)
                ?.optJSONArray("users")?.length()?.let { it > 0 } == true
            return buildString {
                append(protocol)
                if (host.isNotBlank()) append(" ").append(host)
                if (security.isNotBlank() && security != "none") append(" ").append(security)
                if (hasAuth) append(" auth")
                if (outbound.has("mux")) append(" mux")
            }
        }
        return "unknown outbound"
    }

    /**
     * Drops sendThrough values that are not assigned to a local interface
     * (0.0.0.0/:: are kept: they mean "any"). Binding a desktop LAN
     * address on the phone fails every dial.
     */
    private fun stripNonLocalSendThrough(outbounds: JSONArray) {
        val localAddresses = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .mapNotNull { it.hostAddress?.substringBefore('%') }
                .toSet()
        }.getOrDefault(emptySet())
        if (localAddresses.isEmpty()) return
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            val sendThrough = outbound.optString("sendThrough")
            if (sendThrough.isBlank() || sendThrough == "0.0.0.0" || sendThrough == "::") {
                continue
            }
            if (sendThrough !in localAddresses) {
                outbound.remove("sendThrough")
                VpnState.addDiagnostic(
                    "parser",
                    "dropped non-local sendThrough from '${outbound.optString("tag")}'",
                )
            }
        }
    }

    /** Binds 127.0.0.1:0 and KEEPS the socket open as a reservation.
     *  Caller must close it immediately before the core binds the port.
     *  Falls back to the legacy fixed port with no reservation. */
    private fun reserveLoopbackPort(): Pair<Int, ServerSocket?> = runCatching {
        val socket = ServerSocket()
        socket.reuseAddress = false
        socket.bind(InetSocketAddress("127.0.0.1", 0))
        socket.localPort to socket
    }.getOrDefault(10808 to null)

    /** Binds the fixed proxy-mode SOCKS port and holds it as a reservation
     *  (same release-just-before-startLoop contract as [reserveLoopbackPort]).
     *  Throws a user-readable error when another app already holds it. */
    private fun reserveFixedLoopbackPort(port: Int): ServerSocket {
        val socket = ServerSocket()
        socket.reuseAddress = false
        try {
            socket.bind(InetSocketAddress("127.0.0.1", port))
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw IllegalStateException(
                "SOCKS port $port is already in use by another app; " +
                    "change the SOCKS port in Settings", e)
        }
        return socket
    }

    // ---- False-connect probe -------------------------------------------

    /**
     * Verifies a real traffic path through the running core via its SOCKS5
     * inbound (the app itself is excluded from the TUN, so this is also
     * the only in-app path that exercises the outbound). Targets are
     * probed in parallel; any one success passes. Distinguishes "SOCKS
     * inbound never listened" (port race: retry on a fresh port) from
     * "proxy reachable but no path to the internet" (dead server: ERROR).
     */
    private fun probeThroughTunnel(port: Int, user: String?, pass: String?): ProbeResult {
        // IP targets avoid depending on DNS; the domain target also proves
        // name resolution through the core. Any single success is enough.
        val targets = listOf(
            Triple("1.1.1.1", 443, false),
            Triple("8.8.8.8", 443, false),
            Triple("www.google.com", 443, true),
        )
        val ok = AtomicBoolean(false)
        val socksReachable = AtomicBoolean(false)
        val threads = targets.map { (host, targetPort, isDomain) ->
            Thread {
                if (socksConnectOnce(port, user, pass, host, targetPort, isDomain, socksReachable)) {
                    ok.set(true)
                }
            }.apply { isDaemon = true; name = "pronet-probe"; start() }
        }
        val deadline = System.currentTimeMillis() + PROBE_TIMEOUT_MS
        while (!ok.get() && System.currentTimeMillis() < deadline &&
            threads.any { it.isAlive }
        ) {
            Thread.sleep(50)
        }
        return when {
            ok.get() -> ProbeResult.OK
            !socksReachable.get() -> ProbeResult.SOCKS_UNREACHABLE
            else -> ProbeResult.NO_PATH
        }
    }

    /** One SOCKS5 CONNECT through the tunnel; true iff the proxy connects. */
    private fun socksConnectOnce(
        socksPort: Int,
        user: String?,
        pass: String?,
        host: String,
        targetPort: Int,
        isDomain: Boolean,
        socksReachable: AtomicBoolean,
    ): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", socksPort), PROBE_CONNECT_TIMEOUT_MS)
            socket.soTimeout = PROBE_CONNECT_TIMEOUT_MS
            val out: OutputStream = socket.getOutputStream()
            val input: InputStream = socket.getInputStream()
            if (user == null) {
                // Proxy-only SOCKS is noauth (fixed documented port).
                out.write(byteArrayOf(0x05, 0x01, 0x00)); out.flush()
                val greeting = readExactly(input, 2) ?: return false
                if (greeting[0] != 0x05.toByte() || greeting[1] != 0x00.toByte()) return false
                socksReachable.set(true)
            } else {
                // Greeting: version 5, one method, username/password.
                out.write(byteArrayOf(0x05, 0x01, 0x02)); out.flush()
                val greeting = readExactly(input, 2) ?: return false
                if (greeting[0] != 0x05.toByte() || greeting[1] != 0x02.toByte()) return false
                socksReachable.set(true)
                val userBytes = user.toByteArray(Charsets.UTF_8)
                val passBytes = (pass ?: "").toByteArray(Charsets.UTF_8)
                out.write(byteArrayOf(0x01, userBytes.size.toByte()) + userBytes +
                    byteArrayOf(passBytes.size.toByte()) + passBytes)
                out.flush()
                val auth = readExactly(input, 2) ?: return false
                if (auth[1] != 0x00.toByte()) return false
            }
            val address: ByteArray = if (isDomain) {
                val hostBytes = host.toByteArray(Charsets.UTF_8)
                byteArrayOf(0x03, hostBytes.size.toByte()) + hostBytes
            } else {
                val parts = host.split('.').map { it.toInt().toByte() }
                byteArrayOf(0x01) + parts.toByteArray()
            }
            out.write(byteArrayOf(0x05, 0x01, 0x00) + address +
                byteArrayOf((targetPort shr 8).toByte(), targetPort.toByte()))
            out.flush()
            val reply = readExactly(input, 4) ?: return false
            if (reply[1] != 0x00.toByte()) return false // REP != succeeded
            // Drain bound address + port so the proxy sees a clean close.
            val boundLen = when (reply[3].toInt()) {
                0x01 -> 4
                0x04 -> 16
                0x03 -> (readExactly(input, 1)?.get(0)?.toInt()?.and(0xFF) ?: return false)
                else -> return false
            }
            readExactly(input, boundLen + 2)
            true
        }
    }.getOrDefault(false)

    private fun readExactly(input: InputStream, count: Int): ByteArray? {
        val buf = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = input.read(buf, read, count - read)
            if (n < 0) return null
            read += n
        }
        return buf
    }

    // ---- Pause / resume --------------------------------------------------

    /**
     * Pause, inside [ConnectionStateMachine.serialized]: establish a
     * route-less TUN first (traffic blackholes for the instant of the
     * swap, never leaks), then stop the core and close the routed fd.
     * With no routes the system sends traffic direct while the VPN
     * interface, service and notification stay up. This is the safest
     * real pause: no core routing tricks, and resume is just the normal
     * serialized start path. [VpnState.state] stays CONNECTED with
     * [VpnState.paused] true so the UI can show "paused, not protected".
     */
    private fun pauseLocked() {
        if (VpnState.state.value != ConnState.CONNECTED || VpnState.paused.value) return
        if (lastProxyOnly) {
            // Proxy pause: stop the core (SOCKS/HTTP stop listening),
            // keep service + foreground notification + CONNECTED state.
            // Resume is the normal serialized proxy start.
            statsJob?.cancel(); statsJob = null
            flushPendingUsage()
            val oldCtrl: CoreController?
            synchronized(resourceLock) { oldCtrl = controller; controller = null }
            runCatching { oldCtrl?.stopLoop() }
            VpnState.paused.value = true
            VpnState.socksPort.value = 0
            VpnState.socksUser.value = null
            VpnState.socksPass.value = null
            VpnState.speedDown.value = 0
            VpnState.speedUp.value = 0
            VpnState.trafficSource.value = "none"
            VpnState.addDiagnostic("pause", "paused: proxy core stopped, nothing is proxied")
            updateNotification(force = true)
            return
        }
        val settings = Store.loadSettings(this)
        val builder = Builder().setSession("ProNet").setMtu(lastMtu)
        when (settings.ipVersion) {
            "ipv6" -> builder.addAddress("fdfe:dcba:9876::1", 126)
            "ipv4" -> builder.addAddress("172.19.0.1", 30)
            else -> {
                builder.addAddress("172.19.0.1", 30)
                builder.addAddress("fdfe:dcba:9876::1", 126)
            }
        }
        // No addRoute, no DNS: everything bypasses. Own app stays out.
        runCatching { builder.addDisallowedApplication(packageName) }
        val bypassFd = runCatching { builder.establish() }.getOrNull()
        if (bypassFd == null) {
            VpnState.addDiagnostic("pause", "could not establish bypass TUN; staying connected")
            return
        }
        statsJob?.cancel(); statsJob = null
        flushPendingUsage()
        val oldCtrl: CoreController?
        val oldFd: ParcelFileDescriptor?
        synchronized(resourceLock) {
            oldCtrl = controller; controller = null
            oldFd = tunFd; tunFd = bypassFd
        }
        runCatching { oldCtrl?.stopLoop() }
        runCatching { oldFd?.close() }
        applyUnderlyingNetworks()
        VpnState.paused.value = true
        VpnState.socksPort.value = 0
        VpnState.socksUser.value = null
        VpnState.socksPass.value = null
        VpnState.speedDown.value = 0
        VpnState.speedUp.value = 0
        VpnState.trafficSource.value = "none"
        VpnState.addDiagnostic("pause", "paused: traffic bypasses the VPN")
        updateNotification(force = true)
    }

    private fun randomToken(length: Int): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        val random = SecureRandom()
        return buildString {
            repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) }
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

    private fun classifyStage(stage: String, e: Throwable): String {
        val msg = (e.message ?: "").lowercase()
        return when {
            stage in setOf("dns", "parser", "permission", "timeout", "split", "cap") -> stage
            "407" in msg || "proxy authentication" in msg || "unauthorized" in msg ||
                "authentication failed" in msg || "invalid user" in msg -> "auth"
            "tls" in msg || "ssl" in msg || "certificate" in msg ||
                "handshake" in msg || "x509" in msg -> "tls"
            "dns" in msg || "resolve" in msg || "no such host" in msg ||
                "name resolution" in msg -> "dns"
            "timed out" in msg || "timeout" in msg -> "timeout"
            "parse" in msg || "invalid config" in msg || "unknown transport" in msg ||
                ("unknown" in msg && "protocol" in msg) || "unmarshal" in msg -> "parser"
            "network" in msg || "unreachable" in msg || "connection refused" in msg ||
                "connection reset" in msg || "eof" in msg -> "network"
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
            var uidMovedSinceStart = 0L
            var lastRx = TrafficStats.getUidRxBytes(Process.myUid())
            var lastTx = TrafficStats.getUidTxBytes(Process.myUid())
            var elapsedSinceFlushMs = 0L
            while (isActive && stateMachine.isCurrent(gen)) {
                // Battery: 1s ticks only while the screen is on (live speed
                // in UI/notification); 5s when off. No stats job exists at
                // all while disconnected or paused, so idle never polls.
                val intervalMs = if (isScreenOn()) 1_000L else 5_000L
                delay(intervalMs)
                if (!stateMachine.isCurrent(gen)) break
                if (VpnState.paused.value) break
                elapsedSinceFlushMs += intervalMs
                // Core-crash watchdog, folded into this existing tick (no
                // extra polling): a dead core while CONNECTED must not sit
                // there looking connected.
                val ctrl = controller
                val coreAlive = ctrl != null &&
                    runCatching { ctrl.isRunning }.getOrDefault(false)
                if (!coreAlive && VpnState.state.value == ConnState.CONNECTED) {
                    handleCoreCrash(gen)
                    break
                }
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
                        elapsedSinceFlushMs >= 5_000L && uidMovedSinceStart > 64 * 1024L -> {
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

                // Deltas cover intervalMs, which grows when the screen is
                // off; normalize to bytes/sec.
                VpnState.speedDown.value = dRx * 1_000L / intervalMs
                VpnState.speedUp.value = dTx * 1_000L / intervalMs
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
                if (elapsedSinceFlushMs >= 5_000L) {
                    elapsedSinceFlushMs = 0L
                    flushPendingUsage()
                }
                updateNotification()
            }
        }
    }

    private fun isScreenOn(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isInteractive ?: true
    }

    /**
     * Runtime core death (detected by the stats watchdog): count it toward
     * quarantine, then reconnect with backoff if attempts remain, else
     * surface ERROR and drop foreground promptly instead of faking a
     * connected tunnel. Serialized and generation-checked like every op.
     */
    private fun handleCoreCrash(gen: Long) {
        VpnState.addDiagnostic("core", "core stopped while connected")
        scope.launch {
            stateMachine.serialized {
                if (!stateMachine.isCurrent(gen) || VpnState.paused.value) return@serialized
                if (VpnState.state.value != ConnState.CONNECTED) return@serialized
                val id = lastConfigId
                val nowQuarantined = ConfigQuarantine.recordCrash(this@ProNetVpnService, id)
                VpnState.quarantinedIds.value =
                    ConfigQuarantine.quarantinedIds(this@ProNetVpnService)
                id?.let { Store.recordHealth(this@ProNetVpnService, it, success = false, errorStage = "core") }
                if (wantConnected && !nowQuarantined &&
                    reconnectAttempt < MAX_RECONNECT_ATTEMPTS && lastConfigJson != null
                ) {
                    VpnState.state.value = ConnState.RECONNECTING
                    VpnState.speedDown.value = 0
                    VpnState.speedUp.value = 0
                    updateNotification(force = true)
                    scheduleReconnect("core crashed", force = true)
                } else {
                    cleanupTunnel()
                    VpnState.errorMessage.value = if (nowQuarantined) {
                        "Core crashed repeatedly; server quarantined for " +
                            "${ConfigQuarantine.QUARANTINE_MS / 60_000} min"
                    } else {
                        "Core stopped unexpectedly"
                    }
                    VpnState.errorStage.value = "core"
                    resetVpnState(keepError = true)
                    VpnState.state.value = ConnState.ERROR
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(latestStartId)
                }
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
        VpnState.socksPort.value = 0
        VpnState.socksUser.value = null
        VpnState.socksPass.value = null
        VpnState.connectedSince.value = 0
        VpnState.speedDown.value = 0
        VpnState.speedUp.value = 0
        VpnState.trafficSource.value = "none"
        VpnState.paused.value = false
        VpnState.proxyOnly.value = false
        if (!keepError) {
            VpnState.errorMessage.value = null
            VpnState.errorStage.value = null
        }
    }

    // ---- Underlying network changes -------------------------------------
    //
    // setUnderlyingNetworks is kept in sync on every callback so the
    // system knows which real networks carry the tunnel (correct captive
    // portal / data-usage / handover behaviour). A new network appearing
    // beside the old one is a handover: underlying list updates and new
    // dials follow it, no restart. A restart (with backoff) happens only
    // when the default network actually changes, the default is lost
    // while another remains, or connectivity returns after being gone.

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        synchronized(networkLock) {
            underlyingNetworks.clear()
            // Seed with the networks already up so setUnderlyingNetworks
            // is right immediately, not only after the first callback.
            runCatching { cm.allNetworks }.getOrDefault(emptyArray()).forEach { network ->
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                if (caps != null &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                ) {
                    underlyingNetworks.add(network)
                }
            }
            networkBaselineReady = false
            networkLost = underlyingNetworks.isEmpty()
            defaultNetwork = null
            callbackRegisteredAt = System.currentTimeMillis()
        }
        applyUnderlyingNetworks()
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
                        isNew -> VpnState.addDiagnostic(
                            "network", "underlying network added (handover, no restart)")
                    }
                }
                applyUnderlyingNetworks()
                if (shouldRestart) scheduleReconnect("network available")
            }

            override fun onLost(network: Network) {
                var lostDefaultWithFallback = false
                synchronized(networkLock) {
                    underlyingNetworks.remove(network)
                    when {
                        underlyingNetworks.isEmpty() -> networkLost = true
                        network == defaultNetwork -> lostDefaultWithFallback = true
                    }
                }
                applyUnderlyingNetworks()
                // Tunnel fd stays open: traffic blackholes until the restart
                // on the next available network instead of leaking.
                if (lostDefaultWithFallback) {
                    scheduleReconnect("default network lost, falling back")
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                caps: NetworkCapabilities,
            ) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                synchronized(networkLock) {
                    if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        underlyingNetworks.add(network)
                    } else {
                        underlyingNetworks.remove(network)
                        if (underlyingNetworks.isEmpty()) networkLost = true
                    }
                }
                applyUnderlyingNetworks()
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
            .onSuccess { networkCallback = callback }
        // Default-network changes are the real handover signal: the app is
        // excluded from its own VPN, so its default is the underlying one.
        val defaultCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (isVpnNetwork(cm, network)) return
                var changed = false
                synchronized(networkLock) {
                    val previous = defaultNetwork
                    defaultNetwork = network
                    changed = previous != null && previous != network &&
                        networkBaselineReady && !networkLost
                }
                applyUnderlyingNetworks()
                if (changed) scheduleReconnect("default network changed")
            }

            override fun onLost(network: Network) {
                synchronized(networkLock) {
                    if (defaultNetwork == network) defaultNetwork = null
                }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(defaultCallback) }
            .onSuccess { defaultNetworkCallback = defaultCallback }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback
        val defaultCallback = defaultNetworkCallback
        networkCallback = null
        defaultNetworkCallback = null
        if (callback == null && defaultCallback == null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        callback?.let { runCatching { cm?.unregisterNetworkCallback(it) } }
        defaultCallback?.let { runCatching { cm?.unregisterNetworkCallback(it) } }
        synchronized(networkLock) {
            underlyingNetworks.clear()
            networkBaselineReady = false
            networkLost = false
            defaultNetwork = null
        }
    }

    /** Pushes the tracked underlying set to the system. Empty array =
     *  no underlying network (system shows no connectivity through the
     *  VPN instead of pretending the dead path works). */
    private fun applyUnderlyingNetworks() {
        if (tunFd == null) return
        val networks = synchronized(networkLock) { underlyingNetworks.toTypedArray() }
        runCatching { setUnderlyingNetworks(networks) }
    }

    private fun isVpnNetwork(cm: ConnectivityManager, network: Network): Boolean {
        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }

    private fun cancelReconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
    }

    /** Exponential backoff with jitter: 1s, 2s, 4s ... capped at 30s,
     *  plus up to +33% random jitter so many clients / flapping networks
     *  do not retry in lockstep. */
    private fun reconnectBackoffMs(attempt: Int): Long {
        val base = minOf(
            RECONNECT_MAX_BACKOFF_MS,
            RECONNECT_BASE_BACKOFF_MS shl attempt.coerceIn(0, 5),
        )
        val jitter = (base / 3).let { if (it > 0) SecureRandom().nextInt(it.toInt()).toLong() else 0L }
        return base + jitter
    }

    /**
     * Serialized restart with the last explicit config, after backoff.
     * External triggers (network callbacks) only fire from CONNECTED and
     * never while paused; [force] is for internal retries already in
     * RECONNECTING (failed reconnect, core crash). One pending reconnect
     * at a time; explicit user actions cancel it and reset the attempt.
     */
    private fun scheduleReconnect(reason: String, force: Boolean = false) {
        if (!wantConnected || VpnState.paused.value) return
        if (!force && VpnState.state.value != ConnState.CONNECTED) return
        if (reconnectJob?.isActive == true) return
        val configJson = lastConfigJson ?: return
        val attempt = reconnectAttempt++
        val delayMs = reconnectBackoffMs(attempt)
        val gen = stateMachine.nextGeneration()
        VpnState.generation.value = gen
        VpnState.addDiagnostic(
            "reconnect",
            "$reason; attempt ${attempt + 1}/$MAX_RECONNECT_ATTEMPTS in ${delayMs}ms",
        )
        val name = lastConfigName
        val id = lastConfigId
        reconnectJob = scope.launch {
            delay(delayMs)
            stateMachine.serialized {
                // User stopped/paused (or a newer start arrived) meanwhile.
                if (!wantConnected || VpnState.paused.value ||
                    !stateMachine.isCurrent(gen)
                ) {
                    return@serialized
                }
                startForegroundSafe(name)
                startTunnelLocked(gen, configJson, name, id, isReconnect = true,
                    proxyOnly = lastProxyOnly)
            }
        }
    }

    override fun onRevoke() {
        wantConnected = false
        cancelReconnect()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        VpnState.addDiagnostic("revoke", "VPN permission revoked by system/user")
        // Serialized with start/stop: cleanup can never race a start
        // that is still building the tunnel (orphan fd/controller).
        stateMachine.invalidate()
        val startId = latestStartId
        scope.launch {
            stateMachine.serialized {
                cleanupTunnel()
                resetVpnState()
                VpnState.state.value = ConnState.DISCONNECTED
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        wantConnected = false
        cancelReconnect()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stateMachine.invalidate()
        // Serialized cleanup (flushes pending usage) so it cannot race
        // an in-flight start; the scope outlives onDestroy.
        // Independent scope: cleanup must not depend on the scope cancelled below.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            stateMachine.serialized {
                cleanupTunnel()
                if (VpnState.state.value != ConnState.ERROR) {
                    resetVpnState()
                    VpnState.state.value = ConnState.DISCONNECTED
                }
            }
        }
        if (VpnState.state.value == ConnState.ERROR) {
            // Keep the error visible in the UI after the service is gone.
            VpnState.speedDown.value = 0
            VpnState.speedUp.value = 0
            VpnState.trafficSource.value = "none"
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafe(name: String) {
        lastNotificationKey = null
        val notif = buildNotification(name)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else startForeground(NOTIF_ID, notif)
    }

    /**
     * Refreshes the foreground notification with live speeds, but only
     * when the visible text actually changed (the stats tick calls this
     * every second screen-on / 5s screen-off; identical updates would
     * waste battery and flicker). No-op once disconnected.
     */
    private fun updateNotification(force: Boolean = false) {
        if (!wantConnected) return
        val key = notificationKey()
        if (!force && key == lastNotificationKey) return
        lastNotificationKey = key
        val nm = getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            nm.notify(NOTIF_ID, buildNotification(VpnState.activeConfigName.value ?: lastConfigName))
        }
    }

    private fun notificationKey(): String = listOf(
        VpnState.state.value.name,
        VpnState.paused.value.toString(),
        lastProxyOnly.toString(),
        VpnState.socksPort.value.toString(),
        VpnState.activeConfigName.value ?: lastConfigName,
        formatSpeed(VpnState.speedDown.value),
        formatSpeed(VpnState.speedUp.value),
        formatBytes(VpnState.sessionRx.value),
        formatBytes(VpnState.sessionTx.value),
    ).joinToString("|")

    private fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1_024L -> "$bytes B"
        bytes < 1_024L * 1_024L ->
            String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
        bytes < 1_024L * 1_024L * 1_024L ->
            String.format(Locale.US, "%.2f MB", bytes / (1_024.0 * 1_024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1_024.0 * 1_024.0 * 1_024.0))
    }

    /** fa/en notification strings following the app language setting. */
    private fun notifStrings(): Map<String, String> {
        val lang = runCatching { Store.loadSettings(this).language }.getOrDefault("system")
        val fa = lang == "fa" ||
            (lang == "system" && Locale.getDefault().language == "fa")
        return if (fa) mapOf(
            "connected" to "متصل", "paused" to "مکث موقت",
            "connecting" to "در حال اتصال…", "reconnecting" to "اتصال مجدد…",
            "bypass" to "ترافیک بدون VPN عبور می‌کند",
            "proxyPaused" to "پروکسی متوقف است؛ چیزی پروکسی نمی‌شود",
            "pause" to "مکث", "resume" to "ادامه",
            "switch" to "تعویض سرور", "disconnect" to "قطع اتصال",
            "session" to "این نشست",
        ) else mapOf(
            "connected" to "Connected", "paused" to "Paused",
            "connecting" to "Connecting…", "reconnecting" to "Reconnecting…",
            "bypass" to "Traffic bypasses the VPN",
            "proxyPaused" to "Proxy paused; nothing is proxied",
            "pause" to "Pause", "resume" to "Resume",
            "switch" to "Switch server", "disconnect" to "Disconnect",
            "session" to "Session",
        )
    }

    private fun buildNotification(name: String): Notification {
        val channelId = "pronet_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(channelId, "ProNet VPN", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val t = notifStrings()
        val paused = VpnState.paused.value
        val state = VpnState.state.value
        val down = formatSpeed(VpnState.speedDown.value)
        val up = formatSpeed(VpnState.speedUp.value)
        val status = when {
            paused -> t["paused"]
            state == ConnState.CONNECTED -> t["connected"]
            state == ConnState.RECONNECTING -> t["reconnecting"]
            else -> t["connecting"]
        }
        val line = when {
            paused && lastProxyOnly -> "${t["proxyPaused"]} • $name"
            paused -> "${t["bypass"]} • $name"
            lastProxyOnly && VpnState.socksPort.value > 0 ->
                "SOCKS 127.0.0.1:${VpnState.socksPort.value} • ↓ $down   ↑ $up"
            else -> "↓ $down   ↑ $up"
        }
        val bigText = buildString {
            append(name)
            if (paused) {
                append("\n").append(if (lastProxyOnly) t["proxyPaused"] else t["bypass"])
            } else {
                if (lastProxyOnly && VpnState.socksPort.value > 0) {
                    append("\nSOCKS 127.0.0.1:").append(VpnState.socksPort.value)
                }
                append("\n↓ ").append(down).append("   ↑ ").append(up)
                append("\n").append(t["session"]).append(": ↓ ")
                    .append(formatBytes(VpnState.sessionRx.value))
                    .append("   ↑ ").append(formatBytes(VpnState.sessionTx.value))
            }
        }
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseResumeIntent = PendingIntent.getService(
            this, 3,
            Intent(this, ProNetVpnService::class.java)
                .setAction(if (paused) ACTION_RESUME else ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val switchIntent = PendingIntent.getService(
            this, 2,
            Intent(this, ProNetVpnService::class.java).setAction(ACTION_SWITCH_NEXT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ProNetVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (largeIconBitmap == null) {
            largeIconBitmap = runCatching {
                BitmapFactory.decodeResource(resources, R.drawable.pronet_logo)
            }.getOrNull()
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("ProNet • $status")
            .setContentText(line)
            .setSubText(name)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .apply { largeIconBitmap?.let { setLargeIcon(it) } }
            .setColor(0xFF1E9BFF.toInt())
            .setContentIntent(openIntent)
            .addAction(
                if (paused) android.R.drawable.ic_media_play
                else android.R.drawable.ic_media_pause,
                if (paused) t["resume"] else t["pause"],
                pauseResumeIntent,
            )
            .addAction(android.R.drawable.ic_menu_rotate, t["switch"], switchIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, t["disconnect"], stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                val since = VpnState.connectedSince.value
                if (!paused && state == ConnState.CONNECTED && since > 0L) {
                    setWhen(since)
                    setShowWhen(true)
                    setUsesChronometer(true)
                } else {
                    setShowWhen(false)
                    setUsesChronometer(false)
                }
            }
            .build()
    }

    companion object {
        const val ACTION_START = "com.pronet.android.START"
        /** Proxy-only start: Xray core + loopback SOCKS/HTTP, no TUN and
         *  no VPN permission. Same extras as ACTION_START. */
        const val ACTION_PROXY_START = "com.pronet.android.PROXY_START"
        const val ACTION_STOP = "com.pronet.android.STOP"
        const val ACTION_SWITCH_NEXT = "com.pronet.android.SWITCH_NEXT"
        /** Pause: tunnel/service stay up, traffic bypasses (see VpnState.paused). */
        const val ACTION_PAUSE = "com.pronet.android.PAUSE"
        /** Resume from pause: rebuilds the routed tunnel. */
        const val ACTION_RESUME = "com.pronet.android.RESUME"
        const val EXTRA_CONFIG = "config"
        const val EXTRA_NAME = "name"
        const val EXTRA_ID = "id"
        /** Caller-generated attempt id; see VpnState.requestId. */
        const val EXTRA_REQUEST_ID = "requestId"
        /** Original stored link; lets the service restore chained
         *  outbounds and per-config fields the built config may lack. */
        const val EXTRA_LINK = "link"
        private const val NOTIF_ID = 1001
        private const val START_TIMEOUT_MS = 15_000L
        private const val RUNNING_POLL_MS = 3_000L
        private const val BASELINE_GRACE_MS = 5_000L
        private const val MAX_CORE_ATTEMPTS = 3
        private const val PROBE_TIMEOUT_MS = 6_000L
        private const val PROBE_CONNECT_TIMEOUT_MS = 3_000
        private const val MAX_RECONNECT_ATTEMPTS = 5
        private const val RECONNECT_BASE_BACKOFF_MS = 1_000L
        private const val RECONNECT_MAX_BACKOFF_MS = 30_000L
    }
}
