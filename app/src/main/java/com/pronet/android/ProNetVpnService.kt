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
import org.json.JSONArray
import org.json.JSONObject
import java.net.NetworkInterface
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.concurrent.TimeoutException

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
        when (intent?.action) {
            ACTION_SWITCH_NEXT -> {
                // Notification "Switch server": next best known config,
                // no ping sweep, same serialized start path as connect.
                val settings = Store.loadSettings(this)
                val configs = Store.loadConfigs(this)
                val next = ConnectCandidates.select(
                    configs, null, null, settings.smartFast,
                    wireguardOnly = settings.protocol == "wireguard",
                ).firstOrNull { it.id != lastConfigId }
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
                val gen = stateMachine.nextGeneration()
                VpnState.generation.value = gen
                VpnState.requestId.value = stateMachine.adoptRequestId(null)
                startForegroundSafe(next.name)
                VpnState.state.value = ConnState.CONNECTING
                scope.launch {
                    stateMachine.serialized {
                        if (!stateMachine.isCurrent(gen)) return@serialized
                        startTunnelLocked(gen, json, next.name, next.id, isReconnect = false)
                    }
                }
                return START_STICKY
            }
            ACTION_STOP -> {
                wantConnected = false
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
                val name = intent.getStringExtra(EXTRA_NAME) ?: "ProNet"
                val id = intent.getStringExtra(EXTRA_ID)
                lastConfigJson = configJson
                lastConfigLink = intent.getStringExtra(EXTRA_LINK)
                lastConfigName = name
                lastConfigId = id
                wantConnected = true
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
                VpnState.addDiagnostic("stage1-permission", "vpn permission granted, attempt ${requestId.take(8)}")
                // Foreground immediately: startForegroundService has a deadline.
                VpnState.addDiagnostic("stage2-foreground", "starting foreground service")
                startForegroundSafe(name)
                VpnState.addDiagnostic("stage3-notification", "notification shown")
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
            // Per-config DNS/MTU carried by the link win over global settings.
            val mtu = (lastConfigLink?.let { ConfigParser.mtuOf(it) }
                ?: settings.mtu).coerceIn(576, 9000)
            val perConfigDns = lastConfigLink?.let { ConfigParser.dnsOf(it) }
                .orEmpty()
            val dnsServers = perConfigDns.ifEmpty { settings.dnsServers() }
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
            val fd = builder.establish()
                ?: throw IllegalStateException("VPN permission was not granted")
            synchronized(resourceLock) { tunFd = fd }
            if (!stateMachine.isCurrent(gen)) { cleanupTunnel(); return }
            VpnState.addDiagnostic("tun", "established mtu=$mtu dns=${dnsServers.joinToString()}")

            stage = "parser"
            VpnState.addDiagnostic("stage5-config", "validating xray json")
            val prepared = prepareConfig(configJson, settings, mtu, dnsServers)
            VpnState.addDiagnostic("stage6-core-prep", "config prepared ${prepared.outboundSummary}")
            stage = "core"
            VpnState.addDiagnostic("stage7-initCoreEnv", "initializing core env")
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
            // Watchdog: a hung startLoop must not hold the connection
            // mutex (and the user's stop tap) hostage forever.
            try {
                VpnState.addDiagnostic("stage9-startLoop", "starting core loop")
                Watchdog.runBlockingWithTimeout(START_TIMEOUT_MS, "core-start") {
                    ctrl.startLoop(prepared.json, fd.fd)
                }
            } catch (e: TimeoutException) {
                stage = "timeout"
                runCatching { ctrl.stopLoop() }
                throw IllegalStateException(
                    "Core start timed out after ${START_TIMEOUT_MS / 1000}s", e)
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

            VpnState.socksPort.value = prepared.socksPort
            VpnState.socksUser.value = prepared.socksUser
            VpnState.socksPass.value = prepared.socksPass
            VpnState.activeConfigName.value = name
            VpnState.activeConfigId.value = id
            if (!isReconnect || VpnState.connectedSince.value == 0L) {
                VpnState.connectedSince.value = System.currentTimeMillis()
                VpnState.sessionRx.value = 0
                VpnState.sessionTx.value = 0
            }
            // On reconnect session totals keep accumulating across the restart.
            VpnState.trafficSource.value = "xray"
            VpnState.addDiagnostic("stage11-traffic", "core running, socks 127.0.0.1:${prepared.socksPort}")
            VpnState.state.value = ConnState.CONNECTED
            VpnState.addDiagnostic("stage12-connected", "CONNECTED")
            VpnState.addDiagnostic(
                "connected",
                "'$name' via ${prepared.outboundSummary}; socks 127.0.0.1:${prepared.socksPort}",
            )
            if (!isReconnect) {
                Store.setLastConnectedAt(this, System.currentTimeMillis())
                Store.addSession(this, name, System.currentTimeMillis())
                id?.let { Store.recordHealth(this, it, success = true) }
            }
            registerNetworkCallback()
            startStats(gen)
        } catch (e: Throwable) {
            CrashLog.record(this, "startTunnel:$stage", e)
            runCatching { cleanupTunnel() }
            if (!stateMachine.isCurrent(gen)) return // superseded; newer op owns state
            val classified = classifyStage(stage, e)
            VpnState.addDiagnostic(classified, "connect failed: ${e.message ?: e.javaClass.simpleName}")
            VpnState.errorMessage.value = e.message ?: "Connection failed"
            VpnState.errorStage.value = classified
            id?.let { Store.recordHealth(this, it, success = false, errorStage = classified) }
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
        val socksUser: String,
        val socksPass: String,
        val outboundSummary: String,
    )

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
        for (i in 0 until inbounds.length()) {
            val inbound = inbounds.optJSONObject(i) ?: continue
            when (inbound.optString("protocol")) {
                "tun" -> {
                    val tunSettings = inbound.optJSONObject("settings")
                        ?: JSONObject().also { inbound.put("settings", it) }
                    tunSettings.put("mtu", mtu)
                }
                "socks" -> socksInbound = inbound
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
        val socksPort = freeLoopbackPort()
        val socksUser = randomToken(8)
        val socksPass = randomToken(16)
        socksInbound.put("listen", "127.0.0.1")
        socksInbound.put("port", socksPort)
        socksInbound.put("settings", JSONObject().apply {
            put("udp", true)
            put("auth", "password")
            put("accounts", JSONArray().put(JSONObject().apply {
                put("user", socksUser)
                put("pass", socksPass)
            }))
        })

        return PreparedConfig(
            json = root.toString(),
            socksPort = socksPort,
            socksUser = socksUser,
            socksPass = socksPass,
            outboundSummary = outboundSummary(outbounds),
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

    private fun freeLoopbackPort(): Int = runCatching {
        ServerSocket(0).use { it.localPort }
    }.getOrDefault(10808)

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
                if (tick % 5 == 0) {
                    flushPendingUsage()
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
        VpnState.generation.value = gen
        VpnState.addDiagnostic("reconnect", reason)
        val name = lastConfigName
        val id = lastConfigId
        scope.launch {
            stateMachine.serialized {
                // User stopped (or a newer start arrived) while we queued.
                if (!wantConnected || !stateMachine.isCurrent(gen)) return@serialized
                startForegroundSafe(name)
                startTunnelLocked(gen, configJson, name, id, isReconnect = true)
            }
        }
    }

    override fun onRevoke() {
        wantConnected = false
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
        val notif = buildNotification(name)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else startForeground(NOTIF_ID, notif)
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
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("ProNet")
            .setContentText(name)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_rotate, "Switch server", switchIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", stopIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_START = "com.pronet.android.START"
        const val ACTION_STOP = "com.pronet.android.STOP"
        const val ACTION_SWITCH_NEXT = "com.pronet.android.SWITCH_NEXT"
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
        private const val RECONNECT_DEBOUNCE_MS = 3_000L
    }
}
