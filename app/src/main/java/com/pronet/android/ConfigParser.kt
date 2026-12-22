package com.pronet.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

/**
 * Parses share links into Xray outbound JSON.
 *
 * Supported stored link forms:
 *  - vless://, vmess://, trojan://, ss://, wireguard://
 *  - http://, https:// (HTTP proxy), socks://, socks5://
 *  - "xray-json:" + a full Xray config JSON object (the primary outbound is
 *    extracted) or a single custom outbound JSON object.
 *
 * Written for ProNet; protocol formats follow the public Xray share-link conventions.
 * Uses java.util.Base64 (minSdk 26) so the parser also runs in JVM unit tests.
 */
object ConfigParser {

    const val RAW_PREFIX = "xray-json:"

    private val SCHEMES = listOf(
        "vless://", "vmess://", "trojan://", "ss://", "wireguard://",
        "http://", "https://", "socks://", "socks5://",
    )

    private val UUID_RE = Regex(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    )
    private val HEX_RE = Regex("^[0-9a-fA-F]+$")

    /** Protocols that are never the primary proxy outbound of a full config. */
    private val NON_PROXY_PROTOCOLS = setOf("freedom", "blackhole", "dns")

    private const val MAX_OUTBOUNDS_SCAN = 1_024
    private const val MAX_CHAIN_OUTBOUNDS = 32

    /**
     * Outbound protocols the bundled Xray core can actually run. Anything
     * else (hysteria2, tuic, snell, sing-box types, ...) is rejected at
     * import with its name instead of failing mysteriously at connect time.
     */
    val SUPPORTED_OUTBOUND_PROTOCOLS = setOf(
        "vless", "vmess", "trojan", "shadowsocks", "http", "socks",
        "wireguard", "dokodemo-door", "loopback",
    )

    // Bounded parse caches: subscription refresh re-validates hundreds of
    // links; JSONObject results are always handed out as fresh copies.
    // Keys are SHA-256 hashes of the link, never the link itself: a raw
    // link key would keep credentials (UUIDs, passwords, keys) alive in
    // heap dumps / cache introspection for the process lifetime.
    private const val CACHE_MAX = 256
    private val validateCache = LinkedHashMap<String, String?>()
    private val outboundCache = LinkedHashMap<String, String>()

    internal fun cacheKey(link: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(link.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    @Synchronized
    fun clearCaches() {
        validateCache.clear()
        outboundCache.clear()
    }

    @Synchronized
    private fun <K, V> cacheGet(cache: LinkedHashMap<K, V>, key: K): V? = cache[key]

    @Synchronized
    private fun <K, V> cachePut(cache: LinkedHashMap<K, V>, key: K, value: V) {
        cache[key] = value
        while (cache.size > CACHE_MAX) cache.remove(cache.keys.first())
    }

    fun isSupportedLink(link: String): Boolean {
        val t = link.trim()
        return t.startsWith(RAW_PREFIX) || SCHEMES.any { t.startsWith(it) }
    }

    fun protocolOf(link: String): String {
        val t = link.trim()
        return when {
            t.startsWith("vless://") ->
                if (queryParams(t.substringAfter('?', "").substringBefore('#'))["security"] == "reality")
                    "REALITY" else "VLESS"
            t.startsWith("vmess://") -> "VMess"
            t.startsWith("trojan://") -> "Trojan"
            t.startsWith("ss://") -> "Shadowsocks"
            t.startsWith("wireguard://") -> "WireGuard"
            t.startsWith("https://") -> "HTTPS"
            t.startsWith("http://") -> "HTTP"
            t.startsWith("socks://") || t.startsWith("socks5://") -> "SOCKS"
            t.startsWith(RAW_PREFIX) ->
                runCatching { rawOutbound(t) }.getOrNull()?.let { outboundLabel(it) } ?: "Unknown"
            else -> "Unknown"
        }
    }

    fun nameOf(link: String, fallback: String): String {
        val t = link.trim()
        if (t.startsWith(RAW_PREFIX)) {
            val obj = runCatching { JSONObject(t.removePrefix(RAW_PREFIX).trim()) }.getOrNull()
            if (obj != null) {
                remarksOf(obj)?.let { return it }
                extractPrimaryOutbound(obj)?.let { remarksOf(it)?.let { r -> return r } }
            }
            return fallback
        }
        val hash = t.substringAfter('#', "")
        if (hash.isNotBlank()) return decodeFragment(hash)
        if (t.startsWith("vmess://")) {
            runCatching {
                val ps = vmessJson(t).optString("ps")
                if (ps.isNotBlank()) return ps
            }
        }
        return fallback
    }

    /** Server host of a share link, for display. Empty when unknown. */
    fun hostOf(link: String): String = runCatching {
        val t = link.trim()
        when {
            t.startsWith("vmess://") -> vmessJson(t).optString("add")
            t.startsWith("ss://") -> parseSs(t).host
            t.startsWith(RAW_PREFIX) -> rawOutbound(t)?.let { outboundHost(it) } ?: ""
            isSupportedLink(t) -> parseAuthority(t).host
            else -> ""
        }
    }.getOrDefault("")

    /**
     * Validates a link before it is saved. Returns null when valid, otherwise a
     * human-readable reason. Never echoes credentials back in the reason.
     */
    fun validate(link: String): String? {
        val t = link.trim()
        if (t.isEmpty()) return "Empty link"
        val key = cacheKey(t)
        synchronized(this) { if (validateCache.containsKey(key)) return validateCache[key] }
        val result = runCatching { validateInner(t) }
            .getOrElse { "Could not parse link: ${it.message ?: it.javaClass.simpleName}" }
        cachePut(validateCache, key, result)
        return result
    }

    private fun validateInner(t: String): String? = when {
        t.startsWith(RAW_PREFIX) -> {
            val obj = runCatching { JSONObject(t.removePrefix(RAW_PREFIX).trim()) }.getOrNull()
                ?: return "Invalid JSON after $RAW_PREFIX"
            val chain = extractOutboundChain(obj)
            val outbound = chain.firstOrNull()
                ?: return "JSON has no proxy outbound (expected a full Xray config or a custom outbound)"
            validateOutbound(outbound) ?: chain.drop(1).firstNotNullOfOrNull { dependency ->
                val protocol = dependency.optString("protocol").lowercase()
                if (protocol in NON_PROXY_PROTOCOLS) null
                else validateOutbound(dependency)?.let {
                    "Chained outbound '${dependency.optString("tag")}': $it"
                }
            }
        }
        t.startsWith("vmess://") -> {
            val o = runCatching { vmessJson(t) }.getOrNull()
                ?: return "Invalid VMess payload (not base64 JSON)"
            checkHostPort(o.optString("add"), o.optInt("port", -1))
                ?: if (!UUID_RE.matches(o.optString("id"))) "Invalid VMess UUID" else null
        }
        t.startsWith("ss://") -> {
            // SIP003 plugins (obfs-local, v2ray-plugin, ...) need a separate
            // binary the app does not ship: reject by name, never silently
            // connect without the plugin (the server would refuse anyway).
            val plugin = queryParams(t.substringAfter('?', "").substringBefore('#'))["plugin"]
            if (!plugin.isNullOrBlank()) {
                return "Shadowsocks plugin '${plugin.substringBefore(';')}' is not supported"
            }
            val ss = runCatching { parseSs(t) }.getOrNull()
                ?: return "Invalid Shadowsocks link"
            checkHostPort(ss.host, ss.port)
                ?: when {
                    ss.method.isBlank() -> "Shadowsocks method is missing"
                    ss.password.isBlank() -> "Shadowsocks password is missing"
                    else -> null
                }
        }
        t.startsWith("wireguard://") -> {
            val a = parseAuthority(t)
            val p = queryParams(t.substringAfter('?', "").substringBefore('#'))
            checkHostPort(a.host, a.port)
                ?: when {
                    a.userInfo.isNullOrBlank() -> "WireGuard private key is missing"
                    paramIgnoreCase(p, "publickey").isNullOrBlank() ->
                        "WireGuard peer public key is missing (publickey)"
                    else -> checkWireGuardExtras(p)
                }
        }
        t.startsWith("vless://") || t.startsWith("trojan://") -> {
            val a = parseAuthority(t)
            val p = queryParams(t.substringAfter('?', "").substringBefore('#'))
            checkHostPort(a.host, a.port)
                ?: when {
                    t.startsWith("vless://") && !UUID_RE.matches(a.userInfo ?: "") ->
                        "Invalid VLESS UUID"
                    t.startsWith("trojan://") && a.userInfo.isNullOrBlank() ->
                        "Trojan password is missing"
                    else -> checkRealityParams(p)
                }
        }
        t.startsWith("http://") || t.startsWith("https://") ||
            t.startsWith("socks://") || t.startsWith("socks5://") -> {
            val a = parseAuthority(t)
            checkHostPort(a.host, a.port ?: defaultPort(t))
        }
        else -> "Unsupported link scheme (expected vless, vmess, trojan, ss, wireguard, http, https or socks)"
    }

    private fun checkHostPort(host: String, port: Int?): String? = when {
        host.isBlank() -> "Host is missing"
        port == null -> "Port is missing"
        port !in 1..65535 -> "Invalid port: $port"
        else -> null
    }

    private fun checkRealityParams(p: Map<String, String>): String? {
        if (p["security"] != "reality") return null
        if (p["pbk"].isNullOrBlank()) return "REALITY public key (pbk) is missing"
        val sid = p["sid"]
        if (!sid.isNullOrBlank() && (!HEX_RE.matches(sid) || sid.length % 2 != 0)) {
            return "REALITY shortId (sid) must be even-length hex"
        }
        return null
    }

    /** WireGuard dns=/mtu= link params: kept in the stored link, so validate them. */
    private fun checkWireGuardExtras(p: Map<String, String>): String? {
        val mtu = paramIgnoreCase(p, "mtu")
        if (!mtu.isNullOrBlank()) {
            val value = mtu.toIntOrNull() ?: return "WireGuard MTU is not a number"
            if (value !in 576..9000) return "WireGuard MTU out of range (576-9000): $value"
        }
        val dns = paramIgnoreCase(p, "dns")
        if (!dns.isNullOrBlank()) {
            for (server in dns.split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
                DnsConfig.validateDnsServer(server)?.let { return "WireGuard DNS: $it" }
            }
        }
        return null
    }

    /** Per-config DNS servers carried by a link (WireGuard dns=), else empty. */
    fun dnsOf(link: String): List<String> {
        val t = link.trim()
        if (!t.startsWith("wireguard://")) return emptyList()
        val p = queryParams(t.substringAfter('?', "").substringBefore('#'))
        return paramIgnoreCase(p, "dns")
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: emptyList()
    }

    /** Per-config MTU carried by a link (WireGuard mtu= / outbound settings.mtu). */
    fun mtuOf(link: String): Int? {
        val t = link.trim()
        if (t.startsWith("wireguard://")) {
            val p = queryParams(t.substringAfter('?', "").substringBefore('#'))
            return paramIgnoreCase(p, "mtu")?.toIntOrNull()?.takeIf { it in 576..9000 }
        }
        if (t.startsWith(RAW_PREFIX)) {
            val settings = runCatching { rawOutbound(t) }.getOrNull()
                ?.optJSONObject("settings") ?: return null
            val mtu = settings.optInt("mtu", 0)
            return mtu.takeIf { it in 576..9000 }
        }
        return null
    }

    /** Validates an already-built/extracted outbound object. Null means valid. */
    internal fun validateOutbound(raw: JSONObject): String? {
        // Validate the normalized form: alternate-but-equivalent shapes
        // (settings.address, username/password, string ports) are accepted
        // here and rewritten by normalizeOutbound before the core sees them.
        val o = normalizeOutbound(raw)
        val protocol = o.optString("protocol").lowercase()
        if (protocol.isBlank()) return "Outbound protocol is missing"
        if (protocol in NON_PROXY_PROTOCOLS) return "Outbound protocol '$protocol' is not a proxy"
        if (protocol !in SUPPORTED_OUTBOUND_PROTOCOLS) {
            return "Unsupported outbound protocol '$protocol'"
        }
        val settings = o.optJSONObject("settings") ?: JSONObject()
        if (protocol == "shadowsocks" && settings.optString("plugin").isNotBlank()) {
            return "Shadowsocks plugin '${settings.optString("plugin").substringBefore(';')}'" +
                " is not supported"
        }

        fun serverError(requirePassword: Boolean = false, requireMethod: Boolean = false): String? {
            val server = settings.optJSONArray("servers")?.optJSONObject(0)
                ?: return "Outbound settings.servers is missing"
            return checkHostPort(server.optString("address"), server.optInt("port", -1).takeIf { it != -1 })
                ?: when {
                    requireMethod && server.optString("method").isBlank() ->
                        "Shadowsocks method is missing"
                    requirePassword && server.optString("password").isBlank() ->
                        "Password is missing"
                    else -> null
                }
        }

        val baseError = when (protocol) {
            "vless", "vmess" -> {
                val vnext = settings.optJSONArray("vnext")?.optJSONObject(0)
                    ?: return "Outbound settings.vnext is missing"
                val id = vnext.optJSONArray("users")?.optJSONObject(0)?.optString("id") ?: ""
                checkHostPort(vnext.optString("address"), vnext.optInt("port", -1).takeIf { it != -1 })
                    ?: if (!UUID_RE.matches(id)) "Invalid ${protocol.uppercase()} UUID" else null
            }
            "trojan" -> serverError(requirePassword = true)
            "shadowsocks" -> serverError(requirePassword = true, requireMethod = true)
            "http", "socks" -> serverError()
            "wireguard" -> {
                val peer = settings.optJSONArray("peers")?.optJSONObject(0)
                when {
                    settings.optString("secretKey").isBlank() ->
                        "WireGuard private key (secretKey) is missing"
                    peer == null -> "WireGuard peer is missing"
                    peer.optString("publicKey").isBlank() ->
                        "WireGuard peer public key is missing"
                    else -> {
                        val (host, port) = splitHostPort(peer.optString("endpoint"))
                        checkHostPort(host, port)
                    }
                }
            }
            "dokodemo-door" -> checkHostPort(
                settings.optString("address"),
                settings.optInt("port", -1).takeIf { it != -1 },
            )
            else -> null // loopback: no remote endpoint to check
        }
        if (baseError != null) return baseError
        if (protocol == "wireguard" && settings.has("mtu")) {
            val mtu = settings.optInt("mtu", 0)
            if (mtu !in 576..9000) return "WireGuard MTU out of range (576-9000): $mtu"
        }

        val stream = o.optJSONObject("streamSettings")
        if (stream?.optString("security") == "reality") {
            val reality = stream.optJSONObject("realitySettings")
            if (reality?.optString("publicKey").isNullOrBlank()) {
                return "REALITY public key (publicKey) is missing"
            }
            val sid = reality?.optString("shortId") ?: ""
            if (sid.isNotBlank() && (!HEX_RE.matches(sid) || sid.length % 2 != 0)) {
                return "REALITY shortId must be even-length hex"
            }
        }
        return null
    }

    /**
     * Returns the primary Xray outbound object (normalized copy), or null if
     * the link is invalid. For full configs whose primary outbound chains
     * through other outbounds (proxySettings.tag / sockopt.dialerProxy) use
     * [toOutboundChain] / [XrayConfig.buildForLink]: dropping the chained
     * outbound was a real connect-failure mode for subscription JSON.
     */
    fun toOutbound(link: String): JSONObject? {
        val t = link.trim()
        if (validate(t) != null) return null
        val key = cacheKey(t)
        synchronized(this) {
            outboundCache[key]?.let { return runCatching { JSONObject(it) }.getOrNull() }
        }
        val built = runCatching {
            when {
                t.startsWith("vless://") -> vlessLike(t, "vless")
                t.startsWith("trojan://") -> vlessLike(t, "trojan")
                t.startsWith("vmess://") -> vmess(t)
                t.startsWith("ss://") -> shadowsocks(t)
                t.startsWith("wireguard://") -> wireguard(t)
                t.startsWith("http://") || t.startsWith("https://") -> httpProxy(t)
                t.startsWith("socks://") || t.startsWith("socks5://") -> socksProxy(t)
                t.startsWith(RAW_PREFIX) -> rawOutbound(t)
                else -> null
            }
        }.getOrNull()?.let { normalizeOutbound(it) } ?: return null
        cachePut(outboundCache, key, built.toString())
        return JSONObject(built.toString())
    }

    /**
     * Primary outbound plus every outbound it (transitively) chains through,
     * primary first with tag "proxy". Share links yield a single outbound.
     */
    fun toOutboundChain(link: String): List<JSONObject> {
        val t = link.trim()
        if (validate(t) != null) return emptyList()
        if (t.startsWith(RAW_PREFIX)) {
            val obj = runCatching { JSONObject(t.removePrefix(RAW_PREFIX).trim()) }
                .getOrNull() ?: return emptyList()
            return extractOutboundChain(obj)
        }
        return listOfNotNull(toOutbound(t))
    }

    /**
     * Stable identity of a link for deduplication: two links that build the
     * same outbound (different remarks/order/tag) share an identity.
     * Falls back to the trimmed link without its #fragment.
     */
    fun identityKey(link: String): String {
        val chain = toOutboundChain(link)
        if (chain.isEmpty()) return link.trim().substringBefore('#')
        return chain.joinToString("|") { outbound ->
            val copy = JSONObject(outbound.toString())
            if (copy.optString("tag") == "proxy") copy.remove("tag")
            for (key in listOf("remarks", "remark", "ps", "name", "title")) copy.remove(key)
            canonicalJson(copy)
        }
    }

    /** Canonical JSON with sorted object keys, for identity/dedupe keys. */
    internal fun canonicalJson(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().sorted()
            .joinToString(",", "{", "}") { k ->
                JSONObject.quote(k) + ":" + canonicalJson(value.opt(k))
            }
        is JSONArray -> (0 until value.length())
            .joinToString(",", "[", "]") { canonicalJson(value.opt(it)) }
        is String -> JSONObject.quote(value)
        else -> value.toString()
    }

    /**
     * Decodes a subscription body into stored links. Delegates to
     * [ImportEngine], so JSON arrays, WireGuard files, base64 and plain
     * share-link lists all work; invalid/duplicate entries are dropped.
     */
    fun parseSubscription(body: String): List<String> =
        ImportEngine.parse(body).candidates.map { it.link }

    // ------------------------------------------------------------------ raw JSON

    /**
     * For a full Xray config, returns its primary outbound (first outbound that
     * is not freedom/blackhole/dns). For a custom outbound object, returns it
     * as-is. The tag is normalized to "proxy" on a copy; everything else
     * (settings, streamSettings incl. TLS, mux, ...) is preserved —
     * except dangerous fields (sendThrough, api/inbounds sections,
     * cert/key file paths), which [normalizeOutbound] strips — then
     * [normalizeOutbound] rewrites equivalent-but-core-
     * rejected shapes (string ports, username/password, raw transport).
     */
    internal fun extractPrimaryOutbound(obj: JSONObject): JSONObject? =
        extractOutboundChain(obj).firstOrNull()

    /**
     * Primary outbound + the outbounds it chains through. A full config's
     * primary often references siblings via proxySettings.tag or
     * streamSettings.sockopt.dialerProxy (chain/fragment); extracting the
     * primary alone left a dangling reference and the core refused to
     * start. Dependencies keep their tags unless a tag collides with the
     * tags XrayConfig generates (proxy/direct/block/dns-out/fragment), in
     * which case the dependency is renamed and references rewritten.
     */
    internal fun extractOutboundChain(obj: JSONObject): List<JSONObject> {
        // Only outbounds are ever extracted from a full config: its api,
        // inbounds, log, routing, dns and policy sections are dropped
        // here and rebuilt by XrayConfig, so an imported config cannot
        // open extra listeners or a management API.
        val outbounds = obj.optJSONArray("outbounds")
            ?: return if (obj.optString("protocol").isNotBlank()) {
                listOf(normalizeOutbound(JSONObject(obj.toString()).put("tag", "proxy")))
            } else {
                emptyList()
            }
        val byTag = LinkedHashMap<String, JSONObject>()
        var primary: JSONObject? = null
        // Bounded scan: a hostile config with a huge outbounds array
        // must not turn extraction into unbounded work.
        for (i in 0 until minOf(outbounds.length(), MAX_OUTBOUNDS_SCAN)) {
            val candidate = outbounds.optJSONObject(i) ?: continue
            val tag = candidate.optString("tag")
            if (tag.isNotBlank() && tag !in byTag) byTag[tag] = candidate
            if (primary == null &&
                candidate.optString("protocol").lowercase() !in NON_PROXY_PROTOCOLS
            ) {
                primary = candidate
            }
        }
        val chosen = primary ?: return emptyList()
        val reserved = setOf("proxy", "direct", "block", "dns-out", "fragment")
        val result = mutableListOf<JSONObject>()
        val included = mutableSetOf<String>() // original tags already taken
        val renames = mutableMapOf<String, String>()

        fun include(source: JSONObject, isPrimary: Boolean) {
            // Cap chain length: recursion depth and core config size stay
            // bounded even for a crafted self-referential chain.
            if (result.size >= MAX_CHAIN_OUTBOUNDS) return
            val originalTag = source.optString("tag")
            if (!isPrimary && originalTag in included) return
            if (originalTag.isNotBlank()) included += originalTag
            val copy = normalizeOutbound(JSONObject(source.toString()))
            val newTag = when {
                isPrimary -> "proxy"
                originalTag.isBlank() -> "chain-${result.size}"
                originalTag in reserved -> "chain-$originalTag"
                else -> originalTag
            }
            if (originalTag.isNotBlank() && newTag != originalTag) {
                renames[originalTag] = newTag
            }
            copy.put("tag", newTag)
            result += copy
            // Follow chain references transitively.
            for (ref in outboundReferences(copy)) {
                val dependency = byTag[ref] ?: continue
                if (dependency !== chosen) include(dependency, isPrimary = false)
            }
        }
        include(chosen, isPrimary = true)
        // Rewrite references to renamed dependencies.
        if (renames.isNotEmpty()) {
            for (outbound in result) rewriteOutboundReferences(outbound, renames)
        }
        return result
    }

    /** Tags an outbound chains through: proxySettings.tag + sockopt.dialerProxy. */
    internal fun outboundReferences(outbound: JSONObject): List<String> {
        val refs = mutableListOf<String>()
        outbound.optJSONObject("proxySettings")?.optString("tag")
            ?.takeIf { it.isNotBlank() }?.let { refs += it }
        outbound.optJSONObject("streamSettings")?.optJSONObject("sockopt")
            ?.optString("dialerProxy")?.takeIf { it.isNotBlank() }?.let { refs += it }
        return refs
    }

    internal fun rewriteOutboundReferences(
        outbound: JSONObject,
        renames: Map<String, String>,
    ) {
        outbound.optJSONObject("proxySettings")?.let { proxy ->
            renames[proxy.optString("tag")]?.let { proxy.put("tag", it) }
        }
        outbound.optJSONObject("streamSettings")?.optJSONObject("sockopt")?.let { sockopt ->
            renames[sockopt.optString("dialerProxy")]?.let { sockopt.put("dialerProxy", it) }
        }
    }

    /**
     * Removes chain references that point at outbounds which do not exist
     * in [outbounds] (the core refuses to start on a dangling tag).
     * Returns human-readable descriptions of what was stripped, for
     * diagnostics. References to existing tags are untouched.
     */
    internal fun stripDanglingReferences(outbounds: JSONArray): List<String> {
        val tags = mutableSetOf<String>()
        for (i in 0 until outbounds.length()) {
            outbounds.optJSONObject(i)?.optString("tag")
                ?.takeIf { it.isNotBlank() }?.let { tags += it }
        }
        val stripped = mutableListOf<String>()
        for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            val owner = outbound.optString("tag").ifBlank { "outbound" }
            outbound.optJSONObject("proxySettings")?.let { proxy ->
                val ref = proxy.optString("tag")
                if (ref.isNotBlank() && ref !in tags) {
                    outbound.remove("proxySettings")
                    stripped += "$owner: dropped proxySettings chain to missing '$ref'"
                }
            }
            outbound.optJSONObject("streamSettings")?.optJSONObject("sockopt")
                ?.let { sockopt ->
                    val ref = sockopt.optString("dialerProxy")
                    if (ref.isNotBlank() && ref !in tags) {
                        sockopt.remove("dialerProxy")
                        stripped += "$owner: dropped dialerProxy to missing '$ref'"
                    }
                }
        }
        return stripped
    }

    private val NUMERIC_KEYS = setOf(
        "port", "alterId", "concurrency", "xudpConcurrency",
        "keepAlive", "mtu", "level", "mark", "domainPort", "bufferSize",
        "handshake", "connIdle", "uplinkOnly", "downlinkOnly",
    )
    private val BOOLEAN_KEYS = setOf(
        "enabled", "allowInsecure", "udp", "tcpNoDelay", "tcpFastOpen",
        "tcpMptcp", "acceptProxyProtocol", "disableSystemRoot", "show",
        "kernelMode", "sniffing", "routeOnly", "fakedns",
    )

    /**
     * Rewrites an outbound copy into the exact shape the core's JSON parser
     * accepts, preserving every other field (streamSettings, mux,
     * sockopt, custom fields) verbatim, minus the dangerous fields
     * [stripDangerousFields] removes:
     *  - string-typed numbers/booleans ("port": "8443") become real ones;
     *    Go's json.Unmarshal rejects the string form and the core will not
     *    start — a common subscription-generator quirk.
     *  - alternate settings shapes (settings.address/port/user/pass, or
     *    users[].username/password) become servers[]/vnext[] + user/pass.
     *  - transport "raw" -> "tcp" (+ rawSettings -> tcpSettings) and
     *    "splithttp" -> "xhttp": aliases newer generators emit that older
     *    cores reject as unknown transports.
     *  - tlsSettings/realitySettings present without security implies
     *    security tls/reality; blank tls serverName is filled from the
     *    server address; alpn as a comma string becomes an array.
     */
    internal fun normalizeOutbound(source: JSONObject): JSONObject {
        val o = JSONObject(source.toString())
        stripDangerousFields(o)
        coerceTypes(o)
        val protocol = o.optString("protocol").lowercase()
        if (protocol.isNotBlank()) o.put("protocol", protocol)
        val settings = o.optJSONObject("settings") ?: JSONObject().also {
            if (protocol.isNotBlank()) o.put("settings", it)
        }
        normalizeSettingsShape(protocol, settings)
        normalizeStreamSettings(o)
        return o
    }

    /**
     * Full-config sections that must never ride along inside an outbound
     * object: an imported config's `api` (gRPC management), extra
     * `inbounds` (extra listeners), log/routing/dns/policy/stats etc.
     * are the app's to define, not the subscription's. Matching is
     * case-insensitive because Go's JSON decoder (the core) matches keys
     * case-insensitively, so "SendThrough" would otherwise slip through.
     */
    private val DANGEROUS_TOP_LEVEL_KEYS = setOf(
        "sendthrough", "api", "inbounds", "inbound", "log", "routing",
        "dns", "policy", "stats", "reverse", "fakedns", "observatory",
        "burstobservatory", "metrics", "transport",
    )

    /** Keys that make the core read files from disk (cert/key paths). */
    private val FILE_ACCESS_KEYS = setOf(
        "certificatefile", "keyfile", "certfile", "cacertificatefile",
        "privatekeyfile", "certificatepath", "keypath", "certpath",
        "capath", "filepath", "file",
    )

    /**
     * Strips dangerous fields from an outbound copy in place. This runs
     * inside [normalizeOutbound], the single choke point every outbound
     * passes through (validate, extract, tunnel build, probe), so even
     * configs stored before this hardening are neutralized at use time:
     *  - `sendThrough` (binds egress to a chosen local address, can
     *    bypass the tunnel's routing assumptions);
     *  - full-config sections (`api`, extra `inbounds`, ...) smuggled
     *    inside an outbound object;
     *  - certificate/key *file paths* anywhere (tlsSettings.certificates
     *    entries keep inline certificate/key material, lose the paths;
     *    entries left empty are dropped);
     *  - `streamSettings.sockopt.interface` (binds to a named network
     *    interface, same bypass class as sendThrough).
     * The stored link is unchanged; only the built outbound is stripped.
     */
    internal fun stripDangerousFields(outbound: JSONObject) {
        val topKeys = outbound.keys().asSequence().toList()
        for (key in topKeys) {
            if (key.lowercase() in DANGEROUS_TOP_LEVEL_KEYS) outbound.remove(key)
        }
        scrubFileAccessKeys(outbound)
        outbound.optJSONObject("streamSettings")?.optJSONObject("sockopt")
            ?.let { sockopt ->
                val keys = sockopt.keys().asSequence().toList()
                for (key in keys) {
                    if (key.equals("interface", ignoreCase = true)) sockopt.remove(key)
                }
            }
        // Drop certificate entries that only pointed at files.
        val tls = outbound.optJSONObject("streamSettings")
            ?.optJSONObject("tlsSettings")
        val certs = tls?.optJSONArray("certificates")
        if (tls != null && certs != null) {
            val kept = JSONArray()
            for (i in 0 until certs.length()) {
                val entry = certs.optJSONObject(i) ?: continue
                if (entry.length() > 0) kept.put(entry)
            }
            if (kept.length() == 0) tls.remove("certificates")
            else tls.put("certificates", kept)
        }
    }

    private fun scrubFileAccessKeys(value: Any?) {
        when (value) {
            is JSONObject -> {
                val keys = value.keys().asSequence().toList()
                for (key in keys) {
                    if (key.lowercase() in FILE_ACCESS_KEYS) {
                        value.remove(key)
                    } else {
                        scrubFileAccessKeys(value.opt(key))
                    }
                }
            }
            is JSONArray -> for (i in 0 until value.length()) {
                scrubFileAccessKeys(value.opt(i))
            }
        }
    }

    private fun coerceTypes(value: Any?) {
        when (value) {
            is JSONObject -> {
                val keys = value.keys().asSequence().toList()
                for (key in keys) {
                    val child = value.opt(key)
                    when {
                        child is String && key in NUMERIC_KEYS ->
                            child.trim().toLongOrNull()?.let {
                                if (it in Int.MIN_VALUE..Int.MAX_VALUE) {
                                    value.put(key, it.toInt())
                                } else {
                                    value.put(key, it)
                                }
                            }
                        child is String && key in BOOLEAN_KEYS ->
                            when (child.trim().lowercase()) {
                                "true", "1" -> value.put(key, true)
                                "false", "0" -> value.put(key, false)
                            }
                        else -> coerceTypes(child)
                    }
                }
            }
            is JSONArray -> for (i in 0 until value.length()) coerceTypes(value.opt(i))
        }
    }

    private fun normalizeSettingsShape(protocol: String, settings: JSONObject) {
        // users[] entries: username/password -> user/pass.
        fun fixUsers(holder: JSONObject) {
            val users = holder.optJSONArray("users") ?: return
            for (i in 0 until users.length()) {
                val user = users.optJSONObject(i) ?: continue
                if (!user.has("user") && user.has("username")) {
                    user.put("user", user.optString("username"))
                }
                if (!user.has("pass") && user.has("password")) {
                    user.put("pass", user.optString("password"))
                }
                user.remove("username")
                if (protocol == "http" || protocol == "socks") user.remove("password")
            }
        }
        when (protocol) {
            "http", "socks", "trojan", "shadowsocks" -> {
                if (settings.optJSONArray("servers") == null &&
                    settings.optString("address").isNotBlank()
                ) {
                    val server = JSONObject()
                    for (key in listOf(
                        "address", "port", "password", "method", "level", "email",
                    )) {
                        if (settings.has(key)) server.put(key, settings.opt(key))
                    }
                    val user = settings.optString("user")
                        .ifBlank { settings.optString("username") }
                    val pass = settings.optString("pass")
                        .ifBlank { settings.optString("password") }
                    if ((protocol == "http" || protocol == "socks") && user.isNotBlank()) {
                        server.put(
                            "users",
                            JSONArray().put(JSONObject().put("user", user).put("pass", pass)),
                        )
                    }
                    if (settings.has("users")) server.put("users", settings.opt("users"))
                    settings.put("servers", JSONArray().put(server))
                    for (key in listOf("address", "port", "user", "username", "pass", "users")) {
                        settings.remove(key)
                    }
                    if (protocol == "http" || protocol == "socks") settings.remove("password")
                }
                val servers = settings.optJSONArray("servers")
                if (servers != null) {
                    for (i in 0 until servers.length()) {
                        val server = servers.optJSONObject(i) ?: continue
                        // Singular user/pass on the server -> users array.
                        if ((protocol == "http" || protocol == "socks") &&
                            server.optJSONArray("users") == null
                        ) {
                            val user = server.optString("user")
                                .ifBlank { server.optString("username") }
                            if (user.isNotBlank()) {
                                val pass = server.optString("pass")
                                    .ifBlank { server.optString("password") }
                                server.put(
                                    "users",
                                    JSONArray().put(
                                        JSONObject().put("user", user).put("pass", pass)
                                    ),
                                )
                            }
                        }
                        if (protocol == "http" || protocol == "socks") {
                            server.remove("user"); server.remove("username")
                            server.remove("pass"); server.remove("password")
                        }
                        fixUsers(server)
                    }
                }
            }
            "vless", "vmess" -> {
                if (settings.optJSONArray("vnext") == null &&
                    settings.optString("address").isNotBlank()
                ) {
                    val vnext = JSONObject()
                        .put("address", settings.optString("address"))
                    if (settings.has("port")) vnext.put("port", settings.opt("port"))
                    val users = settings.optJSONArray("users") ?: JSONArray().put(
                        JSONObject().apply {
                            put("id", settings.optString("id")
                                .ifBlank { settings.optString("uuid") })
                            put("encryption", settings.optString("encryption", "none"))
                            if (settings.has("flow")) put("flow", settings.opt("flow"))
                            if (settings.has("alterId")) put("alterId", settings.opt("alterId"))
                            if (settings.has("security")) put("security", settings.opt("security"))
                        }
                    )
                    vnext.put("users", users)
                    settings.put("vnext", JSONArray().put(vnext))
                    for (key in listOf("address", "port", "users", "id", "uuid")) {
                        settings.remove(key)
                    }
                }
            }
        }
    }

    private fun normalizeStreamSettings(outbound: JSONObject) {
        val stream = outbound.optJSONObject("streamSettings") ?: return
        when (stream.optString("network").lowercase()) {
            "raw" -> {
                stream.put("network", "tcp")
                stream.optJSONObject("rawSettings")?.let {
                    if (!stream.has("tcpSettings")) stream.put("tcpSettings", it)
                    stream.remove("rawSettings")
                }
            }
            "splithttp" -> {
                stream.put("network", "xhttp")
                stream.optJSONObject("splithttpSettings")?.let {
                    if (!stream.has("xhttpSettings")) stream.put("xhttpSettings", it)
                    stream.remove("splithttpSettings")
                }
            }
            "" -> stream.put("network", "tcp")
        }
        var security = stream.optString("security").lowercase()
        if (security.isBlank() || security == "none") {
            security = when {
                stream.optJSONObject("realitySettings") != null -> "reality"
                stream.optJSONObject("tlsSettings") != null -> "tls"
                else -> "none"
            }
            stream.put("security", security)
        }
        if (security == "tls") {
            val tls = stream.optJSONObject("tlsSettings")
                ?: JSONObject().also { stream.put("tlsSettings", it) }
            if (tls.optString("serverName").isBlank()) {
                outboundHost(outbound).takeIf { it.isNotBlank() }
                    ?.let { tls.put("serverName", it) }
            }
            val alpn = tls.opt("alpn")
            if (alpn is String && alpn.isNotBlank()) {
                tls.put("alpn", JSONArray(alpn.split(',').map { it.trim() }))
            }
        }
    }

    private fun rawOutbound(link: String): JSONObject? {
        val obj = runCatching { JSONObject(link.removePrefix(RAW_PREFIX).trim()) }.getOrNull()
            ?: return null
        return extractPrimaryOutbound(obj)
    }

    /** Display name stored inside a JSON config/outbound, if any. Kept verbatim. */
    internal fun remarksOf(obj: JSONObject): String? {
        for (key in listOf("remarks", "remark", "ps", "name", "title")) {
            val value = obj.optString(key)
            if (value.isNotBlank()) return value
        }
        return null
    }

    internal fun outboundLabel(o: JSONObject): String {
        val protocol = o.optString("protocol").lowercase()
        val security = o.optJSONObject("streamSettings")?.optString("security") ?: ""
        return when (protocol) {
            "vless" -> if (security == "reality") "REALITY" else "VLESS"
            "vmess" -> "VMess"
            "trojan" -> "Trojan"
            "shadowsocks" -> "Shadowsocks"
            "wireguard" -> "WireGuard"
            "http" -> if (security == "tls") "HTTPS" else "HTTP"
            "socks" -> "SOCKS"
            "" -> "Unknown"
            else -> protocol.replaceFirstChar { it.uppercase() }
        }
    }

    internal fun outboundHost(o: JSONObject): String {
        val settings = o.optJSONObject("settings") ?: return ""
        settings.optJSONArray("vnext")?.optJSONObject(0)?.optString("address")
            ?.takeIf { it.isNotBlank() }?.let { return it }
        settings.optJSONArray("servers")?.optJSONObject(0)?.optString("address")
            ?.takeIf { it.isNotBlank() }?.let { return it }
        val endpoint = settings.optJSONArray("peers")?.optJSONObject(0)?.optString("endpoint") ?: ""
        return splitHostPort(endpoint).first
    }

    // ------------------------------------------------------------------ helpers

    internal fun b64DecodeToString(s: String): String =
        String(b64Decode(s), Charsets.UTF_8)

    internal fun b64Decode(s: String): ByteArray {
        var t = s.trim().replace(Regex("\\s"), "").replace('-', '+').replace('_', '/')
        while (t.length % 4 != 0) t += "="
        return Base64.getDecoder().decode(t)
    }

    internal fun b64Encode(s: String): String =
        Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))

    /** Share links percent-encode spaces; a literal '+' in a password or
     *  query value is a plus, not a space (URLDecoder would corrupt it). */
    private fun decode(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    /** True when the config disables TLS certificate verification. */
    fun hasInsecureTls(link: String): Boolean {
        val t = link.lowercase()
        return "allowinsecure=1" in t || "allowinsecure=true" in t ||
            "\"allowinsecure\":true" in t.replace(" ", "") ||
            "skip-cert-verify: true" in t
    }

    /** Strip bidi/control characters that can spoof names in the UI. */
    fun sanitizeName(name: String): String = name
        .filter { ch ->
            ch.code !in 0x202A..0x202E && ch.code !in 0x2066..0x2069 &&
                ch.code != 0x200E && ch.code != 0x200F && ch.code != 0xFEFF &&
                (ch == '\n' || !ch.isISOControl())
        }
        .replace(Regex("\\s+"), " ").trim().take(120)

    /** Fragments use %20 for spaces; a literal '+' in a name stays a '+'. */
    private fun decodeFragment(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    internal fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun queryParams(q: String): Map<String, String> =
        q.split('&').filter { it.contains('=') }.associate {
            decode(it.substringBefore('=')) to decode(it.substringAfter('='))
        }

    private fun paramIgnoreCase(p: Map<String, String>, key: String): String? =
        p.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

    private fun defaultPort(link: String): Int = when {
        link.startsWith("https://") -> 443
        link.startsWith("http://") -> 80
        else -> 1080
    }

    internal data class Authority(val userInfo: String?, val host: String, val port: Int?)

    /** Splits scheme://[userinfo@]host[:port][?query][#fragment]. */
    internal fun parseAuthority(link: String): Authority {
        val body = link.substringAfter("://").substringBefore('#').substringBefore('?')
            .trimEnd('/')
        val at = body.lastIndexOf('@')
        val userInfo = if (at >= 0) decode(body.substring(0, at)) else null
        val hostPort = if (at >= 0) body.substring(at + 1) else body
        val (host, port) = splitHostPort(hostPort)
        return Authority(userInfo, host, port)
    }

    /** "host:port" / "[ipv6]:port" / "host" -> host to port-or-null. */
    internal fun splitHostPort(hostPort: String): Pair<String, Int?> {
        val hp = hostPort.trim().trimEnd('/')
        if (hp.startsWith("[")) {
            val close = hp.indexOf(']')
            if (close < 0) return hp.trim('[', ']') to null
            val host = hp.substring(1, close)
            val rest = hp.substring(close + 1)
            val port = if (rest.startsWith(":")) rest.substring(1).toIntOrNull() else null
            return host to port
        }
        val colon = hp.lastIndexOf(':')
        if (colon < 0) return hp to null
        // Bare IPv6 without brackets: several colons, no port.
        if (hp.count { it == ':' } > 1) return hp to null
        return hp.substring(0, colon) to hp.substring(colon + 1).toIntOrNull()
    }

    // ------------------------------------------------------------------ builders

    private fun vlessLike(link: String, proto: String): JSONObject {
        val a = parseAuthority(link)
        val credential = a.userInfo ?: ""
        val p = queryParams(link.substringAfter('?', "").substringBefore('#'))
        val settings = if (proto == "vless") {
            val user = JSONObject().apply {
                put("id", credential)
                put("encryption", p["encryption"] ?: "none")
                p["flow"]?.takeIf { it.isNotBlank() }?.let { put("flow", it) }
            }
            JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                put("address", a.host); put("port", a.port)
                put("users", JSONArray().put(user))
            }))
        } else {
            JSONObject().put("servers", JSONArray().put(JSONObject().apply {
                put("address", a.host); put("port", a.port); put("password", credential)
            }))
        }
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", proto); put("settings", settings)
            put("streamSettings", streamSettings(p, a.host))
        }
    }

    private fun streamSettings(p: Map<String, String>, host: String): JSONObject {
        val network = (p["type"] ?: "tcp").ifBlank { "tcp" }
        val security = (p["security"] ?: "none").ifBlank { "none" }
        return JSONObject().apply {
            put("network", network)
            put("security", security)
            when (security) {
                "tls" -> put("tlsSettings", JSONObject().apply {
                    put("serverName", p["sni"]?.takeIf { it.isNotBlank() } ?: host)
                    p["fp"]?.takeIf { it.isNotBlank() }?.let { put("fingerprint", it) }
                    p["alpn"]?.takeIf { it.isNotBlank() }?.let { put("alpn", JSONArray(it.split(','))) }
                    if (p["allowInsecure"] == "1" || p["allowInsecure"] == "true") {
                        put("allowInsecure", true)
                    }
                })
                "reality" -> put("realitySettings", JSONObject().apply {
                    put("serverName", p["sni"]?.takeIf { it.isNotBlank() } ?: host)
                    put("publicKey", p["pbk"] ?: "")
                    put("shortId", p["sid"] ?: "")
                    put("fingerprint", p["fp"]?.takeIf { it.isNotBlank() } ?: "chrome")
                    p["spx"]?.takeIf { it.isNotBlank() }?.let { put("spiderX", it) }
                })
            }
            when (network) {
                "ws" -> put("wsSettings", JSONObject().apply {
                    put("path", p["path"]?.takeIf { it.isNotBlank() } ?: "/")
                    p["host"]?.takeIf { it.isNotBlank() }?.let {
                        put("headers", JSONObject().put("Host", it))
                    }
                })
                "httpupgrade" -> put("httpupgradeSettings", JSONObject().apply {
                    put("path", p["path"]?.takeIf { it.isNotBlank() } ?: "/")
                    p["host"]?.takeIf { it.isNotBlank() }?.let { put("host", it) }
                })
                "h2", "http" -> put("httpSettings", JSONObject().apply {
                    put("path", p["path"]?.takeIf { it.isNotBlank() } ?: "/")
                    p["host"]?.takeIf { it.isNotBlank() }?.let {
                        put("host", JSONArray(it.split(',')))
                    }
                })
                "grpc" -> put("grpcSettings", JSONObject().apply {
                    put("serviceName", p["serviceName"]?.takeIf { it.isNotBlank() }
                        ?: p["path"]?.takeIf { it.isNotBlank() } ?: "")
                    p["authority"]?.takeIf { it.isNotBlank() }?.let { put("authority", it) }
                })
                "xhttp", "splithttp" -> put("xhttpSettings", JSONObject().apply {
                    put("path", p["path"]?.takeIf { it.isNotBlank() } ?: "/")
                    p["host"]?.takeIf { it.isNotBlank() }?.let { put("host", it) }
                    p["mode"]?.takeIf { it.isNotBlank() }?.let { put("mode", it) }
                })
                "tcp" -> if (p["headerType"] == "http") {
                    put("tcpSettings", JSONObject().apply {
                        put("header", JSONObject().apply {
                            put("type", "http")
                            put("request", JSONObject().apply {
                                put("path", JSONArray().put(p["path"]?.takeIf { it.isNotBlank() } ?: "/"))
                                p["host"]?.takeIf { it.isNotBlank() }?.let {
                                    put("headers", JSONObject().put("Host", JSONArray().put(it)))
                                }
                            })
                        })
                    })
                }
            }
        }
    }

    private fun vmessJson(link: String): JSONObject =
        JSONObject(b64DecodeToString(link.removePrefix("vmess://").substringBefore('#')))

    private fun vmess(link: String): JSONObject {
        val o = vmessJson(link)
        val host = o.optString("add")
        val net = o.optString("net", "tcp").ifBlank { "tcp" }
        val p = mutableMapOf(
            "type" to net,
            "security" to o.optString("security").ifBlank {
                o.optString("tls", "none").ifBlank { "none" }
            },
            "sni" to o.optString("sni", host),
            "path" to o.optString("path", "/"),
            "host" to o.optString("host"),
            "headerType" to o.optString("type"),
            "fp" to o.optString("fp"),
            "alpn" to o.optString("alpn"),
        )
        if (net == "grpc") p["serviceName"] = o.optString("path")
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", "vmess")
            put("settings", JSONObject().apply {
                put("vnext", JSONArray().put(JSONObject().apply {
                    put("address", host); put("port", o.optInt("port"))
                    put("users", JSONArray().put(JSONObject().apply {
                        put("id", o.optString("id"))
                        put("alterId", o.optInt("aid"))
                        put("security", o.optString("scy", "auto").ifBlank { "auto" })
                    }))
                }))
            })
            put("streamSettings", streamSettings(p, host))
        }
    }

    internal data class SsParts(
        val method: String, val password: String, val host: String, val port: Int?,
    )

    private fun parseSs(link: String): SsParts {
        val body = link.substringAfter("ss://").substringBefore('#').substringBefore('?')
            .trimEnd('/')
        val (methodPass, hostPort) = if (body.contains('@')) {
            val userInfo = body.substringBeforeLast('@')
            val decoded = if (userInfo.contains(':')) {
                // Plain SIP002 userinfo: method:password, password may be %-encoded.
                userInfo.substringBefore(':') + ":" + decode(userInfo.substringAfter(':'))
            } else {
                b64DecodeToString(userInfo)
            }
            decoded to body.substringAfterLast('@')
        } else {
            // Legacy form: the whole body is base64(method:password@host:port).
            val decoded = b64DecodeToString(body)
            decoded.substringBeforeLast('@') to decoded.substringAfterLast('@')
        }
        val (host, port) = splitHostPort(hostPort)
        return SsParts(
            method = methodPass.substringBefore(':'),
            password = methodPass.substringAfter(':', ""),
            host = host,
            port = port,
        )
    }

    private fun shadowsocks(link: String): JSONObject {
        val ss = parseSs(link)
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", "shadowsocks")
            put("settings", JSONObject().apply {
                put("servers", JSONArray().put(JSONObject().apply {
                    put("address", ss.host)
                    put("port", ss.port)
                    put("method", ss.method)
                    put("password", ss.password)
                }))
            })
        }
    }

    private fun wireguard(link: String): JSONObject {
        val a = parseAuthority(link)
        val p = queryParams(link.substringAfter('?', "").substringBefore('#'))
        val allowedIps = paramIgnoreCase(p, "allowedips")
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() } ?: listOf("0.0.0.0/0", "::/0")
        val peer = JSONObject().apply {
            put("publicKey", paramIgnoreCase(p, "publickey") ?: "")
            paramIgnoreCase(p, "presharedkey")?.takeIf { it.isNotBlank() }
                ?.let { put("preSharedKey", it) }
            put("endpoint", if (a.host.contains(':')) "[${a.host}]:${a.port}" else "${a.host}:${a.port}")
            put("allowedIPs", JSONArray(allowedIps))
            put("keepAlive", paramIgnoreCase(p, "keepalive")?.toIntOrNull() ?: 25)
        }
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", "wireguard")
            put("settings", JSONObject().apply {
                put("secretKey", a.userInfo ?: "")
                put("address", JSONArray(
                    (paramIgnoreCase(p, "address") ?: "172.16.0.2/32")
                        .split(',').map { it.trim() }.filter { it.isNotEmpty() }
                ))
                put("peers", JSONArray().put(peer))
                paramIgnoreCase(p, "mtu")?.toIntOrNull()?.let { put("mtu", it) }
                paramIgnoreCase(p, "reserved")?.let { r ->
                    put("reserved", JSONArray(r.split(',').mapNotNull { it.trim().toIntOrNull() }))
                }
                // Note: a dns= parameter (from an imported .conf file) is kept in
                // the stored link; Xray's wireguard outbound has no DNS field.
            })
        }
    }

    /** http:// / https:// proxy link -> Xray "http" outbound (TLS for https). */
    private fun httpProxy(link: String): JSONObject {
        val a = parseAuthority(link)
        val p = queryParams(link.substringAfter('?', "").substringBefore('#'))
        val server = JSONObject().apply {
            put("address", a.host)
            put("port", a.port ?: defaultPort(link))
            usersArray(a.userInfo)?.let { put("users", it) }
        }
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", "http")
            put("settings", JSONObject().put("servers", JSONArray().put(server)))
            if (link.startsWith("https://")) {
                put("streamSettings", JSONObject().apply {
                    put("network", "tcp")
                    put("security", "tls")
                    put("tlsSettings", JSONObject().apply {
                        put("serverName", p["sni"]?.takeIf { it.isNotBlank() } ?: a.host)
                        p["fp"]?.takeIf { it.isNotBlank() }?.let { put("fingerprint", it) }
                        p["alpn"]?.takeIf { it.isNotBlank() }
                            ?.let { put("alpn", JSONArray(it.split(','))) }
                        if (p["allowInsecure"] == "1" || p["allowInsecure"] == "true") {
                            put("allowInsecure", true)
                        }
                    })
                })
            }
        }
    }

    /** socks:// / socks5:// link -> Xray "socks" outbound. */
    private fun socksProxy(link: String): JSONObject {
        val a = parseAuthority(link)
        val server = JSONObject().apply {
            put("address", a.host)
            put("port", a.port ?: defaultPort(link))
            usersArray(a.userInfo)?.let { put("users", it) }
        }
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", "socks")
            put("settings", JSONObject().put("servers", JSONArray().put(server)))
        }
    }

    /** "user:pass" userinfo -> Xray users array, or null when no credentials. */
    private fun usersArray(userInfo: String?): JSONArray? {
        if (userInfo.isNullOrEmpty()) return null
        return JSONArray().put(JSONObject().apply {
            put("user", userInfo.substringBefore(':'))
            put("pass", userInfo.substringAfter(':', ""))
        })
    }
}

/**
 * User "direct" routing domains: plain hostnames (routed with Xray's
 * domain: matcher, so subdomains match too) plus explicit domain:/full:/
 * geosite: entries passed through. Input is cleaned of scheme/path/port
 * so pasting a URL works; anything else is dropped, never guessed.
 */
object RoutingDomains {

    const val MAX_DOMAINS = 200
    private val HOSTNAME = Regex(
        """^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$"""
    )

    fun isHostname(value: String): Boolean =
        value.length in 4..253 && HOSTNAME.matches(value.lowercase())

    fun normalize(entries: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (entry in entries) {
            if (out.size >= MAX_DOMAINS) break
            var v = entry.trim().lowercase()
            if (v.isEmpty()) continue
            val prefix = listOf("domain:", "full:", "geosite:")
                .firstOrNull { v.startsWith(it) }
            if (prefix != null) {
                val rest = v.removePrefix(prefix).trim()
                val ok = if (prefix == "geosite:") {
                    rest.matches(Regex("""^[a-z0-9][a-z0-9!@._-]*$"""))
                } else isHostname(rest)
                if (ok) out += prefix + rest
                continue
            }
            v = v.substringAfter("://").substringBefore('/')
                .substringBefore('?').substringBefore('#')
                .substringAfter('@').substringBefore(':')
                .removePrefix("*.").trim('.')
            if (isHostname(v)) out += v
        }
        return out.toList()
    }

    /** Parses the settings-dialog form: one domain per line/comma/space. */
    fun parse(text: String): List<String> =
        normalize(text.split('\n', ',', ';', ' ', '\t'))
}

/**
 * TLS streamSettings overrides from settings. Blank means "keep the
 * config's own value"; allowInsecure only ever turns verification OFF
 * (true) and never forces it on, so configs that ship allowInsecure=1
 * keep working for users who never touch the toggle.
 */
object TlsOverrides {

    val FINGERPRINTS = setOf(
        "chrome", "firefox", "safari", "ios", "android", "edge",
        "360", "qq", "random", "randomized",
    )

    /** Normalized comma list, invalid tokens dropped; "" = no override. */
    fun normalizeAlpn(value: String): String = value.split(',')
        .map { it.trim().lowercase() }
        .filter { it.matches(Regex("""^[a-z0-9][a-z0-9./_-]*$""")) }
        .distinct().take(8).joinToString(",")

    /**
     * Applies the overrides to the primary outbound's streamSettings.
     * security=tls -> tlsSettings (SNI/ALPN/fingerprint/allowInsecure);
     * security=reality -> realitySettings (SNI/fingerprint only: REALITY
     * has no ALPN or allowInsecure field). No TLS security = no-op; TLS
     * is never invented for a plaintext outbound.
     */
    fun apply(
        outbound: JSONObject,
        sniOverride: String,
        alpn: String,
        fingerprint: String,
        allowInsecure: Boolean,
    ) {
        val stream = outbound.optJSONObject("streamSettings") ?: return
        val sni = sniOverride.trim().takeIf { RoutingDomains.isHostname(it) }
        val fp = fingerprint.trim().lowercase().takeIf { it in FINGERPRINTS }
        when (stream.optString("security")) {
            "tls" -> {
                val tls = stream.optJSONObject("tlsSettings")
                    ?: JSONObject().also { stream.put("tlsSettings", it) }
                sni?.let { tls.put("serverName", it) }
                normalizeAlpn(alpn).takeIf { it.isNotBlank() }?.let {
                    tls.put("alpn", JSONArray(it.split(',')))
                }
                fp?.let { tls.put("fingerprint", it) }
                if (allowInsecure) tls.put("allowInsecure", true)
            }
            "reality" -> {
                val reality = stream.optJSONObject("realitySettings") ?: return
                sni?.let { reality.put("serverName", it) }
                fp?.let { reality.put("fingerprint", it) }
            }
        }
    }
}

/**
 * Builds the full Xray JSON config: TUN inbound -> selected outbound, DNS
 * through tunnel. The caller's outbound is never mutated (a normalized copy
 * is embedded), so the same object can be reused for probing afterwards.
 */
object XrayConfig {

    /**
     * True only after geosite.dat/geoip.dat were extracted to filesDir.
     * Routing must never reference geosite:/geoip: when false: core start
     * fails hard on a missing .dat (v16 connect breakage). Fallback rules
     * (domain:ir, domain:local, LAN CIDRs) keep connect working.
     */
    @Volatile var geoDataAvailable: Boolean = false

    /**
     * Latest settings registered by Store.loadSettings/saveSettings.
     * Connect builds whose call sites cannot pass the v16 fields
     * (notification switch-server in the VPN service, quick connect)
     * load settings first, so their builds still apply direct domains,
     * TLS overrides, ad-block DNS and the IPv6-leak block. Explicit
     * build parameters always win over this snapshot.
     */
    @Volatile
    private var registeredSettings: Settings? = null

    fun registerSettings(settings: Settings) {
        registeredSettings = settings.snapshot()
    }

    /**
     * Final gate before any generated/imported config reaches the core:
     * enum-like fields are checked against the values Xray-core actually
     * accepts, invalid entries dropped/normalized instead of failing the
     * whole connect. v18 shipped destOverride=["bittorrent"], which the
     * core rejects with "unknown protocol: bittorrent" at config parse.
     * BitTorrent stays valid only as a routing-rule protocol.
     */
    fun sanitize(root: JSONObject): JSONObject {
        val destOverrideAllowed = mapOf(
            "http" to "http", "tls" to "tls", "https" to "tls", "ssl" to "tls",
            "quic" to "quic", "fakedns" to "fakedns", "fakedns+others" to "fakedns",
        )
        fun cleanStringList(value: Any?, allowed: Map<String, String>): JSONArray? {
            val items = when (value) {
                is JSONArray -> (0 until value.length()).map { value.optString(it) }
                is String -> value.split(',')
                else -> return null
            }
            return JSONArray(items.mapNotNull { allowed[it.trim().lowercase()] }.distinct())
        }
        root.optJSONObject("log")?.let { log ->
            if (log.optString("loglevel").lowercase() !in
                setOf("debug", "info", "warning", "error", "none")
            ) log.put("loglevel", "warning")
        }
        root.optJSONObject("dns")?.let { dns ->
            if (dns.optString("queryStrategy") !in setOf("UseIP", "UseIPv4", "UseIPv6")) {
                dns.put("queryStrategy", "UseIP")
            }
        }
        val inbounds = root.optJSONArray("inbounds")
        if (inbounds != null) for (i in 0 until inbounds.length()) {
            val sniffing = inbounds.optJSONObject(i)?.optJSONObject("sniffing") ?: continue
            cleanStringList(sniffing.opt("destOverride"), destOverrideAllowed)
                ?.let { sniffing.put("destOverride", it) }
        }
        root.optJSONObject("routing")?.let { routing ->
            if (routing.optString("domainStrategy") !in
                setOf("AsIs", "IPIfNonMatch", "IPOnDemand")
            ) routing.put("domainStrategy", "IPIfNonMatch")
            val rules = routing.optJSONArray("rules")
            if (rules != null) for (i in 0 until rules.length()) {
                val rule = rules.optJSONObject(i) ?: continue
                val network = rule.optString("network").lowercase()
                if (network.isNotBlank() && network !in setOf("tcp", "udp", "tcp,udp")) {
                    rule.remove("network")
                }
                cleanStringList(
                    rule.opt("protocol"),
                    listOf("http", "tls", "quic", "bittorrent").associateWith { it },
                )?.let { if (it.length() == 0) rule.remove("protocol") else rule.put("protocol", it) }
            }
        }
        val outbounds = root.optJSONArray("outbounds")
        if (outbounds != null) for (i in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(i) ?: continue
            outbound.optJSONObject("mux")?.let { mux ->
                if (mux.optString("xudpProxyUDP443") !in setOf("reject", "allow", "skip")) {
                    mux.put("xudpProxyUDP443", "reject")
                }
            }
            val stream = outbound.optJSONObject("streamSettings") ?: continue
            when (stream.optString("network").lowercase()) {
                "raw" -> stream.put("network", "tcp")
                "splithttp" -> stream.put("network", "xhttp")
                "tcp", "kcp", "ws", "grpc", "httpupgrade", "xhttp", "h2", "http" -> Unit
                "" -> stream.put("network", "tcp")
                else -> stream.put("network", "tcp")
            }
            if (stream.optString("security").lowercase() !in setOf("none", "tls", "reality")) {
                stream.put("security", "none")
            }
            for (key in listOf("tlsSettings", "realitySettings")) {
                val tls = stream.optJSONObject(key) ?: continue
                val fp = tls.optString("fingerprint").lowercase()
                if (fp.isNotBlank() && fp !in TlsOverrides.FINGERPRINTS) tls.remove("fingerprint")
            }
        }
        return root
    }

    fun build(
        outbound: JSONObject,
        dnsServer: String,
        ipv6: Boolean,
        sniffing: Boolean = true,
        mux: Boolean = false,
        fragment: Boolean = false,
        bypassLan: Boolean = false,
        // Appended parameters (defaults keep existing call sites working):
        mtu: Int = 1500,
        socksPort: Int = 10808,
        socksUser: String? = null,
        socksPass: String? = null,
        dnsServers: List<String> = emptyList(),
        doh: String = "",
        routingMode: String = "",
        bypassDomains: List<String> = emptyList(),
        proxyDomains: List<String> = emptyList(),
        blockDomains: List<String> = emptyList(),
        extraOutbounds: List<JSONObject> = emptyList(),
        onDiagnostic: ((String) -> Unit)? = null,
        // v16 settings; null = take the registered settings snapshot.
        directDomains: List<String>? = null,
        tlsSniOverride: String? = null,
        tlsAlpn: String? = null,
        tlsFingerprint: String? = null,
        tlsAllowInsecure: Boolean? = null,
        adBlock: Boolean? = null,
        preventIpv6Leak: Boolean? = null,
        bypassBittorrent: Boolean? = null,
        blockUdp443: Boolean? = null,
        blockAdsGeosite: Boolean? = null,
        directLan: Boolean? = null,
        bypassIran: Boolean? = null,
        httpProxy: Boolean? = null,
        httpProxyPort: Int? = null,
        autoOptimize: Boolean? = null,
        obfuscation: Boolean? = null,
        muxConcurrency: Int? = null,
        muxXudpConcurrency: Int? = null,
        muxQuicReject: Boolean? = null,
    ): String {
        val reg = registeredSettings
        val effDirectDomains = RoutingDomains.normalize(
            bypassDomains + (directDomains ?: reg?.directDomains ?: emptyList())
        )
        val effPreventIpv6 = preventIpv6Leak ?: reg?.preventIpv6Leak ?: false
        val effAdBlock = adBlock ?: reg?.adBlock ?: false
        // Routing preset defaults match Settings (LAN/Iran/BitTorrent
        // direct) for builds with no registered settings either.
        val effBittorrent = bypassBittorrent ?: reg?.bypassBittorrent ?: true
        val effBlockUdp443 = blockUdp443 ?: reg?.blockUdp443 ?: false
        val effBlockAds = blockAdsGeosite ?: reg?.blockAdsGeosite ?: false
        val effDirectLan = directLan ?: reg?.directLan ?: true
        val effBypassIran = bypassIran ?: reg?.bypassIran ?: true
        val effHttpProxy = httpProxy ?: reg?.httpProxy ?: false
        val effHttpProxyPort = (httpProxyPort ?: reg?.httpProxyPort ?: 10809)
            .coerceIn(1024, 65535)
        val effAutoOptimize = autoOptimize ?: reg?.autoOptimize ?: false
        // Obfuscation and auto-optimize both use the TLS-fragment dialer.
        val effFragment = fragment || (obfuscation ?: reg?.obfuscation ?: false) ||
            effAutoOptimize
        val effSniffing = sniffing || effAutoOptimize
        val primary = ConfigParser.normalizeOutbound(outbound)
        TlsOverrides.apply(
            primary,
            sniOverride = tlsSniOverride ?: reg?.tlsSniOverride ?: "",
            alpn = tlsAlpn ?: reg?.tlsAlpn ?: "",
            fingerprint = tlsFingerprint ?: reg?.tlsFingerprint ?: "",
            allowInsecure = tlsAllowInsecure ?: reg?.tlsAllowInsecure ?: false,
        )
        if (primary.optString("tag").isBlank()) primary.put("tag", "proxy")
        val protocol = primary.optString("protocol")
        // Detailed mux settings merge into the outbound's mux block when
        // mux is on (other existing keys are kept); when off, a config's
        // own mux block is left untouched.
        if (mux && protocol != "wireguard") {
            val muxObj = primary.optJSONObject("mux")
                ?: JSONObject().also { primary.put("mux", it) }
            muxObj.put("enabled", true)
            muxObj.put(
                "concurrency",
                (muxConcurrency ?: reg?.muxConcurrency ?: 8).coerceIn(1, 128),
            )
            muxObj.put(
                "xudpConcurrency",
                (muxXudpConcurrency ?: reg?.muxXudpConcurrency ?: 8).coerceIn(1, 128),
            )
            muxObj.put(
                "xudpProxyUDP443",
                if (muxQuicReject ?: reg?.muxQuicReject ?: true) "reject" else "allow",
            )
        }
        if (effFragment && protocol != "wireguard") {
            val stream = primary.optJSONObject("streamSettings")
                ?: JSONObject().also { primary.put("streamSettings", it) }
            val sockopt = stream.optJSONObject("sockopt")
                ?: JSONObject().also { stream.put("sockopt", it) }
            // Never overwrite an existing chain/fragment dialer.
            if (sockopt.optString("dialerProxy").isBlank()) {
                sockopt.put("dialerProxy", "fragment")
            }
        }
        // Ad/tracker blocking is DNS-based: AdGuard's filtering DoH
        // replaces the configured resolver while the toggle is on. (The
        // VPN service also re-applies Settings.dnsServers(), which does
        // the same, so both layers agree.)
        val servers = if (effAdBlock) {
            listOf(DnsConfig.ADBLOCK_DOH, DnsConfig.ADBLOCK_IP)
        } else {
            DnsConfig.normalizeDnsServers(
                dnsServers.ifEmpty {
                    listOf(doh, dnsServer).filter { it.isNotBlank() }
                }
            ).ifEmpty { listOf("1.1.1.1") }
        }
        val effectiveBypassLan = bypassLan || routingMode == "bypassLan" || effDirectLan
        val outbounds = JSONArray().apply {
            put(primary)
            extraOutbounds.forEach { put(ConfigParser.normalizeOutbound(it)) }
            put(JSONObject().apply { put("tag", "direct"); put("protocol", "freedom") })
            if (effFragment) put(JSONObject().apply {
                put("tag", "fragment"); put("protocol", "freedom")
                put("settings", JSONObject().put("fragment", JSONObject().apply {
                    put("packets", "tlshello"); put("length", "100-200"); put("interval", "10-20")
                }))
                put("streamSettings", JSONObject().put("sockopt",
                    JSONObject().put("tcpNoDelay", true)))
            })
            put(JSONObject().apply { put("tag", "block"); put("protocol", "blackhole") })
            put(JSONObject().apply { put("tag", "dns-out"); put("protocol", "dns") })
        }
        // A dangling chain reference makes the core refuse to start; strip
        // it (and say so) rather than failing the whole connect.
        ConfigParser.stripDanglingReferences(outbounds).forEach { onDiagnostic?.invoke(it) }

        val config = JSONObject().apply {
            put("log", JSONObject().put("loglevel", "warning"))
            put("dns", JSONObject().apply {
                put("servers", JSONArray(servers))
                put(
                    "queryStrategy",
                    if (ipv6 && !effPreventIpv6) "UseIP" else "UseIPv4",
                )
            })
            put("inbounds", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "tun-in")
                    put("protocol", "tun")
                    put("settings", JSONObject().apply {
                        put("name", "pronet0")
                        put("mtu", mtu.coerceIn(576, 9000))
                    })
                    put("sniffing", JSONObject().apply {
                        put("enabled", effSniffing)
                        // destOverride only accepts http/tls/quic/fakedns.
                        // BitTorrent is sniffed separately and matched by
                        // the routing protocol rule below; putting it here
                        // makes the core refuse the whole config (v18).
                        put("destOverride", JSONArray(listOf("http", "tls", "quic")))
                    })
                })
                put(JSONObject().apply {
                    put("tag", "socks-in")
                    put("listen", "127.0.0.1")
                    put("port", socksPort)
                    put("protocol", "socks")
                    put("settings", JSONObject().apply {
                        put("udp", true)
                        if (!socksUser.isNullOrBlank()) {
                            put("auth", "password")
                            put("accounts", JSONArray().put(JSONObject().apply {
                                put("user", socksUser)
                                put("pass", socksPass ?: "")
                            }))
                        } else {
                            put("auth", "noauth")
                        }
                    })
                })
                if (effHttpProxy) {
                    // Local HTTP proxy for apps that take a proxy address;
                    // loopback only, runs while the tunnel is connected.
                    put(JSONObject().apply {
                        put("tag", "http-in")
                        put("listen", "127.0.0.1")
                        put("port", effHttpProxyPort)
                        put("protocol", "http")
                        put("settings", JSONObject().put("allowTransparent", false))
                    })
                }
            })
            put("outbounds", outbounds)
            put("routing", JSONObject().apply {
                put("domainStrategy", "IPIfNonMatch")
                put("rules", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "field"); put("port", 53)
                        put("network", "udp"); put("outboundTag", "dns-out")
                    })
                    put(JSONObject().apply {
                        put("type", "field"); put("port", 53)
                        put("network", "tcp"); put("outboundTag", "dns-out")
                    })
                    if (effPreventIpv6) {
                        // IPv6 leak guard: the TUN may still capture IPv6
                        // (dual-stack builder), but no IPv6 packet leaves
                        // through any outbound, direct included. Apps
                        // fall back to IPv4; DNS above is IPv4-only too.
                        put(JSONObject().apply {
                            put("type", "field")
                            put("ip", JSONArray(listOf("::/0")))
                            put("outboundTag", "block")
                        })
                    }
                    if (effBlockAds && geoDataAvailable) {
                        // geosite.dat in the bundled core has category-ads.
                        put(JSONObject().apply {
                            put("type", "field")
                            put("domain", JSONArray(listOf("geosite:category-ads")))
                            put("outboundTag", "block")
                        })
                    }
                    if (effBlockUdp443) {
                        put(JSONObject().apply {
                            put("type", "field"); put("port", 443)
                            put("network", "udp"); put("outboundTag", "block")
                        })
                    }
                    if (effBittorrent) {
                        put(JSONObject().apply {
                            put("type", "field")
                            put("protocol", JSONArray(listOf("bittorrent")))
                            put("outboundTag", "direct")
                        })
                    }
                    fun domainRule(domains: List<String>, tag: String) {
                        val cleaned = domains.map { it.trim() }.filter { it.isNotEmpty() }
                            .filter { geoDataAvailable || !(it.startsWith("geosite:") || it.startsWith("geoip:")) }
                        if (cleaned.isEmpty()) return
                        put(JSONObject().apply {
                            put("type", "field")
                            put("domain", JSONArray(cleaned.map {
                                if (it.contains(':')) it else "domain:$it"
                            }))
                            put("outboundTag", tag)
                        })
                    }
                    domainRule(blockDomains, "block")
                    domainRule(proxyDomains, "proxy")
                    // "My direct domains" + caller bypass list -> freedom.
                    domainRule(effDirectDomains, "direct")
                    if (effBypassIran) {
                        // category-ir is in the bundled geosite.dat;
                        // domain:ir covers .ir hosts it may miss. geoip:ir
                        // is deliberately not used (unverified in assets;
                        // a missing geoip code would fail core start).
                        domainRule(
                            if (geoDataAvailable) listOf("geosite:category-ir", "domain:ir") else listOf("domain:ir"), "direct",
                        )
                    }
                    if (effDirectLan) {
                        domainRule(
                            if (geoDataAvailable) listOf("geosite:private", "domain:local") else listOf("domain:local"), "direct",
                        )
                    }
                    put(JSONObject().apply {
                        put("type", "field")
                        put("ip", JSONArray(listOf(
                            "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16",
                            "127.0.0.0/8", "169.254.0.0/16", "::1/128", "fc00::/7", "fe80::/10",
                        )))
                        put("outboundTag", if (effectiveBypassLan) "direct" else "proxy")
                    })
                })
            })
        }
        return sanitize(config).toString()
    }

    /**
     * Builds a config directly from a stored link, preserving chained
     * outbounds and per-config DNS/MTU carried by the link. This is the
     * path the UI should use; [build] with a lone outbound cannot see the
     * chain. Returns null when the link is invalid.
     */
    fun buildForLink(
        link: String,
        dnsServer: String,
        ipv6: Boolean,
        sniffing: Boolean = true,
        mux: Boolean = false,
        fragment: Boolean = false,
        bypassLan: Boolean = false,
        mtu: Int = 1500,
        socksPort: Int = 10808,
        socksUser: String? = null,
        socksPass: String? = null,
        dnsServers: List<String> = emptyList(),
        doh: String = "",
        routingMode: String = "",
        bypassDomains: List<String> = emptyList(),
        proxyDomains: List<String> = emptyList(),
        blockDomains: List<String> = emptyList(),
        onDiagnostic: ((String) -> Unit)? = null,
        // v16 settings; null = registered settings snapshot (see build).
        directDomains: List<String>? = null,
        tlsSniOverride: String? = null,
        tlsAlpn: String? = null,
        tlsFingerprint: String? = null,
        tlsAllowInsecure: Boolean? = null,
        adBlock: Boolean? = null,
        preventIpv6Leak: Boolean? = null,
        bypassBittorrent: Boolean? = null,
        blockUdp443: Boolean? = null,
        blockAdsGeosite: Boolean? = null,
        directLan: Boolean? = null,
        bypassIran: Boolean? = null,
        httpProxy: Boolean? = null,
        httpProxyPort: Int? = null,
        autoOptimize: Boolean? = null,
        obfuscation: Boolean? = null,
        muxConcurrency: Int? = null,
        muxXudpConcurrency: Int? = null,
        muxQuicReject: Boolean? = null,
    ): String? {
        val chain = ConfigParser.toOutboundChain(link)
        val primary = chain.firstOrNull() ?: return null
        val perConfigDns = ConfigParser.dnsOf(link)
        return build(
            outbound = primary,
            dnsServer = dnsServer,
            ipv6 = ipv6,
            sniffing = sniffing,
            mux = mux,
            fragment = fragment,
            bypassLan = bypassLan,
            mtu = ConfigParser.mtuOf(link) ?: mtu,
            socksPort = socksPort,
            socksUser = socksUser,
            socksPass = socksPass,
            dnsServers = dnsServers.ifEmpty { perConfigDns },
            doh = doh,
            routingMode = routingMode,
            bypassDomains = bypassDomains,
            proxyDomains = proxyDomains,
            blockDomains = blockDomains,
            extraOutbounds = chain.drop(1),
            onDiagnostic = onDiagnostic,
            directDomains = directDomains,
            tlsSniOverride = tlsSniOverride,
            tlsAlpn = tlsAlpn,
            tlsFingerprint = tlsFingerprint,
            tlsAllowInsecure = tlsAllowInsecure,
            adBlock = adBlock,
            preventIpv6Leak = preventIpv6Leak,
            bypassBittorrent = bypassBittorrent,
            blockUdp443 = blockUdp443,
            blockAdsGeosite = blockAdsGeosite,
            directLan = directLan,
            bypassIran = bypassIran,
            httpProxy = httpProxy,
            httpProxyPort = httpProxyPort,
            autoOptimize = autoOptimize,
            obfuscation = obfuscation,
            muxConcurrency = muxConcurrency,
            muxXudpConcurrency = muxXudpConcurrency,
            muxQuicReject = muxQuicReject,
        )
    }

    /**
     * Minimal config used only to measure one outbound's delay.
     *
     * Deliberately differs from the tunnel config: mux and sendThrough are
     * removed (mux over an HTTP proxy outbound and a desktop sendThrough
     * address both make the probe fail while the tunnel itself works —
     * and a failed probe must not be read as a dead server), dangling
     * chain references are stripped, and DNS servers are present so a
     * domain-addressed server resolves the same way it does in the tunnel.
     */
    fun probeConfig(
        outbound: JSONObject,
        dnsServers: List<String> = listOf("1.1.1.1", "8.8.8.8"),
    ): String {
        val copy = ConfigParser.normalizeOutbound(outbound)
        if (copy.optString("tag").isBlank()) copy.put("tag", "proxy")
        copy.remove("mux")
        copy.remove("sendThrough")
        val outbounds = JSONArray().put(copy)
        ConfigParser.stripDanglingReferences(outbounds)
        return JSONObject().apply {
            put("log", JSONObject().put("loglevel", "warning"))
            put("dns", JSONObject().apply {
                put("servers", JSONArray(DnsConfig.normalizeDnsServers(dnsServers)
                    .ifEmpty { listOf("1.1.1.1") }))
                put("queryStrategy", "UseIP")
            })
            put("inbounds", JSONArray())
            put("outbounds", outbounds)
            put("routing", JSONObject().apply {
                put("domainStrategy", "AsIs")
                put("rules", JSONArray())
            })
        }.toString()
    }
}

/**
 * DNS server validation, DoH parsing and leak evaluation. Pure functions so
 * settings UI, the VPN service and unit tests share one definition.
 *
 * A DNS server entry is one of: an IPv4/IPv6 literal, a hostname (Xray
 * resolves it), "localhost", or a DoH URL (https://host[:port]/path).
 */
object DnsConfig {

    /** AdGuard filtering DNS used by the ad/tracker-blocking toggle. */
    const val ADBLOCK_DOH = "https://dns.adguard-dns.com/dns-query"
    const val ADBLOCK_IP = "94.140.14.14"

    data class DohEndpoint(val host: String, val port: Int, val path: String)

    enum class LeakVerdict { NO_LEAK, LEAK, UNKNOWN }

    private val IPV4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
    private val HOSTNAME = Regex(
        """^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)+$"""
    )

    fun isIpv4(value: String): Boolean {
        val m = IPV4.matchEntire(value.trim()) ?: return false
        return m.groupValues.drop(1).all { it.toIntOrNull() in 0..255 }
    }

    fun isIpv6(value: String): Boolean {
        val v = value.trim().removeSurrounding("[", "]")
        if (!v.contains(':')) return false
        // Loose structural check; the core/Android do the strict parse.
        return v.all { it in "0123456789abcdefABCDEF:." } &&
            v.count { it == ':' } in 2..7 &&
            !v.contains(":::")
    }

    fun isIpAddress(value: String): Boolean = isIpv4(value) || isIpv6(value)

    fun isDohUrl(value: String): Boolean =
        value.trim().startsWith("https://", ignoreCase = true)

    /** Parses https://host[:port]/path; null when not a usable DoH URL. */
    fun parseDoh(value: String): DohEndpoint? {
        val v = value.trim()
        if (!isDohUrl(v)) return null
        val rest = v.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?')
        val path = "/" + rest.substringAfter('/', "").substringBefore('?')
        val (host, port) = ConfigParser.splitHostPort(authority)
        if (host.isBlank()) return null
        if (!isIpAddress(host) && !HOSTNAME.matches(host)) return null
        val effectivePort = port ?: 443
        if (effectivePort !in 1..65535) return null
        return DohEndpoint(host, effectivePort, path.ifBlank { "/dns-query" })
    }

    /** Null when [value] is a usable DNS server entry, else the reason. */
    fun validateDnsServer(value: String): String? {
        val v = value.trim()
        return when {
            v.isEmpty() -> "DNS server is empty"
            isIpAddress(v) || v == "localhost" -> null
            isDohUrl(v) -> if (parseDoh(v) != null) null else "Invalid DoH URL"
            v.startsWith("http://", ignoreCase = true) ->
                "DoH must use https:// (plain http DNS leaks queries)"
            // Dotted all-numeric values are IPs, not hostnames: 999.1.1.1
            // must not slip through the hostname check.
            v.all { it.isDigit() || it == '.' } -> "Invalid IP address"
            HOSTNAME.matches(v) -> null
            else -> "Invalid DNS server: expected an IP, hostname or https DoH URL"
        }
    }

    /**
     * Splits comma/space separated entries, drops invalid ones and
     * duplicates, preserves order. Empty result means "use the default".
     */
    fun normalizeDnsServers(entries: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (entry in entries) {
            for (part in entry.split(',', ' ', ';')) {
                val v = part.trim()
                if (v.isNotEmpty() && validateDnsServer(v) == null) out += v
            }
        }
        return out.toList()
    }

    /**
     * The IP to hand Android's VpnService.Builder.addDnsServer (which only
     * accepts IP literals): the first IP entry, the DoH host when it is an
     * IP, otherwise a public fallback. The tunnel's own DNS (Xray dns
     * section) still uses the full configured list incl. DoH.
     */
    fun builderDnsServer(entries: List<String>): String {
        for (entry in normalizeDnsServers(entries)) {
            if (isIpAddress(entry)) return entry.removeSurrounding("[", "]")
            parseDoh(entry)?.host?.takeIf { isIpAddress(it) }?.let { return it }
        }
        return "1.1.1.1"
    }

    /** RFC 8484 JSON-API style query URL for a DoH endpoint. */
    fun dohQueryUrl(dohUrl: String, name: String, type: String = "A"): String? {
        val endpoint = parseDoh(dohUrl) ?: return null
        val host = if (endpoint.host.contains(':')) "[${endpoint.host}]" else endpoint.host
        val portPart = if (endpoint.port == 443) "" else ":${endpoint.port}"
        return "https://$host$portPart${endpoint.path}" +
            "?name=${ConfigParser.urlEncode(name)}&type=${ConfigParser.urlEncode(type)}"
    }

    /**
     * Judges resolver IPs observed by a leak test against the DNS servers
     * the tunnel is configured to use. Any observed resolver outside the
     * expected set (and not a known anycast sibling the caller passed in
     * [alsoAcceptable]) is a leak. No observations = UNKNOWN, never a pass.
     */
    fun evaluateLeak(
        observedResolvers: List<String>,
        expectedDns: List<String>,
        alsoAcceptable: Set<String> = emptySet(),
    ): LeakVerdict {
        val observed = observedResolvers.map { it.trim() }.filter { it.isNotEmpty() }
        if (observed.isEmpty()) return LeakVerdict.UNKNOWN
        val expected = normalizeDnsServers(expectedDns)
            .mapNotNull { entry ->
                when {
                    isIpAddress(entry) -> entry.removeSurrounding("[", "]")
                    else -> parseDoh(entry)?.host
                }
            }
            .toSet() + alsoAcceptable
        if (expected.isEmpty()) return LeakVerdict.UNKNOWN
        return if (observed.all { it in expected }) LeakVerdict.NO_LEAK
        else LeakVerdict.LEAK
    }
}
