package com.pronet.android

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ContextWrapper
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import android.provider.Settings as AndroidSettings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.material3.ripple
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
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import libv2ray.Libv2ray
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.Authenticator
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocketFactory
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
    private val incomingText = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashLog.install(this)
        super.onCreate(savedInstanceState)
        // Extract geo data early so routing can use geosite rules.
        Thread { GeoData.ensure(applicationContext) }.start()
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads()
                    .detectDiskWrites().detectNetwork().penaltyLog().build()
            )
            android.os.StrictMode.setVmPolicy(
                android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects()
                    .detectActivityLeaks().penaltyLog().build()
            )
        }
        enableEdgeToEdge()
        // Notification permission is requested when the user connects,
        // not at startup (see toggleConnection).
        incomingText.value = extractIncomingText(intent)
        setContent {
            ProNetApp(incomingText.value) { incomingText.value = null }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingText.value = extractIncomingText(intent)
    }

    /** Share/deep-link payload. Only ever opens the import preview. */
    private fun extractIncomingText(intent: Intent?): String? {
        if (intent == null) return null
        val raw = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return null
                if (uri.scheme == "pronet") {
                    if (uri.host != "import") return null
                    uri.getQueryParameter("data")
                        ?: uri.getQueryParameter("text")
                        ?: uri.getQueryParameter("link")
                } else uri.toString()
            }
            else -> null
        }
        val clean = IntentValidator.sanitize(raw) ?: return null
        return clean.takeIf { IntentValidator.isAcceptable(it) }
    }
}

internal fun Context.findActivity(): ComponentActivity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? ComponentActivity
}

@Composable
fun ProNetApp(incomingText: String? = null, onIncomingConsumed: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(Store.loadSettings(ctx)) }
    var performanceMode by remember {
        mutableStateOf(Store.prefs(ctx).getBoolean("performanceMode", false))
    }
    var secureScreen by remember {
        mutableStateOf(Store.prefs(ctx).getBoolean("secureScreen", false))
    }
    var unlocked by remember {
        mutableStateOf(!Store.prefs(ctx).getBoolean("biometricLock", false))
    }
    val settingsSeq = remember { AtomicLong(0) }
    val dark = when (settings.theme) {
        "dark" -> true
        "light" -> false
        else -> if (settings.darkSchedule) {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            h >= 19 || h < 7
        } else isSystemInDarkTheme()
    }
    val lang = when (settings.language) {
        "fa", "en" -> settings.language
        else -> {
            val sys = Locale.getDefault().language
            if (sys == "fa" || sys == "en") sys else "fa"
        }
    }
    SideEffect {
        val window = ctx.findActivity()?.window ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }
    CompositionLocalProvider(
        LocalTokens provides tokens(dark),
        LocalPerformanceMode provides performanceMode,
        LocalIndication provides ripple(),
        LocalLayoutDirection provides if (lang == "fa") LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        ProNetBackground {
          if (!unlocked) {
            val activity = ctx.findActivity()
            LaunchedEffect(Unit) {
                if (activity != null) AppSecurity.authenticate(
                    activity, t(lang, "unlockTitle"), t(lang, "unlockSub"),
                ) { ok -> if (ok) unlocked = true }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("ProNet", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(18.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(LocalTokens.current.accent)
                            .clickable {
                                if (activity != null) AppSecurity.authenticate(
                                    activity, t(lang, "unlockTitle"), t(lang, "unlockSub"),
                                ) { ok -> if (ok) unlocked = true }
                            }
                            .padding(horizontal = 28.dp, vertical = 14.dp),
                    ) {
                        Text(t(lang, "unlockTitle"), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
          } else {
            MainScreen(
                settings, lang,
                performanceMode = performanceMode,
                onPerformanceMode = { v ->
                    performanceMode = v
                    Store.prefs(ctx).edit().putBoolean("performanceMode", v).apply()
                },
                secureScreen = secureScreen,
                onSecureScreen = { v ->
                    secureScreen = v
                    Store.prefs(ctx).edit().putBoolean("secureScreen", v).apply()
                },
                incomingText = incomingText,
                onIncomingConsumed = onIncomingConsumed,
                onSettingsCleared = {
                    settingsSeq.incrementAndGet()
                    settings = Settings()
                    performanceMode = false
                    secureScreen = false
                },
            ) { s ->
                settings = s
                val seq = settingsSeq.incrementAndGet()
                scope.launch(Dispatchers.IO) {
                    if (settingsSeq.get() == seq) Store.saveSettings(ctx, s)
                }
            }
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
    val onToastUndo: (String, () -> Unit) -> Unit = { _, _ -> },
    val onClearAll: () -> Unit = {},
    val onResetSettings: () -> Unit = {},
    val onServerTap: (ServerConfig) -> Unit = {},
    val onFetchAllSubs: () -> Unit = {},
    val onShareBackup: (String?) -> Unit = {},
    val onPerformanceMode: (Boolean) -> Unit = {},
    val onSecureScreen: (Boolean) -> Unit = {},
    val onApplySubDiff: (SubscriptionGroup, ImportReport, String?) -> Unit = { _, _, _ -> },
)

internal sealed class Sheet {
    data object Add : Sheet()
    data object More : Sheet()
    data class ConfigMenu(val cfg: ServerConfig) : Sheet()
    data class GroupMenu(val sub: SubscriptionGroup) : Sheet()
    data class Select(
        val title: String,
        val options: List<Pair<String, String>>,
        val current: String,
        val onPick: (String) -> Unit,
    ) : Sheet()
    data class Info(val title: String, val body: String, val copyable: Boolean = true) : Sheet()
    data class ConfigDetails(val cfg: ServerConfig) : Sheet()
    data object QrScan : Sheet()
    data class QrShow(val cfg: ServerConfig) : Sheet()
    data object SplitApps : Sheet()
    data object KillSwitch : Sheet()
    data object FakeGps : Sheet()
    data object Onboarding : Sheet()
}

internal sealed class Dlg {
    data class Paste(val proto: String? = null) : Dlg()
    data object Subscription : Dlg()
    data class EditSubscription(val sub: SubscriptionGroup) : Dlg()
    data class EditConfig(val cfg: ServerConfig) : Dlg()
    data class Rename(val cfg: ServerConfig) : Dlg()
    data object Dns : Dlg()
    /** Text setting editor; kind = "directDomains" | "tlsSni". */
    data class TextSetting(val kind: String) : Dlg()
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
    data class SubscriptionDiff(
        val sub: SubscriptionGroup,
        val report: ImportReport,
        val addedNames: List<String>,
        val removedNames: List<String>,
        val keptCount: Int,
        val userInfo: String?,
    ) : Dlg()
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MainScreen(
    settings: Settings,
    lang: String,
    performanceMode: Boolean = false,
    onPerformanceMode: (Boolean) -> Unit = {},
    secureScreen: Boolean = false,
    onSecureScreen: (Boolean) -> Unit = {},
    incomingText: String? = null,
    onIncomingConsumed: () -> Unit = {},
    onSettingsCleared: () -> Unit = {},
    onSettings: (Settings) -> Unit,
) {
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
    var chip by rememberSaveable { mutableStateOf("all") }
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
    var updateJob by remember { mutableStateOf<Job?>(null) }
    var switchJob by remember { mutableStateOf<Job?>(null) }
    var lastProbe by remember { mutableStateOf<String?>(null) }
    var settingsResetTick by remember { mutableStateOf(0) }
    val attemptGeneration = remember { AtomicLong(0) }
    val persistSeq = remember { AtomicLong(0) }
    val persistMutex = remember { Mutex() }
    var persistJob by remember { mutableStateOf<Job?>(null) }

    val connState by VpnState.state.collectAsState()
    // UI-side pause flag: the service owns the tunnel, this only
    // remembers which of PAUSE/RESUME the button sends next. Reset
    // whenever the tunnel is no longer connected.
    var paused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(connState) {
        if (connState != ConnState.CONNECTED) paused = false
    }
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
    fun persist() {
        val seq = persistSeq.incrementAndGet()
        val cfgSnapshot = configs.map { it.copy() }
        val subSnapshot = subscriptions.map { it.copy() }
        persistJob = scope.launch {
            persistMutex.withLock {
                withContext(Dispatchers.IO) {
                    if (persistSeq.get() == seq) {
                        Store.saveConfigs(ctx, cfgSnapshot)
                        Store.saveSubscriptions(ctx, subSnapshot)
                    }
                }
            }
        }
    }
    fun updateSettings(block: Settings.() -> Unit) {
        val copy = settings.copy(splitApps = settings.splitApps.toMutableSet())
        copy.block(); onSettings(copy)
    }
    fun groupConfigs(sub: SubscriptionGroup) = configs.filter {
        it.groupId == sub.id || (it.groupId.isEmpty() && sub.id.isNotEmpty() && it.group == sub.name)
    }

    val sensitiveScreen = secureScreen || sheet is Sheet.QrShow ||
        sheet is Sheet.ConfigDetails || dialog is Dlg.BackupExport ||
        dialog is Dlg.RestorePassword
    DisposableEffect(sensitiveScreen) {
        val window = ctx.findActivity()?.window
        if (sensitiveScreen) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (!secureScreen) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    /* ----- subscription fetch ----- */
    class SubFetch(
        val body: String?, val userInfo: String?, val error: String?,
    )

    suspend fun fetchSubBody(sub: SubscriptionGroup): SubFetch = withContext(Dispatchers.IO) {
        val rawUrl = sub.url.trim()
        if (rawUrl.startsWith("http://", ignoreCase = true) && !sub.allowInsecureHttp) {
            return@withContext SubFetch(null, null, t(lang, "httpSubRejected"))
        }
        if (!rawUrl.startsWith("https://", ignoreCase = true) &&
            !(sub.allowInsecureHttp && rawUrl.startsWith("http://", ignoreCase = true))) {
            return@withContext SubFetch(null, null, t(lang, "invalidUrl"))
        }
        var current = rawUrl
        var redirects = 0
        while (true) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000; readTimeout = 20_000
                    // Manual redirects: never follow an https -> http downgrade.
                    instanceFollowRedirects = false
                    setRequestProperty(
                        "User-Agent",
                        sub.userAgent.ifBlank { "ProNet/${Updater.currentVersionName(ctx)}" },
                    )
                    if (sub.headersJson.isNotBlank()) {
                        runCatching {
                            val h = JSONObject(sub.headersJson)
                            val sameHost = URL(current).host.equals(
                                URL(rawUrl).host, ignoreCase = true,
                            )
                            val blocked = setOf(
                                "host", "content-length", "connection",
                                "transfer-encoding", "te", "trailer", "upgrade",
                            )
                            val sensitive = setOf(
                                "authorization", "cookie", "x-api-key", "api-key",
                            )
                            var applied = 0
                            h.keys().forEach { k ->
                                val key = k.trim().lowercase()
                                val value = h.optString(k)
                                if (applied >= 20 || key in blocked ||
                                    (!sameHost && key in sensitive) ||
                                    value.length > 4096 ||
                                    value.any { it == '\r' || it == '\n' }
                                ) return@forEach
                                setRequestProperty(k.trim(), value); applied++
                            }
                        }
                    }
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    if (location.isNullOrBlank() || redirects >= 5) {
                        return@withContext SubFetch(
                            null, null, "${t(lang, "subHttpError")} (HTTP $code)",
                        )
                    }
                    val next = URL(URL(current), location)
                    if (next.protocol != "https" &&
                        !(sub.allowInsecureHttp && next.protocol == "http")) {
                        return@withContext SubFetch(null, null, t(lang, "httpSubRejected"))
                    }
                    current = next.toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    return@withContext SubFetch(
                        null, null, "${t(lang, "subHttpError")} (HTTP $code)",
                    )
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
                return@withContext SubFetch(out.toString("UTF-8"), userInfo, null)
            } catch (e: Exception) {
                return@withContext SubFetch(null, null, e.message ?: t(lang, "subFailed"))
            } finally {
                conn?.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        SubFetch(null, null, t(lang, "subFailed"))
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
        val existingLinks = configs.map { it.link }.toSet()
        val report = withContext(Dispatchers.IO) {
            ImportEngine.parse(fetched.body, existingLinks)
        }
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
            if (asUrl.protocol == "http") {
                showToast(t(lang, "httpSubRejected"))
                return
            }
            showToast(t(lang, "subDetected"))
            val sub = SubscriptionGroup(name = hostLabel(trimmed), url = trimmed)
            scope.launch { fetchForPreview(sub) }
            return
        }
        val existingLinks = configs.map { it.link }.toSet()
        scope.launch {
            val report = withContext(Dispatchers.IO) {
                ImportEngine.parse(input, existingLinks)
            }
            dialog = Dlg.ImportPreview(report, groupId, groupName)
        }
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

    /**
     * Applies a fetched subscription list as a diff: kept servers keep
     * their id, user-chosen name, favorite, ping and usage history; only
     * genuinely new links are added and vanished links removed.
     */
    fun applySubscriptionDiff(
        sub: SubscriptionGroup, report: ImportReport, userInfo: String?,
    ): String {
        applyUserInfo(sub, userInfo)
        val existing = groupConfigs(sub)
        val existingByLink = existing.associateBy { it.link }
        val candidateLinks = report.candidates.map { it.link }.toSet()
        val removed = existing.filter { it.link !in candidateLinks }
        val kept = existing.filter { it.link in candidateLinks }
        configs.removeAll { cfg -> removed.any { it.id == cfg.id } }
        var added = 0
        report.candidates.forEach { c ->
            val old = existingByLink[c.link]
            if (old != null) {
                val idx = configs.indexOfFirst { it.id == old.id }
                if (idx >= 0) {
                    // Preserve name/favorite/ping/lastUsed; refresh grouping.
                    configs[idx] = configs[idx].copy(
                        protocol = c.protocol, group = sub.name, groupId = sub.id,
                    )
                }
            } else if (configs.none { it.link == c.link }) {
                configs.add(
                    ServerConfig(
                        name = c.name.ifBlank { sub.name },
                        link = c.link, protocol = c.protocol,
                        group = sub.name, groupId = sub.id,
                    )
                )
                added++
            }
        }
        sub.lastUpdateAt = System.currentTimeMillis()
        persist()
        return "${t(lang, "subUpdated")} · " +
            "${Strings.num(lang, added)} ${t(lang, "subAdded")} · " +
            "${Strings.num(lang, removed.size)} ${t(lang, "subRemoved")} · " +
            "${Strings.num(lang, kept.size)} ${t(lang, "subKept")}" +
            if (report.invalid > 0) {
                " · ${Strings.num(lang, report.invalid)} ${t(lang, "invalidCount")}"
            } else ""
    }

    /**
     * Refresh an existing group, matched by groupId (not name).
     * Manual refreshes show a diff preview first; automatic ones apply
     * directly. Returns a toast message, or "" when a dialog was shown.
     */
    suspend fun fetchSubscription(
        sub: SubscriptionGroup, preview: Boolean = false,
    ): String {
        val fetched = fetchSubBody(sub)
        val body = fetched.body ?: return fetched.error ?: t(lang, "subFailed")
        val existing = groupConfigs(sub)
        val parsed = withContext(Dispatchers.IO) { ImportEngine.parse(body, emptySet()) }
        val report = if (sub.remarksFilter.isBlank()) parsed else {
            val rx = runCatching { Regex(sub.remarksFilter) }.getOrNull()
            if (rx == null) parsed else parsed.copy(
                candidates = parsed.candidates.filter { rx.containsMatchIn(it.name) }
            )
        }
        if (report.candidates.isEmpty()) {
            applyUserInfo(sub, fetched.userInfo)
            persist()
            return if (report.invalid > 0) t(lang, "subKeptOld") else t(lang, "subFailed")
        }
        // Partial safety: a shorter, partly-invalid list never silently
        // replaces the servers the user already has.
        if (report.candidates.size < existing.size && report.invalid > 0) {
            applyUserInfo(sub, fetched.userInfo)
            persist()
            return t(lang, "subKeptOld")
        }
        if (!preview) return applySubscriptionDiff(sub, report, fetched.userInfo)
        val existingLinks = existing.map { it.link }.toSet()
        val candidateLinks = report.candidates.map { it.link }.toSet()
        val addedNames = report.candidates
            .filter { it.link !in existingLinks }
            .map { it.name.ifBlank { it.host } }
        val removedNames = existing
            .filter { it.link !in candidateLinks }
            .map { it.name }
        val keptCount = existing.count { it.link in candidateLinks }
        if (addedNames.isEmpty() && removedNames.isEmpty()) {
            return applySubscriptionDiff(sub, report, fetched.userInfo)
        }
        dialog = Dlg.SubscriptionDiff(
            sub, report, addedNames, removedNames, keptCount, fetched.userInfo,
        )
        return ""
    }

    /* ----- ping ----- */
    suspend fun pingOne(cfg: ServerConfig): Long? {
        // Native probe is NOT safe concurrently (parallel measureOutboundDelay
        // crashed the process on device): one global permit for every caller
        // (single, test-all, background), whole body guarded.
        val ms: Long? = try {
          NativeProbeGate.withPermit {
            withContext(Dispatchers.IO) {
            val outbound = ConfigParser.toOutbound(cfg.link) ?: return@withContext null
            val probe = XrayConfig.probeConfig(outbound)
            var result: Long? = null
            for (url in listOf(
                "https://www.gstatic.com/generate_204",
                "https://cp.cloudflare.com/generate_204",
                "https://captive.apple.com/hotspot-detect.html",
            )) {
                result = runCatching {
                    Libv2ray.measureOutboundDelay(probe, url)
                }.getOrNull()?.takeIf { it > 0 }
                if (result != null) break
            }
            result
            }
          }
        } catch (e: CancellationException) { throw e }
          catch (e: Throwable) { CrashLog.record(ctx, "pingOne", e); null }
        val idx = configs.indexOfFirst { it.id == cfg.id }
        if (idx >= 0) configs[idx] = configs[idx].copy(
            pingMs = ms, lastTestAt = System.currentTimeMillis()
        )
        return ms
    }

    /** Parallel-safe TCP connect timing to the config endpoint; null when
     *  unreachable. Never touches the native core. */
    fun tcpPrecheckMs(cfg: ServerConfig): Long? {
        val outbound = runCatching { ConfigParser.toOutbound(cfg.link) }.getOrNull() ?: return null
        fun findAddr(o: org.json.JSONObject): Pair<String, Int>? {
            val addr = o.optString("address"); val port = o.optInt("port", 0)
            if (addr.isNotBlank() && port in 1..65535) return addr to port
            val ep = o.optString("endpoint")
            if (ep.isNotBlank()) {
                val h = ep.substringBeforeLast(':').trim('[', ']')
                val pp = ep.substringAfterLast(':').toIntOrNull()
                if (h.isNotBlank() && pp != null) return h to pp
            }
            val keys = o.keys()
            while (keys.hasNext()) {
                val v = o.opt(keys.next())
                if (v is org.json.JSONObject) findAddr(v)?.let { return it }
                if (v is org.json.JSONArray) for (i in 0 until v.length()) {
                    (v.opt(i) as? org.json.JSONObject)?.let { findAddr(it)?.let { r -> return r } }
                }
            }
            return null
        }
        val (host, port) = findAddr(outbound) ?: return null
        val t0 = System.nanoTime()
        return runCatching {
            Socket().use { it.connect(InetSocketAddress(host, port), 1200) }
            ((System.nanoTime() - t0) / 1_000_000).coerceAtLeast(1)
        }.getOrNull()
    }

    fun pingAll() {
        if (busy) return
        if (NativeProbeGate.vpnActive()) { showToast(t(lang, "disconnectFirst")); return }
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
                // Fast path: parallel TCP connect pre-check (24-way, 1.2s)
                // filters dead servers in seconds; the crash-prone native
                // probe stays strictly serial and only runs for reachable
                // servers, fastest TCP first.
                val doneCount = java.util.concurrent.atomic.AtomicInteger(0)
                var done = 0
                val tcpSem = Semaphore(24)
                val reachable = coroutineScope {
                    targets.map { cfg ->
                        async(Dispatchers.IO) {
                            tcpSem.withPermit {
                                ensureActive()
                                val tcp = tcpPrecheckMs(cfg)
                                if (tcp == null) {
                                    val idx = configs.indexOfFirst { it.id == cfg.id }
                                    if (idx >= 0) configs[idx] = configs[idx].copy(
                                        pingMs = null, lastTestAt = System.currentTimeMillis())
                                    pingProgress = doneCount.incrementAndGet() to targets.size
                                }
                                cfg to tcp
                            }
                        }
                    }.awaitAll()
                }.filter { it.second != null }.sortedBy { it.second }
                for ((cfg, _) in reachable) {
                    ensureActive()
                    pingOne(cfg)
                    pingProgress = doneCount.incrementAndGet() to targets.size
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
    fun candidates(preferredId: String? = null): List<ServerConfig> =
        ConnectCandidates.select(
            configs, preferredId, selectedId, settings.smartFast,
            wireguardOnly = settings.protocol == "wireguard",
            quarantinedIds = VpnState.quarantinedIds.value,
        )

    /** Non-blocking ping refresh after a successful connect: capped,
     *  silent, cancellable via pingJob; never gates connecting. */
    fun refreshPingsInBackground() {
        if (NativeProbeGate.vpnActive()) return
        if (pingJob?.isActive == true) return
        val now = System.currentTimeMillis()
        val stale = configs.filter { now - it.lastTestAt > 10 * 60_000 }
            .sortedBy { it.pingMs ?: Long.MAX_VALUE }.take(48)
        if (stale.isEmpty()) return
        pingJob = scope.launch {
            try {
                val sem = Semaphore(1)
                coroutineScope {
                    stale.map { cfg -> async { sem.withPermit { pingOne(cfg) } } }.awaitAll()
                }
                persist()
            } catch (e: CancellationException) {
                persist(); throw e
            } finally { pingJob = null }
        }
    }

    fun stopService() {
        ctx.startService(Intent(ctx, ProNetVpnService::class.java).apply {
            action = ProNetVpnService.ACTION_STOP
        })
    }

    /** Pause/resume the live tunnel without disconnecting it. */
    fun togglePause() {
        if (connState != ConnState.CONNECTED) return
        haptic()
        val action = if (paused) {
            "com.pronet.android.RESUME"
        } else {
            "com.pronet.android.PAUSE"
        }
        runCatching {
            ctx.startService(Intent(ctx, ProNetVpnService::class.java).apply {
                this.action = action
            })
        }
        paused = !paused
        showToast(t(lang, if (paused) "paused" else "connected"))
    }

    /**
     * One connection attempt. Stale-state guard: the attempt carries a
     * local generation + request id (sent as an intent extra and compared
     * with VpnState.requestId when the core exposes it); a superseded
     * attempt never stops or fails the newer one. A CONNECTED core is
     * verified through the tunnel's SOCKS inbound against several
     * endpoints; failing that probe only triggers failover when another
     * candidate remains, otherwise the connection stays up with a
     * precise warning instead of being torn down on one check.
     */
    suspend fun attemptConnect(
        cfg: ServerConfig, generation: Long, isLast: Boolean,
    ): Boolean {
        val requestId = java.util.UUID.randomUUID().toString()
        val json = withContext(Dispatchers.IO) {
            XrayConfig.buildForLink(
                cfg.link, settings.customDns,
                ipv6 = settings.ipVersion != "ipv4" && !settings.preventIpv6Leak,
                sniffing = settings.sniffing, mux = settings.mux, fragment = settings.fragment,
                bypassLan = settings.routingMode == "bypassLan",
                mtu = settings.mtu,
                dnsServers = settings.dnsServers(),
                routingMode = settings.routingMode,
                directDomains = settings.directDomains,
                tlsSniOverride = settings.tlsSniOverride,
                tlsAlpn = settings.tlsAlpn,
                tlsFingerprint = settings.tlsFingerprint,
                tlsAllowInsecure = settings.tlsAllowInsecure,
                adBlock = settings.adBlock,
                preventIpv6Leak = settings.preventIpv6Leak,
                bypassBittorrent = settings.bypassBittorrent,
                blockUdp443 = settings.blockUdp443,
                blockAdsGeosite = settings.blockAdsGeosite,
                directLan = settings.directLan,
                bypassIran = settings.bypassIran,
                httpProxy = settings.httpProxy,
                httpProxyPort = settings.httpProxyPort,
                autoOptimize = settings.autoOptimize,
                obfuscation = settings.obfuscation,
                muxConcurrency = settings.muxConcurrency,
                muxXudpConcurrency = settings.muxXudpConcurrency,
                muxQuicReject = settings.muxQuicReject,
            )
        } ?: run {
            lastProbe = t(lang, "invalidConfig")
            return false
        }
        if (attemptGeneration.get() != generation) return false
        val initialError = VpnState.errorMessage.value
        val intent = Intent(ctx, ProNetVpnService::class.java).apply {
            // Proxy-only: core + loopback SOCKS/HTTP, no TUN/VPN permission.
            action = if (settings.proxyMode == "proxy") {
                ProNetVpnService.ACTION_PROXY_START
            } else {
                ProNetVpnService.ACTION_START
            }
            putExtra(ProNetVpnService.EXTRA_CONFIG, json)
            putExtra(ProNetVpnService.EXTRA_NAME, cfg.name)
            putExtra(ProNetVpnService.EXTRA_ID, cfg.id)
            putExtra(QuickConnect.EXTRA_REQUEST_ID, requestId)
            putExtra(ProNetVpnService.EXTRA_LINK, cfg.link)
        }
        try {
            ContextCompat.startForegroundService(ctx, intent)
        } catch (e: Throwable) {
            lastProbe = e.message?.take(160) ?: t(lang, "connectTimeout")
            return false
        }

        var seenConnecting = false
        var result: ConnState? = null
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            if (attemptGeneration.get() != generation) return false
            val coreRequest = vpnStateField("requestId") as? String
            val requestMatches = coreRequest == null || coreRequest == requestId
            val state = VpnState.state.value
            if (state == ConnState.CONNECTING || state == ConnState.RECONNECTING) {
                seenConnecting = true
            }
            val activeMatches = VpnState.activeConfigId.value == cfg.id
            when {
                state == ConnState.CONNECTED && requestMatches &&
                    (activeMatches || VpnState.activeConfigId.value == null) -> {
                    result = state; break
                }
                state == ConnState.ERROR && requestMatches &&
                    (seenConnecting || VpnState.errorMessage.value != initialError) -> {
                    result = state; break
                }
                state == ConnState.CONNECTED && !requestMatches -> {
                    // A newer attempt owns the tunnel now.
                    return false
                }
            }
            delay(100)
        }
        if (attemptGeneration.get() != generation) return false
        if (result == null) {
            lastProbe = t(lang, "connectTimeout")
            // Timeout cancels this attempt only, never a newer one.
            if (VpnState.activeConfigId.value == cfg.id ||
                VpnState.state.value == ConnState.CONNECTING
            ) stopService()
            return false
        }
        if (result != ConnState.CONNECTED) {
            val stage = Strings.stageLabel(lang, VpnState.errorStage.value)
            lastProbe = listOf(stage, VpnState.errorMessage.value)
                .filter { !it.isNullOrBlank() }.joinToString(": ")
            return false
        }

        val probe = runCatching { probeTunnel(lang) }.getOrElse { ProbeResult(false, null, null, it.message ?: "probe") }
        if (attemptGeneration.get() != generation) return false
        if (VpnState.state.value != ConnState.CONNECTED ||
            (VpnState.activeConfigId.value != null &&
                VpnState.activeConfigId.value != cfg.id)
        ) return false
        val idx = configs.indexOfFirst { it.id == cfg.id }
        if (probe.ok) {
            lastProbe = "${t(lang, "probeOk")} · ${probe.endpoint} · " +
                "${Strings.num(lang, probe.latencyMs ?: 0)} ms"
            // Tunnel probe latency is not server ping; never overwrite pingMs.
            if (idx >= 0) configs[idx] = configs[idx].copy(
                lastUsedAt = System.currentTimeMillis(),
            )
            persist()
            return true
        }
        lastProbe = "${t(lang, "probeFailed")}: ${probe.error}"
        if (idx >= 0) configs[idx] = configs[idx].copy(
            lastUsedAt = System.currentTimeMillis(),
        )
        persist()
        if (isLast) {
            // Keep the healthy-looking tunnel; warn precisely instead of
            // disconnecting because test endpoints were unreachable.
            showToast("${t(lang, "probeWarning")} (${probe.error})")
            return true
        }
        stopService()
        withTimeoutOrNull(3_000) {
            VpnState.state.first {
                it == ConnState.DISCONNECTED || it == ConnState.ERROR
            }
        }
        return false
    }

    fun connect(preferredId: String? = null) {
        if (connectJob?.isActive == true) return
        if (candidates(preferredId).isEmpty()) {
            scope.launch { pager.animateScrollToPage(0, animationSpec = tween(420, easing = FastOutSlowInEasing)) }
            showToast(t(lang, "emptyMineTitle"))
            return
        }
        val generation = attemptGeneration.incrementAndGet()
        connectJob = scope.launch {
            try {
                var connected = false
                val list = candidates(preferredId)
                val deadline = System.currentTimeMillis() + ConnectCandidates.OVERALL_TIMEOUT_MS
                for ((i, cfg) in list.withIndex()) {
                    ensureActive()
                    if (System.currentTimeMillis() > deadline) {
                        lastProbe = t(lang, "connectTimeout"); break
                    }
                    if (attemptGeneration.get() != generation) break
                    val isLast = !settings.failover || i == list.lastIndex
                    if (attemptConnect(cfg, generation, isLast)) {
                        connected = true; break
                    }
                    if (isLast) break
                    VpnState.state.value = ConnState.RECONNECTING
                    delay(500)
                }
                if (connected) { haptic() } // no native probes while core runs: crashed on device
                else if (attemptGeneration.get() == generation) {
                    if (VpnState.state.value == ConnState.RECONNECTING ||
                        VpnState.state.value == ConnState.CONNECTING
                    ) {
                        VpnState.state.value = ConnState.ERROR
                    }
                    lastProbe?.takeIf { it.isNotBlank() }?.let { showToast(it) }
                }
            } catch (e: CancellationException) {
                if (attemptGeneration.get() == generation) stopService()
                throw e
            } catch (e: Throwable) {
                // Never let a connect failure kill the app: surface it.
                if (attemptGeneration.get() == generation) {
                    VpnState.state.value = ConnState.ERROR
                    lastProbe = e.message?.take(160) ?: t(lang, "connectTimeout")
                    showToast(lastProbe!!)
                    runCatching { stopService() }
                }
            } finally {
                if (attemptGeneration.get() == generation) connectJob = null
            }
        }
    }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { if (it.resultCode == android.app.Activity.RESULT_OK) connect() }

    fun connectWithVpnPermission(preferredId: String? = null) {
        try {
            if (settings.proxyMode == "proxy") {
                connect(preferredId) // proxy-only needs no VPN permission
                return
            }
            val prepare = VpnService.prepare(ctx)
            if (prepare != null) vpnPermission.launch(prepare) else connect(preferredId)
        } catch (e: Throwable) {
            CrashLog.record(ctx, "connectWithVpnPermission", e)
            VpnState.state.value = ConnState.ERROR
            showToast(e.message?.take(160) ?: t(lang, "connectTimeout"))
        }
    }

    // Notification permission is asked here, at first connect, never at
    // startup; declining it does not block the VPN itself.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { connectWithVpnPermission() }

    fun toggleConnection() {
        haptic()
        when (connState) {
            // Taps during CONNECTING / RECONNECTING cancel; during
            // DISCONNECTING they are ignored (no concurrent attempts).
            ConnState.CONNECTING, ConnState.RECONNECTING -> {
                attemptGeneration.incrementAndGet()
                switchJob?.cancel()
                connectJob?.cancel()
                pingJob?.cancel()
                stopService()
                showToast(t(lang, "cancelled"))
            }
            ConnState.DISCONNECTING -> Unit
            ConnState.CONNECTED -> {
                attemptGeneration.incrementAndGet()
                pingJob?.cancel()
                stopService()
            }
            else -> {
                if (connectJob?.isActive == true) return
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                        ctx, Manifest.permission.POST_NOTIFICATIONS,
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    connectWithVpnPermission()
                }
            }
        }
    }

    /** One-tap server switch: tapping another server while connected
     *  reconnects to it immediately instead of only selecting it. */
    fun onServerTap(cfg: ServerConfig) {
        val active = VpnState.activeConfigId.value
        val busyOrConnected = connState == ConnState.CONNECTED ||
            connState == ConnState.CONNECTING || connState == ConnState.RECONNECTING
        if (busyOrConnected && cfg.id != active) {
            selectedId = cfg.id
            Store.setSelectedId(ctx, cfg.id)
            showToast(t(lang, "switching"))
            val oldJob = connectJob
            switchJob?.cancel()
            switchJob = scope.launch {
                attemptGeneration.incrementAndGet()
                oldJob?.cancel()
                runCatching { oldJob?.join() }
                stopService()
                withTimeoutOrNull(3_000) {
                    VpnState.state.first {
                        it == ConnState.DISCONNECTED || it == ConnState.ERROR
                    }
                }
                delay(250)
                connectWithVpnPermission(preferredId = cfg.id)
            }
        } else if (busyOrConnected) {
            selectedId = cfg.id
            Store.setSelectedId(ctx, cfg.id)
        } else {
            val next = if (selectedId == cfg.id) null else cfg.id
            selectedId = next
            Store.setSelectedId(ctx, next)
        }
    }

    /* ----- update check ----- */
    fun checkUpdate(manual: Boolean) {
        if (updateBusy) return
        updateBusy = true
        scope.launch {
            try {
                val release = Updater.check(ctx, force = true)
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
        val metered = runCatching {
            val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
            cm?.isActiveNetworkMetered == true
        }.getOrDefault(false)
        if (!(settings.dataSaver && metered)) subscriptions.filter {
            it.enabled && it.enableUpdate && it.autoUpdate &&
                System.currentTimeMillis() - it.lastUpdateAt >
                it.autoUpdateIntervalMinutes.coerceAtLeast(15) * 60_000L
        }.forEach { fetchSubscription(it) }
        // Auto update-check at most once per 24 h, when enabled.
        if (Store.prefs(ctx).getBoolean("autoUpdateCheck", true)) {
            checkUpdate(manual = false)
        }
        // Surface the first expiry/traffic warning once per launch.
        subscriptions.firstNotNullOfOrNull { sub ->
            subscriptionWarning(lang, sub)?.let { sub.name to it }
        }?.let { (name, warning) -> showToast("$name · $warning") }
            ?: subscriptions.firstOrNull { sub ->
                SubscriptionHealth.isUnhealthy(configs.filter { it.groupId == sub.id })
            }?.let { showToast("${it.name} · ${t(lang, "subUnhealthy")}") }
        when {
            AppSecurity.signatureChanged(ctx) -> showToast(t(lang, "tamperWarning"))
            AppSecurity.isRooted() -> showToast(t(lang, "rootWarning"))
        }
        if (settings.autoConnect && configs.isNotEmpty() &&
            VpnState.state.value == ConnState.DISCONNECTED &&
            (settings.proxyMode == "proxy" || VpnService.prepare(ctx) == null)
        ) connect()
    }
    LaunchedEffect(Unit) {
        while (true) {
            usage = Store.todayUsageBytes(ctx)
            delay(2_000)
        }
    }
    LaunchedEffect(toast) {
        // Undo toasts stay longer so the action is actually reachable.
        if (toast != null) {
            delay(if (toast?.second != null) 7_000 else 3_600)
            toast = null
        }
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

    LaunchedEffect(incomingText) {
        val text = incomingText?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        onIncomingConsumed()
        showToast(t(lang, "deepLinkPreview"))
        handleImportedText(text)
    }

    fun doRestore(text: String, replace: Boolean, password: String?) {
        scope.launch {
            val plain = withContext(Dispatchers.IO) {
                if (isEncryptedBackup(text)) {
                    if (password.isNullOrEmpty()) null
                    else BackupCrypto.decrypt(text, password)
                } else text
            }
            if (plain == null) {
                if (password.isNullOrEmpty()) dialog = Dlg.RestorePassword(text)
                else showToast(t(lang, "wrongPassword"))
                return@launch
            }
            if (!isBackup(plain)) {
                showToast(t(lang, "invalidBackup")); return@launch
            }
            val cfgSnapshot: MutableList<ServerConfig> =
                if (replace) mutableListOf() else configs.toMutableList()
            val subSnapshot: MutableList<SubscriptionGroup> =
                if (replace) mutableListOf() else subscriptions.toMutableList()
            val ok = withContext(Dispatchers.IO) {
                restoreBackup(plain, cfgSnapshot, subSnapshot)
            }
            if (ok) {
                configs.clear(); configs.addAll(cfgSnapshot)
                subscriptions.clear(); subscriptions.addAll(subSnapshot)
                if (replace) {
                    selectedId = null
                    Store.setSelectedId(ctx, null)
                }
            }
            // Restore settings too (previously parsed but never applied),
            // including UI-only preferences carried in the backup.
            val restoredSettings = settingsFromBackup(plain)
            if (restoredSettings != null) {
                onSettings(restoredSettings)
                applyUiPrefsFromBackup(ctx, plain)
                onPerformanceMode(Store.prefs(ctx).getBoolean("performanceMode", false))
                onSecureScreen(Store.prefs(ctx).getBoolean("secureScreen", false))
                settingsResetTick++
            }
            persist()
            showToast(
                when {
                    !ok -> t(lang, "invalidBackup")
                    restoredSettings != null ->
                        "${t(lang, "restored")} · ${t(lang, "settingsRestored")}"
                    else -> t(lang, "restored")
                }
            )
        }
    }

    fun clearAllData() {
        attemptGeneration.incrementAndGet()
        switchJob?.cancel()
        connectJob?.cancel()
        pingJob?.cancel()
        updateJob?.cancel()
        stopService()
        configs.clear()
        subscriptions.clear()
        selectedId = null
        usage = 0
        chip = "all"
        sheet = null
        dialog = null
        updateRelease = null
        updateProgress = null
        lastProbe = null
        onSettingsCleared()
        settingsResetTick++
        val seq = persistSeq.incrementAndGet()
        persistJob?.cancel()
        scope.launch {
            persistMutex.withLock {
                withContext(Dispatchers.IO) { Store.clearAll(ctx) }
            }
            if (persistSeq.get() == seq) showToast(t(lang, "clearAllDone"))
        }
    }

    fun resetSettings() {
        onSettings(Settings())
        Store.prefs(ctx).edit()
            .remove("autoUpdateCheck").remove("dnsServers")
            .remove("splitReverse").apply()
        onPerformanceMode(false)
        onSecureScreen(false)
        settingsResetTick++
        showToast(t(lang, "resetDone"))
    }

    fun shareBackup(password: String?) {
        val cfgSnapshot = configs.map { it.copy() }
        val subSnapshot = subscriptions.map { it.copy() }
        scope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val plain = backupJson(cfgSnapshot, subSnapshot, settings, uiPrefsJson(ctx))
                    val content = password?.takeIf { it.isNotEmpty() }
                        ?.let { BackupCrypto.encrypt(plain, it) } ?: plain
                    val dir = File(ctx.cacheDir, "backups").apply { mkdirs() }
                    val file = File(dir, "pronet-backup.json")
                    file.writeText(content)
                    FileProvider.getUriForFile(
                        ctx, "${ctx.packageName}.fileprovider", file,
                    )
                }.getOrNull()
            }
            if (uri == null) {
                showToast(t(lang, "copyFailed"))
            } else {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ctx.startActivity(Intent.createChooser(send, t(lang, "shareBackup")))
            }
        }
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
            val plain = if (exportKind == "settings") {
                settingsJson(settings, uiPrefsJson(ctx))
            } else {
                backupJson(
                    configs.map { it.copy() }, subscriptions.map { it.copy() },
                    settings, uiPrefsJson(ctx),
                )
            }
            val content = exportPassword?.takeIf { it.isNotEmpty() }
                ?.let { BackupCrypto.encrypt(plain, it) } ?: plain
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
        onFetchSub = { sub ->
            scope.launch {
                val msg = fetchSubscription(sub, preview = true)
                if (msg.isNotBlank()) showToast(msg)
            }
        },
        onAddSubscription = { sub ->
            val existing = subscriptions.firstOrNull {
                it.url.trim().trimEnd('/') == sub.url.trim().trimEnd('/')
            }
            if (existing != null) {
                showToast(t(lang, "duplicateSubscription"))
                scope.launch {
                    val msg = fetchSubscription(existing, preview = true)
                    if (msg.isNotBlank()) showToast(msg)
                }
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
        onGoServers = { scope.launch { pager.animateScrollToPage(0, animationSpec = tween(420, easing = FastOutSlowInEasing)) } },
        onToastUndo = { msg, undo -> showToast(msg, undo) },
        onClearAll = { clearAllData() },
        onResetSettings = { resetSettings() },
        onServerTap = { cfg -> onServerTap(cfg) },
        onFetchAllSubs = {
            scope.launch {
                if (subscriptions.isEmpty()) {
                    showToast(t(lang, "noSub"))
                } else {
                    val messages = subscriptions.map { fetchSubscription(it) }
                    showToast(messages.filter { it.isNotBlank() }.joinToString(" · "))
                }
            }
        },
        onShareBackup = { password -> shareBackup(password) },
        onPerformanceMode = onPerformanceMode,
        onSecureScreen = onSecureScreen,
        onApplySubDiff = { sub, report, userInfo ->
            showToast(applySubscriptionDiff(sub, report, userInfo))
        },
    )

    BackHandler(enabled = pager.currentPage != 1 && sheet == null && dialog == null) {
        scope.launch { pager.animateScrollToPage(1, animationSpec = tween(420, easing = FastOutSlowInEasing)) }
    }
    LaunchedEffect(Unit) {
        if (!Store.prefs(ctx).getBoolean("onboardingSeen", false)) {
            Store.prefs(ctx).edit().putBoolean("onboardingSeen", true).apply()
            sheet = Sheet.Onboarding
        }
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()
            .padding(horizontal = 14.dp)
    ) {
        HeaderBubble(lang)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            HorizontalPager(state = pager, modifier = Modifier.weight(1f), beyondViewportPageCount = 1) { page ->
                CompositionLocalProvider(
                    LocalLayoutDirection provides
                        if (lang == "fa") LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                  Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val offset = kotlin.math.abs(
                            (pager.currentPage - page) + pager.currentPageOffsetFraction
                        ).coerceIn(0f, 1f)
                        alpha = 1f - 0.35f * offset
                        val sc = 1f - 0.04f * offset
                        scaleX = sc; scaleY = sc
                    }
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
                            session = sessionRx + sessionTx,
                            speedDown = speedDown, speedUp = speedUp,
                            probeNote = lastProbe,
                            paused = paused,
                            onPauseToggle = { togglePause() },
                            onToggle = { toggleConnection() },
                            onServerCard = { scope.launch { pager.animateScrollToPage(0, animationSpec = tween(420, easing = FastOutSlowInEasing)) } },
                        )
                        else -> SettingsScreen(
                            lang, settings, subscriptions, actions,
                            performanceMode = performanceMode,
                            secureScreen = secureScreen,
                            resetTick = settingsResetTick,
                        )
                    }
                  }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().navigationBarsPadding().displayCutoutPadding()) {
        TabBar(
            lang = lang,
            page = pager.currentPage,
            pagePosition = pager.currentPage + pager.currentPageOffsetFraction,
            onSelect = { scope.launch { pager.animateScrollToPage(it, animationSpec = tween(420, easing = FastOutSlowInEasing)) } },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        )
        toast?.let { (msg, undo) ->
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = BottomNavClearance)
                    .liquidGlass(RoundedCornerShape(999.dp), surface = tk.sheetBg)
                    .padding(horizontal = 20.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(msg, color = tk.label, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                if (undo != null) Box(
                    Modifier.minTouchTarget()
                        .semantics {
                            contentDescription = t(lang, "undo")
                            role = Role.Button
                        }
                        .clickable { undo(); toast = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        t(lang, "undo"), color = tk.accent, fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }

    pingProgress?.let { (done, total) ->
        Box(Modifier.fillMaxSize().navigationBarsPadding().displayCutoutPadding()) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = BottomNavClearance)
                    .solidCard(RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "${t(lang, "pingProgress")} ${Strings.num(lang, done)}/${Strings.num(lang, total)}",
                    color = tk.label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                )
                Box(
                    Modifier.minTouchTarget()
                        .semantics {
                            contentDescription = t(lang, "cancel")
                            role = Role.Button
                        }
                        .clickable { pingJob?.cancel() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        t(lang, "cancel"), color = tk.red, fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
    }

    updateRelease?.let { release ->
        Dialog(onDismissRequest = {
            // Dismissing during a download cancels it.
            if (updateProgress != null) {
                updateJob?.cancel()
                updateProgress = null
                showToast(t(lang, "downloadCancelled"))
            }
            updateRelease = null
        }) {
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
                if (release.apkSize > 0) DialogText(
                    "${t(lang, "downloadingSize")}: ${formatBytes(release.apkSize)}"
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
                            updateJob = scope.launch {
                                try {
                                    val apk = Updater.download(ctx, release) { f ->
                                        updateProgress = f
                                    }
                                    updateProgress = null
                                    updateRelease = null
                                    Updater.install(ctx, apk)
                                } catch (e: CancellationException) {
                                    updateProgress = null
                                    showToast(t(lang, "downloadCancelled"))
                                    throw e
                                } catch (e: Exception) {
                                    updateProgress = null
                                    showToast("${t(lang, "updateFailed")}: ${e.message}")
                                } finally {
                                    updateJob = null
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
                        Text(t(lang, "later"), color = tk.label, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(tk.fieldBg)
                            .semantics {
                                contentDescription = t(lang, "cancelDownload")
                                role = Role.Button
                            }
                            .clickable {
                                updateJob?.cancel()
                                updateProgress = null
                                updateRelease = null
                            }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            t(lang, "cancelDownload"), color = tk.red,
                            fontSize = 15.5.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }

    sheet?.let { s -> SheetHost(s, lang, settings, configs, subscriptions, actions) { sheet = null } }
    dialog?.let { d -> DialogHost(d, lang, settings, configs, subscriptions, actions) { dialog = null } }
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
                surface = if (tk.dark) Color(0xFF17356E).copy(alpha = 0.72f)
                else Color.White.copy(alpha = 0.55f),
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF37B6FF), Color(0xFF0A63D8))
                    )
                )
                .padding(5.dp),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.pronet_logo),
                contentDescription = "ProNet",
                modifier = Modifier.size(32.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            )
        }
        Column(Modifier.weight(1f)) {
            Text("ProNet", color = tk.label, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text("v${Updater.currentVersionName(ctx)}", color = tk.label2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        HeaderButton("Telegram") {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ProNety")))
        }
        HeaderButton("GitHub") {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/MrtinMlr/ProNet-Android")))
        }
    }
}

@Composable
private fun HeaderButton(kind: String, onClick: () -> Unit) {
    val tk = LocalTokens.current
    Box(
        Modifier.size(48.dp)
            .semantics { contentDescription = kind; role = Role.Button }
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(43.dp)
                .liquidGlass(
                    CircleShape,
                    surface = if (tk.dark) Color(0xFF2A4E8F).copy(alpha = 0.55f)
                    else Color.White.copy(alpha = 0.45f),
                    lensHeight = 10.dp, lensAmount = 20.dp,
                ),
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
}

/** Floating liquid-glass tab bar: Servers left, Home center, Settings right,
 *  with a hold-drag lens that follows the finger like the design page. */
@Composable
internal fun TabBar(lang: String, page: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, pagePosition: Float = page.toFloat()) {
    val tk = LocalTokens.current
    val scope = rememberCoroutineScope()
    val lensX = remember { Animatable(page.toFloat()) }
    val layoutDir = LocalLayoutDirection.current
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(pagePosition) {
        if (!held) lensX.snapTo(pagePosition.coerceIn(0f, 2f))
    }
    val tabs = listOf(
        Triple(Icons.globe, t(lang, "servers"), 0),
        Triple(Icons.power, t(lang, "home"), 1),
        Triple(Icons.settings, t(lang, "settings"), 2),
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Box(
        modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .liquidGlass(RoundedCornerShape(999.dp), surface = tk.tabbarBg, lensHeight = 18.dp, lensAmount = 36.dp)
            .padding(7.dp),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val tabW = maxWidth / 3
            val rtl = false
            Box(
                Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).offset {
                    val x = if (rtl) (2f - lensX.value) else lensX.value
                    IntOffset((x * tabW.toPx()).roundToInt(), 0)
                }
                    .size(width = tabW, height = 52.dp)
                    .scale(if (held) 1.06f else 1f)
                    .liquidGlass(
                        RoundedCornerShape(999.dp),
                        surface = tk.lensBg.copy(alpha = if (held) 0.72f else 0.95f),
                        lensHeight = 12.dp, lensAmount = 24.dp,
                    )
            )
        Row(Modifier.fillMaxWidth()) {
            tabs.forEach { (icon, label, index) ->
                val active = page == index
                val color = if (active) tk.accent else tk.label2
                Column(
                    Modifier.weight(1f).height(52.dp)
                        .semantics {
                            contentDescription = label
                            role = Role.Tab
                            selected = active
                            onClick(label) { onSelect(index); true }
                        }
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
                                val dir = 1f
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
                    Text(
                        label, color = color, fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        }
    }
    }
}

/** Maps raw core errors to one short user line; detail stays in Diagnostics. */
internal fun shortError(lang: String, raw: String): String {
    val r = raw.lowercase()
    val key = when {
        "geosite" in r || "geoip" in r -> "errGeo"
        "timed out" in r || "timeout" in r -> "errTimeout"
        "permission" in r -> "errPermission"
        "config" in r || "parse" in r || "invalid" in r -> "errConfig"
        else -> null
    }
    if (key != null) return t(lang, key)
    val first = raw.lineSequence().firstOrNull()?.trim().orEmpty()
    return if (first.length > 110) first.take(110).trimEnd() + "…" else first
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
    session: Long,
    speedDown: Long,
    speedUp: Long,
    probeNote: String? = null,
    paused: Boolean = false,
    onPauseToggle: () -> Unit = {},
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
    val statusTitle = when {
        connected && paused -> t(lang, "paused")
        else -> when (connState) {
            ConnState.CONNECTED -> t(lang, "connected")
            ConnState.CONNECTING -> t(lang, "connecting")
            ConnState.RECONNECTING -> t(lang, "reconnecting")
            ConnState.DISCONNECTING -> t(lang, "disconnecting")
            ConnState.ERROR -> t(lang, "failed")
            ConnState.DISCONNECTED -> t(lang, "notConnected")
        }
    }
    val statusSub = when {
        connected && paused -> t(lang, "pausedSub")
        connected && !probeNote.isNullOrBlank() &&
            probeNote.contains(t(lang, "probeFailed")) -> probeNote
        connected && connectedSince > 0 -> {
            val sec = ((now - connectedSince) / 1000).coerceAtLeast(0)
            val dur = String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, sec % 3600 / 60, sec % 60)
            dur
        }
        failed -> listOfNotNull(
            errorStage?.takeIf { it.isNotBlank() }
                ?.let { "${t(lang, "errorStage")}: ${Strings.stageLabel(lang, it)}" },
            // One short line only: full detail lives in Diagnostics.
            // (v16 showed the raw core error twice as a huge overlay.)
            errorMsg?.takeIf { it.isNotBlank() }?.let { shortError(lang, it) },
        ).distinct().joinToString(" · ")
        connecting || reconnecting -> listOfNotNull(
            errorStage?.takeIf { it.isNotBlank() }
                ?.let { Strings.stageLabel(lang, it) },
            t(lang, "tapToCancel"),
        ).joinToString(" · ")
        lastOk > 0 -> {
            val fmt = SimpleDateFormat(
                "HH:mm", if (lang == "fa") Locale("fa") else Locale.US,
            ).format(Date(lastOk))
            if (lang == "fa") "آخرین اتصال موفق ${Strings.faNum(fmt)}"
            else "Last connected $fmt"
        }
        else -> t(lang, "neverOk")
    }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    // Pause pill adds a row when connected; scroll sooner.
    val tallEnough = maxHeight > 700.dp
    Column(
        Modifier.fillMaxSize()
            .then(if (tallEnough) Modifier else Modifier.verticalScroll(rememberScrollState()))
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .padding(bottom = BottomNavClearance),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(14.dp))
        // Big connect button like the web page: vivid blue gradient
        // face disconnected, deep green face with a bright green
        // ring connected, white power glyph, glass sheen on top.
        // Static brushes only, so performance mode stays cheap.
        val faceBrush = when {
            connected && paused -> Brush.linearGradient(
                listOf(Color(0xFF8A93A6), Color(0xFF4A5266), Color(0xFF2A3040))
            )
            connected -> Brush.linearGradient(
                listOf(Color(0xFF2FAE62), Color(0xFF0E6B45), Color(0xFF063D2A))
            )
            reconnecting -> Brush.linearGradient(
                listOf(Color(0xFFFFC65C), Color(0xFFE8890C), Color(0xFF9A5A00))
            )
            failed -> Brush.linearGradient(
                listOf(Color(0xFFF0564F), Color(0xFFD92D20), Color(0xFF8F1D14))
            )
            else -> Brush.linearGradient(
                listOf(Color(0xFF6FB1FF), Color(0xFF1D5FE0), Color(0xFF0B2E7A))
            )
        }
        val ringBrush = when {
            connected && !paused -> Brush.linearGradient(
                listOf(Color(0xFF7DFFA8), Color(0xFF3DFF7A))
            )
            connected -> Brush.linearGradient(
                listOf(Color(0xFFFFC65C), Color(0xFFE8890C))
            )
            reconnecting -> Brush.linearGradient(
                listOf(Color(0xFFFFE3B3), Color(0xFFF5A83D))
            )
            failed -> Brush.linearGradient(
                listOf(Color(0xFFFFB3AE), Color(0xFFFF6B6B))
            )
            else -> Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = 0.85f),
                    Color(0xFF9CC4FF).copy(alpha = 0.45f),
                )
            )
        }
        Box(contentAlignment = Alignment.Center) {
            // Soft halo behind the ring.
            Box(
                Modifier.size(212.dp).clip(CircleShape)
                    .background(
                        when {
                            connected && !paused ->
                                Color(0xFF1FAE62).copy(alpha = 0.28f)
                            reconnecting || (connected && paused) ->
                                Color(0xFFE8890C).copy(alpha = 0.24f)
                            failed -> Color(0xFFD92D20).copy(alpha = 0.22f)
                            else -> tk.powerHalo
                        }
                    )
            )
            Box(
                Modifier.size(188.dp).scale(pulse)
                    .clip(CircleShape)
                    .background(faceBrush)
                    .border(
                        if (connected && !paused) 5.dp else 2.dp,
                        ringBrush, CircleShape,
                    )
                    .semantics {
                        contentDescription = statusTitle
                        role = Role.Button
                        stateDescription = statusSub
                    }
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center,
            ) {
                // Glass sheen across the top half.
                Box(
                    Modifier.size(188.dp).clip(CircleShape).background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.30f),
                                Color.Transparent,
                            )
                        )
                    )
                )
                if (busyState) {
                    Canvas(Modifier.size(164.dp).rotate(spin)) {
                        drawArc(
                            color = if (reconnecting) Color(0xFFFFE3B3)
                            else Color.White.copy(alpha = 0.9f),
                            startAngle = -90f, sweepAngle = 100f,
                            useCenter = false,
                            style = Stroke(5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
                        )
                    }
                }
                StrokeIcon(
                    if (connected && paused) Icons.pause else Icons.power,
                    if (connected && !paused) Color(0xFFD8FFE6) else Color.White,
                    76.dp, strokeWidth = 1.55f,
                )
            }
        }
        Spacer(Modifier.height(30.dp))
        Text(
            statusTitle,
            color = when {
                failed -> tk.red
                paused || reconnecting ||
                    connState == ConnState.DISCONNECTING -> tk.amber
                else -> tk.label
            },
            fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
        )
        if (statusSub.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                statusSub, color = tk.label2, fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        if (connected) {
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.heightIn(min = 48.dp)
                    .liquidGlass(RoundedCornerShape(999.dp), surface = tk.glassSurface)
                    .semantics {
                        contentDescription =
                            t(lang, if (paused) "resume" else "pause")
                        role = Role.Button
                    }
                    .clickable { onPauseToggle() }
                    .padding(horizontal = 22.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StrokeIcon(
                    if (paused) Icons.play else Icons.pause,
                    tk.label, 18.dp, strokeWidth = 2.4f,
                )
                Text(
                    t(lang, if (paused) "resume" else "pause"),
                    color = tk.label, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (failed) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFFF0564F), Color(0xFFD92D20))))
                    .semantics { contentDescription = t(lang, "retry"); role = Role.Button }
                    .clickable { onToggle() }
                    .padding(horizontal = 26.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(t(lang, "retry"), color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (tallEnough) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(24.dp))
        // Selected server card
        Row(
            Modifier.fillMaxWidth()
                .solidCard(RoundedCornerShape(26.dp))
                .semantics {
                    contentDescription = current?.name ?: t(lang, "noConfigHome")
                    role = Role.Button
                }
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
                        it.protocol + (cachedHost(it.link).takeIf { h -> h.isNotBlank() }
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
        LiveInfoCard(lang, current, session, connState == ConnState.CONNECTED, trafficSource)
    }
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
            Modifier.size(36.dp).clip(CircleShape).background(chipBg),
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(icon, chipInk, 20.dp, strokeWidth = 2.3f) }
        Spacer(Modifier.height(7.dp))
        val mbps = bytesPerSec / 1_000_000.0
        Text(
            "\u2066${Strings.num(lang, String.format(Locale.US, "%.1f", mbps).removeSuffix(".0"))} MB/s\u2069",
            color = tk.label, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.height(2.dp))
        Text(caption, color = tk.label2, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * Live home info instead of a usage cap: current exit IP (through the
 * tunnel when connected, direct otherwise, always labelled) and the
 * traffic consumed from the current config (this session + its total).
 */
@Composable
private fun LiveInfoCard(
    lang: String, current: ServerConfig?, session: Long,
    connected: Boolean, trafficSource: String? = null,
) {
    val tk = LocalTokens.current
    val ctx = LocalContext.current
    var exitIp by remember { mutableStateOf<String?>(null) }
    var configTotal by remember(current?.id) { mutableStateOf(0L) }
    LaunchedEffect(connected, current?.id) {
        while (true) {
            exitIp = withContext(Dispatchers.IO) {
                runCatching { httpGetText("https://api.ipify.org", 1_000).trim() }
                    .getOrNull()?.takeIf { it.isNotBlank() }
            }
            configTotal = current?.let { Store.serverUsageBytes(ctx, it.id) } ?: 0L
            delay(30_000)
        }
    }
    LaunchedEffect(current?.id, session) {
        configTotal = current?.let { Store.serverUsageBytes(ctx, it.id) } ?: 0L
    }
    var copied by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .solidCard(RoundedCornerShape(26.dp))
            .clickable {
                exitIp?.let { copyToClipboard(ctx, it, sensitive = false); copied = true }
            }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(54.dp).clip(CircleShape).background(
                Brush.linearGradient(
                    listOf(Color(0xFF37B6FF), Color(0xFF0A63D8))
                )
            ),
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(Icons.globe, Color.White, 26.dp, strokeWidth = 2.2f) }
        Column(Modifier.weight(1f)) {
            Text(
                if (connected) t(lang, "exitIpViaTunnel") else t(lang, "toolDirect"),
                color = tk.label2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                exitIp?.let { "\u2066$it\u2069" } ?: "—",
                color = tk.label, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (copied) Text(t(lang, "copiedIp"), color = tk.green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                "${t(lang, "configTraffic")}: ${fmtBytes(lang, session)}",
                color = tk.label2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                "${t(lang, "totalUsage")}: ${fmtBytes(lang, configTotal)}",
                color = tk.label2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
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
    val code = cfg?.let { cachedCountry(it.name) }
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("ping") }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    val checkedIds = remember { mutableStateListOf<String>() }

    val chips by remember(lang, subscriptions.map { it.id to it.name }) {
        derivedStateOf {
            buildList {
                add("all" to t(lang, "all"))
                subscriptions.forEach { add("sub:${it.id}" to it.name) }
            }
        }
    }
    fun inGroup(cfg: ServerConfig, sub: SubscriptionGroup) =
        cfg.groupId == sub.id || (cfg.groupId.isEmpty() && cfg.group == sub.name)

    val visible by remember(chip, query, sort) {
        derivedStateOf {
            val filtered = when {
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
                        cachedHost(it.link).lowercase().contains(q)
                }
            }
            val sorted = when (sort) {
                "name" -> searched.sortedBy { it.name.lowercase() }
                "protocol" -> searched.sortedWith(
                    compareBy({ it.protocol }, { it.name.lowercase() })
                )
                "lastTest" -> searched.sortedByDescending { it.lastTestAt }
                "recent" -> searched.sortedByDescending { it.lastUsedAt }
                else -> searched.sortedBy { it.pingMs ?: Long.MAX_VALUE }
            }
            sorted.sortedByDescending { it.pinned }
        }
    }
    val grouped by remember(visible) {
        derivedStateOf { visible.groupBy { it.groupId.ifEmpty { it.group } } }
    }
    val chipCounts by remember(chips) {
        derivedStateOf {
            chips.associate { (id, _) ->
                id to when {
                    id == "all" -> configs.size
                    else -> subscriptions.firstOrNull { it.id == id.removePrefix("sub:") }
                        ?.let { sub -> configs.count { inGroup(it, sub) } } ?: 0
                }
            }
        }
    }

    fun exitSelection() {
        selectionMode = false
        checkedIds.clear()
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 4.dp)
                .padding(bottom = if (selectionMode) BottomNavClearance + 84.dp else BottomNavClearance),
        ) {
            item(key = "servers-header") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selectionMode) {
                        Text(
                            "${Strings.num(lang, checkedIds.size)} ${t(lang, "selectedCount")}",
                            color = tk.label, fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f),
                        )
                        GlassCircleButton(Icons.check, t(lang, "selectAll")) {
                            checkedIds.clear()
                            checkedIds.addAll(visible.map { it.id })
                        }
                        Spacer(Modifier.width(9.dp))
                        GlassCircleButton(Icons.close, t(lang, "clearSelection")) {
                            exitSelection()
                        }
                    } else {
                        Text(
                            t(lang, "servers"), color = tk.label, fontSize = 34.sp,
                            fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f),
                        )
                        GlassCircleButton(Icons.sort, t(lang, "sortBy")) {
                            actions.onSheet(
                                Sheet.Select(
                                    t(lang, "sortBy"),
                                    listOf(
                                        "ping" to t(lang, "sortPing"),
                                        "recent" to t(lang, "sortRecent"),
                                        "name" to t(lang, "sortName"),
                                        "protocol" to t(lang, "sortProtocol"),
                                        "lastTest" to t(lang, "sortLastTest"),
                                    ),
                                    sort,
                                ) { v -> sort = v }
                            )
                        }
                        Spacer(Modifier.width(9.dp))
                        GlassCircleButton(Icons.plus, t(lang, "addConfig")) {
                            actions.onSheet(Sheet.Add)
                        }
                        Spacer(Modifier.width(9.dp))
                        GlassCircleButton(Icons.dots, t(lang, "moreActions")) {
                            actions.onSheet(Sheet.More)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(18.dp))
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
                                color = tk.label, fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().semantics {
                                contentDescription = t(lang, "searchServers")
                            },
                        )
                    }
                    if (query.isNotEmpty()) Box(
                        Modifier.size(48.dp)
                            .semantics {
                                contentDescription = t(lang, "cancel")
                                role = Role.Button
                            }
                            .clickable { query = "" },
                        contentAlignment = Alignment.Center,
                    ) { StrokeIcon(Icons.close, tk.label2, 15.dp, strokeWidth = 2.4f) }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chips.forEach { (id, label) ->
                        val count = chipCounts[id] ?: 0
                        val on = chip == id
                        // 48dp invisible target, approved visual height inside.
                        Box(
                            Modifier.height(48.dp)
                                .semantics {
                                    contentDescription = label
                                    role = Role.Tab
                                    selected = on
                                }
                                .clickable { onChip(id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (on) Brush.linearGradient(
                                            listOf(Color(0xFF2F9DF0), Color(0xFF0A63D8))
                                        ) else Brush.linearGradient(
                                            listOf(tk.fieldBg, tk.fieldBg)
                                        )
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    label,
                                    color = if (on) Color.White else tk.label2,
                                    fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Text(
                                    Strings.num(lang, count),
                                    color = if (on) Color.White.copy(alpha = 0.75f) else tk.label3,
                                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (visible.isEmpty()) {
                item(key = "servers-empty") {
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
                                else -> t(lang, "emptyMineTitle")
                            },
                            color = tk.label, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            when {
                                query.isNotBlank() -> t(lang, "noResultsSub")
                                chip == "all" -> t(lang, "emptyMineSub")
                                else -> t(lang, "emptyGroupSub")
                            },
                            color = tk.label2, fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier.heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF2F9DF0), Color(0xFF0A63D8))
                                    )
                                )
                                .semantics {
                                    contentDescription = t(lang, "addConfig")
                                    role = Role.Button
                                }
                                .clickable { actions.onSheet(Sheet.Add) }
                                .padding(horizontal = 22.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StrokeIcon(Icons.plus, Color.White, 18.dp, strokeWidth = 2.6f)
                            Text(
                                t(lang, "addConfig"), color = Color.White,
                                fontSize = 15.5.sp, fontWeight = FontWeight.Bold,
                            )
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
                val warning = sub?.let { subscriptionWarning(lang, it) }
                item(key = "head-$groupKey") {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(start = 6.dp, top = 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                title, color = tk.section, fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (warning != null) Text(
                                warning, color = tk.red, fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            Strings.num(lang, list.size), color = tk.label3,
                            fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                        )
                        if (sub != null) {
                            Box(
                                Modifier.size(48.dp)
                                    .semantics {
                                        contentDescription = t(lang, "moreActions")
                                        role = Role.Button
                                    }
                                    .clickable { actions.onSheet(Sheet.GroupMenu(sub)) },
                                contentAlignment = Alignment.Center,
                            ) {
                                StrokeIcon(Icons.dots, tk.label2, 20.dp, strokeWidth = 2.6f)
                            }
                        }
                    }
                }
                itemsIndexed(list, key = { _, cfg -> cfg.id }) { index, cfg ->
                    ServerRow(
                        lang, cfg,
                        selected = cfg.id == selectedId,
                        selectionMode = selectionMode,
                        checked = cfg.id in checkedIds,
                        isFirst = index == 0,
                        isLast = index == list.lastIndex,
                        actions = actions,
                        onTap = {
                            if (selectionMode) {
                                if (cfg.id in checkedIds) checkedIds.remove(cfg.id)
                                else checkedIds.add(cfg.id)
                            } else {
                                actions.onServerTap(cfg)
                            }
                        },
                        onLongPress = {
                            if (!selectionMode) {
                                selectionMode = true
                                checkedIds.clear()
                                checkedIds.add(cfg.id)
                            }
                        },
                    )
                }
            }
            item(key = "servers-end") { Spacer(Modifier.height(20.dp)) }
        }

        if (selectionMode) {
            Row(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = BottomNavClearance, start = 8.dp, end = 8.dp)
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(999.dp), surface = tk.sheetBg)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                SelectionAction(Icons.pin, t(lang, "pinSelected"), tk) {
                    checkedIds.forEach { id ->
                        val idx = configs.indexOfFirst { it.id == id }
                        if (idx >= 0) configs[idx] = configs[idx].copy(pinned = true)
                    }
                    actions.onPersist()
                    exitSelection()
                }
                SelectionAction(Icons.share, t(lang, "shareSelected"), tk) {
                    val links = configs.filter { it.id in checkedIds }
                        .joinToString("\n") { it.link }
                    if (links.isNotBlank()) {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, links)
                        }
                        ctx.startActivity(
                            Intent.createChooser(send, t(lang, "shareSelected"))
                        )
                    }
                    exitSelection()
                }
                SelectionAction(Icons.copy, t(lang, "exportClip"), tk) {
                    copyToClipboard(
                        ctx,
                        configs.filter { it.id in checkedIds }
                            .joinToString("\n") { it.link },
                    )
                    actions.onToast(t(lang, "exported"))
                    exitSelection()
                }
                SelectionAction(Icons.trash, t(lang, "deleteSelected"), tk, danger = true) {
                    val snapshot = configs.toList()
                    val removedIds = checkedIds.toSet()
                    configs.removeAll { it.id in removedIds }
                    actions.onPersist()
                    exitSelection()
                    actions.onToastUndo(t(lang, "deletedOne")) {
                        configs.clear()
                        configs.addAll(snapshot)
                        actions.onPersist()
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionAction(
    icon: List<String>, label: String, tk: Tokens,
    danger: Boolean = false, onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp)
            .semantics { contentDescription = label; role = Role.Button }
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        StrokeIcon(icon, if (danger) tk.red else tk.accent, 21.dp, strokeWidth = 2.3f)
    }
}

@Composable
private fun GlassCircleButton(
    icon: List<String>, label: String = "", onClick: () -> Unit,
) {
    val tk = LocalTokens.current
    Box(
        Modifier.size(48.dp)
            .semantics {
                if (label.isNotBlank()) contentDescription = label
                role = Role.Button
            }
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(43.dp)
                .liquidGlass(
                    CircleShape,
                    surface = if (tk.dark) Color(0xFF344262).copy(alpha = 0.42f)
                    else Color.White.copy(alpha = 0.36f),
                    lensHeight = 10.dp, lensAmount = 20.dp,
                ),
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(icon, tk.label, 21.dp, strokeWidth = 2.5f) }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ServerRow(
    lang: String,
    cfg: ServerConfig,
    selected: Boolean,
    actions: Actions,
    selectionMode: Boolean = false,
    checked: Boolean = false,
    isFirst: Boolean = true,
    isLast: Boolean = true,
    onTap: () -> Unit = { actions.onServerTap(cfg) },
    onLongPress: () -> Unit = {},
) {
    val tk = LocalTokens.current
    val shape = RoundedCornerShape(
        topStart = if (isFirst) 28.dp else 0.dp,
        topEnd = if (isFirst) 28.dp else 0.dp,
        bottomStart = if (isLast) 28.dp else 0.dp,
        bottomEnd = if (isLast) 28.dp else 0.dp,
    )
    val host = remember(cfg.link) { cachedHost(cfg.link) }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(tk.cardSurface)
    ) {
        Row(
            Modifier.fillMaxWidth()
                .background(
                    when {
                        selectionMode && checked -> tk.rowSelected
                        selected -> tk.rowSelected
                        else -> Color.Transparent
                    }
                )
                .semantics {
                    contentDescription = listOf(
                        cfg.name, cfg.protocol, host,
                        cfg.pingMs?.let { "$it ms" } ?: "",
                    ).filter { it.isNotBlank() }.joinToString(", ")
                    role = if (selectionMode) Role.Checkbox else Role.Button
                    this.selected = if (selectionMode) checked else false
                }
                .combinedClickable(
                    onClick = onTap,
                    onLongClick = onLongPress,
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (selectionMode) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
                        .background(if (checked) tk.accent else tk.fieldBg),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        StrokeIcon(Icons.check, Color.White, 16.dp, strokeWidth = 2.8f)
                    }
                }
            } else {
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
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        cfg.name, color = tk.label, fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (cfg.pinned) {
                        Spacer(Modifier.width(5.dp))
                        StrokeIcon(
                            Icons.pin, tk.accent, 14.dp,
                            strokeWidth = 2.2f, filled = true,
                        )
                    }
                }
                Text(
                    cfg.protocol + (host.takeIf { it.isNotBlank() }
                        ?.let { " · $it" } ?: "") +
                        (if (ConfigParser.hasInsecureTls(cfg.link))
                            " · ⚠ ${t(lang, "insecureTls")}" else "") + when {
                        cfg.pingMs == null && cfg.lastTestAt > 0 ->
                            " · ${t(lang, "pingFailed")}"
                        cfg.lastTestAt == 0L -> " · ${t(lang, "neverTested")}"
                        else -> ""
                    },
                    color = if (cfg.pingMs == null && cfg.lastTestAt > 0) {
                        tk.red
                    } else tk.label2,
                    fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected && !selectionMode) {
                StrokeIcon(Icons.check, tk.accent, 20.dp, strokeWidth = 2.6f)
            }
            Text(
                cfg.pingMs?.let { "\u2066${Strings.num(lang, it)} ms\u2069" } ?: "—",
                color = cfg.pingMs?.let { pingColor(tk, it) }
                    ?: if (cfg.lastTestAt > 0) tk.red else tk.label3,
                fontSize = 14.5.sp, fontWeight = FontWeight.Bold,
            )
            if (!selectionMode) {
                Box(
                    Modifier.size(48.dp)
                        .semantics {
                            contentDescription = t(lang, "moreActions")
                            role = Role.Button
                        }
                        .clickable { actions.onSheet(Sheet.ConfigMenu(cfg)) },
                    contentAlignment = Alignment.Center,
                ) { StrokeIcon(Icons.dots, tk.label2, 20.dp, strokeWidth = 2.6f) }
            }
        }
        if (!isLast) {
            Box(
                Modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp)
                    .height(0.5.dp).background(tk.hairline)
            )
        }
    }
}

internal val LocalSettingsQuery = staticCompositionLocalOf { "" }

@Composable
internal fun SettingsScreen(
    lang: String,
    settings: Settings,
    subscriptions: MutableList<SubscriptionGroup>,
    actions: Actions,
    performanceMode: Boolean = false,
    secureScreen: Boolean = false,
    resetTick: Int = 0,
) {
    val ctx = LocalContext.current
    val tk = LocalTokens.current
    val scope = rememberCoroutineScope()
    fun upd(block: Settings.() -> Unit) = actions.onUpdateSettings(block)
    var settingsQuery by rememberSaveable { mutableStateOf("") }
    var autoUpdate by remember(resetTick) {
        mutableStateOf(Store.prefs(ctx).getBoolean("autoUpdateCheck", true))
    }

    CompositionLocalProvider(LocalSettingsQuery provides settingsQuery.trim().lowercase()) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 4.dp).padding(bottom = BottomNavClearance),
    ) {
        Text(
            t(lang, "settings"), color = tk.label, fontSize = 34.sp,
            fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(RoundedCornerShape(18.dp)).background(tk.fieldBg)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            StrokeIcon(Icons.search, tk.label3, 18.dp, strokeWidth = 2.2f)
            Box(Modifier.weight(1f)) {
                if (settingsQuery.isEmpty()) Text(
                    t(lang, "settingsSearch"), color = tk.label3, fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                BasicTextField(
                    value = settingsQuery, onValueChange = { settingsQuery = it },
                    textStyle = TextStyle(
                        color = tk.label, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = t(lang, "settingsSearch")
                    },
                )
            }
            if (settingsQuery.isNotEmpty()) Box(
                Modifier.size(48.dp)
                    .semantics {
                        contentDescription = t(lang, "cancel")
                        role = Role.Button
                    }
                    .clickable { settingsQuery = "" },
                contentAlignment = Alignment.Center,
            ) { StrokeIcon(Icons.close, tk.label2, 15.dp, strokeWidth = 2.4f) }
        }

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
                            "tor" to "Tor · ${t(lang, "soon")}",
                            "psiphon" to "Psiphon · ${t(lang, "soon")}",
                            "wireguard" to "WireGuard",
                            "masque" to "Masque · ${t(lang, "soon")}",
                            "masque-h2" to "Masque H2 · ${t(lang, "soon")}",
                            "masque-h3" to "Masque H3 · ${t(lang, "soon")}",
                            "warp" to "Warp in Warp · ${t(lang, "soon")}",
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
            SettingToggleRow(
                Icons.database, Color(0xFF0A84FF), t(lang, "dataSaver"), t(lang, "dataSaverSub"),
                settings.dataSaver,
            ) { v -> upd { dataSaver = v } }
            SettingToggleRow(
                Icons.moon, Color(0xFF5E5CE6), t(lang, "darkSchedule"), t(lang, "darkScheduleSub"),
                settings.darkSchedule,
            ) { v -> upd { darkSchedule = v } }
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
                Icons.dns, Color(0xFF0AA5C4), "DNS", t(lang, "dnsSub"),
                value = Store.prefs(ctx).getString("dnsServers", null)
                    ?.takeIf { it.isNotBlank() } ?: settings.customDns,
            ) { actions.onDialog(Dlg.Dns) }
            SettingRow(
                Icons.ip, Color(0xFF5E5CE6), t(lang, "ipVersion"), t(lang, "ipVersionSub"),
                value = when (settings.ipVersion) {
                    "ipv4" -> "IPv4"; "ipv6" -> "IPv6"; else -> "IPv4 + IPv6"
                },
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "ipVersion"),
                        listOf("dual" to "IPv4 + IPv6", "ipv4" to "IPv4", "ipv6" to "IPv6"),
                        settings.ipVersion,
                    ) { v ->
                        upd {
                            ipVersion = v
                            // IPv6-only tunnel and the IPv6 leak guard
                            // contradict each other; last choice wins.
                            if (v == "ipv6") preventIpv6Leak = false
                        }
                    }
                )
            }
        }

        /* ----- Mode / local proxy ----- */
        SectionLabel(t(lang, "proxyMode"))
        SettingsGroup {
            if (settingsQuery.isBlank() ||
                "mode proxy vpn socks http حالت پروکسی".contains(
                    settingsQuery.trim().lowercase()
                )
            ) Column(Modifier.padding(horizontal = 20.dp, vertical = 15.dp)) {
                Text(
                    t(lang, "proxyMode"), color = tk.label, fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (lang == "fa") {
                        "VPN همه ترافیک را از تونل می‌فرستد. فقط پروکسی بدون مجوز VPN " +
                            "فقط SOCKS روی 127.0.0.1:" +
                            Strings.num(lang, settings.socksProxyPort) +
                            " می‌دهد؛ هر برنامه‌ای که به این آدرس وصل شود پروکسی می‌شود."
                    } else {
                        "VPN tunnels all traffic. Proxy only needs no VPN " +
                            "permission: it serves SOCKS at 127.0.0.1:" +
                            settings.socksProxyPort +
                            " and only apps pointed at that address are proxied."
                    },
                    color = tk.label2, fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(12.dp))
                Segmented(
                    options = listOf(
                        "vpn" to t(lang, "modeVpn"),
                        "proxy" to t(lang, "modeProxy"),
                    ),
                    current = settings.proxyMode,
                ) { v -> upd { proxyMode = v } }
                Spacer(Modifier.height(14.dp))
                Text(
                    t(lang, "deviceRouting"), color = tk.label, fontSize = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(10.dp))
                Segmented(
                    options = listOf(
                        "whole" to t(lang, "wholeDevice"),
                        "selected" to t(lang, "selectedApps"),
                    ),
                    current = if (settings.splitTunneling) "selected" else "whole",
                ) { v ->
                    if (v == "selected") {
                        upd { splitTunneling = true }
                        actions.onSheet(Sheet.SplitApps)
                    } else upd { splitTunneling = false }
                }
            }
            val liveSocksPort by VpnState.socksPort.collectAsState()
            SettingRow(
                Icons.link, Color(0xFF0AA5C4), t(lang, "socksAddr"),
                t(lang, "socksAddrSub"),
                value = "127.0.0.1:" + Strings.num(
                    lang,
                    if (liveSocksPort > 0) liveSocksPort else settings.socksProxyPort,
                ),
            ) { actions.onDialog(Dlg.TextSetting("socksPort")) }
            SettingToggleRow(
                Icons.globe, Color(0xFF34C759), t(lang, "httpProxy"),
                t(lang, "httpProxySub") +
                    " · 127.0.0.1:${Strings.num(lang, settings.httpProxyPort)}",
                settings.httpProxy,
            ) { v -> upd { httpProxy = v } }
        }

        /* ----- Routing rules ----- */
        SectionLabel(t(lang, "routingSec"))
        SettingsGroup {
            SettingRow(
                Icons.route, Color(0xFF34C759), t(lang, "routing"), t(lang, "routingSub"),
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
            SettingRow(
                Icons.globe, Color(0xFF0A63D8), t(lang, "directDomains"),
                t(lang, "directDomainsSub"),
                value = if (settings.directDomains.isEmpty()) t(lang, "directDomainsNone")
                else Strings.num(lang, settings.directDomains.size),
            ) { actions.onDialog(Dlg.TextSetting("directDomains")) }
            SettingToggleRow(
                Icons.shieldCheck, Color(0xFF34C759), t(lang, "adBlock"),
                t(lang, "adBlockSub"), settings.adBlock,
            ) { v -> upd { adBlock = v } }
            SettingToggleRow(
                Icons.route, Color(0xFF34C759), t(lang, "directLan"),
                t(lang, "directLanSub"), settings.directLan,
            ) { v -> upd { directLan = v } }
            SettingToggleRow(
                Icons.globe, Color(0xFF0A63D8), t(lang, "bypassIran"),
                t(lang, "bypassIranSub"), settings.bypassIran,
            ) { v -> upd { bypassIran = v } }
            SettingToggleRow(
                Icons.down, Color(0xFFE8890C), t(lang, "bypassBittorrent"),
                t(lang, "bypassBittorrentSub"), settings.bypassBittorrent,
            ) { v -> upd { bypassBittorrent = v } }
            SettingToggleRow(
                Icons.shieldCheck, Color(0xFF7D5AE0), t(lang, "blockAdsGeosite"),
                t(lang, "blockAdsGeositeSub"), settings.blockAdsGeosite,
            ) { v -> upd { blockAdsGeosite = v } }
            SettingToggleRow(
                Icons.bolt, Color(0xFFFF383C), t(lang, "blockUdp443"),
                t(lang, "blockUdp443Sub"), settings.blockUdp443,
            ) { v -> upd { blockUdp443 = v } }
            SettingToggleRow(
                Icons.ip, Color(0xFFFF383C), t(lang, "preventIpv6"),
                t(lang, "preventIpv6Sub"), settings.preventIpv6Leak,
            ) { v ->
                upd {
                    preventIpv6Leak = v
                    if (v && ipVersion == "ipv6") ipVersion = "ipv4"
                }
            }
            SettingRow(
                Icons.info, Color(0xFF8E8E93), t(lang, "webrtc"), t(lang, "webrtcSub"), "",
            ) {
                actions.onSheet(
                    Sheet.Info(t(lang, "webrtc"), t(lang, "webrtcText"), copyable = false)
                )
            }
            SettingRow(
                Icons.pin, Color(0xFFE8890C), t(lang, "fakeGps"), t(lang, "fakeGpsSub"), "",
            ) { actions.onSheet(Sheet.FakeGps) }
        }

        /* ----- TLS ----- */
        SectionLabel(t(lang, "tlsSec"))
        SettingsGroup {
            SettingRow(
                Icons.lock, Color(0xFF5E5CE6), t(lang, "sniOverride"),
                t(lang, "sniOverrideSub"),
                value = settings.tlsSniOverride.ifBlank { t(lang, "configDefault") },
            ) { actions.onDialog(Dlg.TextSetting("tlsSni")) }
            SettingRow(
                Icons.listIcon, Color(0xFF0AA5C4), t(lang, "alpn"), t(lang, "alpnSub"),
                value = settings.tlsAlpn.ifBlank { t(lang, "configDefault") },
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "alpn"),
                        listOf(
                            "" to t(lang, "configDefault"),
                            "h2,http/1.1" to "h2, http/1.1",
                            "h2" to "h2",
                            "http/1.1" to "http/1.1",
                            "h3,h2,http/1.1" to "h3, h2, http/1.1",
                        ),
                        settings.tlsAlpn,
                    ) { v -> upd { tlsAlpn = v } }
                )
            }
            SettingRow(
                Icons.shield, Color(0xFF30B0C7), t(lang, "fingerprint"),
                t(lang, "fingerprintSub"),
                value = settings.tlsFingerprint.ifBlank { t(lang, "configDefault") },
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "fingerprint"),
                        listOf("" to t(lang, "configDefault")) +
                            TlsOverrides.FINGERPRINTS.sorted().map { it to it },
                        settings.tlsFingerprint,
                    ) { v -> upd { tlsFingerprint = v } }
                )
            }
            SettingToggleRow(
                Icons.shield, Color(0xFFFF383C), t(lang, "allowInsecure"),
                t(lang, "allowInsecureSub"), settings.tlsAllowInsecure,
            ) { v ->
                if (v) {
                    actions.onDialog(
                        Dlg.Confirm(
                            t(lang, "allowInsecureTitle"),
                            t(lang, "allowInsecureText"),
                            t(lang, "allowInsecure"),
                        ) { upd { tlsAllowInsecure = true } }
                    )
                } else upd { tlsAllowInsecure = false }
            }
        }

        /* ----- Tunnel engine ----- */
        SectionLabel(t(lang, "tunnelSec"))
        SettingsGroup {
            SettingRow(
                Icons.gauge, Color(0xFF0A84FF), t(lang, "mtu"), t(lang, "mtuSub"),
                value = Strings.num(lang, settings.mtu),
            ) {
                val options = (listOf(1280, 1400, 1420, 1500) + settings.mtu)
                    .distinct().sorted()
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "mtu"),
                        options.map { it.toString() to Strings.num(lang, it) },
                        settings.mtu.toString(),
                    ) { v -> upd { mtu = v.toIntOrNull()?.coerceIn(576, 9000) ?: 1500 } }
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
            SettingToggleRow(
                Icons.shield, Color(0xFF7D5AE0), t(lang, "obfuscation"),
                t(lang, "obfuscationSub"), settings.obfuscation,
            ) { v -> upd { obfuscation = v } }
            SettingToggleRow(
                Icons.gauge, Color(0xFF34C759), t(lang, "autoOptimize"),
                t(lang, "autoOptimizeSub"), settings.autoOptimize,
            ) { v ->
                upd {
                    autoOptimize = v
                    if (v) {
                        // Visible preset, not a hidden heuristic: the
                        // service reads MTU/fragment from settings.
                        fragment = true
                        sniffing = true
                        if (mtu > 1400) mtu = 1400
                    }
                }
            }
            SettingRow(
                Icons.split, Color(0xFF0AA5C4), t(lang, "muxConcurrency"), "",
                value = Strings.num(lang, settings.muxConcurrency),
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "muxConcurrency"),
                        listOf(1, 4, 8, 16, 32).map {
                            it.toString() to Strings.num(lang, it)
                        },
                        settings.muxConcurrency.toString(),
                    ) { v -> upd { muxConcurrency = v.toIntOrNull() ?: 8 } }
                )
            }
            SettingRow(
                Icons.split, Color(0xFF30B0C7), t(lang, "muxXudpConcurrency"), "",
                value = Strings.num(lang, settings.muxXudpConcurrency),
            ) {
                actions.onSheet(
                    Sheet.Select(
                        t(lang, "muxXudpConcurrency"),
                        listOf(1, 4, 8, 16, 32).map {
                            it.toString() to Strings.num(lang, it)
                        },
                        settings.muxXudpConcurrency.toString(),
                    ) { v -> upd { muxXudpConcurrency = v.toIntOrNull() ?: 8 } }
                )
            }
            SettingToggleRow(
                Icons.bolt, Color(0xFFFF383C), t(lang, "muxQuicReject"),
                t(lang, "muxQuicRejectSub"), settings.muxQuicReject,
            ) { v -> upd { muxQuicReject = v } }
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
                    val warning = subscriptionWarning(lang, sub)
                    SettingRow(
                        Icons.refresh, Color(0xFF30B0C7), sub.name,
                        listOf(warning ?: "", traffic, expiry, updated)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        value = "",
                        warning = warning != null,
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
            if (settingsQuery.isBlank() ||
                "theme appearance تم ظاهر".contains(settingsQuery.trim().lowercase())
            ) Column(Modifier.padding(horizontal = 20.dp, vertical = 15.dp)) {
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
                Icons.language, Color(0xFF0AA5C4), t(lang, "language"), t(lang, "languageSub"),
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
            SettingToggleRow(
                Icons.gauge, Color(0xFF34C759), t(lang, "performanceMode"),
                t(lang, "performanceModeSub"), performanceMode,
            ) { v -> actions.onPerformanceMode(v) }
            SettingToggleRow(
                Icons.lock, Color(0xFF5E5CE6), t(lang, "secureScreen"),
                t(lang, "secureScreenSub"), secureScreen,
            ) { v -> actions.onSecureScreen(v) }
            var biometricLock by remember(resetTick) {
                mutableStateOf(Store.prefs(ctx).getBoolean("biometricLock", false))
            }
            SettingToggleRow(
                Icons.shieldCheck, Color(0xFF30B0C7), t(lang, "biometricLock"),
                t(lang, "biometricLockSub"), biometricLock,
            ) { v ->
                if (v && !AppSecurity.biometricAvailable(ctx)) {
                    actions.onToast(t(lang, "biometricLockSub"))
                } else {
                    biometricLock = v
                    Store.prefs(ctx).edit().putBoolean("biometricLock", v).apply()
                }
            }
        }

        /* ----- Tools ----- */
        SectionLabel(t(lang, "tools"))
        SettingsGroup {
            SettingRow(Icons.ip, Color(0xFF0A63D8), t(lang, "exitIp"), t(lang, "exitIpSub"), "") {
                scope.launch {
                    actions.onSheet(
                        Sheet.Info(t(lang, "exitIp"), t(lang, "running"), copyable = false)
                    )
                    val body = runTool(lang) { exitIpText(lang) }
                    actions.onSheet(Sheet.Info(t(lang, "exitIp"), body))
                }
            }
            SettingRow(Icons.shieldCheck, Color(0xFF34C759), t(lang, "leakCheck"), t(lang, "leakCheckSub"), "") {
                scope.launch {
                    actions.onSheet(
                        Sheet.Info(t(lang, "leakCheck"), t(lang, "running"), copyable = false)
                    )
                    val body = runTool(lang) { leakText(lang, settings) }
                    actions.onSheet(Sheet.Info(t(lang, "leakCheck"), body))
                }
            }
            SettingRow(Icons.gauge, Color(0xFFE8890C), t(lang, "speedTest"), t(lang, "speedTestSub"), "") {
                scope.launch {
                    actions.onSheet(
                        Sheet.Info(t(lang, "speedTest"), t(lang, "running"), copyable = false)
                    )
                    val body = runTool(lang) { speedText(lang) }
                    actions.onSheet(Sheet.Info(t(lang, "speedTest"), body))
                }
            }
            SettingRow(Icons.pulse, Color(0xFF30B0C7), t(lang, "pingTest"), t(lang, "pingTestSub"), "") {
                scope.launch {
                    actions.onSheet(
                        Sheet.Info(t(lang, "pingTest"), t(lang, "running"), copyable = false)
                    )
                    val body = runTool(lang) { pingText(lang) }
                    actions.onSheet(Sheet.Info(t(lang, "pingTest"), body))
                }
            }
            val monthUsage by produceState(0L, resetTick) {
                value = withContext(Dispatchers.IO) { Store.monthUsageBytes(ctx) }
            }
            SettingRow(
                Icons.bars, Color(0xFF0A63D8), t(lang, "monthlyUsage"),
                t(lang, "monthlyUsageSub"), fmtBytes(lang, monthUsage),
            ) {
                scope.launch {
                    val body = withContext(Dispatchers.IO) {
                        val today = Store.todayUsageBytes(ctx)
                        val month = Store.monthUsageBytes(ctx)
                        val last30 = Store.usageHistory(ctx).sumOf { it.second }
                        listOf(
                            "${t(lang, "usageToday")}: ${fmtBytes(lang, today)}",
                            "${t(lang, "usageMonth")}: ${fmtBytes(lang, month)}",
                            "${t(lang, "usage30")}: ${fmtBytes(lang, last30)}",
                        ).joinToString("\n")
                    }
                    actions.onSheet(
                        Sheet.Info(t(lang, "monthlyUsage"), body, copyable = false)
                    )
                }
            }
            SettingRow(Icons.listIcon, Color(0xFF7D5AE0), t(lang, "connLog"), t(lang, "connLogSub"), "") {
                scope.launch {
                    val body = withContext(Dispatchers.IO) {
                        val sessions = Store.loadSessions(ctx)
                        val history = Store.usageHistory(ctx)
                            .filter { it.second > 0 }.takeLast(7)
                        buildList {
                            if (sessions.isEmpty()) add(t(lang, "logEmpty"))
                            else sessions.forEach { (name, at) ->
                                val when_ = SimpleDateFormat(
                                    "yyyy-MM-dd HH:mm",
                                    if (lang == "fa") Locale("fa") else Locale.US,
                                ).format(Date(at))
                                add("$name · ${Strings.num(lang, when_)}")
                            }
                            if (history.isNotEmpty()) {
                                add("")
                                history.forEach { (day, bytes) ->
                                    add("${Strings.num(lang, day)} · ${fmtBytes(lang, bytes)}")
                                }
                            }
                        }.joinToString("\n")
                    }
                    actions.onSheet(Sheet.Info(t(lang, "connLog"), body))
                }
            }
            SettingRow(Icons.pulse, Color(0xFF30B0C7), t(lang, "diagnostics"), t(lang, "diagnosticsSub"), "") {
                scope.launch {
                    val body = withContext(Dispatchers.IO) {
                        diagnosticsText(ctx, lang, settings, subscriptions)
                    }
                    actions.onSheet(Sheet.Info(t(lang, "diagnostics"), body))
                }
            }
            SettingRow(Icons.share, Color(0xFF34C759), t(lang, "shareApp"), t(lang, "shareAppSub"), "") {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, t(lang, "shareAppText"))
                }
                ctx.startActivity(Intent.createChooser(send, t(lang, "shareApp")))
            }
            SettingRow(Icons.pulse, Color(0xFFFF9500), t(lang, "reportProblem"), t(lang, "reportProblemSub"), "") {
                scope.launch {
                    val body = withContext(Dispatchers.IO) {
                        diagnosticsText(ctx, lang, settings, subscriptions)
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "ProNet problem report")
                        putExtra(Intent.EXTRA_TEXT, body)
                    }
                    ctx.startActivity(Intent.createChooser(send, t(lang, "reportProblem")))
                }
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
                        actions.onResetSettings()
                    }
                )
            }
            SettingRow(
                Icons.trash, Color(0xFFFF383C), t(lang, "clearData"), t(lang, "clearDataSub"), "",
                danger = true,
            ) {
                actions.onDialog(
                    Dlg.Confirm(t(lang, "clearTitle"), t(lang, "clearText"), t(lang, "clearData")) {
                        actions.onClearAll()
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
                Icons.file, Color(0xFF8E8E93), t(lang, "licenses"), "GPL-3.0 · MPL-2.0 · LGPL-3.0", "",
            ) {
                actions.onSheet(Sheet.Info(t(lang, "licenses"), t(lang, "licensesText")))
            }
            SettingRow(
                Icons.download, Color(0xFF34C759), t(lang, "checkUpdate"),
                "GitHub · MrtinMlr/ProNet-Android", "",
            ) { actions.onCheckUpdate() }
            SettingToggleRow(
                Icons.refresh, Color(0xFF30B0C7), t(lang, "autoUpdate"),
                t(lang, "autoUpdateSub"), autoUpdate,
            ) { v ->
                autoUpdate = v
                Store.prefs(ctx).edit().putBoolean("autoUpdateCheck", v).apply()
            }
            SettingRow(Icons.lock, Color(0xFF5E5CE6), t(lang, "privacy"), t(lang, "privacySub"), "") {
                actions.onSheet(Sheet.Info(t(lang, "privacy"), t(lang, "privacyText")))
            }
            SettingRow(
                Icons.link, Color(0xFF0AA5C4), t(lang, "thirdParties"),
                "GitHub · ipify/ipapi · Cloudflare · DNS", "",
            ) {
                actions.onSheet(Sheet.Info(t(lang, "thirdParties"), t(lang, "privacyText")))
            }
            SettingRow(Icons.chat, Color(0xFF0AA5C4), t(lang, "feedback"), t(lang, "feedbackSub"), "") {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ProNety")))
            }
            SettingRow(
                Icons.servers, Color(0xFF8E8E93), t(lang, "backendStatus"),
                "${t(lang, "backendSub")} · ${t(lang, "soon")}", t(lang, "soon"),
            ) {
                actions.onSheet(Sheet.Info(t(lang, "backendStatus"), t(lang, "backendSub")))
            }
        }
        if (settingsQuery.isNotBlank()) {
            val searchable = listOf(
                "protocol", "autoConnect", "killSwitch", "split", "smartFast",
                "failover", "dnsSub", "ipVersion", "sniffing", "mux", "fragment",
                "routing", "directDomains", "adBlock", "preventIpv6", "webrtc",
                "fakeGps", "sniOverride", "alpn", "fingerprint", "allowInsecure",
                "mtu", "monthlyUsage", "bypassBittorrent", "blockUdp443",
                "blockAdsGeosite", "directLan", "bypassIran", "proxyMode",
                "socksAddr", "httpProxy", "deviceRouting", "autoOptimize",
                "obfuscation", "muxConcurrency", "muxXudpConcurrency",
                "muxQuicReject",
                "update", "subStatus", "theme", "language", "haptic",
                "performanceMode", "secureScreen", "exitIp", "leakCheck",
                "speedTest", "pingTest", "connLog", "diagnostics",
                "exportSettings", "backup", "restore", "resetSettings",
                "clearData", "aboutRow", "checkUpdate", "autoUpdate",
                "privacy", "thirdParties", "feedback", "backendStatus",
            ).joinToString(" ") { t(lang, it) } +
                " DNS " + subscriptions.joinToString(" ") { it.name }
            if (!searchable.lowercase().contains(settingsQuery.trim().lowercase())) {
                Text(
                    t(lang, "noSettingsResults"), color = tk.label2,
                    fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                )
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
}

internal fun fmtBytes(lang: String, b: Long): String =
    if (lang == "fa") formatBytesFa(b) else formatBytes(b)

private fun protocolLabel(lang: String, v: String): String = when (v) {
    "auto" -> t(lang, "auto")
    "wireguard" -> "WireGuard"
    else -> "$v · ${t(lang, "soon")}"
}

@Composable
internal fun SectionLabel(text: String) {
    if (LocalSettingsQuery.current.isNotEmpty()) return
    val tk = LocalTokens.current
    Text(
        text, color = tk.section, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp),
    )
}

@Composable
internal fun SettingsGroup(content: @Composable () -> Unit) {
    val searching = LocalSettingsQuery.current.isNotEmpty()
    Column(
        Modifier.fillMaxWidth()
            .then(
                if (searching) Modifier
                else Modifier.solidCard(RoundedCornerShape(28.dp))
            )
            .padding(vertical = if (searching) 0.dp else 6.dp),
    ) { content() }
}

@Composable
internal fun SettingRow(
    icon: List<String>, iconBg: Color, name: String, sub: String, value: String,
    danger: Boolean = false, warning: Boolean = false, onClick: () -> Unit,
) {
    val query = LocalSettingsQuery.current
    if (query.isNotEmpty() &&
        !"$name $sub $value".lowercase().contains(query)
    ) return
    val tk = LocalTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics {
                contentDescription = listOf(name, value)
                    .filter { it.isNotBlank() }.joinToString(", ")
                role = Role.Button
            }
            .clickable { onClick() }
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
                sub, color = if (warning) tk.red else tk.label2,
                fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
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
    val query = LocalSettingsQuery.current
    if (query.isNotEmpty() && !"$name $sub".lowercase().contains(query)) return
    val tk = LocalTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 15.dp),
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
    // Always read the latest values inside gesture handlers: keying
    // pointerInput on Unit captured the first `checked`, so tapping
    // the switch a second time re-sent the same value and it looked
    // stuck on.
    val currentChecked by rememberUpdatedState(checked)
    val currentOnChange by rememberUpdatedState(onChange)
    val pos = remember { Animatable(if (checked) 1f else 0f) }
    val layoutDir = LocalLayoutDirection.current
    LaunchedEffect(checked) {
        pos.animateTo(if (checked) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 380f))
    }
    var held by remember { mutableStateOf(false) }
    val thumbW by animateFloatAsState(if (held) 36f else 28f, spring(), label = "thumb")
    Box(
        Modifier.size(width = 56.dp, height = 48.dp)
            .semantics {
                role = Role.Switch
                selected = checked
                stateDescription = if (checked) "on" else "off"
                onClick { currentOnChange(!currentChecked); true }
            },
        contentAlignment = Alignment.Center,
    ) {
    Box(
        Modifier.size(width = 56.dp, height = 34.dp)
            .liquidGlass(
                RoundedCornerShape(999.dp),
                surface = if (checked) tk.toggleOn.copy(alpha = 0.92f) else tk.toggleOff,
                lensHeight = 8.dp, lensAmount = 16.dp,
            )
            .pointerInput(Unit) {
                detectTapGestures { currentOnChange(!currentChecked) }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { held = true },
                    onDragEnd = {
                        held = false
                        val target = pos.value > 0.5f
                        if (target != currentChecked) {
                            currentOnChange(target)
                        } else {
                            scope.launch {
                                pos.animateTo(
                                    if (currentChecked) 1f else 0f,
                                    spring(dampingRatio = 0.72f, stiffness = 380f),
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        held = false
                        scope.launch {
                            pos.animateTo(
                                if (currentChecked) 1f else 0f,
                                spring(dampingRatio = 0.72f, stiffness = 380f),
                            )
                        }
                    },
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
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = label
                            role = Role.RadioButton
                            selected = on
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (on) tk.lensBg else Color.Transparent)
                        .clickable { onPick(value) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (on) Color(0xFF0A6CFF) else tk.label2,
                        fontSize = 14.5.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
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
    val scope = rememberCoroutineScope()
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
                .navigationBarsPadding().imePadding()
                .heightIn(max = 720.dp)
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
                    // One manual entry; protocol/transport/security are
                    // chosen inside the form.
                    MenuOption(Icons.edit, t(lang, "manualAdd"), t(lang, "manualAddSub")) {
                        actions.onDialog(Dlg.Paste("manual"))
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
                        actions.onFetchAllSubs()
                        onDismiss()
                    }
                    MenuOption(Icons.copy, t(lang, "delDup"), "") {
                        val snapshot = configs.toList()
                        val seen = mutableSetOf<String>()
                        val before = configs.size
                        configs.removeAll { !seen.add(it.link) }
                        actions.onPersist(); onDismiss()
                        val removed = before - configs.size
                        val msg = if (lang == "fa") {
                            "${Strings.faNum(removed)} تکراری حذف شد"
                        } else "$removed duplicate(s) removed"
                        if (removed > 0) {
                            actions.onToastUndo(msg) {
                                configs.clear(); configs.addAll(snapshot)
                                actions.onPersist()
                            }
                        } else actions.onToast(msg)
                    }
                    MenuOption(Icons.trash, t(lang, "delInvalid"), "") {
                        val snapshot = configs.toList()
                        val before = configs.size
                        configs.removeAll { ConfigParser.validate(it.link) != null }
                        actions.onPersist(); onDismiss()
                        val removed = before - configs.size
                        val msg = if (lang == "fa") {
                            "${Strings.faNum(removed)} کانفیگ نامعتبر حذف شد"
                        } else "$removed invalid config(s) removed"
                        if (removed > 0) {
                            actions.onToastUndo(msg) {
                                configs.clear(); configs.addAll(snapshot)
                                actions.onPersist()
                            }
                        } else actions.onToast(msg)
                    }
                    MenuOption(Icons.exportIcon, t(lang, "exportClip"), "") {
                        copyToClipboard(ctx, configs.joinToString("\n") { it.link })
                        onDismiss(); actions.onToast(t(lang, "exported"))
                    }
                    MenuOption(Icons.trash, t(lang, "delAllMine"), "", danger = true) {
                        actions.onDialog(
                            Dlg.Confirm(t(lang, "delAllTitle"), t(lang, "delAllText"), t(lang, "delete")) {
                                val cfgSnapshot = configs.toList()
                                val subSnapshot = subscriptions.toList()
                                configs.clear(); subscriptions.clear()
                                actions.onPersist(); actions.onSelect(null)
                                actions.onToastUndo(t(lang, "deletedAll")) {
                                    configs.clear(); configs.addAll(cfgSnapshot)
                                    subscriptions.clear(); subscriptions.addAll(subSnapshot)
                                    actions.onPersist()
                                }
                            }
                        )
                    }
                }
                is Sheet.GroupMenu -> {
                    val sub = subscriptions.firstOrNull { it.id == sheet.sub.id } ?: sheet.sub
                    SheetTitle(sub.name)
                    MenuOption(Icons.refresh, t(lang, "updateSubAction"), "") {
                        onDismiss(); actions.onFetchSub(sub)
                    }
                    MenuOption(Icons.edit, t(lang, "groupSettings"), "") {
                        actions.onDialog(Dlg.EditSubscription(sub))
                    }
                    MenuOption(
                        Icons.shield,
                        if (sub.enabled) t(lang, "disableGroup") else t(lang, "enableGroup"), "",
                    ) {
                        val idx = subscriptions.indexOfFirst { it.id == sub.id }
                        if (idx >= 0) subscriptions[idx] = sub.copy(enabled = !sub.enabled)
                        actions.onPersist(); onDismiss()
                    }
                    MenuOption(Icons.trash, t(lang, "deleteGroup"), "", danger = true) {
                        actions.onDialog(
                            Dlg.Confirm(t(lang, "deleteGroup"), sub.name, t(lang, "delete")) {
                                subscriptions.removeAll { it.id == sub.id }
                                configs.removeAll { it.groupId == sub.id }
                                actions.onPersist()
                            }
                        )
                    }
                }
                is Sheet.ConfigMenu -> {
                    val cfg = configs.firstOrNull { it.id == sheet.cfg.id } ?: sheet.cfg
                    SheetTitle(cfg.name)
                    MenuOption(Icons.info, t(lang, "details"), "") {
                        actions.onSheet(Sheet.ConfigDetails(cfg))
                    }
                    MenuOption(
                        Icons.pin,
                        if (cfg.pinned) t(lang, "unpin") else t(lang, "pin"), "",
                    ) {
                        val idx = configs.indexOfFirst { it.id == cfg.id }
                        if (idx >= 0) configs[idx] = configs[idx].copy(pinned = !cfg.pinned)
                        actions.onPersist(); onDismiss()
                    }
                    MenuOption(Icons.gauge, t(lang, "testPing"), "") {
                        actions.onPingOne(cfg); onDismiss()
                    }
                    MenuOption(Icons.qr, t(lang, "qrCode"), "") {
                        actions.onSheet(Sheet.QrShow(cfg))
                    }
                    MenuOption(Icons.pulse, t(lang, "reportProblem"), "") {
                        scope.launch {
                            val diag = withContext(Dispatchers.IO) {
                                diagnosticsText(ctx, lang, settings, subscriptions)
                            }
                            val body = "Server: ${sheet.cfg.name}\n" +
                                "Protocol: ${sheet.cfg.protocol}\n" +
                                "Ping: ${sheet.cfg.pingMs?.toString() ?: "-"}\n\n" + diag
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "ProNet server problem")
                                putExtra(Intent.EXTRA_TEXT, body)
                            }
                            ctx.startActivity(
                                Intent.createChooser(send, t(lang, "reportProblem"))
                            )
                        }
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
                                val index = configs.indexOfFirst { it.id == cfg.id }
                                val removed = configs.getOrNull(index)
                                if (index >= 0) configs.removeAt(index)
                                actions.onPersist()
                                if (removed != null) {
                                    actions.onToastUndo(t(lang, "deletedOne")) {
                                        if (configs.none { it.id == removed.id }) {
                                            configs.add(
                                                index.coerceIn(0, configs.size), removed,
                                            )
                                        }
                                        actions.onPersist()
                                    }
                                } else {
                                    actions.onToast(t(lang, "deletedOne"))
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
                    InfoBody(sheet.body)
                    if (sheet.copyable && sheet.body.isNotBlank()) {
                        MenuOption(
                            Icons.copy,
                            if (sheet.title == t(lang, "connLog")) {
                                t(lang, "copyLog")
                            } else t(lang, "copyDiag"),
                            "",
                        ) {
                            copyToClipboard(ctx, sheet.body, sensitive = false)
                            actions.onToast(t(lang, "diagCopied"))
                        }
                    }
                }
                is Sheet.ConfigDetails -> {
                    val cfg = configs.firstOrNull { it.id == sheet.cfg.id } ?: sheet.cfg
                    val sub = subscriptions.firstOrNull {
                        it.id == cfg.groupId ||
                            (cfg.groupId.isEmpty() && it.name == cfg.group)
                    }
                    val usage by produceState(0L, cfg.id) {
                        value = withContext(Dispatchers.IO) {
                            Store.serverUsageBytes(ctx, cfg.id)
                        }
                    }
                    val details = configDetailsText(lang, cfg, sub, usage)
                    SheetTitle(t(lang, "details"))
                    Text(
                        details, color = tk.label, fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                    MenuOption(Icons.copy, t(lang, "copyDetails"), "") {
                        copyToClipboard(ctx, details, sensitive = false)
                        actions.onToast(t(lang, "diagCopied"))
                    }
                    MenuOption(Icons.copy, t(lang, "copyLink"), "") {
                        copyToClipboard(ctx, cfg.link)
                        actions.onToast(t(lang, "copied"))
                    }
                    MenuOption(Icons.share, t(lang, "share"), "") {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, cfg.link)
                        }
                        ctx.startActivity(Intent.createChooser(send, cfg.name))
                    }
                    MenuOption(Icons.qr, t(lang, "qrCode"), "") {
                        actions.onSheet(Sheet.QrShow(cfg))
                    }
                }
                Sheet.QrScan -> QrScanSheet(lang, actions, onDismiss)
                is Sheet.QrShow -> {
                    val scope = rememberCoroutineScope()
                    SheetTitle(t(lang, "qrCode"))
                    Text(
                        t(lang, "qrViewText"), color = tk.label2, fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )
                    val bmp by produceState<android.graphics.Bitmap?>(null, sheet.cfg.link) {
                        value = withContext(Dispatchers.IO) { qrBitmap(sheet.cfg.link) }
                    }
                    bmp?.let { bitmap ->
                        Image(
                            bitmap.asImageBitmap(),
                            contentDescription = "${t(lang, "qrCode")}: ${sheet.cfg.name}",
                            modifier = Modifier.size(240.dp)
                                .align(Alignment.CenterHorizontally)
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
                    Spacer(Modifier.height(10.dp))
                    MenuOption(Icons.share, t(lang, "shareQr"), "") {
                        scope.launch {
                            val uri = withContext(Dispatchers.IO) {
                                runCatching {
                                    val bitmap = qrBitmap(sheet.cfg.link, 1024)
                                        ?: return@runCatching null
                                    val dir = File(ctx.cacheDir, "qr").apply { mkdirs() }
                                    val file = File(dir, "pronet-qr.png")
                                    file.outputStream().use { out ->
                                        bitmap.compress(
                                            android.graphics.Bitmap.CompressFormat.PNG,
                                            100, out,
                                        )
                                    }
                                    FileProvider.getUriForFile(
                                        ctx, "${ctx.packageName}.fileprovider", file,
                                    )
                                }.getOrNull()
                            }
                            if (uri == null) {
                                actions.onToast(t(lang, "copyFailed"))
                            } else {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/png"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                ctx.startActivity(
                                    Intent.createChooser(send, t(lang, "shareQr"))
                                )
                            }
                        }
                    }
                    MenuOption(Icons.copy, t(lang, "copyLink"), "") {
                        copyToClipboard(ctx, sheet.cfg.link)
                        actions.onToast(t(lang, "copied"))
                    }
                    MenuOption(Icons.share, t(lang, "share"), "") {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, sheet.cfg.link)
                        }
                        ctx.startActivity(Intent.createChooser(send, sheet.cfg.name))
                    }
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
                Sheet.Onboarding -> {
                    var step by remember { mutableStateOf(0) }
                    val steps = listOf(
                        t(lang, "onboard1T") to t(lang, "onboard1"),
                        t(lang, "onboard2T") to t(lang, "onboard2"),
                        t(lang, "onboard3T") to t(lang, "onboard3"),
                    )
                    SheetTitle(steps[step].first)
                    Text(
                        steps[step].second, color = tk.label, fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 28.dp, vertical = 14.dp),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        steps.indices.forEach { i ->
                            Box(
                                Modifier.padding(horizontal = 4.dp)
                                    .size(if (i == step) 22.dp else 8.dp, 8.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (i == step) tk.accent else tk.label2.copy(alpha = 0.35f)
                                    )
                            )
                        }
                    }
                    MenuOption(
                        Icons.power,
                        if (step < steps.lastIndex) t(lang, "onboardNext")
                        else t(lang, "onboardDone"),
                        "",
                    ) {
                        if (step < steps.lastIndex) step++ else onDismiss()
                    }
                    if (step < steps.lastIndex) {
                        MenuOption(Icons.close, t(lang, "onboardSkip"), "") { onDismiss() }
                    }
                }
                Sheet.FakeGps -> {
                    // Honest guidance only: ProNet does not fake GPS.
                    SheetTitle(t(lang, "fakeGps"))
                    Text(
                        t(lang, "fakeGpsText"), color = tk.label, fontSize = 15.5.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                    MenuOption(Icons.settings, t(lang, "openDevSettings"), "") {
                        runCatching {
                            ctx.startActivity(
                                Intent(AndroidSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                            )
                        }.onFailure {
                            runCatching {
                                ctx.startActivity(Intent(AndroidSettings.ACTION_SETTINGS))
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
            QrScanner(
                onResult = { text ->
                    onDismiss()
                    if (text.isBlank()) actions.onToast(t(lang, "invalidLink"))
                    else actions.onPreviewImport(text, "", "")
                },
                contentDescription = t(lang, "qrTitle"),
                onError = { actions.onToast(it) },
            )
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
    var query by rememberSaveable { mutableStateOf("") }
    var reverse by remember {
        mutableStateOf(Store.prefs(ctx).getBoolean("splitReverse", false))
    }
    val apps by produceState<List<Pair<String, String>>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .distinctBy { it.first }
                .filter { it.first != ctx.packageName }
                .sortedBy { it.second.lowercase() }
        }
    }
    val splitWarnings by VpnState.splitWarnings.collectAsState()
    val installed = remember(apps) { apps.map { it.first }.toSet() }
    val invalidChosen = if (apps.isEmpty()) emptyList()
    else settings.splitApps.filter { it !in installed }
    val visibleApps by remember(apps, query) {
        derivedStateOf {
            if (query.isBlank()) apps
            else {
                val q = query.trim().lowercase()
                apps.filter {
                    it.second.lowercase().contains(q) || it.first.lowercase().contains(q)
                }
            }
        }
    }
    SheetTitle(t(lang, "splitPick"))
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                t(lang, "splitOn"), color = tk.label, fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                t(lang, "splitOnSub"), color = tk.label2, fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        GlassToggle(settings.splitTunneling) { v ->
            actions.onUpdateSettings { splitTunneling = v }
        }
    }
    Text(
        t(lang, "splitEmpty"), color = tk.label2, fontSize = 13.5.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
    )
    // Reverse mode is UI state only until the core exposes a field for
    // it; it is labelled as such and never silently applied.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "${t(lang, "splitReverse")} · ${t(lang, "soon")}",
                color = tk.label, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                t(lang, "splitReverseSub"), color = tk.label2,
                fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }
        GlassToggle(reverse) { v ->
            reverse = v
            Store.prefs(ctx).edit().putBoolean("splitReverse", v).apply()
            if (v) actions.onToast(t(lang, "splitReverseSub"))
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp)).background(tk.fieldBg)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        StrokeIcon(Icons.search, tk.label3, 18.dp, strokeWidth = 2.2f)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(
                t(lang, "splitSearch"), color = tk.label3, fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            BasicTextField(
                value = query, onValueChange = { query = it },
                textStyle = TextStyle(
                    color = tk.label, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = t(lang, "splitSearch")
                },
            )
        }
        if (query.isNotEmpty()) Box(
            Modifier.size(48.dp)
                .semantics {
                    contentDescription = t(lang, "cancel")
                    role = Role.Button
                }
                .clickable { query = "" },
            contentAlignment = Alignment.Center,
        ) { StrokeIcon(Icons.close, tk.label2, 15.dp, strokeWidth = 2.4f) }
    }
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
        if (apps.isEmpty()) {
            Text(
                t(lang, "running"), color = tk.label2, fontSize = 14.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            )
        }
        visibleApps.forEach { (pkg, label) ->
            val on = pkg in settings.splitApps
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = label
                        role = Role.Checkbox
                        selected = on
                    }
                    .clickable {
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
                Column(Modifier.weight(1f)) {
                    Text(
                        label, color = tk.label, fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        pkg, color = tk.label3, fontSize = 12.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Tool-result body: short line-based results (exit IP, leak check,
 * speed, ping) render as a blue glass card with label/value rows
 * and the flag + country/city line as the headline. Long prose
 * (privacy, welcome) stays plain text.
 */
@Composable
internal fun InfoBody(body: String) {
    val tk = LocalTokens.current
    val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val structured = lines.size in 2..9 && lines.all { it.length <= 110 }
    if (!structured) {
        Text(
            body, color = tk.label, fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
        return
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .solidCard(RoundedCornerShape(26.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        lines.forEach { line ->
            val flagHeadline = line.length > 2 &&
                Character.codePointAt(line, 0) in 0x1F1E6..0x1F1FF
            val sep = line.indexOf(": ")
            when {
                flagHeadline -> Text(
                    line, color = tk.label, fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                sep in 1..24 -> Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        line.substring(0, sep), color = tk.label2,
                        fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(64.dp),
                    )
                    Text(
                        "\u2066${line.substring(sep + 2)}\u2069",
                        color = tk.label, fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                }
                else -> Text(
                    line, color = tk.label2, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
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
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics {
                contentDescription = listOf(label, sub)
                    .filter { it.isNotBlank() }.joinToString(", ")
                role = Role.Button
                this.selected = selected
            }
            .clip(RoundedCornerShape(22.dp))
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
    subscriptions: MutableList<SubscriptionGroup>,
    actions: Actions,
    onDismiss: () -> Unit,
) {
    val tk = LocalTokens.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .liquidGlass(RoundedCornerShape(30.dp), surface = tk.sheetBg)
                .imePadding()
                .heightIn(max = 760.dp)
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
        ) {
            when (dialog) {
                is Dlg.Paste -> {
                    val manualMode = dialog.proto != null
                    var link by remember { mutableStateOf("") }
                    var name by remember { mutableStateOf("") }
                    var protocol by remember(dialog.proto) {
                        mutableStateOf(
                            if (dialog.proto == null || dialog.proto == "manual") {
                                "VLESS"
                            } else dialog.proto
                        )
                    }
                    var host by remember { mutableStateOf("") }
                    var port by remember { mutableStateOf("443") }
                    var credential by remember { mutableStateOf("") }
                    var transport by remember { mutableStateOf("tcp") }
                    var security by remember { mutableStateOf("tls") }
                    var path by remember { mutableStateOf("/") }
                    var sni by remember { mutableStateOf("") }
                    var publicKey by remember { mutableStateOf("") }
                    var shortId by remember { mutableStateOf("") }
                    var fingerprint by remember { mutableStateOf("chrome") }
                    var flow by remember { mutableStateOf("") }
                    var method by remember { mutableStateOf("aes-256-gcm") }
                    var peerKey by remember { mutableStateOf("") }
                    var username by remember { mutableStateOf("") }
                    DialogTitle(
                        if (manualMode) t(lang, "manualAdd") else t(lang, "pasteTitle")
                    )
                    DialogText(
                        if (manualMode) t(lang, "manualAddSub") else t(lang, "pasteText")
                    )
                    if (!manualMode) {
                        FieldLabel(t(lang, "linkLabel"))
                        GlassField(
                            link, { link = it }, "vless://…", ltr = true,
                            multiline = true, contentDescription = t(lang, "linkLabel"),
                        )
                    } else {
                        FieldLabel(t(lang, "protocol"))
                        ChoiceChips(
                            options = listOf(
                                "VLESS", "VMess", "Trojan", "Shadowsocks",
                                "WireGuard", "HTTP", "SOCKS",
                            ),
                            current = protocol,
                        ) { v ->
                            protocol = v
                            security = when (v) {
                                "VLESS", "VMess", "Trojan", "HTTP" -> "tls"
                                else -> "none"
                            }
                            if (v == "WireGuard" && port == "443") port = "51820"
                            if (v == "SOCKS" && port == "443") port = "1080"
                        }
                        Spacer(Modifier.height(12.dp))
                        FieldLabel(t(lang, "hostLabel"))
                        GlassField(
                            host, { host = it }, t(lang, "hostLabel"), ltr = true,
                            keyboardType = KeyboardType.Uri,
                            contentDescription = t(lang, "hostLabel"),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                GlassField(
                                    port,
                                    { port = it.filter { c -> c.isDigit() }.take(5) },
                                    t(lang, "portLabel"), ltr = true,
                                    keyboardType = KeyboardType.Number,
                                    contentDescription = t(lang, "portLabel"),
                                )
                            }
                            Box(Modifier.weight(2f)) {
                                GlassField(
                                    credential, { credential = it },
                                    when (protocol) {
                                        "VLESS", "VMess" -> t(lang, "uuidLabel")
                                        "WireGuard" -> t(lang, "privateKeyLabel")
                                        "HTTP", "SOCKS" -> t(lang, "passwordLabel")
                                        else -> t(lang, "passwordLabel")
                                    },
                                    ltr = true,
                                    password = protocol != "VLESS" && protocol != "VMess",
                                )
                            }
                        }
                        if (protocol == "Shadowsocks") {
                            Spacer(Modifier.height(8.dp))
                            FieldLabel(t(lang, "methodLabel"))
                            ChoiceChips(
                                options = listOf(
                                    "aes-256-gcm", "aes-128-gcm",
                                    "chacha20-ietf-poly1305", "2022-blake3-aes-256-gcm",
                                ),
                                current = method,
                            ) { method = it }
                        }
                        if (protocol == "WireGuard") {
                            Spacer(Modifier.height(8.dp))
                            FieldLabel(t(lang, "peerKeyLabel"))
                            GlassField(
                                peerKey, { peerKey = it }, t(lang, "peerKeyLabel"),
                                ltr = true,
                            )
                        }
                        if (protocol == "HTTP" || protocol == "SOCKS") {
                            Spacer(Modifier.height(8.dp))
                            FieldLabel(t(lang, "usernameLabel"))
                            GlassField(
                                username, { username = it },
                                t(lang, "usernameLabel"), ltr = true,
                            )
                        }
                        if (protocol in listOf("VLESS", "VMess", "Trojan")) {
                            Spacer(Modifier.height(12.dp))
                            FieldLabel(t(lang, "transport"))
                            ChoiceChips(
                                options = listOf(
                                    "tcp", "ws", "grpc", "httpupgrade", "xhttp",
                                ),
                                current = transport,
                            ) { transport = it }
                            Spacer(Modifier.height(12.dp))
                            FieldLabel(t(lang, "security"))
                            ChoiceChips(
                                options = if (protocol == "VMess") {
                                    listOf("none", "tls")
                                } else {
                                    listOf("none", "tls", "reality")
                                },
                                current = security,
                            ) { security = it }
                            if (transport != "tcp") {
                                Spacer(Modifier.height(8.dp))
                                FieldLabel(t(lang, "pathLabel"))
                                GlassField(
                                    path, { path = it }, t(lang, "pathLabel"),
                                    ltr = true,
                                )
                            }
                            if (security != "none") {
                                Spacer(Modifier.height(8.dp))
                                FieldLabel(t(lang, "sniLabel"))
                                GlassField(
                                    sni, { sni = it }, t(lang, "sniLabel"),
                                    ltr = true, keyboardType = KeyboardType.Uri,
                                )
                            }
                            if (security == "reality") {
                                Spacer(Modifier.height(8.dp))
                                FieldLabel(t(lang, "publicKeyLabel"))
                                GlassField(
                                    publicKey, { publicKey = it },
                                    t(lang, "publicKeyLabel"), ltr = true,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)) {
                                        GlassField(
                                            shortId, { shortId = it },
                                            t(lang, "shortIdLabel"), ltr = true,
                                        )
                                    }
                                    Box(Modifier.weight(1f)) {
                                        GlassField(
                                            fingerprint, { fingerprint = it },
                                            t(lang, "fingerprintLabel"), ltr = true,
                                        )
                                    }
                                }
                            }
                            if (protocol == "VLESS") {
                                Spacer(Modifier.height(8.dp))
                                FieldLabel(t(lang, "flowLabel"))
                                ChoiceChips(
                                    options = listOf("", "xtls-rprx-vision"),
                                    current = flow,
                                    labelOf = { it.ifBlank { t(lang, "auto") } },
                                ) { flow = it }
                            }
                        }
                        if (protocol == "HTTP") {
                            Spacer(Modifier.height(12.dp))
                            FieldLabel(t(lang, "security"))
                            ChoiceChips(
                                options = listOf("none", "tls"),
                                current = security,
                            ) { security = it }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "nameLabel"))
                    GlassField(name, { name = it }, t(lang, "namePh"))
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "add")) {
                        val input = if (manualMode) {
                            buildManualLink(
                                protocol = protocol,
                                name = name,
                                host = host,
                                port = port.toIntOrNull(),
                                credential = credential,
                                transport = transport,
                                security = security,
                                path = path,
                                sni = sni,
                                publicKey = publicKey,
                                shortId = shortId,
                                fingerprint = fingerprint,
                                flow = flow,
                                method = method,
                                peerKey = peerKey,
                                username = username,
                            )
                        } else link.trim()
                        when {
                            input.isNullOrBlank() ->
                                actions.onToast(
                                    if (manualMode) t(lang, "manualInvalid")
                                    else t(lang, "invalidLink")
                                )
                            manualMode && ConfigParser.validate(input) != null ->
                                actions.onToast(
                                    ConfigParser.validate(input)
                                        ?: t(lang, "manualInvalid")
                                )
                            else -> {
                                onDismiss()
                                actions.onPreviewImport(input, "", "")
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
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
                            u.startsWith("http://", ignoreCase = true) ->
                                actions.onToast(t(lang, "httpSubRejected"))
                            !u.startsWith("https://", ignoreCase = true) ->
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
                is Dlg.EditSubscription -> {
                    val sub = dialog.sub
                    var name by remember { mutableStateOf(sub.name) }
                    var url by remember { mutableStateOf(sub.url) }
                    var userAgent by remember { mutableStateOf(sub.userAgent) }
                    var filter by remember { mutableStateOf(sub.remarksFilter) }
                    var enableUpdate by remember { mutableStateOf(sub.enableUpdate) }
                    var autoUpdate by remember { mutableStateOf(sub.autoUpdate) }
                    var interval by remember { mutableStateOf(sub.autoUpdateIntervalMinutes.toString()) }
                    var allowHttp by remember { mutableStateOf(sub.allowInsecureHttp) }
                    DialogTitle(t(lang, "groupSettings"))
                    FieldLabel(t(lang, "remarks"))
                    GlassField(name, { name = it }, t(lang, "subNamePh"))
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "subUrlLabel"))
                    GlassField(url, { url = it }, "https://…", ltr = true, multiline = true)
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "userAgentLabel"))
                    GlassField(userAgent, { userAgent = it }, "ProNet/1.0.0", ltr = true)
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "remarksFilter"))
                    GlassField(filter, { filter = it }, ".*", ltr = true)
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(t(lang, "enableUpdate"), color = tk.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        GlassToggle(enableUpdate) { enableUpdate = it }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(t(lang, "enableAutoUpdate"), color = tk.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        GlassToggle(autoUpdate) { autoUpdate = it }
                    }
                    FieldLabel(t(lang, "autoInterval"))
                    GlassField(interval, { interval = it.filter { c -> c.isDigit() } }, "1440", ltr = true, keyboardType = KeyboardType.Number)
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(t(lang, "allowInsecureHttp"), color = tk.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        GlassToggle(allowHttp) { allowHttp = it }
                    }
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "save")) {
                        val u = url.trim()
                        val rxOk = filter.isBlank() || runCatching { Regex(filter) }.isSuccess
                        when {
                            u.startsWith("http://", true) && !allowHttp ->
                                actions.onToast(t(lang, "httpSubRejected"))
                            !u.startsWith("https://", true) &&
                                !(allowHttp && u.startsWith("http://", true)) ->
                                actions.onToast(t(lang, "invalidUrl"))
                            !rxOk -> actions.onToast(t(lang, "invalidUrl"))
                            else -> {
                                val idx = subscriptions.indexOfFirst { it.id == sub.id }
                                if (idx >= 0) {
                                    val newName = name.ifBlank { sub.name }
                                    subscriptions[idx] = sub.copy(
                                        name = newName, url = u,
                                        userAgent = userAgent.trim(),
                                        remarksFilter = filter.trim(),
                                        enableUpdate = enableUpdate,
                                        autoUpdate = autoUpdate,
                                        autoUpdateIntervalMinutes = (interval.toIntOrNull() ?: 1440).coerceAtLeast(15),
                                        allowInsecureHttp = allowHttp,
                                    )
                                    configs.forEachIndexed { i, c ->
                                        if (c.groupId == sub.id) configs[i] = c.copy(group = newName)
                                    }
                                }
                                actions.onPersist(); onDismiss()
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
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
                    val ctx = LocalContext.current
                    var dns by remember {
                        mutableStateOf(
                            Store.prefs(ctx).getString("dnsServers", null)
                                ?.takeIf { it.isNotBlank() } ?: settings.customDns
                        )
                    }
                    DialogTitle("DNS")
                    DialogText(t(lang, "dnsDialogText"))
                    GlassField(
                        dns, { dns = it }, "1.1.1.1, 8.8.8.8", ltr = true,
                        multiline = true, contentDescription = "DNS",
                    )
                    Spacer(Modifier.height(12.dp))
                    FieldLabel(t(lang, "dnsPreset"))
                    ChoiceChips(
                        options = listOf(
                            "1.1.1.1", "8.8.8.8", "9.9.9.9",
                            "1.1.1.1, 1.0.0.1",
                            "https://cloudflare-dns.com/dns-query",
                        ),
                        current = dns,
                    ) { dns = it }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        t(lang, "dnsMultipleNote"), color = tk.label2,
                        fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "save")) {
                        val parsed = parseDnsInput(dns)
                        if (parsed == null) {
                            actions.onToast(t(lang, "dnsInvalid"))
                        } else {
                            val (primaryIp, normalized) = parsed
                            Store.prefs(ctx).edit()
                                .putString("dnsServers", normalized).apply()
                            actions.onUpdateSettings {
                                // Current core takes one IP; DoH/extra
                                // servers stay saved above for core support.
                                if (primaryIp != null) customDns = primaryIp
                            }
                            onDismiss()
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
                }
                is Dlg.TextSetting -> {
                    val isDomains = dialog.kind == "directDomains"
                    val isSocksPort = dialog.kind == "socksPort"
                    val titleKey = when {
                        isDomains -> "directDomains"
                        isSocksPort -> "socksAddr"
                        else -> "sniOverride"
                    }
                    var text by remember(dialog.kind) {
                        mutableStateOf(
                            when {
                                isDomains -> settings.directDomains.joinToString("\n")
                                isSocksPort -> settings.socksProxyPort.toString()
                                else -> settings.tlsSniOverride
                            }
                        )
                    }
                    DialogTitle(t(lang, titleKey))
                    DialogText(
                        t(
                            lang, when {
                                isDomains -> "directDomainsText"
                                isSocksPort -> "socksAddrSub"
                                else -> "sniOverrideText"
                            }
                        )
                    )
                    GlassField(
                        text, { text = it },
                        when {
                            isDomains -> "example.com"
                            isSocksPort -> "10808"
                            else -> "www.example.com"
                        },
                        ltr = true, multiline = isDomains,
                        contentDescription = t(lang, titleKey),
                    )
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "save")) {
                        if (isDomains) {
                            val parsed = RoutingDomains.parse(text)
                            val entered = text.split('\n', ',', ';', ' ', '\t')
                                .count { it.isNotBlank() }
                            if (entered > 0 && parsed.isEmpty()) {
                                actions.onToast(t(lang, "invalidDomain"))
                            } else {
                                actions.onUpdateSettings {
                                    directDomains = parsed.toMutableList()
                                }
                                onDismiss()
                            }
                        } else if (isSocksPort) {
                            val port = text.trim().toIntOrNull()
                            if (port == null || port !in 1024..65535) {
                                actions.onToast(t(lang, "invalidPort"))
                            } else {
                                actions.onUpdateSettings { socksProxyPort = port }
                                onDismiss()
                            }
                        } else {
                            val sni = text.trim().lowercase()
                            if (sni.isNotEmpty() && !RoutingDomains.isHostname(sni)) {
                                actions.onToast(t(lang, "invalidDomain"))
                            } else {
                                actions.onUpdateSettings { tlsSniOverride = sni }
                                onDismiss()
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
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
                    if (report.errors.isNotEmpty() || report.unsupported.isNotEmpty()) {
                        Text(
                            (report.errors + report.unsupported).take(5).joinToString("\n"),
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
                is Dlg.SubscriptionDiff -> {
                    DialogTitle(t(lang, "subDiffTitle"))
                    DialogText(
                        "${dialog.sub.name}\n" +
                            "${Strings.num(lang, dialog.addedNames.size)} ${t(lang, "subAdded")} · " +
                            "${Strings.num(lang, dialog.removedNames.size)} ${t(lang, "subRemoved")} · " +
                            "${Strings.num(lang, dialog.keptCount)} ${t(lang, "subKept")}"
                    )
                    Column(
                        Modifier.fillMaxWidth().height(220.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        dialog.addedNames.take(50).forEach { name ->
                            Text(
                                "+ $name", color = tk.green, fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 3.dp),
                            )
                        }
                        dialog.removedNames.take(50).forEach { name ->
                            Text(
                                "− $name", color = tk.red, fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 3.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    SaveButton(t(lang, "applyUpdate")) {
                        actions.onApplySubDiff(dialog.sub, dialog.report, dialog.userInfo)
                        onDismiss()
                    }
                    Spacer(Modifier.height(10.dp))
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
                    var busy by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    DialogTitle(t(lang, "restorePassword"))
                    DialogText(t(lang, "restorePasswordSub"))
                    GlassField(
                        password, { password = it }, "••••••••", ltr = true,
                        password = true,
                        contentDescription = t(lang, "restorePassword"),
                    )
                    Spacer(Modifier.height(18.dp))
                    SaveButton(if (busy) t(lang, "running") else t(lang, "restore")) {
                        if (busy) return@SaveButton
                        if (password.isEmpty()) {
                            actions.onToast(t(lang, "wrongPassword"))
                        } else {
                            busy = true
                            scope.launch {
                                val plain = withContext(Dispatchers.IO) {
                                    BackupCrypto.decrypt(dialog.text, password)
                                }
                                busy = false
                                if (plain == null) {
                                    actions.onToast(t(lang, "wrongPassword"))
                                } else {
                                    actions.onDialog(
                                        Dlg.RestoreChoice(
                                            plain, backupSummary(lang, plain),
                                        )
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
                }
                Dlg.BackupExport -> {
                    var password by remember { mutableStateOf("") }
                    var plainConfirmed by remember { mutableStateOf(false) }
                    DialogTitle(t(lang, "backup"))
                    DialogText(t(lang, "backupPasswordSub"))
                    FieldLabel(t(lang, "backupPassword"))
                    GlassField(
                        password, { password = it }, "••••••••", ltr = true,
                        password = true,
                        contentDescription = t(lang, "backupPassword"),
                    )
                    if (password.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            t(lang, "plainBackupWarning"), color = tk.red,
                            fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics {
                                    contentDescription = t(lang, "plainBackupConfirm")
                                    role = Role.Checkbox
                                    selected = plainConfirmed
                                }
                                .clickable { plainConfirmed = !plainConfirmed }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape)
                                    .background(
                                        if (plainConfirmed) tk.accent else tk.fieldBg
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (plainConfirmed) {
                                    StrokeIcon(
                                        Icons.check, Color.White, 16.dp,
                                        strokeWidth = 2.8f,
                                    )
                                }
                            }
                            Text(
                                t(lang, "plainBackupConfirm"), color = tk.label,
                                fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    SaveButton(t(lang, "backup")) {
                        if (password.isEmpty() && !plainConfirmed) {
                            actions.onToast(t(lang, "plainBackupWarning"))
                        } else {
                            actions.onExportBackup(password.ifEmpty { null })
                            onDismiss()
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SaveButton(t(lang, "shareBackup")) {
                        if (password.isEmpty() && !plainConfirmed) {
                            actions.onToast(t(lang, "plainBackupWarning"))
                        } else {
                            actions.onShareBackup(password.ifEmpty { null })
                            onDismiss()
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CancelButton(lang) { onDismiss() }
                }
            }
        }
    }
}

/** Wrapping choice chips with 48dp targets, used by manual/DNS forms. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceChips(
    options: List<String>,
    current: String,
    labelOf: (String) -> String = { it },
    onPick: (String) -> Unit,
) {
    val tk = LocalTokens.current
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val on = option == current
            val label = labelOf(option)
            Box(
                Modifier.height(48.dp)
                    .semantics {
                        contentDescription = label
                        role = Role.RadioButton
                        selected = on
                    }
                    .clickable { onPick(option) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(
                            if (on) Brush.linearGradient(
                                listOf(Color(0xFF2F9DF0), Color(0xFF0A63D8))
                            ) else Brush.linearGradient(listOf(tk.fieldBg, tk.fieldBg))
                        )
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        label, color = if (on) Color.White else tk.label2,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    )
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
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    contentDescription: String? = null,
) {
    val tk = LocalTokens.current
    CompositionLocalProvider(
        LocalLayoutDirection provides if (ltr) LayoutDirection.Ltr else LocalLayoutDirection.current
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(RoundedCornerShape(18.dp)).background(tk.fieldBg)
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
                visualTransformation = if (password) {
                    PasswordVisualTransformation()
                } else {
                    androidx.compose.ui.text.input.VisualTransformation.None
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else keyboardType,
                ),
                modifier = Modifier.fillMaxWidth().semantics {
                    if (contentDescription != null) {
                        this.contentDescription = contentDescription
                    }
                },
            )
        }
    }
}

@Composable
private fun SaveButton(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { contentDescription = label; role = Role.Button }
            .clip(RoundedCornerShape(999.dp))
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
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { contentDescription = t(lang, "cancel"); role = Role.Button }
            .clip(RoundedCornerShape(999.dp))
            .background(tk.fieldBg).clickable { onClick() }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(t(lang, "cancel"), color = tk.label, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
    }
}


/**
 * Validates "1.1.1.1, 8.8.8.8, https://…/dns-query" style input.
 * Returns (first IP for the current core, normalized full list), or
 * null when any entry is invalid.
 */
internal fun parseDnsInput(input: String): Pair<String?, String>? {
    val parts = input.split(',', ';', '\n', ' ', '\t')
        .map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty() || parts.size > 6) return null
    var firstIp: String? = null
    var dohCount = 0
    for (part in parts) {
        when {
            part.startsWith("https://", ignoreCase = true) -> {
                val url = runCatching { URL(part) }.getOrNull() ?: return null
                if (url.host.isNullOrBlank()) return null
                dohCount++
                if (dohCount > 1) return null
            }
            isIpv4(part) -> if (firstIp == null) firstIp = part
            part.contains(':') && isIpv6(part) -> if (firstIp == null) firstIp = part
            else -> return null
        }
    }
    return firstIp to parts.joinToString(", ")
}

internal fun isIpv4(value: String): Boolean {
    val octets = value.split('.')
    return octets.size == 4 && octets.all {
        it.isNotEmpty() && it.all { c -> c.isDigit() } &&
            (it.length == 1 || !it.startsWith("0")) &&
            (it.toIntOrNull() ?: -1) in 0..255
    }
}

internal fun isIpv6(value: String): Boolean = runCatching {
    val addr = InetAddress.getByName(value)
    addr.hostAddress?.contains(':') == true
}.getOrDefault(false)

/* ---------- manual config form ---------- */

internal fun buildManualLink(
    protocol: String,
    name: String,
    host: String,
    port: Int?,
    credential: String,
    transport: String,
    security: String,
    path: String,
    sni: String,
    publicKey: String,
    shortId: String,
    fingerprint: String,
    flow: String,
    method: String,
    peerKey: String,
    username: String,
): String? {
    val h = host.trim()
    val cred = credential.trim()
    if (h.isBlank() || port == null || port !in 1..65535 || cred.isBlank()) {
        return null
    }
    val label = URLEncoder.encode(name.ifBlank { h }, "UTF-8").replace("+", "%20")
    val hostPart = if (h.contains(':') && !h.startsWith("[")) "[$h]" else h
    fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
    return when (protocol) {
        "VLESS", "Trojan" -> {
            val scheme = if (protocol == "VLESS") "vless" else "trojan"
            val params = mutableListOf<String>()
            if (protocol == "VLESS") params += "encryption=none"
            params += "security=$security"
            params += "type=$transport"
            if (transport == "grpc") {
                params += "serviceName=${enc(path.trim().trim('/'))}"
            } else if (transport != "tcp") {
                params += "path=${enc(path.ifBlank { "/" })}"
                if (sni.isNotBlank()) params += "host=${enc(sni.trim())}"
            }
            if (security != "none") {
                params += "sni=${enc(sni.ifBlank { h }.trim())}"
            }
            if (security == "reality") {
                if (publicKey.isBlank()) return null
                params += "pbk=${enc(publicKey.trim())}"
                if (shortId.isNotBlank()) params += "sid=${enc(shortId.trim())}"
                params += "fp=${enc(fingerprint.ifBlank { "chrome" }.trim())}"
            }
            if (protocol == "VLESS" && flow.isNotBlank()) {
                params += "flow=${enc(flow)}"
            }
            "$scheme://${enc(cred)}@$hostPart:$port?${params.joinToString("&")}#$label"
        }
        "VMess" -> {
            val obj = JSONObject().apply {
                put("v", "2")
                put("ps", name.ifBlank { h })
                put("add", h)
                put("port", port.toString())
                put("id", cred)
                put("aid", "0")
                put("scy", "auto")
                put("net", transport)
                put("type", "none")
                put("host", sni.trim())
                put("path", if (transport == "tcp") "" else path.ifBlank { "/" })
                put("tls", if (security == "tls") "tls" else "")
                put("sni", if (security == "tls") sni.ifBlank { h }.trim() else "")
            }
            "vmess://" + Base64.encodeToString(
                obj.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP,
            )
        }
        "Shadowsocks" -> {
            val userInfo = Base64.encodeToString(
                "$method:$cred".toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
            )
            "ss://$userInfo@$hostPart:$port#$label"
        }
        "WireGuard" -> {
            if (peerKey.isBlank()) return null
            "wireguard://${enc(cred)}@$hostPart:$port" +
                "?publickey=${enc(peerKey.trim())}#$label"
        }
        "HTTP", "SOCKS" -> {
            val scheme = when {
                protocol == "SOCKS" -> "socks"
                security == "tls" -> "https"
                else -> "http"
            }
            val userInfo = if (username.isNotBlank()) {
                "${enc(username.trim())}:${enc(cred)}@"
            } else ""
            "$scheme://$userInfo$hostPart:$port#$label"
        }
        else -> null
    }
}

/* ---------- tunnel SOCKS probe + tools (real network checks) ---------- */

internal data class SocksEndpoint(
    val host: String, val port: Int,
    val username: String? = null, val password: String? = null,
)

/**
 * Reads an optional VpnState field (requestId / socksPort / socksUser /
 * socksPass) when the core exposes it, without a compile-time dependency
 * on fields that may not exist yet. StateFlow values are unwrapped.
 */
internal fun vpnStateField(name: String): Any? = runCatching {
    val field = VpnState.javaClass.getDeclaredField(name)
    field.isAccessible = true
    val raw = field.get(VpnState)
    if (raw is kotlinx.coroutines.flow.StateFlow<*>) raw.value else raw
}.getOrNull()

/** SOCKS inbound of the running tunnel, or null when not connected. */
internal fun currentSocksEndpoint(): SocksEndpoint? {
    if (VpnState.state.value != ConnState.CONNECTED) return null
    val port = (vpnStateField("socksPort") as? Number)?.toInt()
        ?.takeIf { it in 1..65535 } ?: 10808 // XrayConfig socks-in
    val host = (vpnStateField("socksHost") as? String)
        ?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
    val user = (vpnStateField("socksUser") as? String)
        ?: (vpnStateField("socksUsername") as? String)
    val pass = (vpnStateField("socksPass") as? String)
        ?: (vpnStateField("socksPassword") as? String)
    return SocksEndpoint(host, port, user?.takeIf { it.isNotBlank() }, pass)
}

internal data class ProbeResult(
    val ok: Boolean, val endpoint: String?,
    val latencyMs: Long?, val error: String,
)

/**
 * Verifies real traffic through the tunnel SOCKS inbound against several
 * endpoints concurrently. One blocked endpoint never fails the check.
 */
internal suspend fun probeTunnel(lang: String): ProbeResult {
    val socks = currentSocksEndpoint()
        ?: return ProbeResult(false, null, null, t(lang, "exitIpOff"))
    val endpoints = listOf(
        Triple("www.gstatic.com", 443, "/generate_204"),
        Triple("cp.cloudflare.com", 443, "/generate_204"),
        Triple("captive.apple.com", 443, "/hotspot-detect.html"),
        Triple("connectivitycheck.gstatic.com", 80, "/generate_204"),
    )
    val results = withContext(Dispatchers.IO) {
        coroutineScope {
            endpoints.map { (host, port, path) ->
                async {
                    runCatching {
                        val started = System.currentTimeMillis()
                        val code = socksHttpGet(socks, host, port, path, 3_500)
                        Triple(host, code, System.currentTimeMillis() - started)
                    }.getOrElse { e ->
                        Triple(host, -1, -1L) to probeErrorName(e)
                    }
                }
            }.awaitAll()
        }
    }
    val successes = results.mapNotNull { entry ->
        when (entry) {
            is Triple<*, *, *> -> {
                @Suppress("UNCHECKED_CAST")
                val triple = entry as Triple<String, Int, Long>
                if (triple.second in listOf(200, 204)) triple else null
            }
            else -> null
        }
    }
    if (successes.isNotEmpty()) {
        val best = successes.minByOrNull { it.third }!!
        return ProbeResult(true, best.first, best.third, "")
    }
    val errors = results.mapNotNull { entry ->
        (entry as? Pair<*, *>)?.let { pair ->
            val triple = pair.first as? Triple<*, *, *>
            "${triple?.first}: ${pair.second}"
        }
    }
    return ProbeResult(
        false, null, null,
        errors.joinToString("; ").ifBlank { t(lang, "probeFailed") },
    )
}

internal fun probeErrorName(e: Throwable): String = when (e) {
    is SocketTimeoutException -> "timeout"
    is ConnectException -> "SOCKS unreachable (${e.message})"
    is UnknownHostException -> "DNS failed"
    is SSLHandshakeException -> "TLS handshake failed"
    else -> e.message ?: e.javaClass.simpleName
}

/** Minimal SOCKS5 client: CONNECT + one HTTP GET, optional TLS + auth. */
internal fun socksHttpGet(
    socks: SocksEndpoint, host: String, port: Int, path: String,
    timeoutMs: Int,
): Int {
    Socket().use { raw ->
        raw.soTimeout = timeoutMs
        raw.connect(InetSocketAddress(socks.host, socks.port), timeoutMs)
        val input = raw.getInputStream()
        val output = raw.getOutputStream()
        val methods = if (socks.username != null) {
            byteArrayOf(0x05, 0x02, 0x00, 0x02)
        } else {
            byteArrayOf(0x05, 0x01, 0x00)
        }
        output.write(methods); output.flush()
        val greeting = ByteArray(2)
        readFully(input, greeting)
        if (greeting[0] != 0x05.toByte()) {
            throw IllegalStateException("SOCKS version mismatch")
        }
        when (greeting[1].toInt()) {
            0x00 -> Unit
            0x02 -> {
                val user = (socks.username ?: "").toByteArray(Charsets.UTF_8)
                val pass = (socks.password ?: "").toByteArray(Charsets.UTF_8)
                output.write(byteArrayOf(0x01, user.size.toByte()))
                output.write(user)
                output.write(byteArrayOf(pass.size.toByte()))
                output.write(pass)
                output.flush()
                val authReply = ByteArray(2)
                readFully(input, authReply)
                if (authReply[1] != 0x00.toByte()) {
                    throw IllegalStateException("SOCKS authentication failed")
                }
            }
            else -> throw IllegalStateException("SOCKS method rejected")
        }
        val hostBytes = host.toByteArray(Charsets.UTF_8)
        output.write(
            byteArrayOf(0x05, 0x01, 0x00, 0x03, hostBytes.size.toByte())
        )
        output.write(hostBytes)
        output.write(byteArrayOf((port shr 8).toByte(), port.toByte()))
        output.flush()
        val replyHead = ByteArray(4)
        readFully(input, replyHead)
        if (replyHead[1] != 0x00.toByte()) {
            throw IllegalStateException(
                "SOCKS connect failed (code ${replyHead[1].toInt() and 0xFF})"
            )
        }
        val boundLength = when (replyHead[3].toInt()) {
            0x01 -> 4
            0x03 -> input.read().also {
                if (it < 0) throw IllegalStateException("SOCKS reply truncated")
            }
            0x04 -> 16
            else -> throw IllegalStateException("SOCKS reply address invalid")
        }
        readFully(input, ByteArray(boundLength + 2))

        val socket: Socket = if (port == 443) {
            (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(raw, host, port, true)
                .also { it.soTimeout = timeoutMs }
        } else raw
        try {
            val request = "GET $path HTTP/1.1\r\nHost: $host\r\n" +
                "User-Agent: ProNet/1.0.0\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().write(request.toByteArray(Charsets.UTF_8))
            socket.getOutputStream().flush()
            val reader = BufferedReader(
                InputStreamReader(socket.getInputStream(), Charsets.UTF_8)
            )
            val statusLine = reader.readLine()
                ?: throw IllegalStateException("Empty HTTP response")
            return statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                ?: throw IllegalStateException("Invalid HTTP response: $statusLine")
        } finally {
            if (socket !== raw) runCatching { socket.close() }
        }
    }
}

private fun readFully(input: java.io.InputStream, buffer: ByteArray) {
    var offset = 0
    while (offset < buffer.size) {
        val read = input.read(buffer, offset, buffer.size - offset)
        if (read < 0) throw IllegalStateException("Connection closed early")
        offset += read
    }
}

private val socksAuthLock = Any()

/** Runs [block] with SOCKS credentials available to java.net, if any. */
internal fun <T> withSocksAuth(socks: SocksEndpoint?, block: () -> T): T {
    if (socks?.username == null) return block()
    synchronized(socksAuthLock) {
        Authenticator.setDefault(object : Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication =
                PasswordAuthentication(
                    socks.username, (socks.password ?: "").toCharArray(),
                )
        })
        try {
            return block()
        } finally {
            Authenticator.setDefault(null)
        }
    }
}

internal fun toolProxy(): Pair<Proxy, SocksEndpoint?> {
    val socks = currentSocksEndpoint()
    return if (socks == null) {
        Proxy.NO_PROXY to null
    } else {
        Proxy(
            Proxy.Type.SOCKS, InetSocketAddress(socks.host, socks.port),
        ) to socks
    }
}

internal fun openToolConnection(url: String): Pair<HttpURLConnection, SocksEndpoint?> {
    val (proxy, socks) = toolProxy()
    val conn = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "ProNet/1.0.0")
    }
    return conn to socks
}

/** Bounded HTTP GET through the tunnel SOCKS when connected. */
internal fun httpGetText(url: String, maxBytes: Int = 200_000): String {
    val (conn, socks) = openToolConnection(url)
    try {
        return withSocksAuth(socks) {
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
            out.toString("UTF-8")
        }
    } finally {
        conn.disconnect()
    }
}

internal suspend fun runTool(lang: String, block: suspend () -> String): String =
    withContext(Dispatchers.IO) {
        runCatching {
            withTimeoutOrNull(45_000) { block() }
                ?: "${t(lang, "toolFailed")}: timeout"
        }.getOrElse { "${t(lang, "toolFailed")}: ${probeErrorName(it)}" }
    }

/** Geo lookup for an exit IP: flag emoji + country, city, ISP. */
internal data class ExitGeo(
    val flag: String, val country: String, val city: String, val org: String,
)

internal fun exitGeo(ip: String): ExitGeo? = runCatching {
    val o = JSONObject(httpGetText("https://ipapi.co/$ip/json/", 20_000))
    val code = o.optString("country_code").trim().uppercase()
    ExitGeo(
        flag = if (code.length == 2) flagEmoji(code) else "🌐",
        country = o.optString("country_name").trim(),
        city = o.optString("city").trim(),
        org = o.optString("org").trim(),
    )
}.getOrNull()

internal fun exitIpText(lang: String): String {
    val viaTunnel = currentSocksEndpoint() != null
    val ip = httpGetText("https://api.ipify.org", 1_000).trim()
    val geo = exitGeo(ip)
    val place = geo?.let {
        listOf(it.country, it.city).filter { v -> v.isNotBlank() }
            .joinToString(" · ")
    }.orEmpty()
    return listOf(
        if (viaTunnel) t(lang, "exitIpViaTunnel") else t(lang, "toolDirect"),
        if (place.isNotBlank()) "${geo!!.flag} $place" else "",
        "IP: $ip",
        if (!geo?.org.isNullOrBlank()) "${t(lang, "isp")}: ${geo!!.org}" else "",
    ).filter { it.isNotBlank() }.joinToString("\n")
}

internal fun leakText(lang: String, settings: Settings): String {
    val connected = VpnState.state.value == ConnState.CONNECTED
    val ip = runCatching { httpGetText("https://api.ipify.org", 1_000).trim() }
        .getOrDefault("—")
    val v6 = runCatching {
        httpGetText("https://api6.ipify.org", 1_000).trim()
    }.getOrDefault(if (lang == "fa") "بدون IPv6 عمومی" else "No public IPv6")
    val geo = if (ip != "—") exitGeo(ip) else null
    val place = geo?.let {
        listOf(it.country, it.city).filter { v -> v.isNotBlank() }
            .joinToString(" · ")
    }.orEmpty()
    return listOf(
        if (connected) "✓ ${t(lang, "toolTunnel")}" else "⚠ ${t(lang, "toolDirect")}",
        if (place.isNotBlank()) "${geo!!.flag} $place" else "",
        "IPv4: $ip",
        "IPv6: $v6",
        "DNS: ${settings.customDns} · " +
            if (connected) t(lang, "diagTunnel") else t(lang, "diagDirect"),
        if (!geo?.org.isNullOrBlank()) "${t(lang, "isp")}: ${geo!!.org}" else "",
        if (connected) {
            if (lang == "fa") {
                "این بررسی‌ها از داخل تونل انجام شدند؛ حل‌کننده DNS واقعی از داخل برنامه قابل مشاهده نیست."
            } else {
                "These checks ran through the tunnel; the actual DNS resolver is not observable from inside the app."
            }
        } else t(lang, "exitIpOff"),
    ).filter { it.isNotBlank() }.joinToString("\n")
}

internal fun speedText(lang: String): String {
    val viaTunnel = currentSocksEndpoint() != null
    val bytes = 10_000_000
    val (conn, socks) = openToolConnection(
        "https://speed.cloudflare.com/__down?bytes=$bytes"
    )
    val down: Double
    try {
        down = withSocksAuth(socks) {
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
            val sec = ((System.currentTimeMillis() - start) / 1000.0)
                .coerceAtLeast(0.001)
            read * 8 / sec / 1_000_000
        }
    } finally {
        conn.disconnect()
    }
    val upBytes = 2_000_000
    val (upConn, upSocks) = openToolConnection("https://speed.cloudflare.com/__up")
    val up: Double
    try {
        up = withSocksAuth(upSocks) {
            upConn.requestMethod = "POST"
            upConn.doOutput = true
            upConn.setFixedLengthStreamingMode(upBytes)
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
            val sec = ((System.currentTimeMillis() - upStart) / 1000.0)
                .coerceAtLeast(0.001)
            upBytes * 8 / sec / 1_000_000
        }
    } finally {
        upConn.disconnect()
    }
    val route = if (viaTunnel) t(lang, "toolTunnel") else t(lang, "toolDirect")
    return if (lang == "fa") {
        "$route\n" +
            "دانلود: ${Strings.faNum(String.format(Locale.US, "%.1f", down))} Mbps\n" +
            "آپلود: ${Strings.faNum(String.format(Locale.US, "%.1f", up))} Mbps"
    } else {
        "$route\n" +
            "Download: ${String.format(Locale.US, "%.1f", down)} Mbps\n" +
            "Upload: ${String.format(Locale.US, "%.1f", up)} Mbps"
    }
}

internal fun pingText(lang: String): String {
    val (proxy, socks) = toolProxy()
    val route = if (socks != null) t(lang, "toolTunnel") else t(lang, "toolDirect")
    val hosts = listOf("1.1.1.1" to 443, "8.8.8.8" to 443, "www.google.com" to 443)
    val lines = hosts.map { (host, port) ->
        val times = mutableListOf<Long>()
        repeat(3) {
            runCatching {
                withSocksAuth(socks) {
                    val t0 = System.currentTimeMillis()
                    Socket(proxy).use { socket ->
                        socket.connect(InetSocketAddress(host, port), 3_000)
                    }
                    times += System.currentTimeMillis() - t0
                }
            }
        }
        if (times.isEmpty()) "$host: —"
        else "$host: ${Strings.num(lang, times.average().roundToInt())} ms"
    }
    return (listOf(route) + lines).joinToString("\n")
}

/* ---------- Backup / restore ---------- */

/** UI-only preferences that live outside [Settings] (no core field yet). */
internal fun uiPrefsJson(ctx: Context): JSONObject {
    val prefs = Store.prefs(ctx)
    return JSONObject().apply {
        put("autoUpdateCheck", prefs.getBoolean("autoUpdateCheck", true))
        put("performanceMode", prefs.getBoolean("performanceMode", false))
        put("secureScreen", prefs.getBoolean("secureScreen", false))
        put("splitReverse", prefs.getBoolean("splitReverse", false))
        prefs.getString("dnsServers", null)?.let { put("dnsServers", it) }
    }
}

internal fun applyUiPrefsFromBackup(ctx: Context, text: String) {
    val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return
    val ui = root.optJSONObject("uiPrefs")
        ?: root.optJSONObject("settings")?.optJSONObject("uiPrefs")
        ?: return
    Store.prefs(ctx).edit().apply {
        if (ui.has("autoUpdateCheck")) {
            putBoolean("autoUpdateCheck", ui.optBoolean("autoUpdateCheck", true))
        }
        if (ui.has("performanceMode")) {
            putBoolean("performanceMode", ui.optBoolean("performanceMode"))
        }
        if (ui.has("secureScreen")) {
            putBoolean("secureScreen", ui.optBoolean("secureScreen"))
        }
        if (ui.has("splitReverse")) {
            putBoolean("splitReverse", ui.optBoolean("splitReverse"))
        }
        ui.optString("dnsServers").takeIf { it.isNotBlank() }?.let {
            putString("dnsServers", it)
        }
    }.apply()
}

/**
 * Settings object from a backup/settings file, or null when absent.
 * Delegates to [Store.settingsFromJson] so every persisted field
 * (including mtu/doh and the v16 routing/TLS/privacy fields) round-trips
 * through backup export and restore instead of a hand-kept subset.
 */
internal fun settingsFromBackup(text: String): Settings? {
    val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return null
    val o = root.optJSONObject("settings") ?: return null
    return Store.settingsFromJson(o)
}

/** Settings-only export (kind=settings, no configs or secrets). */
internal fun settingsJson(
    s: Settings, uiPrefs: JSONObject? = null,
): String = JSONObject().apply {
    put("app", "ProNet"); put("kind", "settings"); put("version", 1)
    put("settings", Store.settingsToJson(s))
    uiPrefs?.let { put("uiPrefs", it) }
}.toString(2)

internal fun backupJson(
    configs: List<ServerConfig>,
    subscriptions: List<SubscriptionGroup>,
    s: Settings,
    uiPrefs: JSONObject? = null,
): String = JSONObject().apply {
    put("app", "ProNet"); put("kind", "backup"); put("version", 1)
    put("configs", JSONArray().apply {
        configs.forEach { c ->
            put(JSONObject().apply {
                put("name", c.name); put("link", c.link); put("protocol", c.protocol)
                put("group", c.group); put("groupId", c.groupId)
                put("favorite", c.favorite); put("pinned", c.pinned)
            })
        }
    })
    put("subscriptions", JSONArray().apply {
        subscriptions.forEach { sub ->
            put(
                JSONObject().put("id", sub.id).put("name", sub.name).put("url", sub.url)
                    .put("userAgent", sub.userAgent).put("headersJson", sub.headersJson)
                    .put("remarksFilter", sub.remarksFilter)
                    .put("enableUpdate", sub.enableUpdate).put("autoUpdate", sub.autoUpdate)
                    .put("autoUpdateIntervalMinutes", sub.autoUpdateIntervalMinutes)
                    .put("allowInsecureHttp", sub.allowInsecureHttp)
                    .put("enabled", sub.enabled)
            )
        }
    })
    put("settings", JSONObject(settingsJson(s)).getJSONObject("settings"))
    uiPrefs?.let { put("uiPrefs", it) }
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
                    remarksFilter = o.optString("remarksFilter"),
                    enableUpdate = o.optBoolean("enableUpdate", true),
                    autoUpdate = o.optBoolean("autoUpdate"),
                    autoUpdateIntervalMinutes = o.optInt("autoUpdateIntervalMinutes", 1440).coerceAtLeast(15),
                    allowInsecureHttp = o.optBoolean("allowInsecureHttp"),
                    enabled = o.optBoolean("enabled", true),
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
                    favorite = o.optBoolean("favorite"), pinned = o.optBoolean("pinned"),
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
