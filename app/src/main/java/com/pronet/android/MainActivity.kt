package com.pronet.android

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import libv2ray.Libv2ray
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.io.ByteArrayOutputStream
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import android.util.Base64
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent { ProNetApp() }
    }
}

@Composable
fun ProNetApp() {
    val ctx = LocalContext.current
    var settings by remember { mutableStateOf(Store.loadSettings(ctx)) }
    val dark = when (settings.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val lang = when (settings.language) {
        "fa", "en" -> settings.language
        else -> {
            val sys = Locale.getDefault().language
            if (sys == "fa" || sys == "en") sys else "fa"
        }
    }
    CompositionLocalProvider(
        LocalTokens provides tokens(dark),
        LocalLayoutDirection provides if (lang == "fa") LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        ProNetBackground {
            MainScreen(settings, lang) { s ->
                settings = s
                Store.saveSettings(ctx, s)
            }
        }
    }
}

internal fun t(lang: String, key: String) = Strings.t(lang, key)

internal class Actions(
    val onToast: (String) -> Unit,
    val onSheet: (Sheet?) -> Unit,
    val onDialog: (Dlg?) -> Unit,
    val onPreviewImport: (String, String, String) -> Unit,
    val onConfirmImport: (ImportReport, String, String, SubscriptionGroup?) -> Unit,
    val onFetchSub: (SubscriptionGroup) -> Unit,
    val onAddSubscription: (SubscriptionGroup) -> Unit,
    val onRestore: (String, Boolean, String?) -> Unit,
    val onExportBackup: (String?) -> Unit,
    val onCheckUpdate: () -> Unit,
    val onPingOne: (ServerConfig) -> Unit,
    val onPingAll: () -> Unit,
    val onPersist: () -> Unit,
    val onSelect: (String?) -> Unit,
    val onUpdateSettings: (Settings.() -> Unit) -> Unit,
    val onFileImport: () -> Unit,
    val onFileExport: (String) -> Unit,
    val onGoServers: () -> Unit,
)

internal sealed class Sheet {
    data object Add : Sheet()
    data object More : Sheet()
    data class ConfigMenu(val cfg: ServerConfig) : Sheet()
    data class Select(
        val title: String,
        val options: List<Pair<String, String>>,
        val current: String,
        val onPick: (String) -> Unit,
    ) : Sheet()
    data class Info(val title: String, val body: String) : Sheet()
    data object QrScan : Sheet()
    data class QrShow(val cfg: ServerConfig) : Sheet()
    data object SplitApps : Sheet()
    data object KillSwitch : Sheet()
}

internal sealed class Dlg {
    data class Paste(val proto: String? = null) : Dlg()
    data object Subscription : Dlg()
    data class EditConfig(val cfg: ServerConfig) : Dlg()
    data class Rename(val cfg: ServerConfig) : Dlg()
    data object Dns : Dlg()
    data class Confirm(
        val title: String, val body: String, val actionLabel: String,
        val onConfirm: () -> Unit,
    ) : Dlg()
    data class ImportPreview(
        val report: ImportReport, val groupId: String, val groupName: String,
        val pendingSub: SubscriptionGroup? = null,
    ) : Dlg()
    data class RestoreChoice(val text: String, val summary: String) : Dlg()
    data class RestorePassword(val text: String) : Dlg()
    data object BackupExport : Dlg()
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MainScreen(settings: Settings, lang: String, onSettings: (Settings) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val tk = LocalTokens.current
    val pager = rememberPagerState(initialPage = 1, pageCount = { 3 })

    val configs = remember { mutableStateListOf<ServerConfig>().apply { addAll(Store.loadConfigs(ctx)) } }
    val subscriptions = remember {
        mutableStateListOf<SubscriptionGroup>().apply { addAll(Store.loadSubscriptions(ctx)) }
    }
    var selectedId by remember { mutableStateOf(Store.getSelectedId(ctx)) }
    var usage by remember { mutableStateOf(Store.todayUsageBytes(ctx)) }
    var chip by remember { mutableStateOf("all") }
    var toast by remember { mutableStateOf<Pair<String, (() -> Unit)?>?>(null) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var dialog by remember { mutableStateOf<Dlg?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pingProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pingJob by remember { mutableStateOf<Job?>(null) }
    var connectJob by remember { mutableStateOf<Job?>(null) }
    var updateRelease by remember { mutableStateOf<Updater.Release?>(null) }
    var updateProgress by remember { mutableStateOf<Float?>(null) }
    var updateBusy by remember { mutableStateOf(false) }

    val connState by VpnState.state.collectAsState()
    val activeId by VpnState.activeConfigId.collectAsState()
    val errorMsg by VpnState.errorMessage.collectAsState()
    val errorStage by VpnState.errorStage.collectAsState()
    val trafficSource by VpnState.trafficSource.collectAsState()
    val connectedSince by VpnState.connectedSince.collectAsState()
    val sessionRx by VpnState.sessionRx.collectAsState()
    val sessionTx by VpnState.sessionTx.collectAsState()
    val speedDown by VpnState.speedDown.collectAsState()
    val speedUp by VpnState.speedUp.collectAsState()

    fun showToast(msg: String, undo: (() -> Unit)? = null) { toast = msg to undo }
    fun haptic() {
        if (settings.haptic) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }
    fun persist() { Store.saveConfigs(ctx, configs); Store.saveSubscriptions(ctx, subscriptions) }
    fun updateSettings(block: Settings.() -> Unit) {
        val copy = settings.copy(splitApps = settings.splitApps.toMutableSet())
        copy.block(); onSettings(copy)
    }
    fun groupConfigs(sub: SubscriptionGroup) = configs.filter {
        it.groupId == sub.id || (it.groupId.isEmpty() && sub.id.isNotEmpty() && it.group == sub.name)
    }

    /* ----- subscription fetch ----- */
    class SubFetch(
        val body: String?, val userInfo: String?, val error: String?,
    )

    suspend fun fetchSubBody(sub: SubscriptionGroup): SubFetch = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(sub.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    sub.userAgent.ifBlank { "ProNet/${Updater.currentVersionName(ctx)}" },
                )
                if (sub.headersJson.isNotBlank()) {
                    runCatching {
                        val h = JSONObject(sub.headersJson)
                        h.keys().forEach { k -> setRequestProperty(k, h.optString(k)) }
                    }
                }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext SubFetch(null, null, "${t(lang, "subHttpError")} (HTTP $code)")
            }
            val userInfo = conn.getHeaderField("subscription-userinfo")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 5_000_000) {
                        return@withContext SubFetch(null, null, t(lang, "subTooLarge"))
                    }
                }
            }
            SubFetch(out.toString("UTF-8"), userInfo, null)
        } catch (e: Exception) {
            SubFetch(null, null, e.message ?: t(lang, "subFailed"))
        } finally {
            conn?.disconnect()
        }
    }

    fun applyUserInfo(sub: SubscriptionGroup, userInfo: String?) {
        if (userInfo.isNullOrBlank()) return
        var up = 0L; var down = 0L
        userInfo.split(';').forEach { part ->
            val kv = part.trim().split('=', limit = 2)
            if (kv.size != 2) return@forEach
            val v = kv[1].trim().toLongOrNull() ?: return@forEach
            when (kv[0].trim().lowercase()) {
                "upload" -> up = v
                "download" -> down = v
                "total" -> sub.trafficTotal = v
                "expire" -> sub.expiresAt = if (v in 1..9_999_999_999L) v * 1000 else v
            }
        }
        if (up > 0 || down > 0) sub.trafficUsed = up + down
    }

    /** Fetch + preview for a brand-new subscription group. */
    suspend fun fetchForPreview(sub: SubscriptionGroup) {
        val fetched = fetchSubBody(sub)
        if (fetched.body == null) {
            showToast(fetched.error ?: t(lang, "subFailed")); return
        }
        applyUserInfo(sub, fetched.userInfo)
        val report = ImportEngine.parse(fetched.body, configs.map { it.link }.toSet())
        dialog = Dlg.ImportPreview(report, sub.id, sub.name, pendingSub = sub)
    }

    /* ----- import (preview first, never silent) ----- */
    fun previewImport(input: String, groupId: String = "", groupName: String = "") {
        val trimmed = input.trim()
        // Subscription URL auto-detect in pasted text.
        val asUrl = runCatching { URL(trimmed) }.getOrNull()
        val looksLikeSubscription = asUrl != null &&
            (asUrl.protocol == "http" || asUrl.protocol == "https") &&
            !trimmed.contains('\n') &&
            ((asUrl.path.isNotBlank() && asUrl.path != "/") || asUrl.query != null)
        if (groupId.isEmpty() && looksLikeSubscription) {
            showToast(t(lang, "subDetected"))
            val sub = SubscriptionGroup(name = hostLabel(trimmed), url = trimmed)
            scope.launch { fetchForPreview(sub) }
            return
        }
        val report = ImportEngine.parse(input, configs.map { it.link }.toSet())
        dialog = Dlg.ImportPreview(report, groupId, groupName)
    }

    fun confirmImport(
        report: ImportReport, groupId: String, groupName: String,
        pendingSub: SubscriptionGroup?,
    ) {
        if (pendingSub != null && subscriptions.none { it.id == pendingSub.id }) {
            subscriptions.add(pendingSub)
        }
        var added = 0
        report.candidates.forEach { c ->
            if (configs.any { it.link == c.link }) return@forEach
            configs.add(
                ServerConfig(
                    name = c.name.ifBlank { ConfigParser.nameOf(c.link, "Server ${configs.size + 1}") },
                    link = c.link, protocol = c.protocol,
                    group = groupName, groupId = groupId,
                )
            )
            added++
        }
        persist()
        showToast(importResultToast(lang, added, report.invalid, report.duplicates))
    }

    /** Refresh an existing group in place, matched by groupId (not name). */
    suspend fun fetchSubscription(sub: SubscriptionGroup): String {
        val fetched = fetchSubBody(sub)
        val body = fetched.body ?: return fetched.error ?: t(lang, "subFailed")
        applyUserInfo(sub, fetched.userInfo)
        val existing = groupConfigs(sub)
        val report = ImportEngine.parse(body, emptySet())
        if (report.candidates.isEmpty()) {
            persist()
            return if (report.invalid > 0) t(lang, "subKeptOld") else t(lang, "subFailed")
        }
        // Partial safety: a shorter, partly-invalid list never silently
        // replaces the servers the user already has.
        if (report.candidates.size < existing.size && report.invalid > 0) {
            persist()
            return t(lang, "subKeptOld")
        }
        val favLinks = existing.filter { it.favorite }.map { it.link }.toSet()
        val pingByLink = existing.associate { it.link to it.pingMs }
        val testByLink = existing.associate { it.link to it.lastTestAt }
        configs.removeAll { it in existing }
        var added = 0
        report.candidates.forEach { c ->
            configs.add(
                ServerConfig(
                    name = c.name.ifBlank { sub.name },
                    link = c.link, protocol = c.protocol,
                    group = sub.name, groupId = sub.id,
                    favorite = c.link in favLinks,
                    pingMs = pingByLink[c.link],
                    lastTestAt = testByLink[c.link] ?: 0L,
                )
            )
            added++
        }
        sub.lastUpdateAt = System.currentTimeMillis()
        persist()
        return importResultToast(lang, added, report.invalid, report.duplicates)
    }

    /* ----- ping ----- */
    suspend fun pingOne(cfg: ServerConfig): Long? {
        val outbound = ConfigParser.toOutbound(cfg.link)
        val ms = if (outbound == null) null else withContext(Dispatchers.IO) {
            runCatching {
                Libv2ray.measureOutboundDelay(
                    XrayConfig.probeConfig(outbound),
                    "https://www.gstatic.com/generate_204",
                )
            }.getOrNull()?.takeIf { it > 0 }
        }
        val idx = configs.indexOfFirst { it.id == cfg.id }
        if (idx >= 0) configs[idx] = configs[idx].copy(
            pingMs = ms, lastTestAt = System.currentTimeMillis()
        )
        return ms
    }

    fun pingAll() {
        if (busy) return
        val now = System.currentTimeMillis()
        // A failed (or fresh) test may be retried after 60 s, not 10 min.
        val targets = configs.filter { now - it.lastTestAt >= 60_000 }
        val skipped = configs.size - targets.size
        if (targets.isEmpty()) {
            showToast("${t(lang, "testDone")} · ${Strings.num(lang, skipped)} ${t(lang, "skippedRecent")}")
            return
        }
        busy = true
        pingProgress = 0 to targets.size
        pingJob = scope.launch {
            try {
                val sem = Semaphore(8)
                var done = 0
                coroutineScope {
                    targets.map { cfg ->
                        async {
                            sem.withPermit {
                                ensureActive()
                                pingOne(cfg)
                                done++
                                pingProgress = done to targets.size
                            }
                        }
                    }.awaitAll()
                }
                persist()
                showToast(
                    t(lang, "testDone") +
                        if (skipped > 0) " · ${Strings.num(lang, skipped)} ${t(lang, "skippedRecent")}" else ""
                )
            } catch (e: CancellationException) {
                persist()
                showToast(t(lang, "cancelled"))
            } finally {
                busy = false
                pingProgress = null
                pingJob = null
            }
        }
    }

    /* ----- connect / failover ----- */
    fun candidates(): List<ServerConfig> {
        var list = configs.filter { it.link.isNotBlank() }
        if (settings.protocol == "wireguard") list = list.filter { it.protocol == "WireGuard" }
        val selected = list.firstOrNull { it.id == selectedId }
        val sorted = list.sortedBy { it.pingMs ?: Long.MAX_VALUE }
        return when {
            settings.smartFast -> sorted
            selected != null -> listOf(selected) + sorted.filter { it.id != selected.id }
            else -> sorted
        }
    }

    fun stopService() {
        ctx.startService(Intent(ctx, ProNetVpnService::class.java).apply {
            action = ProNetVpnService.ACTION_STOP
        })
    }

    suspend fun attemptConnect(cfg: ServerConfig): Boolean {
        val outbound = ConfigParser.toOutbound(cfg.link) ?: return false
        val json = XrayConfig.build(
            outbound, settings.customDns,
            ipv6 = settings.ipVersion != "ipv4",
            sniffing = settings.sniffing, mux = settings.mux, fragment = settings.fragment,
            bypassLan = settings.routingMode == "bypassLan",
        )
        val intent = Intent(ctx, ProNetVpnService::class.java).apply {
            action = ProNetVpnService.ACTION_START
            putExtra(ProNetVpnService.EXTRA_CONFIG, json)
            putExtra(ProNetVpnService.EXTRA_NAME, cfg.name)
            putExtra(ProNetVpnService.EXTRA_ID, cfg.id)
        }
        ContextCompat.startForegroundService(ctx, intent)
        val result = withTimeoutOrNull(20_000) {
            VpnState.state.first { it == ConnState.CONNECTED || it == ConnState.ERROR }
        }
        if (result == null) {
            // Timeout cancels the attempt instead of leaving it hanging.
            stopService()
            return false
        }
        if (result != ConnState.CONNECTED) return false
        // Real-traffic probe: the core must actually carry a request.
        // Exit-IP is best effort only (app traffic bypasses the tunnel),
        // so a probe failure is decided by the outbound delay check.
        val probe = pingOne(cfg)
        if (probe == null) return false
        val idx = configs.indexOfFirst { it.id == cfg.id }
        if (idx >= 0) configs[idx] = configs[idx].copy(lastUsedAt = System.currentTimeMillis())
        persist()
        return true
    }

    fun connect() {
        if (connectJob?.isActive == true) return
        if (candidates().isEmpty()) {
            scope.launch { pager.animateScrollToPage(0) }
            showToast(t(lang, "emptyMineTitle"))
            return
        }
        if (Store.todayUsageBytes(ctx) >= Store.FREE_DAILY_LIMIT_BYTES) {
            showToast(t(lang, "capReached"))
            return
        }
        connectJob = scope.launch {
            try {
                if (settings.smartFast && candidates().size > 1) {
                    val now = System.currentTimeMillis()
                    val stale = candidates().filter {
                        val age = now - it.lastTestAt
                        (it.pingMs == null && age > 60_000) || age > 10 * 60_000
                    }
                    if (stale.isNotEmpty()) {
                        VpnState.state.value = ConnState.CONNECTING
                        val sem = Semaphore(8)
                        coroutineScope {
                            stale.map { cfg -> async { sem.withPermit { pingOne(cfg) } } }.awaitAll()
                        }
                        persist()
                    }
                }
                var connected = false
                val list = candidates()
                for ((i, cfg) in list.withIndex()) {
                    ensureActive()
                    if (attemptConnect(cfg)) { connected = true; break }
                    if (!settings.failover || i == list.lastIndex) break
                    VpnState.state.value = ConnState.RECONNECTING
                    stopService()
                    delay(700)
                }
                if (connected) haptic()
                else if (VpnState.state.value == ConnState.RECONNECTING) {
                    VpnState.state.value = ConnState.ERROR
                }
            } catch (e: CancellationException) {
                stopService()
                throw e
            } finally {
                connectJob = null
            }
        }
    }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { if (it.resultCode == android.app.Activity.RESULT_OK) connect() }

    fun toggleConnection() {
        haptic()
        when (connState) {
            // Taps during CONNECTING / RECONNECTING cancel; during
            // DISCONNECTING they are ignored (no concurrent attempts).
            ConnState.CONNECTING, ConnState.RECONNECTING -> {
                connectJob?.cancel()
                stopService()
                showToast(t(lang, "cancelled"))
            }
            ConnState.DISCONNECTING -> Unit
            ConnState.CONNECTED -> stopService()
            else -> {
                if (connectJob?.isActive == true) return
                val prepare = VpnService.prepare(ctx)
                if (prepare != null) vpnPermission.launch(prepare) else connect()
            }
        }
    }

    /* ----- update check ----- */
    fun checkUpdate(manual: Boolean) {
        if (updateBusy) return
        updateBusy = true
        scope.launch {
            try {
                val release = Updater.check(ctx)
                Store.prefs(ctx).edit()
                    .putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                if (release != null) updateRelease = release
                else if (manual) showToast(t(lang, "upToDate"))
            } catch (e: Exception) {
                if (manual) showToast("${t(lang, "updateFailed")}: ${e.message}")
            } finally {
                updateBusy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        // Backfill groupId for configs saved before groups had ids.
        var migrated = false
        configs.forEachIndexed { i, c ->
            if (c.groupId.isEmpty() && c.group.isNotEmpty()) {
                subscriptions.firstOrNull { it.name == c.group }?.let { sub ->
                    configs[i] = c.copy(groupId = sub.id); migrated = true
                }
            }
        }
        if (migrated) persist()
        // Auto-update only groups whose interval has actually elapsed.
        subscriptions.filter {
            System.currentTimeMillis() - it.lastUpdateAt >
                settings.updateIntervalHours.coerceAtLeast(1) * 3_600_000L
        }.forEach { fetchSubscription(it) }
        // Auto update-check at most once per 24 h.
        val lastCheck = Store.prefs(ctx).getLong("lastUpdateCheck", 0L)
        if (System.currentTimeMillis() - lastCheck > 24 * 3_600_000L) checkUpdate(manual = false)
        if (settings.autoConnect && configs.isNotEmpty() &&
            VpnState.state.value == ConnState.DISCONNECTED &&
            VpnService.prepare(ctx) == null
        ) connect()
    }
    LaunchedEffect(Unit) {
        while (true) {
            usage = Store.todayUsageBytes(ctx)
            delay(2_000)
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) { delay(3_600); toast = null }
    }

    /* ----- files: import / backup / restore ----- */
    fun handleImportedText(text: String) {
        if (text.length > 5_000_000) {
            showToast(t(lang, "subTooLarge")); return
        }
        when {
            isEncryptedBackup(text) -> dialog = Dlg.RestorePassword(text)
            isBackup(text) -> dialog = Dlg.RestoreChoice(text, backupSummary(lang, text))
            else -> previewImport(text)
        }
    }

    fun doRestore(text: String, replace: Boolean, password: String?) {
        val plain = if (isEncryptedBackup(text)) {
            if (password.isNullOrEmpty()) {
                dialog = Dlg.RestorePassword(text); return
            }
            decryptBackup(text, password) ?: run {
                showToast(t(lang, "wrongPassword")); return
            }
        } else text
        if (!isBackup(plain)) {
            showToast(t(lang, "invalidBackup")); return
        }
        if (replace) {
            configs.clear(); subscriptions.clear(); selectedId = null
            Store.setSelectedId(ctx, null)
        }
        val ok = restoreBackup(plain, configs, subscriptions)
        persist()
        showToast(if (ok) t(lang, "restored") else t(lang, "invalidBackup"))
    }

    val fileImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > 5_000_000) break
                        }
                        out.toString("UTF-8")
                    }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) showToast(t(lang, "invalidLink"))
            else handleImportedText(text)
        }
    }
    var exportKind by remember { mutableStateOf("backup") }
    var exportPassword by remember { mutableStateOf<String?>(null) }
    val fileExport = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val plain = if (exportKind == "settings") settingsJson(settings)
            else backupJson(configs, subscriptions, settings)
            val content = exportPassword?.takeIf { it.isNotEmpty() }
                ?.let { encryptBackup(plain, it) } ?: plain
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                true
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                showToast(if (ok) t(lang, "exported") else t(lang, "copyFailed"))
            }
        }
    }

    val actions = Actions(
        onToast = { showToast(it) },
        onSheet = { sheet = it },
        onDialog = { dialog = it },
        onPreviewImport = { input, gid, gname -> previewImport(input, gid, gname) },
        onConfirmImport = { report, gid, gname, pending ->
            confirmImport(report, gid, gname, pending)
        },
        onFetchSub = { sub -> scope.launch { showToast(fetchSubscription(sub)) } },
        onAddSubscription = { sub ->
            val existing = subscriptions.firstOrNull { it.url == sub.url }
            if (existing != null) {
                scope.launch { showToast(fetchSubscription(existing)) }
            } else {
                scope.launch { fetchForPreview(sub) }
            }
        },
        onRestore = { text, replace, password -> doRestore(text, replace, password) },
        onExportBackup = { password ->
            exportKind = "backup"; exportPassword = password
            fileExport.launch("pronet-backup.json")
        },
        onCheckUpdate = { checkUpdate(manual = true) },
        onPingOne = { cfg -> scope.launch { pingOne(cfg); persist() } },
        onPingAll = { pingAll() },
        onPersist = { persist() },
        onSelect = { id -> selectedId = id; Store.setSelectedId(ctx, id) },
        onUpdateSettings = { updateSettings(it) },
        onFileImport = { fileImport.launch(arrayOf("*/*")) },
        onFileExport = { kind ->
            exportKind = kind; exportPassword = null
            fileExport.launch(
                if (kind == "settings") "pronet-settings.json" else "pronet-backup.json"
            )
        },
        onGoServers = { scope.launch { pager.animateScrollToPage(0) } },
    )

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 14.dp)) {
        HeaderBubble(lang)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
                CompositionLocalProvider(
                    LocalLayoutDirection provides
                        if (lang == "fa") LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    when (page) {
                        0 -> ServersScreen(
                            lang, configs, subscriptions, selectedId, chip,
                            onChip = { chip = it }, actions,
                        )
                        1 -> HomeScreen(
                            lang, connState, errorMsg, errorStage, trafficSource, connectedSince,
                            current = configs.firstOrNull { it.id == (activeId ?: selectedId) }
                                ?: candidates().firstOrNull(),
                            usage = usage, session = sessionRx + sessionTx,
                            speedDown = speedDown, speedUp = speedUp,
                            onToggle = { toggleConnection() },
                            onServerCard = { scope.launch { pager.animateScrollToPage(0) } },
                        )
                        else -> SettingsScreen(lang, settings, subscriptions, actions)
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().navigationBarsPadding()) {
        TabBar(
            lang = lang,
            page = pager.currentPage,
            onSelect = { scope.launch { pager.animateScrollToPage(it) } },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        )
        toast?.let { (msg, undo) ->
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp)
                    .liquidGlass(RoundedCornerShape(999.dp), surface = tk.sheetBg)
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(msg, color = tk.label, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                if (undo != null) Text(
                    t(lang, "undo"), color = tk.accent, fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clickable { undo(); toast = null },
                )
            }
        }
    }

    pingProgress?.let { (done, total) ->
        Box(Modifier.fillMaxSize().navigationBarsPadding()) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp)
                    .solidCard(RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "${t(lang, "pingProgress")} ${Strings.num(lang, done)}/${Strings.num(lang, total)}",
                    color = tk.label, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    t(lang, "cancel"), color = tk.red, fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clickable { pingJob?.cancel() },
                )
            }
        }
    }

    updateRelease?.let { release ->
        Dialog(onDismissRequest = { if (updateProgress == null) updateRelease = null }) {
            Column(
                Modifier.fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(30.dp), surface = tk.sheetBg)
                    .padding(22.dp),
            ) {
                DialogTitle(t(lang, "updateAvailable"))
                DialogText(
                    "${t(lang, "currentVersion")}: ${Updater.currentVersionName(ctx)}" +
                        " (${Updater.currentVersionCode(ctx)})\n" +
                        "ProNet ${release.versionName}" +
                        if (release.versionCode > 0) " (${release.versionCode})" else ""
                )
                if (release.notes.isNotBlank()) {
                    Text(
                        release.notes.take(600), color = tk.label2, fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.height(120.dp).verticalScroll(rememberScrollState()),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                updateProgress?.let { prog ->
                    Text(
                        if (prog < 0f) t(lang, "downloading")
                        else "${t(lang, "downloading")} ${Strings.num(lang, (prog * 100).roundToInt())}%",
                        color = tk.label, fontSize = 14.5.sp, fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp))
                            .background(tk.usageTrack)
                    ) {
                        Box(
                            Modifier.fillMaxWidth(if (prog < 0f) 0.15f else prog.coerceIn(0f, 1f))
                                .height(7.dp).clip(RoundedCornerShape(99.dp))
                                .background(tk.accent)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }
                if (updateProgress == null) {
                    SaveButton(t(lang, "downloadUpdate")) {
                        if (!Updater.canInstall(ctx)) {
                            Updater.requestInstallPermission(ctx)
                            showToast(t(lang, "allowInstall"))
                        } else {
                            updateProgress = -1f
                            scope.launch {
                                try {
                                    val apk = Updater.download(ctx, release) { f ->
                                        updateProgress = f
                                    }
                                    updateProgress = null
                                    updateRelease = null
                                    Updater.install(ctx, apk)
                                } catch (e: Exception) {
                                    updateProgress = null
                                    showToast("${t(lang, "updateFailed")}: ${e.message}")
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
                            .background(tk.fieldBg).clickable { updateRelease = null }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(t(lang, "cancel"), color = tk.label, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    sheet?.let { s -> SheetHost(s, lang, settings, configs, subscriptions, actions) { sheet = null } }
    dialog?.let { d -> DialogHost(d, lang, settings, configs, actions) { dialog = null } }
}

internal fun addedToast(lang: String, n: Int): String = when {
    n == 1 -> t(lang, "addedOne")
    lang == "fa" -> "${Strings.faNum(n)} کانفیگ اضافه شد"
    else -> "$n configs added"
}

internal fun importResultToast(lang: String, added: Int, invalid: Int, duplicates: Int): String {
    val parts = mutableListOf(addedToast(lang, added))
    if (invalid > 0) parts += "${Strings.num(lang, invalid)} ${t(lang, "invalidCount")}"
    if (duplicates > 0) parts += "${Strings.num(lang, duplicates)} ${t(lang, "duplicateCount")}"
    return parts.joinToString(" · ")
}

@Composable
internal fun HeaderBubble(lang: String) {
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp)
            .liquidGlass(
                RoundedCornerShape(999.dp),
                surface = if (tk.dark) Color(0xFF3E4E74).copy(alpha = 0.42f)
                else Color.White.copy(alpha = 0.36f),
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            Modifier.size(45.dp).clip(RoundedCornerShape(15.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF2F9DF0), Color(0xFF0A63D8), Color(0xFF0AA5C4))
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(27.dp)) {
                val s = size.minDimension / 24f
                val p = parseSvgPath("M7 20V5.2C7 4.5 7.5 4 8.2 4h4.1a4.6 4.6 0 0 1 0 9.2H7", s)
                drawPath(p, Color.White, style = Stroke(2.1f * s, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                drawCircle(Color.White, 2.1f * s, Offset(17.6f * s, 17.4f * s))
                val arc = parseSvgPath("M13.8 20.4a7.4 7.4 0 0 1 6.4-6.2", s)
                drawPath(
                    arc, Color.White.copy(alpha = 0.75f),
                    style = Stroke(2.1f * s, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text("ProNet", color = tk.label, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text("v${Updater.currentVersionName(ctx)}", color = tk.label2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        HeaderButton("Telegram") {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ProNety")))
        }
        HeaderButton("GitHub") {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/MrtinMlr/pronet")))
        }
    }
}

@Composable
private fun HeaderButton(kind: String, onClick: () -> Unit) {
    val tk = LocalTokens.current
    Box(
        Modifier.size(43.dp)
            .liquidGlass(
                CircleShape,
                surface = if (tk.dark) Color(0xFF7896D2).copy(alpha = 0.20f)
                else Color.White.copy(alpha = 0.38f),
                lensHeight = 10.dp, lensAmount = 20.dp,
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (kind == "Telegram") {
            StrokeIcon(
                listOf("M21.9 4.6 18.8 19.3c-.2 1-.8 1.3-1.7.8l-4.7-3.5-2.3 2.2c-.3.3-.5.5-1 .5l.4-4.9 8.9-8c.4-.3-.1-.5-.6-.2L6.8 13 2.1 11.5c-1-.3-1-1 .2-1.5L20.6 3c.9-.3 1.6.2 1.3 1.6Z"),
                tk.label, 21.dp, filled = true,
            )
        } else {
            StrokeIcon(
                listOf("M12 2a10 10 0 0 0-3.2 19.5c.5.1.7-.2.7-.5v-1.7c-2.8.6-3.4-1.3-3.4-1.3-.4-1.2-1.1-1.5-1.1-1.5-.9-.6.1-.6.1-.6 1 .1 1.5 1 1.5 1 .9 1.6 2.4 1.1 3 .9.1-.7.4-1.1.6-1.4-2.2-.2-4.6-1.1-4.6-4.9 0-1.1.4-2 1-2.7-.1-.2-.4-1.2.1-2.6 0 0 .8-.3 2.7 1a9.4 9.4 0 0 1 5 0c1.9-1.3 2.7-1 2.7-1 .5 1.4.2 2.4.1 2.6.6.7 1 1.6 1 2.7 0 3.8-2.4 4.7-4.6 4.9.4.3.7.9.7 1.9V21c0 .3.2.6.7.5A10 10 0 0 0 12 2Z"),
                tk.label, 21.dp, filled = true,
            )
        }
    }
}

/** Floating liquid-glass tab bar: Servers left, Home center, Settings right,
 *  with a hold-drag lens that follows the finger like the design page. */
@Composable
internal fun TabBar(lang: String, page: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val tk = LocalTokens.current
    val scope = rememberCoroutineScope()
    val lensX = remember { Animatable(page.toFloat()) }
    val layoutDir = LocalLayoutDirection.current
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(page) {
        if (!held) lensX.animateTo(page.toFloat(), spring(dampingRatio = 0.72f, stiffness = 320f))
    }
    val tabs = listOf(
        Triple(Icons.servers, t(lang, "servers"), 0),
        Triple(Icons.power, t(lang, "home"), 1),
        Triple(Icons.settings, t(lang, "settings"), 2),
    )
    Box(
        modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .liquidGlass(RoundedCornerShape(999.dp), surface = tk.tabbarBg, lensHeight = 18.dp, lensAmount = 36.dp)
            .padding(7.dp),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val tabW = maxWidth / 3
            val rtl = isRtl()
            Box(
                Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).offset {
                    val x = if (rtl) (2f - lensX.value) else lensX.value
                    IntOffset((x * tabW.toPx()).roundToInt(), 0)
                }
                    .size(width = tabW, height = 52.dp)
                    .scale(if (held) 1.06f else 1f)
                    .liquidGlass(
                        RoundedCornerShape(999.dp),
                        surface = tk.lensBg.copy(alpha = if (held) 0.62f else 0.92f),
                        lensHeight = 12.dp, lensAmount = 24.dp,
                    )
            )
        Row(Modifier.fillMaxWidth()) {
            tabs.forEach { (icon, label, index) ->
                val active = page == index
                val color = if (active) Color(0xFF0A6CFF) else tk.label2
                Column(
                    Modifier.weight(1f).height(52.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .pointerInput(index) {
                            detectTapGestures { onSelect(index) }
                        }
                        .pointerInput(index) {
                            detectDragGestures(
                                onDragStart = { held = true },
                                onDragEnd = {
                                    held = false
                                    val target = lensX.value.roundToInt().coerceIn(0, 2)
                                    scope.launch {
                                        lensX.animateTo(target.toFloat(), spring(dampingRatio = 0.7f, stiffness = 300f))
                                    }
                                    onSelect(target)
                                },
                                onDragCancel = { held = false },
                            ) { change, drag ->
                                change.consume()
                                val w = size.width.toFloat()
                                val dir = if (layoutDir == LayoutDirection.Rtl) -1f else 1f
                                scope.launch {
                                    lensX.snapTo(
                                        (lensX.value + dir * drag.x / w).coerceIn(0f, 2f)
                                    )
                                }
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    StrokeIcon(icon, color, 23.dp, strokeWidth = 2f)
                    Text(label, color = color, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        }
    }
}

@Composable
internal fun HomeScreen(
    lang: String,
    connState: ConnState,
    errorMsg: String?,
    errorStage: String?,
    trafficSource: String?,
    connectedSince: Long,
    current: ServerConfig?,
    usage: Long,
    session: Long,
    speedDown: Long,
    speedUp: Long,
    onToggle: () -> Unit,
    onServerCard: () -> Unit,
) {
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(connState) {
        while (connState == ConnState.CONNECTED) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val connected = connState == ConnState.CONNECTED
    val connecting = connState == ConnState.CONNECTING
    val reconnecting = connState == ConnState.RECONNECTING
    val busyState = connecting || reconnecting ||
        connState == ConnState.DISCONNECTING
    val failed = connState == ConnState.ERROR
    val spinTransition = rememberInfiniteTransition(label = "spin")
    val spin by spinTransition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(1_100, easing = LinearEasing), RepeatMode.Restart,
        ),
        label = "spinAngle",
    )
    val pulse by animateFloatAsState(
        targetValue = if (connecting || reconnecting) 1.022f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 220f),
        label = "pulse",
    )
    val lastOk = Store.lastConnectedAt(ctx)
    val statusTitle = when (connState) {
        ConnState.CONNECTED -> t(lang, "connected")
        ConnState.CONNECTING -> t(lang, "connecting")
        ConnState.RECONNECTING -> t(lang, "reconnecting")
        ConnState.DISCONNECTING -> t(lang, "disconnecting")
        ConnState.ERROR -> t(lang, "failed")
        ConnState.DISCONNECTED -> t(lang, "notConnected")
    }
    val statusSub = when {
        connected && connectedSince > 0 -> {
            val sec = ((now - connectedSince) / 1000).coerceAtLeast(0)
            val dur = String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, sec % 3600 / 60, sec % 60)
            (current?.name?.plus(" · ") ?: "") + dur
        }
        failed -> listOfNotNull(
            errorStage?.takeIf { it.isNotBlank() }
                ?.let { "${t(lang, "errorStage")}: $it" },
            errorMsg?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        connecting || reconnecting -> listOfNotNull(
            errorStage?.takeIf { it.isNotBlank() },
            t(lang, "tapToCancel"),
        ).joinToString(" · ")
        lastOk > 0 -> {
            val fmt = SimpleDateFormat("HH:mm", Locale.US).format(Date(lastOk))
            if (lang == "fa") "آخرین اتصال موفق ${Strings.faNum(fmt)}" else "Last connected $fmt"
        }
        else -> t(lang, "neverOk")
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 6.dp)
            .padding(bottom = 104.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(14.dp))
        // Big connect button with halo, exactly like the page.
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(204.dp).clip(CircleShape)
                    .background(
                        when {
                            connected -> Color(0xFFC4F0D8).copy(alpha = if (tk.dark) 0.30f else 0.55f)
                            reconnecting -> Color(0xFFFBE3B9).copy(alpha = if (tk.dark) 0.28f else 0.55f)
                            failed -> Color(0xFFF6CACA).copy(alpha = 0.45f)
                            else -> tk.powerHalo
                        }
                    )
            )
            Box(
                Modifier.size(172.dp).scale(pulse)
                    .liquidGlass(
                        CircleShape,
                        surface = when {
                            connected -> Color(0xFFA8E2C4).copy(alpha = if (tk.dark) 0.50f else 0.66f)
                            reconnecting -> Color(0xFFF6D9A8).copy(alpha = if (tk.dark) 0.50f else 0.72f)
                            connecting -> Color(0xFFD6E6FC).copy(alpha = if (tk.dark) 0.55f else 0.78f)
                            failed -> Color(0xFFF6CACA).copy(alpha = 0.66f)
                            else -> tk.powerFace
                        },
                        lensHeight = 26.dp, lensAmount = 52.dp,
                    )
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center,
            ) {
                if (busyState) {
                    Canvas(Modifier.size(150.dp).rotate(spin)) {
                        drawArc(
                            color = if (reconnecting) tk.amber else tk.accent,
                            startAngle = -90f, sweepAngle = 100f,
                            useCenter = false,
                            style = Stroke(5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
                        )
                    }
                }
                StrokeIcon(
                    Icons.power,
                    when {
                        connected -> if (tk.dark) Color(0xFFA9E8C0) else Color(0xFF14532D)
                        reconnecting -> tk.amber
                        failed -> tk.red
                        else -> tk.powerInk
                    },
                    74.dp, strokeWidth = 1.55f,
                )
            }
        }
        Spacer(Modifier.height(44.dp))
        Text(
            statusTitle,
            color = when {
                failed -> tk.red
                reconnecting || connState == ConnState.DISCONNECTING -> tk.amber
                connected -> if (tk.dark) Color(0xFFA9E8C0) else Color(0xFF1E6B3A)
                else -> tk.label
            },
            fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
        )
        if (statusSub.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                statusSub, color = tk.label2, fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            )
        }
        if (failed) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFF0564F), Color(0xFFD92D20))))
                    .clickable { onToggle() }
                    .padding(horizontal = 26.dp, vertical = 11.dp),
            ) {
                Text(t(lang, "retry"), color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.weight(1f))
        // Selected server card
        Row(
            Modifier.fillMaxWidth()
                .solidCard(RoundedCornerShape(26.dp))
                .clickable { onServerCard() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlagBadge(current)
            Column(Modifier.weight(1f)) {
                Text(
                    current?.name ?: t(lang, "noConfigHome"),
                    color = tk.label, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    current?.let {
                        it.protocol + (ConfigParser.hostOf(it.link).takeIf { h -> h.isNotBlank() }
                            ?.let { h -> " · $h" } ?: "")
                    } ?: t(lang, "tapToAdd"),
                    color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            current?.pingMs?.let { ping ->
                Text(
                    "\u2066${Strings.num(lang, ping)} ms\u2069",
                    color = pingColor(tk, ping), fontSize = 15.5.sp, fontWeight = FontWeight.Bold,
                )
            }
            StrokeIcon(
                Icons.chevR, tk.label3, 18.dp, strokeWidth = 2.6f,
                modifierFlip = lang == "fa",
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpeedCard(
                Modifier.weight(1f), Icons.down, tk.chipDownBg, tk.chipDownInk,
                speedDown, t(lang, "download"), lang,
            )
            SpeedCard(
                Modifier.weight(1f), Icons.up, tk.chipUpBg, tk.chipUpInk,
                speedUp, t(lang, "upload"), lang,
            )
        }
        Spacer(Modifier.height(12.dp))
        UsageCard(lang, usage, session, trafficSource)
    }
}

@Composable
private fun SpeedCard(
    modifier: Modifier, icon: List<String>, chipBg: Color, chipInk: Color,
    bytesPerSec: Long, caption: String, lang: String,
) {
    val tk = LocalTokens.current
    Column(
        modifier.solidCard(RoundedCornerShape(26.dp))
            .padding(horizontal = 10.dp, vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(chipBg),
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(icon, chipInk, 20.dp, strokeWidth = 2.3f) }
        Spacer(Modifier.height(7.dp))
        val mbps = bytesPerSec / 1_000_000.0
        Text(
            "${Strings.num(lang, String.format(Locale.US, "%.1f", mbps).removeSuffix(".0"))} MB/s",
            color = tk.label, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.height(2.dp))
        Text(caption, color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun UsageCard(lang: String, usage: Long, session: Long, trafficSource: String? = null) {
    val tk = LocalTokens.current
    val fraction = (usage.toFloat() / Store.FREE_DAILY_LIMIT_BYTES).coerceIn(0f, 1f)
    Row(
        Modifier.fillMaxWidth()
            .solidCard(RoundedCornerShape(26.dp))
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(74.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(74.dp)) {
                drawArc(
                    color = tk.usageTrack, startAngle = -90f, sweepAngle = 360f,
                    useCenter = false, style = Stroke(8.dp.toPx()),
                )
                drawArc(
                    brush = Brush.linearGradient(listOf(Color(0xFF5AA2F0), Color(0xFF2F7FE0))),
                    startAngle = -90f, sweepAngle = 360f * fraction,
                    useCenter = false,
                    style = Stroke(8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
                )
            }
            Text(
                "${Strings.num(lang, (fraction * 100).roundToInt())}%",
                color = tk.label, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(t(lang, "usage"), color = tk.label, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Text(
                if (lang == "fa")
                    "${formatBytesFa(usage)} از ۱ گیگ رایگان"
                else "${formatBytes(usage)} of 1 GB free",
                color = tk.label2, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                "${t(lang, "sessionUsage")}: ${if (lang == "fa") formatBytesFa(session) else formatBytes(session)}" +
                    (trafficSource?.takeIf { it.isNotBlank() && it != "none" }?.let { " · $it" } ?: ""),
                color = tk.label2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp))
                    .background(tk.usageTrack)
            ) {
                Box(
                    Modifier.fillMaxWidth(fraction).height(7.dp).clip(RoundedCornerShape(99.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF5AA2F0), Color(0xFF2F7FE0))))
                )
            }
        }
    }
}

internal fun pingColor(tk: Tokens, ping: Long): Color = when {
    ping < 150 -> tk.green
    ping < 350 -> tk.amber
    else -> tk.red
}

internal fun formatBytes(b: Long): String = when {
    b >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", b / 1073741824.0)
    b >= 1024L * 1024 -> String.format(Locale.US, "%.0f MB", b / 1048576.0)
    b >= 1024 -> String.format(Locale.US, "%.0f KB", b / 1024.0)
    else -> "$b B"
}

internal fun formatBytesFa(b: Long): String {
    val s = when {
        b >= 1024L * 1024 * 1024 ->
            "${String.format(Locale.US, "%.2f", b / 1073741824.0)} گیگابایت"
        b >= 1024L * 1024 -> "${(b / 1048576.0).roundToInt()} مگابایت"
        b >= 1024 -> "${(b / 1024.0).roundToInt()} کیلوبایت"
        else -> "$b بایت"
    }
    return Strings.faNum(s)
}

/** Round flag badge; globe when the country is unknown. */
@Composable
internal fun FlagBadge(cfg: ServerConfig?, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val tk = LocalTokens.current
    val code = cfg?.let { countryCodeOf(it.name) }
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(
                if (code == null) Brush.linearGradient(
                    listOf(Color(0xFF5AA2F0).copy(alpha = 0.35f), Color(0xFF0A63D8).copy(alpha = 0.22f))
                ) else Brush.linearGradient(listOf(Color.White, Color.White))
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (code == null) {
            StrokeIcon(Icons.globe, tk.accent, size * 0.62f, strokeWidth = 1.9f)
        } else {
            Text(flagEmoji(code), fontSize = (size.value * 0.72f).sp)
        }
    }
}

internal fun flagEmoji(code: String): String {
    if (code.length != 2) return "🌐"
    val a = 0x1F1E6 + (code[0].uppercaseChar() - 'A')
    val b = 0x1F1E6 + (code[1].uppercaseChar() - 'A')
    return String(Character.toChars(a)) + String(Character.toChars(b))
}

internal fun countryCodeOf(name: String): String? {
    val lower = name.lowercase()
    val map = listOf(
        "germany" to "DE", "آلمان" to "DE", "frankfurt" to "DE", "فرانکفورت" to "DE",
        "netherlands" to "NL", "هلند" to "NL", "amsterdam" to "NL",
        "finland" to "FI", "فنلاند" to "FI", "france" to "FR", "فرانسه" to "FR",
        "turkey" to "TR", "ترکیه" to "TR", "istanbul" to "TR",
        "uae" to "AE", "dubai" to "AE", "دبی" to "AE",
        "united states" to "US", "usa" to "US", "آمریکا" to "US",
        "united kingdom" to "GB", "london" to "GB", "انگلیس" to "GB",
        "canada" to "CA", "کانادا" to "CA", "sweden" to "SE", "سوئد" to "SE",
        "poland" to "PL", "لهستان" to "PL", "austria" to "AT", "اتریش" to "AT",
        "switzerland" to "CH", "سوئیس" to "CH", "spain" to "ES", "اسپانیا" to "ES",
        "italy" to "IT", "ایتالیا" to "IT", "japan" to "JP", "ژاپن" to "JP",
        "singapore" to "SG", "سنگاپور" to "SG", "india" to "IN", "هند" to "IN",
        "luxembourg" to "LU", "لوکزامبورگ" to "LU", "romania" to "RO",
        "bulgaria" to "BG", "czech" to "CZ", "hungary" to "HU",
        "lithuania" to "LT", "latvia" to "LV", "estonia" to "EE",
        "norway" to "NO", "denmark" to "DK", "ireland" to "IE",
        "portugal" to "PT", "greece" to "GR", "ukraine" to "UA",
        "russia" to "RU", "روسیه" to "RU", "iran" to "IR", "ایران" to "IR",
    )
    // Flag emoji already in the name wins.
    val cps = name.codePoints().toArray()
    for (i in 0 until cps.size - 1) {
        if (cps[i] in 0x1F1E6..0x1F1FF && cps[i + 1] in 0x1F1E6..0x1F1FF) {
            return "" + ('A' + (cps[i] - 0x1F1E6)) + ('A' + (cps[i + 1] - 0x1F1E6))
        }
    }
    return map.firstOrNull { lower.contains(it.first) }?.second
}

@Composable
internal fun ServersScreen(
    lang: String,
    configs: MutableList<ServerConfig>,
    subscriptions: MutableList<SubscriptionGroup>,
    selectedId: String?,
    chip: String,
    onChip: (String) -> Unit,
    actions: Actions,
) {
    val tk = LocalTokens.current
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("ping") }
    val chips = buildList {
        add("all" to t(lang, "all"))
        add("favorites" to t(lang, "favorites"))
        add("recent" to t(lang, "recent"))
        add("healthy" to t(lang, "healthy"))
        add("failed" to t(lang, "failedFilter"))
        add("untested" to t(lang, "untested"))
        add("mine" to t(lang, "myConfigs"))
        subscriptions.forEach { add("sub:${it.id}" to it.name) }
    }
    fun inGroup(cfg: ServerConfig, sub: SubscriptionGroup) =
        cfg.groupId == sub.id || (cfg.groupId.isEmpty() && cfg.group == sub.name)
    val filtered = when {
        chip == "favorites" -> configs.filter { it.favorite }
        chip == "recent" -> configs.filter { it.lastUsedAt > 0 }
        chip == "healthy" -> configs.filter { it.pingMs != null }
        chip == "failed" -> configs.filter { it.pingMs == null && it.lastTestAt > 0 }
        chip == "untested" -> configs.filter { it.lastTestAt == 0L }
        chip == "mine" -> configs.filter { it.groupId.isEmpty() && it.group.isEmpty() }
        chip.startsWith("sub:") -> {
            val sub = subscriptions.firstOrNull { it.id == chip.removePrefix("sub:") }
            if (sub == null) emptyList() else configs.filter { inGroup(it, sub) }
        }
        else -> configs.toList()
    }
    val searched = if (query.isBlank()) filtered else {
        val q = query.trim().lowercase()
        filtered.filter {
            it.name.lowercase().contains(q) || it.protocol.lowercase().contains(q) ||
                it.group.lowercase().contains(q) ||
                ConfigParser.hostOf(it.link).lowercase().contains(q)
        }
    }
    val visible = when (sort) {
        "name" -> searched.sortedBy { it.name.lowercase() }
        "protocol" -> searched.sortedWith(compareBy({ it.protocol }, { it.name.lowercase() }))
        "lastTest" -> searched.sortedByDescending { it.lastTestAt }
        "recent" -> searched.sortedByDescending { it.lastUsedAt }
        else -> searched.sortedBy { it.pingMs ?: Long.MAX_VALUE }
    }
    val grouped = visible.groupBy { it.groupId.ifEmpty { it.group } }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 4.dp)
            .padding(bottom = 118.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    t(lang, "servers"), color = tk.label, fontSize = 34.sp,
                    fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f),
                )
                GlassCircleButton(Icons.sort) {
                    actions.onSheet(
                        Sheet.Select(
                            t(lang, "sortBy"),
                            listOf(
                                "ping" to t(lang, "sortPing"),
                                "name" to t(lang, "sortName"),
                                "protocol" to t(lang, "sortProtocol"),
                                "lastTest" to t(lang, "sortLastTest"),
                            ),
                            sort,
                        ) { v -> sort = v }
                    )
                }
                Spacer(Modifier.width(9.dp))
                GlassCircleButton(Icons.plus) { actions.onSheet(Sheet.Add) }
                Spacer(Modifier.width(9.dp))
                GlassCircleButton(Icons.dots) { actions.onSheet(Sheet.More) }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(tk.fieldBg)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                StrokeIcon(Icons.search, tk.label3, 18.dp, strokeWidth = 2.2f)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(
                        t(lang, "searchServers"), color = tk.label3, fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    BasicTextField(
                        value = query, onValueChange = { query = it },
                        textStyle = TextStyle(
                            color = tk.label, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        ),
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) Box(
                    Modifier.size(26.dp).clip(CircleShape).clickable { query = "" },
                    contentAlignment = Alignment.Center,
                ) { StrokeIcon(Icons.close, tk.label2, 15.dp, strokeWidth = 2.4f) }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                chips.forEach { (id, label) ->
                    val count = when {
                        id == "all" -> configs.size
                        id == "favorites" -> configs.count { it.favorite }
                        id == "recent" -> configs.count { it.lastUsedAt > 0 }
                        id == "healthy" -> configs.count { it.pingMs != null }
                        id == "failed" -> configs.count { it.pingMs == null && it.lastTestAt > 0 }
                        id == "untested" -> configs.count { it.lastTestAt == 0L }
                        id == "mine" -> configs.count { it.groupId.isEmpty() && it.group.isEmpty() }
                        else -> subscriptions.firstOrNull { it.id == id.removePrefix("sub:") }
                            ?.let { sub -> configs.count { inGroup(it, sub) } } ?: 0
                    }
                    val on = chip == id
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(
                                if (on) Brush.linearGradient(
                                    listOf(Color(0xFF2F9DF0), Color(0xFF0A63D8))
                                ) else Brush.linearGradient(listOf(tk.fieldBg, tk.fieldBg))
                            )
                            .clickable { onChip(id) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label,
                            color = if (on) Color.White else tk.label2,
                            fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        )
                        Text(
                            Strings.num(lang, count),
                            color = if (on) Color.White.copy(alpha = 0.75f) else tk.label3,
                            fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
        if (visible.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth()
                        .solidCard(RoundedCornerShape(32.dp))
                        .padding(horizontal = 24.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(tk.fieldBg),
                        contentAlignment = Alignment.Center,
                    ) { StrokeIcon(Icons.globe, tk.accent, 30.dp, strokeWidth = 1.9f) }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        when {
                            query.isNotBlank() -> t(lang, "noResults")
                            chip == "favorites" -> t(lang, "emptyFavTitle")
                            chip == "recent" -> t(lang, "emptyRecentTitle")
                            chip in listOf("healthy", "failed", "untested") -> t(lang, "noResults")
                            else -> t(lang, "emptyMineTitle")
                        },
                        color = tk.label, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            query.isNotBlank() -> t(lang, "noResultsSub")
                            chip == "favorites" -> t(lang, "emptyFavSub")
                            chip == "recent" -> t(lang, "emptyRecentSub")
                            chip in listOf("healthy", "failed", "untested") -> t(lang, "noResultsSub")
                            chip == "mine" || chip == "all" -> t(lang, "emptyMineSub")
                            else -> t(lang, "emptyGroupSub")
                        },
                        color = tk.label2, fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF2F9DF0), Color(0xFF0A63D8))))
                            .clickable { actions.onSheet(Sheet.Add) }
                            .padding(horizontal = 22.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StrokeIcon(Icons.plus, Color.White, 18.dp, strokeWidth = 2.6f)
                        Text(t(lang, "addConfig"), color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        grouped.forEach { (groupKey, list) ->
            val sub = subscriptions.firstOrNull { it.id == groupKey }
            val title = when {
                sub != null -> sub.name
                list.firstOrNull()?.group?.isNotEmpty() == true -> list.first().group
                else -> t(lang, "myConfigs")
            }
            item(key = "head-$groupKey") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 6.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title, color = tk.section, fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                    )
                    Text(
                        Strings.num(lang, list.size), color = tk.label3,
                        fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                    )
                    if (sub != null) {
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier.size(30.dp).clip(CircleShape)
                                .clickable { actions.onFetchSub(sub) },
                            contentAlignment = Alignment.Center,
                        ) { StrokeIcon(Icons.refresh, tk.accent, 16.dp, strokeWidth = 2.2f) }
                    }
                }
            }
            item(key = "group-$groupKey") {
                Column(
                    Modifier.fillMaxWidth()
                        .solidCard(RoundedCornerShape(28.dp))
                        .padding(vertical = 4.dp),
                ) {
                    list.forEachIndexed { i, cfg ->
                        if (i > 0) Box(
                            Modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp)
                                .height(0.5.dp).background(tk.hairline)
                        )
                        ServerRow(lang, cfg, selected = cfg.id == selectedId, actions)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun GlassCircleButton(icon: List<String>, onClick: () -> Unit) {
    val tk = LocalTokens.current
    Box(
        Modifier.size(43.dp)
            .liquidGlass(
                CircleShape,
                surface = if (tk.dark) Color(0xFF344262).copy(alpha = 0.42f)
                else Color.White.copy(alpha = 0.36f),
                lensHeight = 10.dp, lensAmount = 20.dp,
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { StrokeIcon(icon, tk.label, 21.dp, strokeWidth = 2.5f) }
}

@Composable
private fun ServerRow(lang: String, cfg: ServerConfig, selected: Boolean, actions: Actions) {
    val tk = LocalTokens.current
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) tk.rowSelected else Color.Transparent)
            .clickable { actions.onSelect(if (selected) null else cfg.id) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box {
            FlagBadge(cfg, 38.dp)
            Box(
                Modifier.size(12.dp).align(Alignment.BottomEnd).clip(CircleShape)
                    .background(
                        when {
                            cfg.pingMs != null && cfg.pingMs!! < 350 -> tk.green
                            cfg.pingMs != null -> tk.amber
                            cfg.lastTestAt > 0 -> tk.red
                            else -> tk.label3
                        }
                    )
                    .border(2.5.dp, tk.sheetBg, CircleShape)
            )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    cfg.name, color = tk.label, fontSize = 15.5.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (cfg.favorite) {
                    Spacer(Modifier.width(5.dp))
                    StrokeIcon(Icons.star, tk.amber, 14.dp, strokeWidth = 2.2f, filled = true)
                }
            }
            Text(
                cfg.protocol + (ConfigParser.hostOf(cfg.link).takeIf { it.isNotBlank() }
                    ?.let { " · $it" } ?: "") + when {
                    cfg.pingMs == null && cfg.lastTestAt > 0 -> " · ${t(lang, "pingFailed")}"
                    cfg.lastTestAt == 0L -> " · ${t(lang, "neverTested")}"
                    else -> ""
                },
                color = if (cfg.pingMs == null && cfg.lastTestAt > 0) tk.red else tk.label2,
                fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) StrokeIcon(Icons.check, tk.accent, 20.dp, strokeWidth = 2.6f)
        Text(
            cfg.pingMs?.let { "\u2066${Strings.num(lang, it)} ms\u2069" } ?: "—",
            color = cfg.pingMs?.let { pingColor(tk, it) }
                ?: if (cfg.lastTestAt > 0) tk.red else tk.label3,
            fontSize = 14.5.sp, fontWeight = FontWeight.Bold,
        )
        Box(
            Modifier.size(width = 36.dp, height = 44.dp).clip(RoundedCornerShape(14.dp))
                .clickable { actions.onSheet(Sheet.ConfigMenu(cfg)) },
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(Icons.dots, tk.label2, 20.dp, strokeWidth = 2.6f) }
    }
}

@Composable
internal fun SettingsScreen(
    lang: String,
    settings: Settings,
    subscriptions: MutableList<SubscriptionGroup>,
    actions: Actions,
) {
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    val scope = rememberCoroutineScope()
    fun upd(block: Settings.() -> Unit) = actions.onUpdateSettings(block)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp).padding(bottom = 118.dp),
    ) {
        Text(
            t(lang, "settings"), color = tk.label, fontSize = 34.sp,
            fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp),
        )

        /* ----- Connection ----- */
        SectionLabel(t(lang, "connection"))
        SettingsGroup {
            SettingRow(
                Icons.proto, Color(0xFF0A63D8), t(lang, "protocol"), t(lang, "protocolSub"),
                value = protocolLabel(lang, settings.protocol),
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "protocol"),
                        listOf(
                            "auto" to t(lang, "auto"),
                            "tor" to "Tor",
                            "psiphon" to "Psiphon",
                            "wireguard" to "WireGuard",
                            "masque" to "Masque",
                            "masque-h2" to "Masque H2",
                            "masque-h3" to "Masque H3",
                            "warp" to "Warp in Warp",
                        ),
                        settings.protocol,
                    ) { v ->
                        if (v == "auto" || v == "wireguard") upd { protocol = v }
                        else actions.onToast(t(lang, "soon"))
                    }
                )
            }
            SettingToggleRow(
                Icons.bolt, Color(0xFF34C759), t(lang, "autoConnect"), t(lang, "autoConnectSub"),
                settings.autoConnect,
            ) { v -> upd { autoConnect = v } }
            // Honest kill switch: Android owns Always-on VPN; ProNet cannot
            // claim it is active, so this opens the system screen instead.
            SettingRow(
                Icons.shield, Color(0xFFFF383C), t(lang, "killSwitch"),
                t(lang, "killSwitchSystem"), value = "",
            ) { actions.onSheet(Sheet.KillSwitch) }
            SettingRow(
                Icons.split, Color(0xFF7D5AE0), t(lang, "split"),
                if (settings.splitApps.isEmpty()) t(lang, "splitEmpty")
                else t(lang, "splitSub"),
                value = if (settings.splitApps.isEmpty()) ""
                else Strings.num(lang, settings.splitApps.size),
            ) { actions.onSheet(Sheet.SplitApps) }
            SettingToggleRow(
                Icons.bars, Color(0xFFE8890C), t(lang, "smartFast"), t(lang, "smartFastSub"),
                settings.smartFast,
            ) { v -> upd { smartFast = v } }
            SettingToggleRow(
                Icons.refresh, Color(0xFF30B0C7), t(lang, "failover"), t(lang, "failoverSub"),
                settings.failover,
            ) { v -> upd { failover = v } }
            SettingRow(
                Icons.globe, Color(0xFF0AA5C4), "DNS", t(lang, "dnsSub"),
                value = settings.customDns,
            ) { actions.onDialog(Dlg.Dns) }
            SettingRow(
                Icons.bars, Color(0xFF5E5CE6), t(lang, "ipVersion"), t(lang, "ipVersionSub"),
                value = when (settings.ipVersion) {
                    "ipv4" -> "IPv4"; "ipv6" -> "IPv6"; else -> "IPv4 + IPv6"
                },
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "ipVersion"),
                        listOf("dual" to "IPv4 + IPv6", "ipv4" to "IPv4", "ipv6" to "IPv6"),
                        settings.ipVersion,
                    ) { v -> upd { ipVersion = v } }
                )
            }
            SettingToggleRow(
                Icons.pulse, Color(0xFF5E5CE6), t(lang, "sniffing"), t(lang, "sniffingSub"),
                settings.sniffing,
            ) { v -> upd { sniffing = v } }
            SettingToggleRow(
                Icons.split, Color(0xFF0AA5C4), t(lang, "mux"), t(lang, "muxSub"),
                settings.mux,
            ) { v -> upd { mux = v } }
            SettingToggleRow(
                Icons.bolt, Color(0xFFE8890C), t(lang, "fragment"), t(lang, "fragmentSub"),
                settings.fragment,
            ) { v -> upd { fragment = v } }
            SettingRow(
                Icons.proto, Color(0xFF34C759), t(lang, "routing"), t(lang, "routingSub"),
                value = if (settings.routingMode == "bypassLan") t(lang, "routingBypassLan")
                else t(lang, "routingGlobal"),
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "routing"),
                        listOf(
                            "global" to t(lang, "routingGlobal"),
                            "bypassLan" to t(lang, "routingBypassLan"),
                        ),
                        settings.routingMode,
                    ) { v -> upd { routingMode = v } }
                )
            }
        }

        /* ----- Servers & subscription ----- */
        SectionLabel(t(lang, "serversSub"))
        SettingsGroup {
            SettingRow(
                Icons.refresh, Color(0xFFE8890C), t(lang, "update"), t(lang, "updateSub"),
                value = if (lang == "fa") "هر ${Strings.faNum(settings.updateIntervalHours)} ساعت"
                else "Every ${settings.updateIntervalHours} h",
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "update"),
                        listOf(6, 12, 24).map { h ->
                            h.toString() to
                                if (lang == "fa") "هر ${Strings.faNum(h)} ساعت" else "Every $h h"
                        },
                        settings.updateIntervalHours.toString(),
                    ) { v -> upd { updateIntervalHours = v.toInt() } }
                )
            }
            if (subscriptions.isEmpty()) {
                SettingRow(
                    Icons.link, Color(0xFF30B0C7), t(lang, "subStatus"), t(lang, "subNone"), "",
                ) { actions.onDialog(Dlg.Subscription) }
            } else {
                subscriptions.forEach { sub ->
                    val traffic = when {
                        sub.trafficTotal > 0 ->
                            "${t(lang, "traffic")}: ${fmtBytes(lang, sub.trafficUsed)} / ${fmtBytes(lang, sub.trafficTotal)}"
                        sub.trafficUsed > 0 ->
                            "${t(lang, "traffic")}: ${fmtBytes(lang, sub.trafficUsed)}"
                        else -> ""
                    }
                    val expiry = if (sub.expiresAt > 0) {
                        "${t(lang, "expires")}: " + Strings.num(
                            lang,
                            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(sub.expiresAt)),
                        )
                    } else t(lang, "neverExpires")
                    val updated = if (sub.lastUpdateAt > 0) {
                        "${t(lang, "lastUpdated")}: " + Strings.num(
                            lang,
                            SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(sub.lastUpdateAt)),
                        )
                    } else ""
                    SettingRow(
                        Icons.refresh, Color(0xFF30B0C7), sub.name,
                        listOf(traffic, expiry, updated).filter { it.isNotBlank() }
                            .joinToString(" · "),
                        value = "",
                    ) { actions.onFetchSub(sub) }
                }
                SettingRow(
                    Icons.plus, Color(0xFF0A63D8), t(lang, "addSubscription"),
                    t(lang, "impSubSub"), "",
                ) { actions.onDialog(Dlg.Subscription) }
            }
            SettingRow(Icons.gauge, Color(0xFF34C759), t(lang, "testAll"), t(lang, "testAllSub"), "") {
                actions.onPingAll()
            }
        }

        /* ----- Appearance ----- */
        SectionLabel(t(lang, "appearance"))
        SettingsGroup {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                            .background(Color(0xFF5E5CE6)),
                        contentAlignment = Alignment.Center,
                    ) { StrokeIcon(Icons.settings, Color.White, 19.dp, strokeWidth = 2.1f) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t(lang, "theme"), color = tk.label, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(t(lang, "themeSub"), color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Segmented(
                    options = listOf(
                        "system" to t(lang, "system"),
                        "light" to t(lang, "light"),
                        "dark" to t(lang, "dark"),
                    ),
                    current = settings.theme,
                ) { v -> upd { theme = v } }
            }
            SettingRow(
                Icons.globe, Color(0xFF0AA5C4), t(lang, "language"), t(lang, "languageSub"),
                value = when (settings.language) {
                    "fa" -> "فارسی"; "en" -> "English"; else -> t(lang, "system")
                },
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "language"),
                        listOf(
                            "system" to t(lang, "system"),
                            "fa" to "فارسی",
                            "en" to "English",
                        ),
                        settings.language,
                    ) { v -> upd { language = v } }
                )
            }
            SettingToggleRow(
                Icons.haptic, Color(0xFFE8890C), t(lang, "haptic"), t(lang, "hapticSub"),
                settings.haptic,
            ) { v -> upd { haptic = v } }
        }

        /* ----- Tools ----- */
        SectionLabel(t(lang, "tools"))
        SettingsGroup {
            SettingRow(Icons.globe, Color(0xFF0A63D8), t(lang, "exitIp"), t(lang, "exitIpSub"), "") {
                scope.launch {
                    actions.onSheet(Sheet.Info(t(lang, "exitIp"), t(lang, "running")))
                    val body = runTool { exitIpText() }
                    actions.onSheet(Sheet.Info(t(lang, "exitIp"), body))
                }
            }
            SettingRow(Icons.shieldCheck, Color(0xFF34C759), t(lang, "leakCheck"), t(lang, "leakCheckSub"), "") {
                scope.launch {
                    actions.onSheet(Sheet.Info(t(lang, "leakCheck"), t(lang, "running")))
                    val body = runTool { leakText(lang, settings) }
                    actions.onSheet(Sheet.Info(t(lang, "leakCheck"), body))
                }
            }
            SettingRow(Icons.gauge, Color(0xFFE8890C), t(lang, "speedTest"), t(lang, "speedTestSub"), "") {
                scope.launch {
                    actions.onSheet(Sheet.Info(t(lang, "speedTest"), t(lang, "running")))
                    val body = runTool { speedText(lang) }
                    actions.onSheet(Sheet.Info(t(lang, "speedTest"), body))
                }
            }
            SettingRow(Icons.pulse, Color(0xFF30B0C7), t(lang, "pingTest"), t(lang, "pingTestSub"), "") {
                scope.launch {
                    actions.onSheet(Sheet.Info(t(lang, "pingTest"), t(lang, "running")))
                    val body = runTool { pingText(lang) }
                    actions.onSheet(Sheet.Info(t(lang, "pingTest"), body))
                }
            }
            SettingRow(Icons.listIcon, Color(0xFF7D5AE0), t(lang, "connLog"), t(lang, "connLogSub"), "") {
                val sessions = Store.loadSessions(ctx)
                val history = Store.usageHistory(ctx).filter { it.second > 0 }.takeLast(7)
                val body = buildList {
                    if (sessions.isEmpty()) add(t(lang, "logEmpty"))
                    else sessions.forEach { (name, at) ->
                        val when_ = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(at))
                        add("$name · ${Strings.num(lang, when_)}")
                    }
                    if (history.isNotEmpty()) {
                        add("")
                        history.forEach { (day, bytes) ->
                            add("${Strings.num(lang, day)} · ${fmtBytes(lang, bytes)}")
                        }
                    }
                }.joinToString("\n")
                actions.onSheet(Sheet.Info(t(lang, "connLog"), body))
            }
            SettingRow(Icons.pulse, Color(0xFF30B0C7), t(lang, "diagnostics"), t(lang, "diagnosticsSub"), "") {
                val connected = VpnState.state.value == ConnState.CONNECTED
                val body = listOf(
                    "${t(lang, "diagApp")}: ${Updater.currentVersionName(ctx)} (${Updater.currentVersionCode(ctx)})",
                    "${t(lang, "diagCore")}: Xray-core",
                    "${t(lang, "diagService")}: ${VpnState.state.value}" +
                        (VpnState.errorStage.value?.let { " · ${t(lang, "errorStage")}: $it" } ?: ""),
                    "${t(lang, "diagDns")}: ${settings.customDns} · ${if (connected) t(lang, "diagTunnel") else t(lang, "diagDirect")}",
                    "${t(lang, "diagRoute")}: ${settings.routingMode}",
                    "${t(lang, "diagNet")}: ${settings.ipVersion}",
                ).joinToString("\n")
                actions.onSheet(Sheet.Info(t(lang, "diagnostics"), body))
            }
        }

        /* ----- Data & backup ----- */
        SectionLabel(t(lang, "dataBackup"))
        SettingsGroup {
            SettingRow(Icons.exportIcon, Color(0xFF0A63D8), t(lang, "exportSettings"), t(lang, "exportSettingsSub"), "") {
                actions.onFileExport("settings")
            }
            SettingRow(Icons.exportIcon, Color(0xFF34C759), t(lang, "backup"), t(lang, "backupSub"), "") {
                actions.onDialog(Dlg.BackupExport)
            }
            SettingRow(Icons.importIcon, Color(0xFF30B0C7), t(lang, "restore"), t(lang, "restoreSub"), "") {
                actions.onFileImport()
            }
            SettingRow(Icons.refresh, Color(0xFF8E8E93), t(lang, "resetSettings"), t(lang, "resetSettingsSub"), "") {
                actions.onDialog(
                    Dlg.Confirm(t(lang, "resetTitle"), t(lang, "resetText"), t(lang, "resetSettings")) {
                        upd {
                            val keepTheme = theme; val keepLang = language
                            val d = Settings()
                            protocol = d.protocol; autoConnect = d.autoConnect
                            killSwitch = d.killSwitch; splitTunneling = d.splitTunneling
                            splitApps = mutableSetOf(); smartFast = d.smartFast
                            failover = d.failover; haptic = d.haptic; customDns = d.customDns
                            ipVersion = d.ipVersion; updateIntervalHours = d.updateIntervalHours
                            sniffing = d.sniffing; mux = d.mux; fragment = d.fragment
                            routingMode = d.routingMode; theme = keepTheme; language = keepLang
                        }
                        actions.onToast(t(lang, "resetDone"))
                    }
                )
            }
            SettingRow(
                Icons.trash, Color(0xFFFF383C), t(lang, "clearData"), t(lang, "clearDataSub"), "",
                danger = true,
            ) {
                actions.onDialog(
                    Dlg.Confirm(t(lang, "clearTitle"), t(lang, "clearText"), t(lang, "clearData")) {
                        Store.clearAll(ctx)
                        actions.onToast(t(lang, "cleared"))
                    }
                )
            }
        }

        /* ----- About & update ----- */
        SectionLabel(t(lang, "aboutUpdate"))
        SettingsGroup {
            SettingRow(
                Icons.info, Color(0xFF0A63D8), t(lang, "aboutRow"),
                "${t(lang, "currentVersion")}: ${Updater.currentVersionName(ctx)}" +
                    " (${Updater.currentVersionCode(ctx)}) · GPL-3.0",
                "",
            ) {
                actions.onSheet(Sheet.Info(t(lang, "aboutRow"), t(lang, "aboutText")))
            }
            SettingRow(
                Icons.refresh, Color(0xFF34C759), t(lang, "checkUpdate"),
                "GitHub · MrtinMlr/pronet", "",
            ) { actions.onCheckUpdate() }
            SettingRow(Icons.lock, Color(0xFF5E5CE6), t(lang, "privacy"), t(lang, "privacySub"), "") {
                actions.onSheet(Sheet.Info(t(lang, "privacy"), t(lang, "privacyText")))
            }
            SettingRow(Icons.chat, Color(0xFF0AA5C4), t(lang, "feedback"), t(lang, "feedbackSub"), "") {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ProNety")))
            }
            SettingRow(Icons.pulse, Color(0xFF8E8E93), t(lang, "backendStatus"), t(lang, "backendSub"), "") {
                actions.onSheet(Sheet.Info(t(lang, "backendStatus"), t(lang, "backendSub")))
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            "ProNet · v${Updater.currentVersionName(ctx)}",
            color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

internal fun fmtBytes(lang: String, b: Long): String =
    if (lang == "fa") formatBytesFa(b) else formatBytes(b)

private fun protocolLabel(lang: String, v: String): String = when (v) {
    "auto" -> t(lang, "auto")
    "wireguard" -> "WireGuard"
    else -> v
}

@Composable
internal fun SectionLabel(text: String) {
    val tk = LocalTokens.current
    Text(
        text, color = tk.section, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp),
    )
}

@Composable
internal fun SettingsGroup(content: @Composable () -> Unit) {
    val tk = LocalTokens.current
    Column(
        Modifier.fillMaxWidth()
            .solidCard(RoundedCornerShape(28.dp))
            .padding(vertical = 6.dp),
    ) { content() }
}

@Composable
internal fun SettingRow(
    icon: List<String>, iconBg: Color, name: String, sub: String, value: String,
    danger: Boolean = false, onClick: () -> Unit,
) {
    val tk = LocalTokens.current
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(iconBg),
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(icon, Color.White, 19.dp, strokeWidth = 2.1f) }
        Column(Modifier.weight(1f)) {
            Text(
                name, color = if (danger) tk.red else tk.label,
                fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold,
            )
            if (sub.isNotBlank()) Text(
                sub, color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
            )
        }
        if (value.isNotBlank()) Text(
            value, color = tk.label2, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold,
        )
        StrokeIcon(Icons.chevR, tk.label3, 16.dp, strokeWidth = 2.6f, modifierFlip = isRtl())
    }
}

@Composable
internal fun SettingToggleRow(
    icon: List<String>, iconBg: Color, name: String, sub: String,
    checked: Boolean, onChange: (Boolean) -> Unit,
) {
    val tk = LocalTokens.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(iconBg),
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(icon, Color.White, 19.dp, strokeWidth = 2.1f) }
        Column(Modifier.weight(1f)) {
            Text(name, color = tk.label, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold)
            if (sub.isNotBlank()) Text(
                sub, color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
            )
        }
        GlassToggle(checked, onChange)
    }
}

@Composable
internal fun isRtl(): Boolean =
    LocalLayoutDirection.current == LayoutDirection.Rtl

/** Liquid-glass switch: white lens thumb, drag or tap, like the page. */
@Composable
internal fun GlassToggle(checked: Boolean, onChange: (Boolean) -> Unit) {
    val tk = LocalTokens.current
    val scope = rememberCoroutineScope()
    val pos = remember { Animatable(if (checked) 1f else 0f) }
    val layoutDir = LocalLayoutDirection.current
    LaunchedEffect(checked) {
        pos.animateTo(if (checked) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 380f))
    }
    var held by remember { mutableStateOf(false) }
    val thumbW by animateFloatAsState(if (held) 36f else 28f, spring(), label = "thumb")
    Box(
        Modifier.size(width = 56.dp, height = 34.dp)
            .liquidGlass(
                RoundedCornerShape(999.dp),
                surface = if (checked) tk.toggleOn.copy(alpha = 0.92f) else tk.toggleOff,
                lensHeight = 8.dp, lensAmount = 16.dp,
            )
            .pointerInput(Unit) {
                detectTapGestures { onChange(!checked) }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { held = true },
                    onDragEnd = {
                        held = false
                        onChange(pos.value > 0.5f)
                    },
                    onDragCancel = { held = false },
                ) { change, drag ->
                    change.consume()
                    val dir = if (layoutDir == LayoutDirection.Rtl) -1f else 1f
                    scope.launch {
                        pos.snapTo((pos.value + dir * drag.x / 22f).coerceIn(0f, 1f))
                    }
                }
            },
    ) {
        val rtl = isRtl()
        val travel = 22f - (thumbW - 28f)
        val x = 3f + pos.value * travel
        Box(
            Modifier.offset {
                IntOffset(
                    (if (rtl) (56f - x - thumbW) else x).dp.roundToPx(), 3.dp.roundToPx()
                )
            }
                .size(width = thumbW.dp, height = 28.dp)
                .liquidGlass(
                    RoundedCornerShape(999.dp),
                    surface = Color.White.copy(alpha = if (held) 0.55f else 0.92f),
                    lensHeight = 8.dp, lensAmount = 16.dp,
                )
        )
    }
}

/** Segmented control with sliding lens, like the page appearance selector. */
@Composable
internal fun Segmented(
    options: List<Pair<String, String>>,
    current: String,
    onPick: (String) -> Unit,
) {
    val tk = LocalTokens.current
    val index = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)).background(tk.segBg)
            .padding(4.dp),
    ) {
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (value, label) ->
                val on = i == index
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                        .background(if (on) tk.lensBg else Color.Transparent)
                        .clickable { onPick(value) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (on) Color(0xFF0A6CFF) else tk.label2,
                        fontSize = 14.5.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SheetHost(
    sheet: Sheet,
    lang: String,
    settings: Settings,
    configs: MutableList<ServerConfig>,
    subscriptions: MutableList<SubscriptionGroup>,
    actions: Actions,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = tk.sheetBg,
        dragHandle = {
            Box(
                Modifier.padding(top = 10.dp, bottom = 4.dp).size(width = 40.dp, height = 5.dp)
                    .clip(RoundedCornerShape(99.dp)).background(tk.label3)
            )
        },
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                .padding(bottom = 26.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            when (sheet) {
                Sheet.Add -> {
                    SheetTitle(t(lang, "addConfig"))
                    MenuOption(Icons.qr, t(lang, "impQr"), t(lang, "impQrSub")) {
                        actions.onSheet(Sheet.QrScan)
                    }
                    MenuOption(Icons.clip, t(lang, "impClip"), t(lang, "impClipSub")) {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                        if (text.isBlank()) {
                            actions.onToast(t(lang, "clipEmpty"))
                            actions.onDialog(Dlg.Paste())
                        } else {
                            onDismiss()
                            actions.onPreviewImport(text, "", "")
                        }
                    }
                    MenuOption(Icons.link, t(lang, "impSub"), t(lang, "impSubSub")) {
                        actions.onDialog(Dlg.Subscription)
                    }
                    MenuOption(Icons.file, t(lang, "impFile"), t(lang, "impFileSub")) {
                        onDismiss(); actions.onFileImport()
                    }
                    listOf("VLESS", "VMess", "Trojan", "Shadowsocks", "WireGuard", "HTTP", "SOCKS").forEach { proto ->
                        MenuOption(Icons.plus, "${t(lang, "add")} $proto", "") {
                            actions.onDialog(Dlg.Paste(proto))
                        }
                    }
                }
                Sheet.More -> {
                    SheetTitle(t(lang, "moreActions"))
                    MenuOption(Icons.gauge, t(lang, "testAll"), t(lang, "testAllSub")) {
                        onDismiss(); actions.onPingAll()
                    }
                    MenuOption(Icons.sort, t(lang, "sortPing"), "") {
                        configs.sortBy { it.pingMs ?: Long.MAX_VALUE }
                        actions.onPersist(); onDismiss()
                        actions.onToast(t(lang, "sortedToast"))
                    }
                    MenuOption(Icons.refresh, t(lang, "updateSubAction"), "") {
                        if (subscriptions.isEmpty()) actions.onToast(t(lang, "noSub"))
                        else subscriptions.forEach { actions.onFetchSub(it) }
                        onDismiss()
                    }
                    MenuOption(Icons.copy, t(lang, "delDup"), "") {
                        val seen = mutableSetOf<String>()
                        val before = configs.size
                        configs.removeAll { !seen.add(it.link) }
                        actions.onPersist(); onDismiss()
                        val removed = before - configs.size
                        actions.onToast(
                            if (lang == "fa") "${Strings.faNum(removed)} تکراری حذف شد"
                            else "$removed duplicate(s) removed"
                        )
                    }
                    MenuOption(Icons.trash, t(lang, "delInvalid"), "") {
                        val before = configs.size
                        configs.removeAll { ConfigParser.validate(it.link) != null }
                        actions.onPersist(); onDismiss()
                        val removed = before - configs.size
                        actions.onToast(
                            if (lang == "fa") "${Strings.faNum(removed)} کانفیگ نامعتبر حذف شد"
                            else "$removed invalid config(s) removed"
                        )
                    }
                    MenuOption(Icons.exportIcon, t(lang, "exportClip"), "") {
                        copyToClipboard(ctx, configs.joinToString("\n") { it.link })
                        onDismiss(); actions.onToast(t(lang, "exported"))
                    }
                    MenuOption(Icons.trash, t(lang, "delAllMine"), "", danger = true) {
                        actions.onDialog(
                            Dlg.Confirm(t(lang, "delAllTitle"), t(lang, "delAllText"), t(lang, "delete")) {
                                configs.clear(); subscriptions.clear()
                                actions.onPersist(); actions.onSelect(null)
                                actions.onToast(t(lang, "deletedAll"))
                            }
                        )
                    }
                }
                is Sheet.ConfigMenu -> {
                    val cfg = configs.firstOrNull { it.id == sheet.cfg.id } ?: sheet.cfg
                    SheetTitle(cfg.name)
                    MenuOption(
                        Icons.star,
                        if (cfg.favorite) t(lang, "unfavorite") else t(lang, "favorite"), "",
                    ) {
                        val idx = configs.indexOfFirst { it.id == cfg.id }
                        if (idx >= 0) configs[idx] = configs[idx].copy(favorite = !cfg.favorite)
                        actions.onPersist(); onDismiss()
                    }
                    MenuOption(Icons.gauge, t(lang, "testPing"), "") {
                        actions.onPingOne(cfg); onDismiss()
                    }
                    MenuOption(Icons.qr, t(lang, "qrCode"), "") {
                        actions.onSheet(Sheet.QrShow(cfg))
                    }
                    MenuOption(Icons.copy, t(lang, "copyLink"), "") {
                        copyToClipboard(ctx, cfg.link); onDismiss()
                        actions.onToast(t(lang, "copied"))
                    }
                    MenuOption(Icons.share, t(lang, "share"), "") {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, cfg.link)
                        }
                        ctx.startActivity(Intent.createChooser(send, cfg.name))
                        onDismiss()
                    }
                    MenuOption(Icons.edit, t(lang, "edit"), "") {
                        actions.onDialog(Dlg.EditConfig(cfg))
                    }
                    MenuOption(Icons.edit, t(lang, "rename"), "") {
                        actions.onDialog(Dlg.Rename(cfg))
                    }
                    MenuOption(Icons.trash, t(lang, "delete"), "", danger = true) {
                        actions.onDialog(
                            Dlg.Confirm(t(lang, "delOneTitle"), t(lang, "delOneText"), t(lang, "delete")) {
                                val removed = configs.firstOrNull { it.id == cfg.id }
                                configs.removeAll { it.id == cfg.id }
                                actions.onPersist()
                                actions.onToast(t(lang, "deletedOne"))
                                if (removed != null) {
                                    // Undo is offered through the toast in the host;
                                    // here we simply keep a copy reachable via backup.
                                }
                            }
                        )
                    }
                }
                is Sheet.Select -> {
                    SheetTitle(sheet.title)
                    sheet.options.forEach { (value, label) ->
                        MenuOption(
                            if (value == sheet.current) Icons.check else Icons.plus,
                            label, "", selected = value == sheet.current,
                        ) {
                            sheet.onPick(value); onDismiss()
                        }
                    }
                }
                is Sheet.Info -> {
                    SheetTitle(sheet.title)
                    Text(
                        sheet.body, color = tk.label, fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
                Sheet.QrScan -> QrScanSheet(lang, actions, onDismiss)
                is Sheet.QrShow -> {
                    SheetTitle(t(lang, "qrCode"))
                    Text(
                        t(lang, "qrViewText"), color = tk.label2, fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )
                    val bmp = remember(sheet.cfg.link) { qrBitmap(sheet.cfg.link) }
                    if (bmp != null) {
                        Image(
                            bmp.asImageBitmap(), contentDescription = sheet.cfg.name,
                            modifier = Modifier.size(240.dp).align(Alignment.CenterHorizontally)
                                .clip(RoundedCornerShape(22.dp)).background(Color.White)
                                .padding(12.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        sheet.cfg.name, color = tk.label, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Sheet.SplitApps -> SplitAppsSheet(lang, settings, actions)
                Sheet.KillSwitch -> {
                    SheetTitle(t(lang, "killSwitch"))
                    Text(
                        t(lang, "killSwitchNote"), color = tk.label, fontSize = 15.5.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                    MenuOption(Icons.settings, t(lang, "openSystemSettings"), "") {
                        runCatching { ctx.startActivity(Intent("android.net.vpn.SETTINGS")) }
                            .onFailure {
                                runCatching {
                                    ctx.startActivity(Intent(AndroidSettings.ACTION_VPN_SETTINGS))
                                }
                            }
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun QrScanSheet(lang: String, actions: Actions, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    SheetTitle(t(lang, "qrTitle"))
    Text(
        t(lang, "qrText"), color = tk.label2, fontSize = 14.sp,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(14.dp))
    if (granted) {
        Box(
            Modifier.fillMaxWidth().height(320.dp).padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(26.dp)).background(Color.Black),
        ) {
            QrScanner(onResult = { text ->
                onDismiss()
                if (text.isBlank()) actions.onToast(t(lang, "invalidLink"))
                else actions.onPreviewImport(text, "", "")
            })
        }
    } else {
        Text(
            t(lang, "camDenied"), color = tk.label2, fontSize = 14.5.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
        )
    }
    Spacer(Modifier.height(10.dp))
    MenuOption(Icons.clip, t(lang, "pasteInstead"), "") {
        actions.onDialog(Dlg.Paste())
    }
}

@Composable
private fun SplitAppsSheet(lang: String, settings: Settings, actions: Actions) {
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    val apps = remember {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .filter { it.first != ctx.packageName }
            .sortedBy { it.second.lowercase() }
    }
    val splitWarnings by VpnState.splitWarnings.collectAsState()
    val installed = remember(apps) { apps.map { it.first }.toSet() }
    val invalidChosen = settings.splitApps.filter { it !in installed }
    SheetTitle(t(lang, "splitPick"))
    Text(
        t(lang, "splitEmpty"), color = tk.label2, fontSize = 13.5.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
    )
    val warnings = (splitWarnings + invalidChosen).distinct()
    if (warnings.isNotEmpty()) {
        Text(
            t(lang, "splitWarnings") + "\n" + warnings.joinToString("\n"),
            color = tk.red, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
        )
        warnings.forEach { pkg ->
            MenuOption(Icons.trash, pkg, t(lang, "delete"), danger = true) {
                actions.onUpdateSettings { splitApps.remove(pkg) }
            }
        }
    }
    Column(Modifier.height(420.dp).verticalScroll(rememberScrollState())) {
        apps.forEach { (pkg, label) ->
            val on = pkg in settings.splitApps
            Row(
                Modifier.fillMaxWidth().clickable {
                    actions.onUpdateSettings {
                        splitTunneling = true
                        if (on) splitApps.remove(pkg) else splitApps.add(pkg)
                    }
                }.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
                        .background(if (on) tk.accent else tk.fieldBg),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) StrokeIcon(Icons.check, Color.White, 16.dp, strokeWidth = 2.8f)
                }
                Text(label, color = tk.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun SheetTitle(text: String) {
    val tk = LocalTokens.current
    Text(
        text, color = tk.label2, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

@Composable
internal fun MenuOption(
    icon: List<String>, label: String, sub: String,
    danger: Boolean = false, selected: Boolean = false,
    onClick: () -> Unit,
) {
    val tk = LocalTokens.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(12.dp))
                .background(if (danger) tk.red.copy(alpha = 0.12f) else tk.fieldBg),
            contentAlignment = Alignment.Center,
        ) {
            StrokeIcon(icon, if (danger) tk.red else tk.accent, 19.dp, strokeWidth = 2.1f)
        }
        Column(Modifier.weight(1f)) {
            Text(
                label,
                color = when {
                    danger -> tk.red
                    selected -> tk.accent
                    else -> tk.label
                },
                fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold,
            )
            if (sub.isNotBlank()) Text(
                sub, color = tk.label2, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }
        if (selected) StrokeIcon(Icons.check, tk.accent, 20.dp, strokeWidth = 2.6f)
    }
}

@Composable
internal fun DialogHost(
    dialog: Dlg,
    lang: String,
    settings: Settings,
    configs: MutableList<ServerConfig>,
    actions: Actions,
    onDismiss: () -> Unit,
) {
    val tk = LocalTokens.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .liquidGlass(RoundedCornerShape(30.dp), surface = tk.sheetBg)
                .padding(22.dp),
        ) {
            when (dialog) {
                is Dlg.Paste -> {
                    var link by remember { mutableStateOf("") }
                    var name by remember { mutableStateOf("") }
                    var host by remember { mutableStateOf("") }
                    var port by remember { mutableStateOf("443") }
                    var uuid by remember { mutableStateOf("") }
                    DialogTitle(
                        if (dialog.proto != null) "${t(lang, "add")} ${dialog.proto}"
                        else t(lang, "pasteTitle")
                    )
                    DialogText(
                        if (dialog.proto != null) t(lang, "protoText") else t(lang, "pasteText")
                    )
                    FieldLabel(t(lang, "linkLabel"))
                    GlassField(link, { link = it }, "vless://…", ltr = true, multiline = true)
                    if (dialog.proto == "VLESS") {
                        Spacer(Modifier.height(12.dp))
                        FieldLabel(t(lang, "manualVless"))
                        GlassField(host, { host = it }, t(lang, "hostLabel"), ltr = true)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                GlassField(port, { port = it.filter { c -> c.isDigit() } }, t(lang, "portLabel"), ltr = true)
                            }
                            Box(Modifier.weight(2f)) {
                                GlassField(uuid, { uuid = it }, t(lang, "uuidLabel"), ltr = true)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "nameLabel"))
                    GlassField(name, { name = it }, t(lang, "namePh"))
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "add")) {
                        val manual = if (dialog.proto == "VLESS" && link.isBlank() &&
                            host.isNotBlank() && uuid.isNotBlank()
                        ) {
                            val pNum = port.toIntOrNull()?.takeIf { it in 1..65535 }
                            if (pNum == null) null else {
                                val label = URLEncoder.encode(
                                    name.ifBlank { host.trim() }, "UTF-8",
                                ).replace("+", "%20")
                                "vless://${uuid.trim()}@${host.trim()}:$pNum" +
                                    "?encryption=none&security=tls&type=tcp#$label"
                            }
                        } else null
                        val input = manual ?: link.trim()
                        if (input.isBlank()) {
                            actions.onToast(t(lang, "invalidLink"))
                        } else if (dialog.proto != null && manual == null) {
                            // Keep only the chosen protocol, then preview.
                            val report = ImportEngine.parse(input, configs.map { it.link }.toSet())
                            val kept = report.candidates.filter { it.protocol == dialog.proto }
                            if (kept.isEmpty() && report.candidates.isNotEmpty()) {
                                actions.onToast(t(lang, "invalidLink"))
                            } else {
                                onDismiss()
                                actions.onDialog(
                                    Dlg.ImportPreview(
                                        ImportReport(report.format, kept, report.invalid, report.duplicates, report.errors), "", "",
                                    )
                                )
                            }
                        } else {
                            onDismiss()
                            actions.onPreviewImport(input, "", "")
                        }
                    }
                }
                Dlg.Subscription -> {
                    var url by remember { mutableStateOf("") }
                    var name by remember { mutableStateOf("") }
                    var userAgent by remember { mutableStateOf("") }
                    var headers by remember { mutableStateOf("") }
                    DialogTitle(t(lang, "subTitle"))
                    DialogText(t(lang, "subText"))
                    FieldLabel(t(lang, "subUrlLabel"))
                    GlassField(url, { url = it }, "https://…", ltr = true)
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "subNameLabel"))
                    GlassField(name, { name = it }, t(lang, "subNamePh"))
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "userAgentLabel"))
                    GlassField(userAgent, { userAgent = it }, "ProNet/1.0.0", ltr = true)
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "headersLabel"))
                    GlassField(headers, { headers = it }, "{\"x-token\":\"…\"}", ltr = true, multiline = true)
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "add")) {
                        val u = url.trim()
                        val headersOk = headers.isBlank() ||
                            runCatching { JSONObject(headers.trim()) }.isSuccess
                        when {
                            !u.startsWith("http://") && !u.startsWith("https://") ->
                                actions.onToast(t(lang, "invalidUrl"))
                            !headersOk -> actions.onToast(t(lang, "headersInvalid"))
                            else -> {
                                val groupName = name.ifBlank { hostLabel(u) }
                                actions.onAddSubscription(
                                    SubscriptionGroup(
                                        name = groupName, url = u,
                                        userAgent = userAgent.trim(),
                                        headersJson = headers.trim(),
                                    )
                                )
                                onDismiss()
                            }
                        }
                    }
                }
                is Dlg.EditConfig -> {
                    var name by remember { mutableStateOf(dialog.cfg.name) }
                    var link by remember { mutableStateOf(dialog.cfg.link) }
                    DialogTitle(t(lang, "edit"))
                    DialogText(t(lang, "editText"))
                    FieldLabel(t(lang, "nameLabel"))
                    GlassField(name, { name = it }, t(lang, "namePh"))
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "linkLabel"))
                    GlassField(link, { link = it }, "vless://…", ltr = true, multiline = true)
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "save")) {
                        val l = link.trim()
                        val problem = ConfigParser.validate(l)
                        if (problem != null) {
                            actions.onToast(problem)
                        } else {
                            val idx = configs.indexOfFirst { it.id == dialog.cfg.id }
                            if (idx >= 0) configs[idx] = configs[idx].copy(
                                name = name.ifBlank { dialog.cfg.name },
                                link = l, protocol = ConfigParser.protocolOf(l),
                            )
                            actions.onPersist()
                            actions.onToast(t(lang, "edited"))
                            onDismiss()
                        }
                    }
                }
                is Dlg.Rename -> {
                    var name by remember { mutableStateOf(dialog.cfg.name) }
                    DialogTitle(t(lang, "rename"))
                    FieldLabel(t(lang, "nameLabel"))
                    GlassField(name, { name = it }, t(lang, "namePh"))
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "save")) {
                        val idx = configs.indexOfFirst { it.id == dialog.cfg.id }
                        if (idx >= 0 && name.isNotBlank()) {
                            configs[idx] = configs[idx].copy(name = name.trim())
                        }
                        actions.onPersist()
                        actions.onToast(t(lang, "renamed"))
                        onDismiss()
                    }
                }
                Dlg.Dns -> {
                    var dns by remember { mutableStateOf(settings.customDns) }
                    DialogTitle("DNS")
                    DialogText(t(lang, "dnsDialogText"))
                    GlassField(dns, { dns = it }, "1.1.1.1", ltr = true)
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "save")) {
                        val v = dns.trim()
                        val valid = v.matches(
                            Regex("^((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)$")
                        ) || v.contains(':')
                        if (!valid) actions.onToast(t(lang, "dnsInvalid"))
                        else {
                            actions.onUpdateSettings { customDns = v }
                            onDismiss()
                        }
                    }
                }
                is Dlg.Confirm -> {
                    DialogTitle(dialog.title)
                    DialogText(dialog.body)
                    Spacer(Modifier.height(10.dp))
                    SaveButton(dialog.actionLabel, danger = true) {
                        dialog.onConfirm()
                        onDismiss()
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
                }
                is Dlg.ImportPreview -> {
                    val report = dialog.report
                    DialogTitle(t(lang, "importPreview"))
                    DialogText(
                        "${Strings.num(lang, report.candidates.size)} ${t(lang, "willAdd")}" +
                            " · ${Strings.num(lang, report.invalid)} ${t(lang, "invalidCount")}" +
                            " · ${Strings.num(lang, report.duplicates)} ${t(lang, "duplicateCount")}" +
                            if (report.format.toString().isNotBlank())
                                "\n${report.format}" else ""
                    )
                    if (report.candidates.isEmpty()) {
                        Text(
                            t(lang, "nothingToImport"), color = tk.red, fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                    } else {
                        Column(
                            Modifier.fillMaxWidth().height(220.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            report.candidates.take(100).forEach { c ->
                                Row(
                                    Modifier.fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            c.name.ifBlank { c.host },
                                            color = tk.label, fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Bold, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            c.protocol +
                                                if (c.host.isNotBlank()) " · ${c.host}" else "",
                                            color = tk.label2, fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    StrokeIcon(Icons.check, tk.green, 17.dp, strokeWidth = 2.6f)
                                }
                            }
                            if (report.candidates.size > 100) Text(
                                "+${Strings.num(lang, report.candidates.size - 100)}…",
                                color = tk.label2, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    if (report.errors.isNotEmpty()) {
                        Text(
                            report.errors.take(5).joinToString("\n"),
                            color = tk.red, fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.fillMaxWidth().height(64.dp)
                                .verticalScroll(rememberScrollState()),
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    if (report.candidates.isNotEmpty()) {
                        SaveButton(t(lang, "confirmImport")) {
                            actions.onConfirmImport(
                                report, dialog.groupId, dialog.groupName, dialog.pendingSub,
                            )
                            onDismiss()
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    CancelButton(lang) { onDismiss() }
                }
                is Dlg.RestoreChoice -> {
                    DialogTitle(t(lang, "restore"))
                    DialogText(dialog.summary + "\n" + t(lang, "restoreChoice"))
                    SaveButton(t(lang, "restoreMerge")) {
                        actions.onRestore(dialog.text, false, null)
                        onDismiss()
                    }
                    Spacer(Modifier.height(10.dp))
                    SaveButton(t(lang, "restoreReplace"), danger = true) {
                        actions.onRestore(dialog.text, true, null)
                        onDismiss()
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
                }
                is Dlg.RestorePassword -> {
                    var password by remember { mutableStateOf("") }
                    DialogTitle(t(lang, "restorePassword"))
                    DialogText(t(lang, "restorePasswordSub"))
                    GlassField(password, { password = it }, "••••••••", ltr = true)
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "restore")) {
                        if (password.isEmpty()) actions.onToast(t(lang, "wrongPassword"))
                        else {
                            // Encrypted backups still get merge/replace choice
                            // after a successful decrypt check in the host.
                            val plain = decryptBackup(dialog.text, password)
                            if (plain == null) actions.onToast(t(lang, "wrongPassword"))
                            else {
                                actions.onDialog(
                                    Dlg.RestoreChoice(plain, backupSummary(lang, plain))
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
                }
                Dlg.BackupExport -> {
                    var password by remember { mutableStateOf("") }
                    DialogTitle(t(lang, "backup"))
                    DialogText(t(lang, "backupPasswordSub"))
                    FieldLabel(t(lang, "backupPassword"))
                    GlassField(password, { password = it }, "••••••••", ltr = true)
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "backup")) {
                        actions.onExportBackup(password.ifEmpty { null })
                        onDismiss()
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
                }
            }
        }
    }
}

@Composable
private fun DialogTitle(text: String) {
    val tk = LocalTokens.current
    Text(
        text, color = tk.label, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun DialogText(text: String) {
    val tk = LocalTokens.current
    Text(
        text, color = tk.label2, fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun FieldLabel(text: String) {
    val tk = LocalTokens.current
    Text(
        text, color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, bottom = 7.dp),
    )
}

@Composable
private fun GlassField(
    value: String, onValue: (String) -> Unit, placeholder: String,
    ltr: Boolean = false, multiline: Boolean = false,
) {
    val tk = LocalTokens.current
    CompositionLocalProvider(
        LocalLayoutDirection provides if (ltr) LayoutDirection.Ltr else LocalLayoutDirection.current
    ) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(tk.fieldBg)
                .padding(horizontal = 17.dp, vertical = 15.dp),
        ) {
            if (value.isEmpty()) Text(
                placeholder, color = tk.label3, fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
            )
            BasicTextField(
                value = value, onValueChange = onValue,
                textStyle = TextStyle(
                    color = tk.label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium,
                ),
                singleLine = !multiline,
                maxLines = if (multiline) 4 else 1,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SaveButton(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
            .background(
                if (danger) Brush.linearGradient(listOf(Color(0xFFF0564F), Color(0xFFD92D20)))
                else Brush.linearGradient(listOf(Color(0xFF2F9DF0), Color(0xFF0A63D8)))
            )
            .clickable { onClick() }
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 16.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CancelButton(lang: String, onClick: () -> Unit) {
    val tk = LocalTokens.current
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
            .background(tk.fieldBg).clickable { onClick() }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(t(lang, "cancel"), color = tk.label, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
    }
}

internal fun copyToClipboard(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("ProNet", text))
}

internal fun hostLabel(url: String): String =
    runCatching { URL(url).host }.getOrNull()?.ifBlank { "Subscription" } ?: "Subscription"

/* ---------- Tools (real network checks) ---------- */

/** Bounded HTTP GET: timeouts, size cap, connection always closed. */
internal fun httpGetText(url: String, maxBytes: Int = 200_000): String {
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000; readTimeout = 10_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ProNet/1.0.0")
        }
        val code = conn.responseCode
        if (code !in 200..299) throw IllegalStateException("HTTP $code")
        val out = ByteArrayOutputStream()
        conn.inputStream.use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > maxBytes) break
            }
        }
        return out.toString("UTF-8")
    } finally {
        conn?.disconnect()
    }
}

internal suspend fun runTool(block: suspend () -> String): String =
    withContext(Dispatchers.IO) {
        runCatching {
            withTimeoutOrNull(45_000) { block() } ?: "Error: timed out"
        }.getOrElse { "Error: ${it.message}" }
    }

internal fun exitIpText(): String {
    val ip = httpGetText("https://api.ipify.org", 1_000).trim()
    val geo = runCatching {
        val o = JSONObject(httpGetText("https://ipapi.co/$ip/json/", 20_000))
        "${o.optString("country_name")} — ${o.optString("city")} · ${o.optString("org")}"
    }.getOrDefault("")
    return "IP: $ip\n$geo"
}

internal fun leakText(lang: String, settings: Settings): String {
    val connected = VpnState.state.value == ConnState.CONNECTED
    val ip = runCatching { httpGetText("https://api.ipify.org", 1_000).trim() }
        .getOrDefault("—")
    val v6 = runCatching {
        httpGetText("https://api6.ipify.org", 1_000).trim()
    }.getOrDefault(if (lang == "fa") "بدون IPv6 عمومی" else "No public IPv6")
    return listOf(
        "DNS: ${settings.customDns} · " +
            if (connected) t(lang, "diagTunnel") else t(lang, "diagDirect"),
        "IPv4: $ip",
        "IPv6: $v6",
        if (connected) {
            if (lang == "fa") "ترافیک از تونل می‌گذرد." else "Traffic passes through the tunnel."
        } else t(lang, "exitIpOff"),
    ).joinToString("\n")
}

internal fun speedText(lang: String): String {
    val bytes = 10_000_000
    var conn: HttpURLConnection? = null
    val down: Double
    try {
        conn = (URL("https://speed.cloudflare.com/__down?bytes=$bytes")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 30_000
        }
        if (conn.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${conn.responseCode}")
        }
        val start = System.currentTimeMillis()
        var read = 0L
        conn.inputStream.use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                read += n
                if (read > 50_000_000) break
            }
        }
        val sec = ((System.currentTimeMillis() - start) / 1000.0).coerceAtLeast(0.001)
        down = read * 8 / sec / 1_000_000
    } finally {
        conn?.disconnect()
    }
    val upBytes = 2_000_000
    var upConn: HttpURLConnection? = null
    val up: Double
    try {
        upConn = (URL("https://speed.cloudflare.com/__up")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000; readTimeout = 30_000
            setFixedLengthStreamingMode(upBytes)
        }
        val upStart = System.currentTimeMillis()
        upConn.outputStream.use { it.write(ByteArray(upBytes)) }
        if (upConn.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${upConn.responseCode}")
        }
        upConn.inputStream.use { input ->
            val buf = ByteArray(16 * 1024)
            var read = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                read += n
                if (read > 200_000) break
            }
        }
        val sec = ((System.currentTimeMillis() - upStart) / 1000.0).coerceAtLeast(0.001)
        up = upBytes * 8 / sec / 1_000_000
    } finally {
        upConn?.disconnect()
    }
    return if (lang == "fa")
        "دانلود: ${Strings.faNum(String.format(Locale.US, "%.1f", down))} Mbps\n" +
            "آپلود: ${Strings.faNum(String.format(Locale.US, "%.1f", up))} Mbps"
    else
        "Download: ${String.format(Locale.US, "%.1f", down)} Mbps\n" +
            "Upload: ${String.format(Locale.US, "%.1f", up)} Mbps"
}

internal fun pingText(lang: String): String {
    val hosts = listOf("1.1.1.1" to 443, "8.8.8.8" to 443, "www.google.com" to 443)
    return hosts.joinToString("\n") { (host, port) ->
        val times = mutableListOf<Long>()
        repeat(3) {
            runCatching {
                val t0 = System.currentTimeMillis()
                Socket().use { s -> s.connect(InetSocketAddress(host, port), 3000) }
                times += System.currentTimeMillis() - t0
            }
        }
        if (times.isEmpty()) "$host: —"
        else "$host: ${Strings.num(lang, times.average().roundToInt())} ms"
    }
}

/* ---------- Backup / restore ---------- */

internal fun settingsJson(s: Settings): String = JSONObject().apply {
    put("app", "ProNet"); put("kind", "settings"); put("version", 1)
    put("settings", JSONObject().apply {
        put("protocol", s.protocol); put("autoConnect", s.autoConnect)
        put("killSwitch", s.killSwitch); put("splitTunneling", s.splitTunneling)
        put("splitApps", JSONArray(s.splitApps.toList()))
        put("smartFast", s.smartFast); put("failover", s.failover); put("haptic", s.haptic)
        put("customDns", s.customDns); put("ipVersion", s.ipVersion)
        put("updateIntervalHours", s.updateIntervalHours)
        put("sniffing", s.sniffing); put("mux", s.mux); put("fragment", s.fragment)
        put("routingMode", s.routingMode); put("theme", s.theme); put("language", s.language)
    })
}.toString(2)

internal fun backupJson(
    configs: List<ServerConfig>,
    subscriptions: List<SubscriptionGroup>,
    s: Settings,
): String = JSONObject().apply {
    put("app", "ProNet"); put("kind", "backup"); put("version", 1)
    put("configs", JSONArray().apply {
        configs.forEach { c ->
            put(JSONObject().apply {
                put("name", c.name); put("link", c.link); put("protocol", c.protocol)
                put("group", c.group); put("groupId", c.groupId)
                put("favorite", c.favorite)
            })
        }
    })
    put("subscriptions", JSONArray().apply {
        subscriptions.forEach { sub ->
            put(
                JSONObject().put("id", sub.id).put("name", sub.name).put("url", sub.url)
                    .put("userAgent", sub.userAgent).put("headersJson", sub.headersJson)
            )
        }
    })
    put("settings", JSONObject(settingsJson(s)).getJSONObject("settings"))
}.toString(2)

/** A backup must identify itself, carry a supported version and fit. */
internal fun isBackup(text: String): Boolean {
    if (text.length > 5_000_000) return false
    val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return false
    if (root.optString("app") != "ProNet") return false
    if (root.optString("kind") !in listOf("backup", "settings")) return false
    val version = root.optInt("version", -1)
    return version in 1..1
}

internal fun isEncryptedBackup(text: String): Boolean {
    if (text.length > 5_000_000) return false
    val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return false
    return root.optString("format") == "pronet-backup-enc" &&
        root.optString("app") == "ProNet"
}

internal fun backupSummary(lang: String, text: String): String {
    val root = runCatching { JSONObject(text.trim()) }.getOrNull()
        ?: return t(lang, "invalidBackup")
    val nConfigs = root.optJSONArray("configs")?.length() ?: 0
    val nSubs = root.optJSONArray("subscriptions")?.length() ?: 0
    return if (lang == "fa")
        "${Strings.faNum(nConfigs)} کانفیگ · ${Strings.faNum(nSubs)} اشتراک"
    else "$nConfigs configs · $nSubs subscriptions"
}

internal fun restoreBackup(
    text: String,
    configs: MutableList<ServerConfig>,
    subscriptions: MutableList<SubscriptionGroup>,
): Boolean {
    if (!isBackup(text)) return false
    val root = JSONObject(text.trim())
    // Subscriptions first so configs can be matched to groups by id.
    root.optJSONArray("subscriptions")?.let { arr ->
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            if (url.isBlank()) continue
            val id = o.optString("id")
            if (subscriptions.any { it.url == url || (id.isNotEmpty() && it.id == id) }) continue
            subscriptions.add(
                SubscriptionGroup(
                    id = id.ifBlank { java.util.UUID.randomUUID().toString() },
                    name = o.optString("name", "Subscription"), url = url,
                    userAgent = o.optString("userAgent"),
                    headersJson = o.optString("headersJson"),
                )
            )
        }
    }
    root.optJSONArray("configs")?.let { arr ->
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val link = o.optString("link")
            if (link.isBlank() || configs.any { it.link == link }) continue
            if (ConfigParser.validate(link) != null) continue
            val groupName = o.optString("group")
            val groupId = o.optString("groupId").ifBlank {
                subscriptions.firstOrNull { it.name == groupName }?.id ?: ""
            }
            configs.add(
                ServerConfig(
                    name = o.optString("name", ConfigParser.nameOf(link, "Server")),
                    link = link,
                    protocol = o.optString("protocol", ConfigParser.protocolOf(link)),
                    group = groupName, groupId = groupId,
                    favorite = o.optBoolean("favorite"),
                )
            )
        }
    }
    return true
}

/* ----- encrypted backup: AES-256-GCM, PBKDF2-HMAC-SHA256 ----- */

private fun backupKey(password: String, salt: ByteArray): SecretKeySpec {
    val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
    val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(spec).encoded
    return SecretKeySpec(bytes, "AES")
}

internal fun encryptBackup(plain: String, password: String): String {
    val random = SecureRandom()
    val salt = ByteArray(16).also { random.nextBytes(it) }
    val iv = ByteArray(12).also { random.nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, backupKey(password, salt), GCMParameterSpec(128, iv))
    val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    return JSONObject().apply {
        put("app", "ProNet"); put("kind", "backup-enc")
        put("format", "pronet-backup-enc"); put("version", 1)
        put("kdf", "PBKDF2WithHmacSHA256"); put("iterations", 120_000)
        put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
        put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
        put("data", Base64.encodeToString(data, Base64.NO_WRAP))
    }.toString(2)
}

internal fun decryptBackup(text: String, password: String): String? = runCatching {
    val root = JSONObject(text.trim())
    if (root.optString("format") != "pronet-backup-enc") return null
    val salt = Base64.decode(root.optString("salt"), Base64.NO_WRAP)
    val iv = Base64.decode(root.optString("iv"), Base64.NO_WRAP)
    val data = Base64.decode(root.optString("data"), Base64.NO_WRAP)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, backupKey(password, salt), GCMParameterSpec(128, iv))
    String(cipher.doFinal(data), Charsets.UTF_8)
}.getOrNull()
