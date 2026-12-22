package com.pronet.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ServerConfig(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var link: String,
    var protocol: String,
    var group: String = "",               // "" = my configs, else subscription group name (kept for compat)
    var groupId: String = "",             // SubscriptionGroup.id this config came from, "" = none/legacy
    var favorite: Boolean = false,
    var pingMs: Long? = null,
    var lastTestAt: Long = 0L,
    var lastUsedAt: Long = 0L,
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
)

data class Settings(
    var protocol: String = "auto",
    var autoConnect: Boolean = false,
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
)

object Store {
    private const val PREFS = "pronet"
    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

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
        if (SecureStore.isEncrypted(raw)) return SecureStore.decrypt(raw)
        val encrypted = SecureStore.encrypt(raw)
        if (encrypted != raw) prefs(ctx).edit().putString(key, encrypted).apply()
        return raw
    }

    private fun writeSensitive(ctx: Context, key: String, plainJson: String) {
        prefs(ctx).edit().putString(key, SecureStore.encrypt(plainJson)).apply()
    }

    fun loadConfigs(ctx: Context): MutableList<ServerConfig> {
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
                pingMs = if (o.has("ping")) o.optLong("ping") else null,
                lastTestAt = o.optLong("lastTestAt"),
                lastUsedAt = o.optLong("lastUsedAt"),
            )
        }
        return out
    }

    fun saveConfigs(ctx: Context, list: List<ServerConfig>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id); put("name", c.name); put("link", c.link)
                put("protocol", c.protocol); put("group", c.group); put("groupId", c.groupId)
                put("favorite", c.favorite)
                c.pingMs?.let { put("ping", it) }
                put("lastTestAt", c.lastTestAt); put("lastUsedAt", c.lastUsedAt)
            })
        }
        writeSensitive(ctx, "configs", arr.toString())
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
            )
        }
        return out
    }

    fun saveSubscriptions(ctx: Context, list: List<SubscriptionGroup>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id); put("name", s.name); put("url", s.url)
                put("lastUpdateAt", s.lastUpdateAt)
                put("userAgent", s.userAgent); put("headersJson", s.headersJson)
                put("trafficUsed", s.trafficUsed); put("trafficTotal", s.trafficTotal)
                put("expiresAt", s.expiresAt)
            })
        }
        writeSensitive(ctx, "subscriptions", arr.toString())
    }

    fun loadSettings(ctx: Context): Settings {
        val raw = prefs(ctx).getString("settings", null) ?: return Settings()
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return Settings()
        val apps = mutableSetOf<String>()
        o.optJSONArray("splitApps")?.let { a -> for (i in 0 until a.length()) apps += a.optString(i) }
        return Settings(
            protocol = o.optString("protocol", "auto"),
            autoConnect = o.optBoolean("autoConnect"),
            killSwitch = o.optBoolean("killSwitch"),
            splitTunneling = o.optBoolean("splitTunneling"),
            splitApps = apps,
            smartFast = o.optBoolean("smartFast", true),
            failover = o.optBoolean("failover", true),
            haptic = o.optBoolean("haptic", true),
            customDns = o.optString("customDns", "1.1.1.1").ifBlank { "1.1.1.1" },
            ipVersion = o.optString("ipVersion", if (o.optBoolean("ipv6")) "dual" else "dual"),
            updateIntervalHours = o.optInt("updateIntervalHours", 12),
            sniffing = o.optBoolean("sniffing", true),
            mux = o.optBoolean("mux"),
            fragment = o.optBoolean("fragment"),
            routingMode = o.optString("routingMode", "global"),
            theme = o.optString("theme", "system"),
            language = o.optString("language", "system"),
        )
    }

    fun saveSettings(ctx: Context, s: Settings) {
        val o = JSONObject().apply {
            put("protocol", s.protocol); put("autoConnect", s.autoConnect)
            put("killSwitch", s.killSwitch); put("splitTunneling", s.splitTunneling)
            put("splitApps", JSONArray(s.splitApps.toList()))
            put("smartFast", s.smartFast); put("failover", s.failover); put("haptic", s.haptic)
            put("customDns", s.customDns); put("ipVersion", s.ipVersion)
            put("updateIntervalHours", s.updateIntervalHours)
            put("sniffing", s.sniffing); put("mux", s.mux); put("fragment", s.fragment)
            put("routingMode", s.routingMode)
            put("theme", s.theme); put("language", s.language)
        }
        prefs(ctx).edit().putString("settings", o.toString()).apply()
    }

    fun getSelectedId(ctx: Context) = prefs(ctx).getString("selectedId", null)
    fun setSelectedId(ctx: Context, id: String?) =
        prefs(ctx).edit().putString("selectedId", id).apply()

    private fun todayKey() = "usage_" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    fun todayUsageBytes(ctx: Context) = prefs(ctx).getLong(todayKey(), 0L)
    fun addUsageBytes(ctx: Context, bytes: Long) {
        if (bytes <= 0) return
        prefs(ctx).edit().putLong(todayKey(), todayUsageBytes(ctx) + bytes).apply()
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
        prefs(ctx).edit().putLong(key, prefs(ctx).getLong(key, 0L) + bytes).apply()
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

    /**
     * Clears every preference (configs, subscriptions, settings, usage).
     * The Keystore key is deliberately kept: ciphertext is gone with the
     * prefs, and keeping the key avoids a regeneration race when the user
     * immediately re-adds configs. See SecureStore.deleteKey if ever needed.
     */
    fun clearAll(ctx: Context) = prefs(ctx).edit().clear().apply()

    const val FREE_DAILY_LIMIT_BYTES = 1024L * 1024L * 1024L // 1 GB display cap
}
