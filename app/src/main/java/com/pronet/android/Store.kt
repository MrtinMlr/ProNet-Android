package com.pronet.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class ServerConfig(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var link: String,
    var protocol: String,
    var group: String = "",               // "" = my configs, else subscription group name (kept for compat)
    var groupId: String = "",             // SubscriptionGroup.id this config came from, "" = none/legacy
    var favorite: Boolean = false,
    var pinned: Boolean = false,
    var pingMs: Long? = null,
    var lastTestAt: Long = 0L,
    var lastUsedAt: Long = 0L,
    // Appended fields (defaults keep old JSON and call sites working):
    var healthScore: Int = -1,            // 0..100, -1 = never measured
    var expiresAt: Long = 0L,             // epoch millis, 0 = unknown
    var dns: String = "",                 // per-config DNS override, "" = global
    var mtu: Int = 0,                     // per-config MTU override, 0 = global
    var routingMode: String = "",         // per-config routing override, "" = global
    var lastErrorStage: String = "",      // last connect failure stage, "" = none
)

data class SubscriptionGroup(
    var name: String,
    var url: String,
    var lastUpdateAt: Long = 0L,
    // New fields stay after the original ones so existing positional
    // SubscriptionGroup(name, url) call sites keep compiling.
    var id: String = UUID.randomUUID().toString(),
    var userAgent: String = "",           // "" = app default UA when fetching
    var headersJson: String = "",         // optional JSON object of extra fetch headers
    var trafficUsed: Long = -1L,          // bytes, -1 = provider did not report
    var trafficTotal: Long = -1L,         // bytes, -1 = unknown/unlimited
    var expiresAt: Long = 0L,             // epoch millis, 0 = unknown
    var updateIntervalHours: Int = 0,     // 0 = use the global setting
    var enabled: Boolean = true,          // disabled groups are not auto-updated
    var remarksFilter: String = "",       // regex kept on subscription update
    var enableUpdate: Boolean = true,
    var autoUpdate: Boolean = false,
    var autoUpdateIntervalMinutes: Int = 1440,
    var allowInsecureHttp: Boolean = false,
)

data class Settings(
    var protocol: String = "auto",
    var autoConnect: Boolean = false,
    /**
     * Kept only so old settings/backups still parse. Android gives a normal
     * VPN app no kill switch; the system "Block connections without VPN"
     * setting is the real control and the UI must point there.
     */
    @Deprecated("No app-level kill switch on Android; use the system VPN setting")
    var killSwitch: Boolean = false,
    var splitTunneling: Boolean = false,
    var splitApps: MutableSet<String> = mutableSetOf(),
    var smartFast: Boolean = true,
    var failover: Boolean = true,
    var haptic: Boolean = true,
    var customDns: String = "1.1.1.1",
    var ipVersion: String = "dual",       // dual | ipv4 | ipv6
    var updateIntervalHours: Int = 12,
    var sniffing: Boolean = true,
    var mux: Boolean = false,
    var fragment: Boolean = false,
    var routingMode: String = "global",   // global | bypassLan
    var theme: String = "system",         // system | light | dark
    var language: String = "system",      // system | fa | en
    // Appended fields (defaults keep old JSON and call sites working):
    var mtu: Int = 1500,                  // TUN MTU, clamped 576..9000 on use
    var doh: String = "",                 // DoH URL override, "" = use customDns
    var secondaryDns: String = "",        // second DNS server, "" = none
    var dataSaver: Boolean = false,       // skip auto subscription updates on cellular
    var darkSchedule: Boolean = false,    // dark theme 19:00-07:00 when theme=system
) {
    /** Deep-enough copy: the splitApps set is not shared with the original. */
    @Suppress("DEPRECATION")
    fun snapshot(): Settings = copy(splitApps = splitApps.toMutableSet())

    /** Effective DNS entries in order: DoH first, then custom + secondary. */
    fun dnsServers(): List<String> = DnsConfig.normalizeDnsServers(
        listOf(doh, customDns, secondaryDns).filter { it.isNotBlank() }
    ).ifEmpty { listOf("1.1.1.1") }
}

object Store {
    private const val PREFS = "pronet"
    const val SCHEMA_VERSION = 2
    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Why the last sensitive write could not be encrypted, or null. When
     * set, the previous stored value was kept — plaintext is never written
     * as a silent fallback (see SecureStore).
     */
    val secureError = MutableStateFlow<String?>(null)

    private val usageLock = Any()
    @Volatile private var settingsCache: Settings? = null
    @Volatile private var schemaEnsured = false

    /**
     * Reads a sensitive preference (configs/subscriptions), decrypting the
     * `enc:v1:` form written by [SecureStore]. A legacy plaintext value is
     * migrated in place: rewritten encrypted on first load. If the Keystore
     * is unavailable the plaintext is kept (SecureStore.lastError says why)
     * rather than losing data. Returns null when absent or undecryptable.
     * Settings are not sensitive and stay plaintext.
     */
    private fun readSensitive(ctx: Context, key: String): String? {
        val raw = prefs(ctx).getString(key, null) ?: return null
        if (SecureStore.isEncrypted(raw)) {
            val plain = SecureStore.decrypt(raw)
            if (plain == null) secureError.value = SecureStore.lastError
            return plain
        }
        // Legacy plaintext: migrate in place when encryption works. If it
        // does not, the value stays as it was (already plaintext on disk)
        // and the failure is surfaced instead of hidden.
        val encrypted = SecureStore.encryptOrNull(raw)
        if (encrypted != null) {
            prefs(ctx).edit().putString(key, encrypted).apply()
            secureError.value = null
        } else {
            secureError.value = SecureStore.lastError
        }
        return raw
    }

    /**
     * Encrypts and stores [plainJson]. Returns false without touching the
     * previous value when encryption is unavailable — never writes
     * plaintext silently. The reason lands in [secureError].
     */
    private fun writeSensitive(ctx: Context, key: String, plainJson: String): Boolean {
        val encrypted = SecureStore.encryptOrNull(plainJson)
        if (encrypted == null) {
            secureError.value = SecureStore.lastError ?: "Secure storage unavailable"
            return false
        }
        secureError.value = null
        prefs(ctx).edit().putString(key, encrypted).apply()
        return true
    }

    fun loadConfigs(ctx: Context): MutableList<ServerConfig> {
        ensureSchema(ctx)
        val raw = readSensitive(ctx, "configs") ?: return mutableListOf()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return mutableListOf()
        val out = mutableListOf<ServerConfig>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("sample")) continue // old MVP placeholders are dropped
            val link = o.optString("link")
            if (link.isBlank()) continue
            out += ServerConfig(
                id = o.optString("id", UUID.randomUUID().toString()),
                name = o.optString("name"),
                link = link,
                protocol = o.optString("protocol"),
                group = o.optString("group"),
                groupId = o.optString("groupId"),
                favorite = o.optBoolean("favorite"),
                pinned = o.optBoolean("pinned"),
                pingMs = if (o.has("ping")) o.optLong("ping") else null,
                lastTestAt = o.optLong("lastTestAt"),
                lastUsedAt = o.optLong("lastUsedAt"),
                healthScore = o.optInt("healthScore", -1),
                expiresAt = o.optLong("expiresAt"),
                dns = o.optString("dns"),
                mtu = o.optInt("mtu"),
                routingMode = o.optString("routingMode"),
                lastErrorStage = o.optString("lastErrorStage"),
            )
        }
        return out
    }

    /** False when the encrypted write failed (previous value kept). */
    fun saveConfigs(ctx: Context, list: List<ServerConfig>): Boolean {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id); put("name", c.name); put("link", c.link)
                put("protocol", c.protocol); put("group", c.group); put("groupId", c.groupId)
                put("favorite", c.favorite); put("pinned", c.pinned)
                c.pingMs?.let { put("ping", it) }
                put("lastTestAt", c.lastTestAt); put("lastUsedAt", c.lastUsedAt)
                put("healthScore", c.healthScore); put("expiresAt", c.expiresAt)
                put("dns", c.dns); put("mtu", c.mtu)
                put("routingMode", c.routingMode); put("lastErrorStage", c.lastErrorStage)
            })
        }
        return writeSensitive(ctx, "configs", arr.toString())
    }

    fun loadSubscriptions(ctx: Context): MutableList<SubscriptionGroup> {
        val raw = readSensitive(ctx, "subscriptions")
        if (raw == null) {
            // Legacy single-URL storage: migrate to an encrypted group and
            // drop the plaintext key so it cannot resurrect later.
            val legacy = prefs(ctx).getString("subUrl", "") ?: ""
            if (legacy.isBlank()) return mutableListOf()
            val migrated = mutableListOf(SubscriptionGroup("Subscription", legacy))
            saveSubscriptions(ctx, migrated)
            prefs(ctx).edit().remove("subUrl").apply()
            return migrated
        }
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return mutableListOf()
        val out = mutableListOf<SubscriptionGroup>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += SubscriptionGroup(
                name = o.optString("name"),
                url = o.optString("url"),
                lastUpdateAt = o.optLong("lastUpdateAt"),
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                userAgent = o.optString("userAgent"),
                headersJson = o.optString("headersJson"),
                trafficUsed = if (o.has("trafficUsed")) o.optLong("trafficUsed", -1L) else -1L,
                trafficTotal = if (o.has("trafficTotal")) o.optLong("trafficTotal", -1L) else -1L,
                expiresAt = o.optLong("expiresAt"),
                updateIntervalHours = o.optInt("updateIntervalHours"),
                enabled = o.optBoolean("enabled", true),
                remarksFilter = o.optString("remarksFilter"),
                enableUpdate = o.optBoolean("enableUpdate", true),
                autoUpdate = o.optBoolean("autoUpdate"),
                autoUpdateIntervalMinutes = o.optInt("autoUpdateIntervalMinutes", 1440).coerceAtLeast(15),
                allowInsecureHttp = o.optBoolean("allowInsecureHttp"),
            )
        }
        return out
    }

    /** False when the encrypted write failed (previous value kept). */
    fun saveSubscriptions(ctx: Context, list: List<SubscriptionGroup>): Boolean {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id); put("name", s.name); put("url", s.url)
                put("lastUpdateAt", s.lastUpdateAt)
                put("userAgent", s.userAgent); put("headersJson", s.headersJson)
                put("trafficUsed", s.trafficUsed); put("trafficTotal", s.trafficTotal)
                put("expiresAt", s.expiresAt)
                put("updateIntervalHours", s.updateIntervalHours)
                put("enabled", s.enabled); put("remarksFilter", s.remarksFilter)
                put("enableUpdate", s.enableUpdate); put("autoUpdate", s.autoUpdate)
                put("autoUpdateIntervalMinutes", s.autoUpdateIntervalMinutes.coerceAtLeast(15))
                put("allowInsecureHttp", s.allowInsecureHttp)
            })
        }
        return writeSensitive(ctx, "subscriptions", arr.toString())
    }

    fun loadSettings(ctx: Context): Settings {
        settingsCache?.let { return it.snapshot() }
        ensureSchema(ctx)
        val raw = prefs(ctx).getString("settings", null)
        val settings = if (raw == null) Settings()
        else runCatching { settingsFromJson(JSONObject(raw)) }.getOrDefault(Settings())
        settingsCache = settings.snapshot()
        return settings
    }

    fun saveSettings(ctx: Context, s: Settings) {
        settingsCache = s.snapshot()
        prefs(ctx).edit().putString("settings", settingsToJson(s).toString()).apply()
    }

    /** Settings as a JSON object (the stored form; also the backup form). */
    @Suppress("DEPRECATION")
    fun settingsToJson(s: Settings): JSONObject = JSONObject().apply {
        put("protocol", s.protocol); put("autoConnect", s.autoConnect)
        put("killSwitch", s.killSwitch); put("splitTunneling", s.splitTunneling)
        put("splitApps", JSONArray(s.splitApps.toList()))
        put("smartFast", s.smartFast); put("failover", s.failover); put("haptic", s.haptic)
        put("customDns", s.customDns); put("ipVersion", s.ipVersion)
        put("updateIntervalHours", s.updateIntervalHours)
        put("sniffing", s.sniffing); put("mux", s.mux); put("fragment", s.fragment)
        put("routingMode", s.routingMode)
        put("theme", s.theme); put("language", s.language)
        put("mtu", s.mtu.coerceIn(576, 9000))
        put("doh", s.doh); put("secondaryDns", s.secondaryDns)
        put("dataSaver", s.dataSaver); put("darkSchedule", s.darkSchedule)
    }

    /**
     * Tolerant settings parser for restore: missing keys fall back to
     * [base], string-typed numbers/booleans from hand-edited backups are
     * coerced, unknown keys are ignored, and invalid values (MTU, DNS,
     * enums) are clamped/dropped instead of poisoning the app.
     */
    @Suppress("DEPRECATION")
    fun settingsFromJson(o: JSONObject, base: Settings = Settings()): Settings {
        fun bool(key: String, fallback: Boolean): Boolean = when (val v = o.opt(key)) {
            is Boolean -> v
            is String -> v.equals("true", ignoreCase = true) || v == "1"
            is Number -> v.toInt() != 0
            else -> fallback
        }
        fun int(key: String, fallback: Int): Int = when (val v = o.opt(key)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: fallback
            else -> fallback
        }
        fun str(key: String, fallback: String): String =
            o.optString(key).ifBlank { fallback }
        val apps = mutableSetOf<String>()
        o.optJSONArray("splitApps")?.let { a ->
            for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }
                ?.let { apps += it }
        }
        val customDns = str("customDns", base.customDns)
        val doh = o.optString("doh")
        return Settings(
            protocol = str("protocol", base.protocol),
            autoConnect = bool("autoConnect", base.autoConnect),
            killSwitch = bool("killSwitch", base.killSwitch),
            splitTunneling = bool("splitTunneling", base.splitTunneling),
            splitApps = if (o.has("splitApps")) apps else base.splitApps.toMutableSet(),
            smartFast = bool("smartFast", base.smartFast),
            failover = bool("failover", base.failover),
            haptic = bool("haptic", base.haptic),
            customDns = if (DnsConfig.validateDnsServer(customDns) == null) customDns
            else base.customDns,
            ipVersion = str("ipVersion", base.ipVersion)
                .takeIf { it in setOf("dual", "ipv4", "ipv6") } ?: base.ipVersion,
            updateIntervalHours = int("updateIntervalHours", base.updateIntervalHours)
                .coerceIn(1, 24 * 30),
            sniffing = bool("sniffing", base.sniffing),
            mux = bool("mux", base.mux),
            fragment = bool("fragment", base.fragment),
            routingMode = str("routingMode", base.routingMode)
                .takeIf { it in setOf("global", "bypassLan") } ?: base.routingMode,
            theme = str("theme", base.theme)
                .takeIf { it in setOf("system", "light", "dark") } ?: base.theme,
            language = str("language", base.language)
                .takeIf { it in setOf("system", "fa", "en") } ?: base.language,
            mtu = int("mtu", base.mtu).coerceIn(576, 9000),
            doh = if (doh.isBlank() || DnsConfig.parseDoh(doh) != null) doh else "",
            secondaryDns = o.optString("secondaryDns")
                .takeIf { it.isBlank() || DnsConfig.validateDnsServer(it) == null } ?: "",
            dataSaver = bool("dataSaver", base.dataSaver),
            darkSchedule = bool("darkSchedule", base.darkSchedule),
        )
    }

    /** Export wrapper the restore path understands (kind=settings). */
    fun exportSettingsJson(s: Settings): String = JSONObject().apply {
        put("app", "ProNet"); put("kind", "settings"); put("version", 1)
        put("settings", settingsToJson(s))
    }.toString(2)

    /**
     * Restores settings from an export/backup JSON text (wrapper with a
     * "settings" object, or a bare settings object), saves them and
     * returns them. Null when the text holds no settings object.
     * Theme/language are preserved from current settings when
     * [keepAppearance] is set, matching the in-app reset behaviour.
     */
    fun restoreSettings(
        ctx: Context,
        jsonText: String,
        keepAppearance: Boolean = false,
    ): Settings? {
        val root = runCatching { JSONObject(jsonText.trim()) }.getOrNull() ?: return null
        val obj = root.optJSONObject("settings") ?: root
        val current = loadSettings(ctx)
        val restored = settingsFromJson(obj, base = current)
        if (keepAppearance) {
            restored.theme = current.theme
            restored.language = current.language
        }
        saveSettings(ctx, restored)
        return restored
    }

    /** Factory-default settings, optionally keeping theme/language. */
    fun resetSettings(ctx: Context, keepAppearance: Boolean = true): Settings {
        val current = loadSettings(ctx)
        val fresh = Settings()
        if (keepAppearance) {
            fresh.theme = current.theme
            fresh.language = current.language
        }
        saveSettings(ctx, fresh)
        return fresh
    }

    fun getSelectedId(ctx: Context) = prefs(ctx).getString("selectedId", null)
    fun setSelectedId(ctx: Context, id: String?) =
        prefs(ctx).edit().putString("selectedId", id).apply()

    private fun todayKey() = "usage_" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    fun todayUsageBytes(ctx: Context) = prefs(ctx).getLong(todayKey(), 0L)

    fun addUsageBytes(ctx: Context, bytes: Long) {
        if (bytes <= 0) return
        // Service stats thread and UI can race here; read-modify-write
        // must be atomic or increments are lost.
        synchronized(usageLock) {
            prefs(ctx).edit().putLong(todayKey(), todayUsageBytes(ctx) + bytes).apply()
        }
    }


    fun resetTodayUsage(ctx: Context) {
        synchronized(usageLock) { prefs(ctx).edit().remove(todayKey()).apply() }
    }

    /**
     * Daily usage for the last 30 days, oldest first, as
     * ("yyyy-MM-dd" to bytes). Days with no recorded usage are 0 so charts
     * get a continuous axis. Reads the existing usage_yyyyMMdd keys.
     */
    fun usageHistory(ctx: Context): List<Pair<String, Long>> {
        val keyFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val labelFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val p = prefs(ctx)
        return (29 downTo 0).map { daysAgo ->
            val day = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -daysAgo) }
            labelFmt.format(day.time) to p.getLong("usage_" + keyFmt.format(day.time), 0L)
        }
    }

    private const val SERVER_USAGE_PREFIX = "server_usage_"

    /** Adds [bytes] to the lifetime usage counter of one server config. */
    fun addServerUsage(ctx: Context, id: String, bytes: Long) {
        if (id.isBlank() || bytes <= 0) return
        val key = SERVER_USAGE_PREFIX + id
        synchronized(usageLock) {
            prefs(ctx).edit().putLong(key, prefs(ctx).getLong(key, 0L) + bytes).apply()
        }
    }

    fun serverUsageBytes(ctx: Context, id: String): Long =
        if (id.isBlank()) 0L else prefs(ctx).getLong(SERVER_USAGE_PREFIX + id, 0L)

    /** Lifetime usage per server config id, for ids that have any usage. */
    fun serverUsage(ctx: Context): Map<String, Long> =
        prefs(ctx).all.entries.mapNotNull { (key, value) ->
            if (!key.startsWith(SERVER_USAGE_PREFIX)) return@mapNotNull null
            val bytes = (value as? Number)?.toLong() ?: return@mapNotNull null
            key.removePrefix(SERVER_USAGE_PREFIX) to bytes
        }.toMap()

    fun lastConnectedAt(ctx: Context) = prefs(ctx).getLong("lastConnectedAt", 0L)
    fun setLastConnectedAt(ctx: Context, t: Long) =
        prefs(ctx).edit().putLong("lastConnectedAt", t).apply()

    /** Connection sessions, newest first, capped. */
    fun loadSessions(ctx: Context): List<Pair<String, Long>> {
        val raw = prefs(ctx).getString("sessions", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { it.optString("name") to it.optLong("at") }
        }
    }

    fun addSession(ctx: Context, name: String, at: Long) {
        val list = loadSessions(ctx).toMutableList()
        list.add(0, name to at)
        val arr = JSONArray()
        list.take(30).forEach { (n, t) -> arr.put(JSONObject().put("name", n).put("at", t)) }
        prefs(ctx).edit().putString("sessions", arr.toString()).apply()
    }

    // ---------------------------------------------------------- clear data

    fun clearConfigs(ctx: Context) {
        prefs(ctx).edit().remove("configs").remove("selectedId").apply()
    }

    fun clearSubscriptions(ctx: Context) {
        prefs(ctx).edit().remove("subscriptions").remove("subUrl").apply()
    }

    /** Removes all daily + per-server usage counters. */
    fun clearUsage(ctx: Context) {
        val editor = prefs(ctx).edit()
        prefs(ctx).all.keys
            .filter { it.startsWith("usage_") || it.startsWith(SERVER_USAGE_PREFIX) }
            .forEach { editor.remove(it) }
        editor.apply()
    }

    fun clearSessions(ctx: Context) {
        prefs(ctx).edit().remove("sessions").remove("lastConnectedAt").apply()
    }

    /** Alias used by the session-reset action. */
    fun resetSessions(ctx: Context) = clearSessions(ctx)

    fun clearSettings(ctx: Context) {
        settingsCache = null
        prefs(ctx).edit().remove("settings").apply()
    }

    /**
     * Clears every preference (configs, subscriptions, settings, usage).
     * The Keystore key is deliberately kept: ciphertext is gone with the
     * prefs, and keeping the key avoids a regeneration race when the user
     * immediately re-adds configs. See SecureStore.deleteKey if ever needed.
     * Committed synchronously so a following process death cannot
     * resurrect cleared data. Returns the commit result.
     */
    fun clearAll(ctx: Context, keepSettings: Boolean = false): Boolean {
        val kept = if (keepSettings) prefs(ctx).getString("settings", null) else null
        settingsCache = null
        val editor = prefs(ctx).edit().clear()
        if (kept != null) editor.putString("settings", kept)
        editor.putInt("schemaVersion", SCHEMA_VERSION)
        return editor.commit()
    }

    // --------------------------------------------------- schema / cleanup

    /**
     * One-time-per-process schema maintenance: stamps the schema version,
     * drops the legacy plaintext subUrl once subscriptions exist, and
     * prunes usage history older than 90 days so prefs cannot grow forever.
     */
    fun ensureSchema(ctx: Context) {
        if (schemaEnsured) return
        schemaEnsured = true
        runCatching {
            val p = prefs(ctx)
            val editor = p.edit()
            if (p.getInt("schemaVersion", 0) < SCHEMA_VERSION) {
                editor.putInt("schemaVersion", SCHEMA_VERSION)
            }
            if (p.contains("subscriptions") && p.contains("subUrl")) {
                editor.remove("subUrl")
            }
            editor.apply()
            pruneOldUsage(ctx, keepDays = 90)
        }
    }

    /** Removes usage_yyyyMMdd keys older than [keepDays]. Returns count. */
    fun pruneOldUsage(ctx: Context, keepDays: Int = 90): Int {
        val cutoff = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -keepDays.coerceAtLeast(1))
        }
        val cutoffKey = "usage_" +
            SimpleDateFormat("yyyyMMdd", Locale.US).format(cutoff.time)
        val stale = prefs(ctx).all.keys
            .filter { it.startsWith("usage_") && it < cutoffKey }
        if (stale.isNotEmpty()) {
            val editor = prefs(ctx).edit()
            stale.forEach { editor.remove(it) }
            editor.apply()
        }
        return stale.size
    }

    /** Removes per-server usage for configs that no longer exist. */
    fun pruneServerUsage(ctx: Context, validIds: Set<String>): Int {
        val stale = prefs(ctx).all.keys.filter {
            it.startsWith(SERVER_USAGE_PREFIX) &&
                it.removePrefix(SERVER_USAGE_PREFIX) !in validIds
        }
        if (stale.isNotEmpty()) {
            val editor = prefs(ctx).edit()
            stale.forEach { editor.remove(it) }
            editor.apply()
        }
        return stale.size
    }

    /**
     * Forces pending preference writes to disk. SharedPreferences has no
     * flush API; an empty commit waits for the async writer queue.
     */
    fun flush(ctx: Context): Boolean = prefs(ctx).edit().commit()

    // ----------------------------------------------------- health / expiry

    /**
     * Health score update: success moves the score toward a ping-based
     * target (<=150 ms -> 100, >=2000 ms -> 40), failure decays it.
     * Pure function; [recordHealth] persists it.
     */
    fun computeHealthScore(previous: Int, success: Boolean, pingMs: Long?): Int {
        val prev = if (previous in 0..100) previous else 50
        return if (success) {
            val target = when {
                pingMs == null -> 80
                pingMs <= 150 -> 100
                pingMs >= 2000 -> 40
                else -> (100 - (pingMs - 150) * 60 / 1850).toInt()
            }
            (prev + (target - prev) / 2).coerceIn(0, 100)
        } else {
            (prev * 2 / 3).coerceIn(0, 100)
        }
    }

    /** Records a probe/connect outcome for one config and persists it. */
    fun recordHealth(
        ctx: Context,
        id: String,
        success: Boolean,
        pingMs: Long? = null,
        errorStage: String = "",
    ): ServerConfig? {
        val configs = loadConfigs(ctx)
        val cfg = configs.firstOrNull { it.id == id } ?: return null
        cfg.healthScore = computeHealthScore(cfg.healthScore, success, pingMs)
        if (pingMs != null) cfg.pingMs = pingMs
        cfg.lastTestAt = System.currentTimeMillis()
        cfg.lastErrorStage = if (success) "" else errorStage
        saveConfigs(ctx, configs)
        return cfg
    }

    fun isExpired(cfg: ServerConfig, nowMillis: Long = System.currentTimeMillis()): Boolean =
        cfg.expiresAt > 0 && cfg.expiresAt <= nowMillis

    fun isExpired(sub: SubscriptionGroup, nowMillis: Long = System.currentTimeMillis()): Boolean =
        sub.expiresAt > 0 && sub.expiresAt <= nowMillis

    /** Whole days until expiry; null when unknown, negative when expired. */
    fun daysUntilExpiry(expiresAt: Long, nowMillis: Long = System.currentTimeMillis()): Long? =
        if (expiresAt <= 0) null else (expiresAt - nowMillis) / 86_400_000L

    /** Removes expired configs (favorites are kept). Returns count removed. */
    fun pruneExpiredConfigs(ctx: Context): Int {
        val configs = loadConfigs(ctx)
        val kept = configs.filter { it.favorite || !isExpired(it) }
        val removed = configs.size - kept.size
        if (removed > 0) saveConfigs(ctx, kept)
        return removed
    }


}

/**
 * Clipboard access for config links. Copies are marked sensitive on
 * Android 13+ so the system clipboard preview does not show credentials,
 * and [clear] removes a copied link once it has been pasted elsewhere.
 */
object Clipboard {

    fun copy(ctx: Context, text: String, label: String = "ProNet", sensitive: Boolean = true) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        val clip = ClipData.newPlainText(label, text)
        if (sensitive && Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        cm.setPrimaryClip(clip)
    }

    fun read(ctx: Context): String? {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(ctx)?.toString()
    }

    fun clear(ctx: Context) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return
        if (Build.VERSION.SDK_INT >= 28) {
            cm.clearPrimaryClip()
        } else {
            cm.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
}

/**
 * Encrypted backup file crypto: AES-256-GCM with a PBKDF2-HMAC-SHA256 key.
 *
 * New backups use [ITERATIONS] (600k, the current OWASP recommendation for
 * PBKDF2-HMAC-SHA256) and record the count in the file. Decryption reads
 * the iteration count from the file (clamped to a sane range so a hostile
 * file cannot DoS the restore), falling back to the legacy 120k for files
 * written before the field was honoured. Pure JVM crypto (java.util.Base64)
 * so it is unit-testable and byte-compatible with the previous format.
 */
object BackupCrypto {

    const val ITERATIONS = 600_000
    const val LEGACY_ITERATIONS = 120_000
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 2_000_000
    private const val FORMAT = "pronet-backup-enc"

    fun isEncryptedBackup(text: String): Boolean {
        if (text.length > 5_000_000) return false
        val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return false
        return root.optString("format") == FORMAT && root.optString("app") == "ProNet"
    }

    /** Iteration count recorded in an encrypted backup file, if present. */
    fun iterationsOf(text: String): Int? {
        val root = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return null
        return root.optInt("iterations", 0).takeIf { it > 0 }
    }

    fun encrypt(plain: String, password: String): String {
        val random = java.security.SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            backupKey(password, salt, ITERATIONS),
            GCMParameterSpec(128, iv),
        )
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject().apply {
            put("app", "ProNet"); put("kind", "backup-enc")
            put("format", FORMAT); put("version", 1)
            put("kdf", "PBKDF2WithHmacSHA256"); put("iterations", ITERATIONS)
            put("salt", Base64.getEncoder().encodeToString(salt))
            put("iv", Base64.getEncoder().encodeToString(iv))
            put("data", Base64.getEncoder().encodeToString(data))
        }.toString(2)
    }

    /** Null on wrong password, corrupt file, or unsupported format. */
    fun decrypt(text: String, password: String): String? = runCatching {
        val root = JSONObject(text.trim())
        if (root.optString("format") != FORMAT) return null
        val iterations = root.optInt("iterations", LEGACY_ITERATIONS)
            .coerceIn(MIN_ITERATIONS, MAX_ITERATIONS)
        val salt = Base64.getDecoder().decode(root.optString("salt"))
        val iv = Base64.getDecoder().decode(root.optString("iv"))
        val data = Base64.getDecoder().decode(root.optString("data"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            backupKey(password, salt, iterations),
            GCMParameterSpec(128, iv),
        )
        String(cipher.doFinal(data), Charsets.UTF_8)
    }.getOrNull()

    private fun backupKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }
}
