package com.pronet.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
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
        return runCatching { validateInner(t) }
            .getOrElse { "Could not parse link: ${it.message ?: it.javaClass.simpleName}" }
    }

    private fun validateInner(t: String): String? = when {
        t.startsWith(RAW_PREFIX) -> {
            val obj = runCatching { JSONObject(t.removePrefix(RAW_PREFIX).trim()) }.getOrNull()
                ?: return "Invalid JSON after $RAW_PREFIX"
            val outbound = extractPrimaryOutbound(obj)
                ?: return "JSON has no proxy outbound (expected a full Xray config or a custom outbound)"
            validateOutbound(outbound)
        }
        t.startsWith("vmess://") -> {
            val o = runCatching { vmessJson(t) }.getOrNull()
                ?: return "Invalid VMess payload (not base64 JSON)"
            checkHostPort(o.optString("add"), o.optInt("port", -1))
                ?: if (!UUID_RE.matches(o.optString("id"))) "Invalid VMess UUID" else null
        }
        t.startsWith("ss://") -> {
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
                    else -> null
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

    /** Validates an already-built/extracted outbound object. Null means valid. */
    internal fun validateOutbound(o: JSONObject): String? {
        val protocol = o.optString("protocol").lowercase()
        if (protocol.isBlank()) return "Outbound protocol is missing"
        if (protocol in NON_PROXY_PROTOCOLS) return "Outbound protocol '$protocol' is not a proxy"
        val settings = o.optJSONObject("settings") ?: JSONObject()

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
            else -> {
                // Custom/unknown protocol: check host/port only when the shape is known.
                val vnext = settings.optJSONArray("vnext")?.optJSONObject(0)
                val server = settings.optJSONArray("servers")?.optJSONObject(0)
                when {
                    vnext != null -> checkHostPort(
                        vnext.optString("address"), vnext.optInt("port", -1).takeIf { it != -1 })
                    server != null -> checkHostPort(
                        server.optString("address"), server.optInt("port", -1).takeIf { it != -1 })
                    else -> null
                }
            }
        }
        if (baseError != null) return baseError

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

    /** Returns the Xray outbound object, or null if the link is invalid. */
    fun toOutbound(link: String): JSONObject? {
        val t = link.trim()
        if (validate(t) != null) return null
        return runCatching {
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
        }.getOrNull()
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
     * (settings, streamSettings incl. TLS, mux, ...) is preserved.
     */
    internal fun extractPrimaryOutbound(obj: JSONObject): JSONObject? {
        val outbounds = obj.optJSONArray("outbounds")
        val chosen: JSONObject? = if (outbounds != null) {
            var found: JSONObject? = null
            for (i in 0 until outbounds.length()) {
                val candidate = outbounds.optJSONObject(i) ?: continue
                if (candidate.optString("protocol").lowercase() !in NON_PROXY_PROTOCOLS) {
                    found = candidate
                    break
                }
            }
            found
        } else if (obj.optString("protocol").isNotBlank()) {
            obj
        } else {
            null
        }
        return chosen?.let { JSONObject(it.toString()).put("tag", "proxy") }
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

    private fun decode(s: String): String =
        runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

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

/** Builds the full Xray JSON config: TUN inbound -> selected outbound, DNS through tunnel. */
object XrayConfig {
    fun build(
        outbound: JSONObject,
        dnsServer: String,
        ipv6: Boolean,
        sniffing: Boolean = true,
        mux: Boolean = false,
        fragment: Boolean = false,
        bypassLan: Boolean = false,
    ): String {
        if (mux && outbound.optString("protocol") != "wireguard") {
            outbound.put("mux", JSONObject().put("enabled", true).put("concurrency", 8))
        }
        if (fragment && outbound.optString("protocol") != "wireguard") {
            val stream = outbound.optJSONObject("streamSettings") ?: JSONObject()
            val sockopt = stream.optJSONObject("sockopt") ?: JSONObject()
            sockopt.put("dialerProxy", "fragment")
            stream.put("sockopt", sockopt)
            outbound.put("streamSettings", stream)
        }
        val dns = dnsServer.ifBlank { "1.1.1.1" }
        val config = JSONObject().apply {
            put("log", JSONObject().put("loglevel", "warning"))
            put("dns", JSONObject().apply {
                put("servers", JSONArray().put(dns))
                put("queryStrategy", if (ipv6) "UseIP" else "UseIPv4")
            })
            put("inbounds", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "tun-in")
                    put("protocol", "tun")
                    put("settings", JSONObject().apply {
                        put("name", "pronet0")
                        put("mtu", 1500)
                    })
                    put("sniffing", JSONObject().apply {
                        put("enabled", sniffing)
                        put("destOverride", JSONArray(listOf("http", "tls", "quic")))
                    })
                })
                put(JSONObject().apply {
                    put("tag", "socks-in")
                    put("listen", "127.0.0.1")
                    put("port", 10808)
                    put("protocol", "socks")
                    put("settings", JSONObject().put("udp", true))
                })
            })
            put("outbounds", JSONArray().apply {
                put(outbound)
                put(JSONObject().apply { put("tag", "direct"); put("protocol", "freedom") })
                if (fragment) put(JSONObject().apply {
                    put("tag", "fragment"); put("protocol", "freedom")
                    put("settings", JSONObject().put("fragment", JSONObject().apply {
                        put("packets", "tlshello"); put("length", "100-200"); put("interval", "10-20")
                    }))
                    put("streamSettings", JSONObject().put("sockopt",
                        JSONObject().put("tcpNoDelay", true)))
                })
                put(JSONObject().apply { put("tag", "block"); put("protocol", "blackhole") })
                put(JSONObject().apply { put("tag", "dns-out"); put("protocol", "dns") })
            })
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
                    put(JSONObject().apply {
                        put("type", "field")
                        put("ip", JSONArray(listOf(
                            "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16",
                            "127.0.0.0/8", "169.254.0.0/16", "::1/128", "fc00::/7", "fe80::/10",
                        )))
                        put("outboundTag", if (bypassLan) "direct" else "proxy")
                    })
                })
            })
        }
        return config.toString()
    }

    /** Minimal config used only to measure one outbound's delay. */
    fun probeConfig(outbound: JSONObject): String = JSONObject().apply {
        put("log", JSONObject().put("loglevel", "none"))
        put("inbounds", JSONArray())
        put("outbounds", JSONArray().put(outbound))
    }.toString()
}
