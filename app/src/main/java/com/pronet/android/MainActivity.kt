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
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import libv2ray.Libv2ray
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

private val Accent = Color(0xFF0FB5A6)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent { ProNetApp() }
    }
}

private enum class Tab(val label: String) {
    HOME("خانه"), CONFIGS("کانفیگ‌ها"), TOOLS("ابزارها"), SETTINGS("تنظیمات")
}

@Composable
private fun ProNetApp() {
    val ctx = LocalContext.current
    var settings by remember { mutableStateOf(Store.loadSettings(ctx)) }
    val dark = when (settings.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Accent) else lightColorScheme(primary = Accent)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            MainScreen(settings) { settings = it }
        }
    }
}

private val LocalBackdrop = staticCompositionLocalOf<Backdrop> {
    error("No backdrop provided")
}

/**
 * Real liquid glass via Kyant0/AndroidLiquidGlass (Apache-2.0):
 * refraction (lens) + blur + vibrancy over the recorded background layer.
 */
@Composable
private fun glass(dark: Boolean, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(24.dp)): Modifier {
    val backdrop = LocalBackdrop.current
    val surface = if (dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.35f)
    return Modifier.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(6f.dp.toPx())
            lens(14f.dp.toPx(), 28f.dp.toPx())
        },
        onDrawSurface = { drawRect(surface) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(settings: Settings, onSettings: (Settings) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var tab by remember { mutableStateOf(Tab.HOME) }
    val configs = remember { mutableStateListOf<ServerConfig>().apply { addAll(Store.loadConfigs(ctx)) } }
    var selectedId by remember { mutableStateOf(Store.getSelectedId(ctx)) }
    var premium by remember { mutableStateOf(Store.isPremium(ctx)) }
    var usage by remember { mutableStateOf(Store.todayUsageBytes(ctx)) }
    val connState by VpnState.state.collectAsState()
    val activeName by VpnState.activeConfigName.collectAsState()
    val errorMsg by VpnState.errorMessage.collectAsState()
    var showActivation by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun persistConfigs() = Store.saveConfigs(ctx, configs)
    fun usableConfigs() = configs.filter { !it.sample && it.link.isNotBlank() && (!it.premium || premium) }
    fun currentConfig(): ServerConfig? =
        usableConfigs().firstOrNull { it.id == selectedId }
            ?: usableConfigs().minByOrNull { it.pingMs ?: Long.MAX_VALUE }

    fun startVpn() {
        val cfg = currentConfig()
        if (cfg == null) {
            notice = "هنوز کانفیگ واقعی نداری. از تب کانفیگ‌ها سابسکریپشن یا لینک کانفیگ وارد کن."
            tab = Tab.CONFIGS
            return
        }
        if (!premium && Store.todayUsageBytes(ctx) >= Store.FREE_DAILY_LIMIT_BYTES) {
            notice = "سقف رایگان امروز (1 گیگ) تمام شده. با کد فعال‌سازی می‌تونی ادامه بدی."
            showActivation = true
            return
        }
        val outbound = ConfigParser.toOutbound(cfg.link)
        if (outbound == null) {
            notice = "این کانفیگ قابل خواندن نیست."
            return
        }
        val json = XrayConfig.build(outbound, settings.customDns, settings.ipv6)
        val intent = Intent(ctx, ProNetVpnService::class.java).apply {
            action = ProNetVpnService.ACTION_START
            putExtra(ProNetVpnService.EXTRA_CONFIG, json)
            putExtra(ProNetVpnService.EXTRA_NAME, cfg.name)
        }
        ContextCompat.startForegroundService(ctx, intent)
    }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { if (it.resultCode == android.app.Activity.RESULT_OK) startVpn() }

    fun toggleConnection() {
        when (connState) {
            ConnState.CONNECTED, ConnState.CONNECTING -> {
                ctx.startService(Intent(ctx, ProNetVpnService::class.java).apply {
                    action = ProNetVpnService.ACTION_STOP
                })
            }
            else -> {
                val prepare = VpnService.prepare(ctx)
                if (prepare != null) vpnPermission.launch(prepare) else startVpn()
            }
        }
    }

    LaunchedEffect(connState) {
        if (connState == ConnState.CONNECTED) {
            while (true) {
                usage = Store.todayUsageBytes(ctx)
                kotlinx.coroutines.delay(5_000)
            }
        }
    }

    val bg = if (dark) Brush.verticalGradient(listOf(Color(0xFF0B1114), Color(0xFF0E1B1E)))
    else Brush.verticalGradient(listOf(Color(0xFFE8F4F2), Color(0xFFF7FAFA)))

    val backdrop = rememberLayerBackdrop()
    CompositionLocalProvider(LocalBackdrop provides backdrop) {
    Box(Modifier.fillMaxSize()) {
        // Background layer recorded for the liquid-glass refraction.
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(bg)) {
            Box(
                Modifier.size(340.dp).align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .background(Accent.copy(alpha = if (dark) 0.20f else 0.16f))
            )
            Box(
                Modifier.size(280.dp).align(Alignment.BottomStart)
                    .clip(CircleShape)
                    .background(Color(0xFF3E7CB1).copy(alpha = if (dark) 0.16f else 0.12f))
            )
        }
        Column(Modifier.fillMaxSize().padding(bottom = 96.dp)) {
            // Header
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("ProNet", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("پرونت — ProNet VPN", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    if (premium) "ویژه" else "رایگان",
                    color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    modifier = glass(dark).padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }

            when (tab) {
                Tab.HOME -> HomeTab(
                    dark = dark, connState = connState, activeName = activeName,
                    current = currentConfig(), usage = usage, premium = premium,
                    errorMsg = errorMsg,
                    onToggle = { toggleConnection() },
                    onActivate = { showActivation = true },
                )
                Tab.CONFIGS -> ConfigsTab(
                    dark = dark, configs = configs, selectedId = selectedId, premium = premium,
                    onSelect = { selectedId = it; Store.setSelectedId(ctx, it) },
                    onChanged = { persistConfigs() },
                    onNotice = { notice = it },
                )
                Tab.TOOLS -> ToolsTab(dark = dark, onNotice = { notice = it })
                Tab.SETTINGS -> SettingsTab(
                    dark = dark, settings = settings, premium = premium,
                    onSettings = { onSettings(it); Store.saveSettings(ctx, it) },
                    onActivate = { showActivation = true },
                )
            }
        }

        // Floating glass tab bar
        Row(
            Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth()
                .then(glass(dark)).padding(6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab.values().forEach { t ->
                val selected = tab == t
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                        .background(if (selected) Accent.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { tab = t }.padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        t.label, fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showActivation) {
        ActivationSheet(
            onDismiss = { showActivation = false },
            onActivated = {
                premium = true; Store.setPremium(ctx, true); showActivation = false
                notice = "نسخه ویژه فعال شد."
            },
        )
    }
    notice?.let { msg ->
        AlertDialog(
            onDismissRequest = { notice = null },
            confirmButton = { TextButton(onClick = { notice = null }) { Text("باشه") } },
            text = { Text(msg) },
        )
    }
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

@Composable
private fun HomeTab(
    dark: Boolean, connState: ConnState, activeName: String?,
    current: ServerConfig?, usage: Long, premium: Boolean,
    errorMsg: String?, onToggle: () -> Unit, onActivate: () -> Unit,
) {
    val ctx = LocalContext.current
    val connected = connState == ConnState.CONNECTED
    val connecting = connState == ConnState.CONNECTING
    val buttonColor by animateColorAsState(
        when {
            connected -> Accent
            connecting -> Accent.copy(alpha = 0.55f)
            else -> if (dark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.7f)
        }, label = "btn",
    )
    val scale by animateFloatAsState(if (connecting) 0.96f else 1f, spring(), label = "scale")
    val usageFraction = (usage.toFloat() / Store.FREE_DAILY_LIMIT_BYTES).coerceIn(0f, 1f)

    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(28.dp))
        Text(
            when (connState) {
                ConnState.CONNECTED -> "وصل است"
                ConnState.CONNECTING -> "در حال اتصال…"
                ConnState.ERROR -> "اتصال نشد"
                ConnState.DISCONNECTED -> "قطع است"
            },
            fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
            color = if (connected) Accent else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(24.dp))
        val backdrop = LocalBackdrop.current
        Box(
            Modifier.size(190.dp).scale(scale)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(4f.dp.toPx())
                        lens(24f.dp.toPx(), 48f.dp.toPx())
                    },
                    onDrawSurface = { drawRect(buttonColor.copy(alpha = if (connected || connecting) 0.55f else 0.18f)) },
                )
                .clickable { onToggle() },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                when {
                    connected -> "قطع کن"
                    connecting -> "…"
                    else -> "وصل شو"
                },
                fontSize = 26.sp, fontWeight = FontWeight.Bold,
                color = if (connected || connecting) Color.White else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            when {
                connected && activeName != null -> activeName
                current != null -> "خودکار — سریع‌ترین: ${current.name}" +
                    (current.pingMs?.let { "  •  ping $it ms" } ?: "")
                else -> "کانفیگی وارد نشده"
            },
            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (connecting) {
            Spacer(Modifier.height(8.dp))
            Text("روی شبکه سخت ممکنه طول بکشه، دوباره نزن", fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (connState == ConnState.ERROR) {
            Spacer(Modifier.height(8.dp))
            Text(errorMsg ?: "خطا", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ProNety")))
            }) { Text("کانفیگ تازه از کانال تلگرام") }
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("مصرف امروز", fontWeight = FontWeight.SemiBold)
                Text(
                    if (premium) "ویژه — بدون سقف روزانه"
                    else "${formatBytes(usage)} از 1 GB",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!premium) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { usageFraction },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = Accent,
                )
                Spacer(Modifier.height(8.dp))
                Text("سقف رایگان نیمه‌شب ریست می‌شود", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!premium) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onActivate, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("فعال‌سازی با کد")
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun formatBytes(b: Long): String = when {
    b >= 1024L * 1024 * 1024 -> String.format("%.2f GB", b / 1073741824.0)
    b >= 1024L * 1024 -> String.format("%.0f MB", b / 1048576.0)
    b >= 1024 -> String.format("%.0f KB", b / 1024.0)
    else -> "$b B"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivationSheet(onDismiss: () -> Unit, onActivated: () -> Unit) {
    val ctx = LocalContext.current
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(16.dp).then(glass(isSystemInDarkTheme())).padding(24.dp)) {
            Text("فعال‌سازی نسخه ویژه", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("بدون اکانت و ایمیل. کد را از تلگرام می‌گیری و اینجا وارد می‌کنی.",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = code, onValueChange = { code = it.uppercase() },
                label = { Text("کد فعال‌سازی") },
                placeholder = { Text("PRONET-XXXX-XXXX") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    // MVP: local format + checksum validation only.
                    // Real server-side validation arrives with the subscription backend.
                    if (isValidActivationCode(code.trim())) onActivated()
                    else error = "کد معتبر نیست. قالب درست: PRONET-XXXX-XXXX"
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("فعال کن") }
            TextButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ProNety")))
            }, modifier = Modifier.fillMaxWidth()) { Text("خرید کد از تلگرام") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Format PRONET-XXXX-XXXX where the last char is a checksum of the previous seven. */
fun isValidActivationCode(code: String): Boolean {
    val m = Regex("^PRONET-([A-Z0-9]{4})-([A-Z0-9]{4})$").matchEntire(code) ?: return false
    val body = m.groupValues[1] + m.groupValues[2]
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    val sum = body.dropLast(1).sumOf { alphabet.indexOf(it) + 1 }
    return alphabet[sum % alphabet.length] == body.last()
}

@Composable
private fun ConfigsTab(
    dark: Boolean, configs: MutableList<ServerConfig>, selectedId: String?,
    premium: Boolean, onSelect: (String?) -> Unit, onChanged: () -> Unit,
    onNotice: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var subUrl by remember { mutableStateOf(Store.getSubscriptionUrl(ctx)) }
    var busy by remember { mutableStateOf(false) }

    fun importLinks(links: List<String>, source: String): Int {
        var added = 0
        links.forEach { link ->
            if (configs.none { it.link == link }) {
                configs.add(ServerConfig(
                    name = ConfigParser.nameOf(link, "کانفیگ ${configs.size + 1}"),
                    link = link, protocol = ConfigParser.protocolOf(link),
                ))
                added++
            }
        }
        if (added > 0) {
            configs.removeAll { it.sample }
            onChanged()
        }
        onNotice(if (added > 0) "$added کانفیگ از $source اضافه شد." else "کانفیگ تازه‌ای پیدا نشد.")
        return added
    }

    fun refreshSubscription() {
        if (subUrl.isBlank()) { onNotice("اول آدرس سابسکریپشن را وارد کن."); return }
        busy = true
        scope.launch {
            val body = withContext(Dispatchers.IO) {
                runCatching {
                    val conn = URL(subUrl).openConnection() as HttpURLConnection
                    conn.connectTimeout = 15_000; conn.readTimeout = 15_000
                    conn.inputStream.bufferedReader().readText()
                }.getOrNull()
            }
            busy = false
            if (body == null) onNotice("سابسکریپشن خوانده نشد. اتصال یا آدرس را چک کن.")
            else importLinks(ConfigParser.parseSubscription(body), "سابسکریپشن")
        }
    }

    fun pingAll() {
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) {
                configs.filter { !it.sample && it.link.isNotBlank() }.forEach { cfg ->
                    val outbound = ConfigParser.toOutbound(cfg.link)
                    cfg.pingMs = if (outbound == null) null else runCatching {
                        Libv2ray.measureOutboundDelay(
                            XrayConfig.probeConfig(outbound),
                            "https://www.gstatic.com/generate_204",
                        )
                    }.getOrNull()?.takeIf { it > 0 }
                }
            }
            configs.sortBy { it.pingMs ?: Long.MAX_VALUE }
            onChanged()
            busy = false
            onNotice("تست تأخیر تمام شد. سریع‌ترین بالا است.")
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                Text("سابسکریپشن", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = subUrl,
                    onValueChange = { subUrl = it; Store.setSubscriptionUrl(ctx, it) },
                    label = { Text("آدرس سابسکریپشن") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { refreshSubscription() }, enabled = !busy) {
                        Text(if (busy) "…" else "به‌روزرسانی")
                    }
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = cm.primaryClip?.getItemAt(0)?.text?.toString() ?: ""
                        importLinks(ConfigParser.parseSubscription(text), "کلیپ‌بورد")
                    }) { Text("وارد کردن از کلیپ‌بورد") }
                    TextButton(onClick = { pingAll() }, enabled = !busy) { Text("تست تأخیر همه") }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().then(glass(dark))
                    .clickable { onSelect(null) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("خودکار — سریع‌ترین", fontWeight = FontWeight.SemiBold)
                    Text("اپ خودش تست می‌کند و سریع‌ترین زنده را نگه می‌دارد",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (selectedId == null) Text("فعال", color = Accent, fontWeight = FontWeight.Bold)
            }
        }
        if (configs.isEmpty()) {
            item {
                Text("هنوز کانفیگی نیست. سابسکریپشن وارد کن یا لینک کانفیگ را از کلیپ‌بورد بیاور.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(configs, key = { it.id }) { cfg ->
            val locked = cfg.premium && !premium
            val dead = !cfg.sample && cfg.pingMs == null
            Row(
                Modifier.fillMaxWidth().then(glass(dark))
                    .clickable(enabled = !locked && !cfg.sample) { onSelect(cfg.id) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(cfg.name, fontWeight = FontWeight.SemiBold,
                        color = if (dead) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface)
                    Text(
                        cfg.protocol + (cfg.pingMs?.let { "  •  ping $it ms" } ?: "") +
                            if (cfg.sample) "  •  نمونه" else "",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when {
                    locked -> Text("ویژه 🔒", color = Accent, fontSize = 13.sp)
                    cfg.id == selectedId -> Text("انتخاب‌شده", color = Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ToolsTab(dark: Boolean, onNotice: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pingHost by remember { mutableStateOf("1.1.1.1") }

    fun run(label: String, block: suspend () -> String) {
        busy = true
        scope.launch {
            result = withContext(Dispatchers.IO) { runCatching { block() }.getOrElse { "خطا: ${it.message}" } }
            busy = false
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                Text("ابزارها", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("همه ابزار شبکه در همین یک اپ", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                result?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, fontSize = 14.sp)
                }
                if (busy) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
                }
            }
        }
        item {
            ToolRow(dark, "بررسی IP و موقعیت", "IP عمومی فعلی تو") {
                run("ip") {
                    val ip = URL("https://api.ipify.org").readText().trim()
                    val geo = runCatching {
                        val o = org.json.JSONObject(URL("https://ipapi.co/$ip/json/").readText())
                        "${o.optString("country_name")} — ${o.optString("city")}"
                    }.getOrDefault("")
                    "IP: $ip\n$geo"
                }
            }
        }
        item {
            ToolRow(dark, "تست سرعت", "دانلود آزمایشی از Cloudflare") {
                run("speed") {
                    val bytes = 10_000_000
                    val start = System.currentTimeMillis()
                    URL("https://speed.cloudflare.com/__down?bytes=$bytes").openStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        while (input.read(buf) > 0) { /* drain */ }
                    }
                    val sec = (System.currentTimeMillis() - start) / 1000.0
                    String.format("سرعت دانلود: %.1f Mbps", bytes * 8 / sec / 1_000_000)
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                Text("پینگ‌سنج", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(pingHost, { pingHost = it }, label = { Text("هاست") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Button(onClick = {
                    run("ping") {
                        val times = mutableListOf<Long>()
                        repeat(4) {
                            val t0 = System.currentTimeMillis()
                            Socket().use { s -> s.connect(InetSocketAddress(pingHost.trim(), 443), 3000) }
                            times += System.currentTimeMillis() - t0
                        }
                        "ping $pingHost: میانگین ${times.average().toInt()} ms (کمترین ${times.min()}، بیشترین ${times.max()})"
                    }
                }, enabled = !busy) { Text("تست کن") }
            }
        }
        item { ToolRow(dark, "تست نشت DNS", "به‌زودی") { onNotice("تست نشت DNS در نسخه بعدی می‌آید.") } }
        item { ToolRow(dark, "وارد کردن با QR", "به‌زودی") { onNotice("وارد کردن QR در نسخه بعدی می‌آید. فعلاً از کلیپ‌بورد استفاده کن.") } }
        item { ToolRow(dark, "پشتیبان‌گیری تنظیمات", "به‌زودی") { onNotice("پشتیبان‌گیری در نسخه بعدی می‌آید.") } }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ToolRow(dark: Boolean, title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().then(glass(dark)).clickable { onClick() }.padding(18.dp),
    ) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsTab(
    dark: Boolean, settings: Settings, premium: Boolean,
    onSettings: (Settings) -> Unit, onActivate: () -> Unit,
) {
    val ctx = LocalContext.current
    fun update(block: Settings.() -> Unit) {
        val copy = settings.copy().apply(block)
        onSettings(copy)
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { SectionTitle("اتصال") }
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                Text("پروتکل", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to "خودکار", "reality" to "REALITY", "vless" to "VLESS").forEach { (v, label) ->
                        Chip(label, settings.protocol == v) { update { protocol = v } }
                    }
                }
                SettingSwitch("اتصال خودکار هنگام باز شدن", settings.autoConnect) { update { autoConnect = it } }
                SettingSwitch("اتصال مجدد خودکار", settings.autoReconnect) { update { autoReconnect = it } }
                SettingSwitch("Split tunneling", settings.splitTunneling) { update { splitTunneling = it } }
                Row(
                    Modifier.fillMaxWidth().clickable {
                        runCatching {
                            ctx.startActivity(Intent("android.net.vpn.SETTINGS"))
                        }.onFailure {
                            ctx.startActivity(Intent(AndroidSettings.ACTION_VPN_SETTINGS))
                        }
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Kill switch", fontWeight = FontWeight.SemiBold)
                        Text("سوییچ خود اندروید است؛ در تنظیمات سیستم روشنش کن",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›", fontSize = 20.sp)
                }
            }
        }
        item { SectionTitle("شبکه و DNS") }
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                OutlinedTextField(
                    value = settings.customDns,
                    onValueChange = { update { customDns = it } },
                    label = { Text("DNS سفارشی (خالی = 1.1.1.1)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                SettingSwitch("DNS از داخل تونل", settings.dnsThroughTunnel) { update { dnsThroughTunnel = it } }
                SettingSwitch("IPv6", settings.ipv6) { update { ipv6 = it } }
            }
        }
        item { SectionTitle("کانفیگ و سابسکریپشن") }
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                SettingSwitch("به‌روزرسانی خودکار سابسکریپشن", settings.autoUpdateSub) { update { autoUpdateSub = it } }
                SettingSwitch("تست خودکار تأخیر", settings.autoPingTest) { update { autoPingTest = it } }
            }
        }
        item { SectionTitle("اشتراک") }
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                Text(if (premium) "نسخه ویژه فعال است" else "رایگان — روزی 1 گیگ",
                    fontWeight = FontWeight.SemiBold)
                if (!premium) {
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onActivate, modifier = Modifier.fillMaxWidth()) {
                        Text("فعال‌سازی با کد")
                    }
                }
            }
        }
        item { SectionTitle("ظاهر") }
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                Text("تم", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "سیستم", "light" to "روشن", "dark" to "تیره").forEach { (v, label) ->
                        Chip(label, settings.theme == v) { update { theme = v } }
                    }
                }
            }
        }
        item { SectionTitle("درباره") }
        item {
            Column(Modifier.fillMaxWidth().then(glass(dark)).padding(18.dp)) {
                Text("ProNet نسخه 1.0.0", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "پرونت ابزار دور زدن فیلترینگ است و وعده ناشناس ماندن نمی‌دهد. " +
                        "بدون اکانت و ایمیل کار می‌کند.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ProNety")))
                }) { Text("کانال تلگرام @ProNety") }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) Accent else Accent.copy(alpha = 0.12f))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 13.sp, color = if (selected) Color.White else Accent,
            fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
