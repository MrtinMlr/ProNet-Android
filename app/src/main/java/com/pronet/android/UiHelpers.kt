package com.pronet.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Clipboard, caches, subscription warnings and redacted diagnostics,
 * split out of MainActivity (same package, no behavior change). */

internal fun copyToClipboard(ctx: Context, text: String, sensitive: Boolean = true) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("ProNet", text)
    if (sensitive && Build.VERSION.SDK_INT >= 33) {
        // Keep config links out of clipboard previews/history surfaces
        // that honor the sensitive-content flag.
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    }
    cm.setPrimaryClip(clip)
    if (sensitive) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching {
                val current = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
                if (current == text) {
                    if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip()
                    else cm.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }, 60_000L)
    }
}

internal fun hostLabel(url: String): String =
    runCatching { URL(url).host }.getOrNull()?.ifBlank { "Subscription" } ?: "Subscription"

/* ---------- caches (host / country lookups are repeated per row) ---------- */

private val hostCache = ConcurrentHashMap<String, String>()
private val countryCache = ConcurrentHashMap<String, String>()

internal fun cachedHost(link: String): String =
    hostCache.getOrPut(link) { ConfigParser.hostOf(link) }

internal fun cachedCountry(name: String): String? =
    countryCache.getOrPut(name) { countryCodeOf(name) ?: "" }
        .takeIf { it.isNotEmpty() }

/* ---------- subscription warnings / details / diagnostics ---------- */

internal fun subscriptionWarning(lang: String, sub: SubscriptionGroup): String? {
    val now = System.currentTimeMillis()
    return when {
        sub.expiresAt in 1..now -> t(lang, "expiryExpired")
        sub.expiresAt > now && sub.expiresAt - now < 3L * 24 * 3_600_000 ->
            t(lang, "expirySoon")
        sub.trafficTotal > 0 && sub.trafficUsed > 0 &&
            sub.trafficUsed.toDouble() / sub.trafficTotal >= 0.9 ->
            t(lang, "trafficAlmostFull")
        else -> null
    }
}

internal fun configDetailsText(
    lang: String, cfg: ServerConfig, sub: SubscriptionGroup?, usageBytes: Long,
): String {
    fun date(ms: Long): String = if (ms <= 0) "—" else Strings.num(
        lang,
        SimpleDateFormat(
            "yyyy-MM-dd HH:mm", if (lang == "fa") Locale("fa") else Locale.US,
        ).format(Date(ms)),
    )
    val query = cfg.link.substringAfter('?', "").substringBefore('#')
    val params = query.split('&').filter { it.contains('=') }.associate {
        it.substringBefore('=') to it.substringAfter('=')
    }
    return buildList {
        add("${t(lang, "nameLabel")}: ${cfg.name}")
        add("${t(lang, "protocol")}: ${cfg.protocol}")
        cachedHost(cfg.link).takeIf { it.isNotBlank() }?.let {
            add("${t(lang, "hostLabel")}: $it")
        }
        params["type"]?.let { add("${t(lang, "transport")}: $it") }
        params["security"]?.let { add("${t(lang, "security")}: $it") }
        add(
            "${t(lang, "groupLabel")}: " +
                (sub?.name ?: cfg.group.ifBlank { t(lang, "myConfigs") })
        )
        if (cfg.favorite) add(t(lang, "favorite"))
        add(
            "${t(lang, "testPing")}: " +
                (cfg.pingMs?.let { "${Strings.num(lang, it)} ms" }
                    ?: t(lang, "neverTested"))
        )
        add("${t(lang, "lastTest")}: ${date(cfg.lastTestAt)}")
        add("${t(lang, "lastUsed")}: ${date(cfg.lastUsedAt)}")
        add("${t(lang, "serverUsage")}: ${fmtBytes(lang, usageBytes)}")
        sub?.let {
            subscriptionWarning(lang, it)?.let { warning -> add(warning) }
            if (it.expiresAt > 0) {
                add("${t(lang, "expires")}: ${date(it.expiresAt)}")
            }
            if (it.trafficTotal > 0) {
                add(
                    "${t(lang, "traffic")}: ${fmtBytes(lang, it.trafficUsed)}" +
                        " / ${fmtBytes(lang, it.trafficTotal)}"
                )
            }
        }
    }.joinToString("\n")
}

/** Diagnostics without config links or credentials, safe to copy/share. */
internal fun diagnosticsText(
    ctx: Context, lang: String, settings: Settings,
    subscriptions: List<SubscriptionGroup>,
): String {
    val connected = VpnState.state.value == ConnState.CONNECTED
    val socks = currentSocksEndpoint()
    val raw = buildList {
        add(
            "${t(lang, "diagApp")}: ${Updater.currentVersionName(ctx)}" +
                " (${Updater.currentVersionCode(ctx)})"
        )
        add("${t(lang, "diagCore")}: Xray-core")
        add(
            "${t(lang, "diagService")}: ${VpnState.state.value}" +
                (VpnState.errorStage.value?.takeIf { it.isNotBlank() }?.let {
                    " · ${t(lang, "errorStage")}: ${Strings.stageLabel(lang, it)}"
                } ?: "") +
                (VpnState.errorMessage.value?.takeIf { it.isNotBlank() }
                    ?.let { " · $it" } ?: "")
        )
        VpnState.activeConfigName.value?.let { add("${t(lang, "nameLabel")}: $it") }
        add(
            "${t(lang, "diagDns")}: " +
                (Store.prefs(ctx).getString("dnsServers", null)
                    ?.takeIf { it.isNotBlank() } ?: settings.customDns) +
                " · ${if (connected) t(lang, "diagTunnel") else t(lang, "diagDirect")}"
        )
        add("${t(lang, "diagRoute")}: ${settings.routingMode}")
        add("${t(lang, "diagNet")}: ${settings.ipVersion}")
        add(
            "${t(lang, "sessionUsage")}: " +
                fmtBytes(lang, VpnState.sessionRx.value + VpnState.sessionTx.value) +
                " · ${Strings.trafficSourceLabel(lang, VpnState.trafficSource.value)}"
        )
        add(
            "SOCKS: " + if (socks != null) {
                "${socks.host}:${Strings.num(lang, socks.port)}"
            } else t(lang, "toolDirect")
        )
        if (VpnState.splitWarnings.value.isNotEmpty()) {
            add(
                t(lang, "splitWarnings") + " " +
                    VpnState.splitWarnings.value.joinToString(", ")
            )
        }
        subscriptions.forEach { sub ->
            subscriptionWarning(lang, sub)?.let { add("${sub.name}: $it") }
        }
        Store.secureError.value?.let { add("Secure storage: $it") }
        CrashLog.read(ctx).takeIf { it.isNotBlank() }?.let {
            add("--- crash log ---"); add(it)
        }
        if (VpnState.diagnostics.value.isNotEmpty()) {
            add("---")
            addAll(VpnState.diagnostics.value.takeLast(30))
        }
    }.joinToString("\n")
    // Second-stage redaction of the WHOLE text: fields assembled above
    // (error message, config/subscription names, DNS value, secure-storage
    // error, crash log) were not individually redacted, so a credential
    // embedded in any of them must not survive into a copied bug report.
    // Diagnostics.redact caps its input at 500 chars, so it is applied
    // line by line over the whole text instead of in one call that would
    // truncate the report; a multi-line xray-json blob is stripped first
    // because the per-line pass cannot see across lines.
    val withoutRawJson = Regex("""xray-json:\{.*""", RegexOption.DOT_MATCHES_ALL)
        .replace(raw, "xray-json:{...}")
    return withoutRawJson.lines().joinToString("\n") { Diagnostics.redact(it) }
}

/* ---------- DNS input (multiple IPs + optional DoH) ---------- */

/* ---------- server row display (reference design) ---------- */

private val subtitleCache = ConcurrentHashMap<String, String>()

/** "VLESS · Reality · TCP" style subtitle: protocol, security, transport. */
internal fun configSubtitle(cfg: ServerConfig): String =
    subtitleCache.getOrPut(cfg.link) {
        val outbound = runCatching { ConfigParser.toOutbound(cfg.link) }.getOrNull()
        val protocol = when (cfg.protocol.uppercase()) {
            "REALITY" -> "VLESS"
            "VMESS" -> "VMess"
            "TROJAN" -> "Trojan"
            "SHADOWSOCKS" -> "Shadowsocks"
            "WIREGUARD" -> "WireGuard"
            else -> cfg.protocol
        }
        val stream = outbound?.optJSONObject("streamSettings")
        val security = when (stream?.optString("security")?.lowercase()) {
            "reality" -> "Reality"
            "tls" -> "TLS"
            else -> if (cfg.protocol.equals("REALITY", true)) "Reality" else ""
        }
        val transport = when (stream?.optString("network")?.lowercase()) {
            "ws" -> "WS"
            "grpc" -> "gRPC"
            "xhttp", "splithttp" -> "XHTTP"
            "httpupgrade" -> "HTTPUpgrade"
            "tcp", "" -> if (security.isNotEmpty()) "TCP" else ""
            null -> if (security.isNotEmpty()) "TCP" else ""
            else -> stream.optString("network").uppercase()
        }
        listOf(protocol, security, transport)
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
    }

/** Strip flag/star/rocket emoji and separators duplicating the flag badge. */
internal fun cleanConfigName(name: String): String {
    val kept = StringBuilder()
    var i = 0
    while (i < name.length) {
        val cp = name.codePointAt(i)
        val drop = cp in 0x1F1E6..0x1F1FF || // regional indicators (flags)
            cp in 0x1F000..0x1FAFF ||        // emoji blocks (rocket, etc.)
            cp in 0x2600..0x27BF ||          // stars, misc symbols, dingbats
            cp in 0x2B00..0x2BFF ||          // ⭐ and other stars/arrows
            cp == 0xFE0F || cp == 0x200D
        if (!drop) kept.appendCodePoint(cp)
        i += Character.charCount(cp)
    }
    val cleaned = kept.toString()
        .replace(Regex("\\s+"), " ")
        .trim(' ', '|', '-', '·', '•', ':', '/', '(', ')')
        .trim()
    return cleaned.ifBlank { name.trim() }
}

/** Clean subscription/group title: never a raw URL or hostname. */
internal fun cleanGroupTitle(raw: String): String {
    val title = raw.trim()
    val looksLikeHost = title.contains("://") ||
        (title.contains('.') && !title.contains(' ') &&
            title.substringAfterLast('.').length in 2..6 &&
            title.all { it.isLetterOrDigit() || it in ".-_/" })
    if (!looksLikeHost) return title
    val host = title.substringAfter("://").substringBefore('/')
        .removePrefix("raw.").removePrefix("www.")
    val labels = host.split('.').filter { it.isNotBlank() }
    val main = when {
        labels.size >= 2 -> labels[labels.size - 2]
        labels.isNotEmpty() -> labels[0]
        else -> return title
    }
    return when (main.lowercase()) {
        "githubusercontent", "github" -> "GitHub"
        else -> main.replaceFirstChar { it.uppercase() }
    }
}
