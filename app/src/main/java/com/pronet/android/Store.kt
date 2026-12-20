package com.pronet.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val link: String,
    val protocol: String,
    val premium: Boolean = false,
    val sample: Boolean = false,
    var pingMs: Long? = null,
)

data class Settings(
    var protocol: String = "auto",          // auto | reality | vless | wireguard
    var autoConnect: Boolean = false,
    var autoReconnect: Boolean = true,
    var splitTunneling: Boolean = false,
    var customDns: String = "",
    var dnsThroughTunnel: Boolean = true,
    var ipv6: Boolean = false,
    var autoUpdateSub: Boolean = true,
    var updateIntervalHours: Int = 12,
    var autoPingTest: Boolean = true,
    var theme: String = "system",           // system | light | dark
    var language: String = "fa",
)

object Store {
    private const val PREFS = "pronet"
    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadConfigs(ctx: Context): MutableList<ServerConfig> {
        val raw = prefs(ctx).getString("configs", null) ?: return sampleConfigs()
        val arr = JSONArray(raw)
        val out = mutableListOf<ServerConfig>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += ServerConfig(
                id = o.optString("id", UUID.randomUUID().toString()),
                name = o.optString("name"),
                link = o.optString("link"),
                protocol = o.optString("protocol"),
                premium = o.optBoolean("premium"),
                sample = o.optBoolean("sample"),
                pingMs = if (o.has("ping")) o.optLong("ping") else null,
            )
        }
        return out
    }

    fun saveConfigs(ctx: Context, list: List<ServerConfig>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().apply {
                put("id", c.id); put("name", c.name); put("link", c.link)
                put("protocol", c.protocol); put("premium", c.premium); put("sample", c.sample)
                c.pingMs?.let { put("ping", it) }
            })
        }
        prefs(ctx).edit().putString("configs", arr.toString()).apply()
    }

    /** Clearly-marked placeholders so the first-run UI is understandable. They cannot connect. */
    fun sampleConfigs() = mutableListOf(
        ServerConfig(name = "آلمان — نمونه", link = "", protocol = "REALITY", sample = true),
        ServerConfig(name = "هلند — نمونه", link = "", protocol = "VLESS", sample = true),
        ServerConfig(name = "فنلاند — ویژه (نمونه)", link = "", protocol = "REALITY", premium = true, sample = true),
    )

    fun loadSettings(ctx: Context): Settings {
        val raw = prefs(ctx).getString("settings", null) ?: return Settings()
        val o = JSONObject(raw)
        return Settings(
            protocol = o.optString("protocol", "auto"),
            autoConnect = o.optBoolean("autoConnect"),
            autoReconnect = o.optBoolean("autoReconnect", true),
            splitTunneling = o.optBoolean("splitTunneling"),
            customDns = o.optString("customDns"),
            dnsThroughTunnel = o.optBoolean("dnsThroughTunnel", true),
            ipv6 = o.optBoolean("ipv6"),
            autoUpdateSub = o.optBoolean("autoUpdateSub", true),
            updateIntervalHours = o.optInt("updateIntervalHours", 12),
            autoPingTest = o.optBoolean("autoPingTest", true),
            theme = o.optString("theme", "system"),
            language = o.optString("language", "fa"),
        )
    }

    fun saveSettings(ctx: Context, s: Settings) {
        val o = JSONObject().apply {
            put("protocol", s.protocol); put("autoConnect", s.autoConnect)
            put("autoReconnect", s.autoReconnect); put("splitTunneling", s.splitTunneling)
            put("customDns", s.customDns); put("dnsThroughTunnel", s.dnsThroughTunnel)
            put("ipv6", s.ipv6); put("autoUpdateSub", s.autoUpdateSub)
            put("updateIntervalHours", s.updateIntervalHours); put("autoPingTest", s.autoPingTest)
            put("theme", s.theme); put("language", s.language)
        }
        prefs(ctx).edit().putString("settings", o.toString()).apply()
    }

    var selectedId: String?
        get() = null
        set(_) {}

    fun getSelectedId(ctx: Context) = prefs(ctx).getString("selectedId", null)
    fun setSelectedId(ctx: Context, id: String?) =
        prefs(ctx).edit().putString("selectedId", id).apply()

    fun getSubscriptionUrl(ctx: Context) = prefs(ctx).getString("subUrl", "") ?: ""
    fun setSubscriptionUrl(ctx: Context, url: String) =
        prefs(ctx).edit().putString("subUrl", url).apply()

    fun isPremium(ctx: Context) = prefs(ctx).getBoolean("premium", false)
    fun setPremium(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("premium", v).apply()

    private fun todayKey() = "usage_" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    fun todayUsageBytes(ctx: Context) = prefs(ctx).getLong(todayKey(), 0L)
    fun addUsageBytes(ctx: Context, bytes: Long) {
        if (bytes <= 0) return
        prefs(ctx).edit().putLong(todayKey(), todayUsageBytes(ctx) + bytes).apply()
    }

    const val FREE_DAILY_LIMIT_BYTES = 1024L * 1024L * 1024L // 1 GB
}
