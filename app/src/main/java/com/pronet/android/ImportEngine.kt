package com.pronet.android

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/** One importable config found in user input. [link] is the stored form. */
data class ImportCandidate(
    val name: String,
    val link: String,
    val protocol: String,
    val host: String,
)

/**
 * Result of [ImportEngine.parse]. [format] names what the input was detected
 * as ("JSON array", "WireGuard file", "Base64 subscription", ...).
 * [invalid] counts entries that were recognized but rejected, [duplicates]
 * counts entries already present (in the input or in existingLinks), and
 * [errors] explains each rejection without echoing credentials.
 */
data class ImportReport(
    val format: String,
    val candidates: List<ImportCandidate>,
    val invalid: Int,
    val duplicates: Int,
    val errors: List<String>,
    /** Named entries skipped because the core cannot run them
     *  (e.g. "hysteria2 (config 'Tokyo')"), a subset of [invalid]. */
    val unsupported: List<String> = emptyList(),
)

/**
 * Universal import: turns whatever the user pasted (or a subscription body
 * contained) into validated, deduplicated candidates.
 *
 * Detection order: JSON array/object (full Xray configs, a single full
 * config, custom outbounds, an array of outbounds), WireGuard .conf file,
 * plain share-link lines / a single link, and only then Base64 — and Base64
 * only when the whole input is base64-looking AND the decoded text actually
 * contains known links or JSON, so plain text is never mangled.
 *
 * JSON configs/outbounds are stored as "xray-json:" + the JSON object string;
 * remarks (including country names) are preserved verbatim as the name.
 */
object ImportEngine {

    private const val MAX_ERRORS = 50
    private const val MAX_INPUT_CHARS = 5_000_000
    private const val MAX_BASE64_DEPTH = 2
    private const val MAX_JSON_DEPTH = 64
    private const val MAX_CONFIGS = 2000
    // Section limits, checked BEFORE decoding/validating each section so
    // a hostile subscription or backup cannot force unbounded work:
    // one stored link, one JSON array, one line list.
    private const val MAX_LINK_CHARS = 262_144
    private const val MAX_JSON_ELEMENTS = 10_000
    private const val MAX_LINES = 10_000

    /**
     * Delay before retrying a failed subscription fetch: exponential
     * backoff (base doubling per attempt, capped at [maxMs]) with equal
     * jitter — half the capped delay is fixed, half is random — so many
     * clients failing together do not retry in lockstep, and a retry
     * never fires immediately. [attempt] is the consecutive-failure
     * count starting at 0. [randomFraction] is injectable for tests.
     */
    fun subscriptionRetryDelayMs(
        attempt: Int,
        baseMs: Long = 30_000L,
        maxMs: Long = 6L * 3_600_000L,
        randomFraction: Double = Random.nextDouble(),
    ): Long {
        val base = baseMs.coerceIn(1_000L, maxMs.coerceAtLeast(1_000L))
        val cap = maxMs.coerceAtLeast(base)
        val shift = attempt.coerceIn(0, 20)
        // Overflow-safe doubling up to the cap.
        var exponential = base
        repeat(shift) {
            exponential = if (exponential >= cap / 2) cap else exponential * 2
        }
        exponential = minOf(exponential, cap)
        val fraction = randomFraction.coerceIn(0.0, 1.0)
        return exponential / 2 + (exponential / 2 * fraction).toLong()
    }

    /** Absolute retry time for [subscriptionRetryDelayMs]. */
    fun subscriptionRetryAtMs(
        nowMs: Long,
        attempt: Int,
        baseMs: Long = 30_000L,
        maxMs: Long = 6L * 3_600_000L,
        randomFraction: Double = Random.nextDouble(),
    ): Long = nowMs + subscriptionRetryDelayMs(attempt, baseMs, maxMs, randomFraction)

    fun parse(input: String, existingLinks: Set<String> = emptySet()): ImportReport {
        val collector = Collector(existingLinks)
        if (input.length > MAX_INPUT_CHARS) {
            collector.reject("Input is too large (${input.length} chars, max $MAX_INPUT_CHARS)")
            return ImportReport("unknown", emptyList(), collector.invalid, 0,
                collector.errors.toList())
        }
        val format = parseInto(input, collector, depth = 0)
        return ImportReport(
            format = format,
            candidates = collector.candidates.toList(),
            invalid = collector.invalid,
            duplicates = collector.duplicates,
            errors = collector.errors.toList(),
            unsupported = collector.unsupported.toList(),
        )
    }

    /**
     * True when pasted text is a subscription URL rather than a config:
     * a single http(s) URL with a path or query (a bare host is more
     * likely an HTTP proxy link). Share-link schemes never match.
     */
    fun looksLikeSubscriptionUrl(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.contains('\n') || t.contains(' ')) return false
        if (ConfigParser.isSupportedLink(t) &&
            !t.startsWith("http://") && !t.startsWith("https://")
        ) {
            return false
        }
        val url = runCatching { java.net.URL(t) }.getOrNull() ?: return false
        if (url.protocol != "http" && url.protocol != "https") return false
        if (url.host.isNullOrBlank()) return false
        // userinfo + explicit port + no path/query reads as an HTTP proxy.
        val hasPath = url.path.isNotBlank() && url.path != "/"
        return hasPath || url.query != null
    }

    /** Parsed `subscription-userinfo` response header. -1/0 = not reported. */
    data class SubscriptionUserInfo(
        val uploadBytes: Long = -1L,
        val downloadBytes: Long = -1L,
        val totalBytes: Long = -1L,
        val expiresAtMillis: Long = 0L,
    ) {
        val usedBytes: Long
            get() = if (uploadBytes < 0 && downloadBytes < 0) -1L
            else maxOf(uploadBytes, 0L) + maxOf(downloadBytes, 0L)
    }

    fun parseSubscriptionUserInfo(header: String?): SubscriptionUserInfo {
        if (header.isNullOrBlank()) return SubscriptionUserInfo()
        var up = -1L; var down = -1L; var total = -1L; var expire = 0L
        header.split(';').forEach { part ->
            val kv = part.trim().split('=', limit = 2)
            if (kv.size != 2) return@forEach
            val value = kv[1].trim().toLongOrNull() ?: return@forEach
            when (kv[0].trim().lowercase()) {
                "upload" -> up = value
                "download" -> down = value
                "total" -> total = value
                // Providers send epoch seconds; tolerate millis.
                "expire" -> expire = if (value in 1..9_999_999_999L) value * 1000 else value
            }
        }
        return SubscriptionUserInfo(up, down, total, expire)
    }

    private class Collector(existingLinks: Set<String>) {
        val candidates = mutableListOf<ImportCandidate>()
        val errors = mutableListOf<String>()
        val unsupported = mutableListOf<String>()
        var invalid = 0
        var duplicates = 0
        private val seen = existingLinks.map { it.trim() }.toMutableSet()
        // Same outbound under a different name/order is still a duplicate.
        private val seenIdentities = existingLinks
            .map { ConfigParser.identityKey(it) }.toMutableSet()

        fun add(link: String, nameHint: String? = null, context: String? = null) {
            if (candidates.size >= MAX_CONFIGS) {
                invalid++
                addError("Config limit reached (max $MAX_CONFIGS per import)")
                return
            }
            val t = link.trim()
            if (t.length > MAX_LINK_CHARS) {
                invalid++
                addError("Config is too large (${t.length} chars, max $MAX_LINK_CHARS)")
                return
            }
            if (t in seen) {
                duplicates++
                return
            }
            val error = ConfigParser.validate(t)
            if (error != null) {
                invalid++
                if (error.startsWith("Unsupported") || "is not supported" in error) {
                    unsupported += (if (context != null) "$context: $error" else error)
                }
                addError(if (context != null) "$context: $error" else error)
                return
            }
            val identity = ConfigParser.identityKey(t)
            if (identity in seenIdentities) {
                duplicates++
                return
            }
            seen += t
            seenIdentities += identity
            val host = ConfigParser.hostOf(t)
            val protocol = ConfigParser.protocolOf(t)
            val name = nameHint?.takeIf { it.isNotBlank() }
                ?: ConfigParser.nameOf(t, host.ifBlank { protocol })
            candidates += ImportCandidate(
                name = ConfigParser.sanitizeName(name).ifBlank { protocol },
                link = t, protocol = protocol, host = host,
            )
        }

        fun reject(reason: String, context: String? = null) {
            invalid++
            addError(if (context != null) "$context: $reason" else reason)
        }

        /** Rejection for a protocol/feature the core cannot run, named. */
        fun rejectUnsupported(what: String, name: String?, context: String? = null) {
            invalid++
            val label = if (name.isNullOrBlank()) what else "$what (config '$name')"
            unsupported += label
            addError(if (context != null) "$context: Unsupported $label"
            else "Unsupported $label")
        }

        private fun addError(message: String) {
            if (errors.size < MAX_ERRORS) errors += message
        }
    }

    private fun parseInto(input: String, c: Collector, depth: Int): String {
        val text = input.trim()
        if (text.isEmpty()) {
            c.reject("Input is empty")
            return "empty"
        }

        // 1. JSON array / object (possibly pretty-printed over many lines).
        if ((text.startsWith("{") || text.startsWith("[")) &&
            jsonDepth(text) > MAX_JSON_DEPTH
        ) {
            c.reject("JSON is nested too deeply (max $MAX_JSON_DEPTH levels)")
            return "JSON"
        }
        if (text.startsWith("{") || text.startsWith("[")) {
            val parsed = runCatching {
                if (text.startsWith("[")) JSONArray(text) else JSONObject(text)
            }.getOrNull()
            if (parsed != null) return processJson(parsed, c)
            // Not valid JSON as a whole: fall through, it may be JSON lines.
            val lines = nonBlankLines(text)
            if (lines.size <= 1) {
                c.reject("Invalid JSON")
                return "JSON"
            }
        }

        // 1b. Clash YAML (proxies: list).
        if (isClashYaml(text)) {
            processClashYaml(text, c)
            return "Clash YAML"
        }

        // 2. WireGuard .conf file.
        if (text.contains("[Interface]", ignoreCase = true)) {
            processWireGuardFile(text, c)
            return "WireGuard file"
        }

        // 3. Plain share-link lines / single link, when any line is recognized.
        val lines = nonBlankLines(text)
        val recognized = lines.any { isRecognizedLine(it) }
        if (recognized) {
            if (lines.size > MAX_LINES) {
                c.reject("Too many lines (${lines.size}, max $MAX_LINES); " +
                    "only the first $MAX_LINES were read")
            }
            lines.take(MAX_LINES).forEachIndexed { index, line ->
                processLine(line, c, "Line ${index + 1}")
            }
            return if (lines.size == 1) "single link" else "share links"
        }

        // 4. Base64, only if the whole input is base64-looking and the decoded
        //    text contains known links/JSON. Never decode blindly.
        if (depth < MAX_BASE64_DEPTH) {
            val decoded = tryDecodeSubscription(text)
            if (decoded != null) {
                parseInto(decoded, c, depth + 1)
                return "Base64 subscription"
            }
        }

        // 5. Unknown.
        c.invalid += maxOf(lines.size, 1)
        c.errors += "Unrecognized input: expected share links (vless/vmess/trojan/ss/" +
            "wireguard/http/https/socks), a JSON Xray config or outbound, a Clash " +
            "YAML proxies list, a WireGuard .conf file, or a Base64 subscription"
        return "unknown"
    }

    /** Bracket nesting depth, ignoring brackets inside strings. */
    private fun jsonDepth(text: String): Int {
        var depth = 0; var max = 0; var inString = false; var escaped = false
        for (ch in text) {
            when {
                escaped -> escaped = false
                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                !inString && (ch == '{' || ch == '[') -> { depth++; if (depth > max) max = depth }
                !inString && (ch == '}' || ch == ']') -> depth--
            }
            if (max > MAX_JSON_DEPTH) return max
        }
        return max
    }

    private fun nonBlankLines(text: String): List<String> =
        text.lines().map { it.trim().trim('"') }.filter { it.isNotEmpty() }

    private fun isRecognizedLine(line: String): Boolean =
        ConfigParser.isSupportedLink(line) || line.startsWith("{") || line.startsWith("[")

    private fun processLine(line: String, c: Collector, context: String) {
        when {
            ConfigParser.isSupportedLink(line) -> c.add(line, context = context)
            line.startsWith("{") || line.startsWith("[") -> {
                val parsed = runCatching {
                    if (line.startsWith("[")) JSONArray(line) else JSONObject(line)
                }.getOrNull()
                if (parsed != null) processJson(parsed, c, context)
                else c.reject("Invalid JSON", context)
            }
            else -> c.reject("Unrecognized format", context)
        }
    }

    // ------------------------------------------------------------------ JSON

    private fun processJson(parsed: Any, c: Collector, context: String? = null): String =
        when (parsed) {
            is JSONArray -> {
                if (parsed.length() == 0) c.reject("JSON array is empty", context)
                if (parsed.length() > MAX_JSON_ELEMENTS) {
                    c.reject(
                        "JSON array too large (${parsed.length()} entries, " +
                            "max $MAX_JSON_ELEMENTS); excess entries ignored",
                        context,
                    )
                }
                for (i in 0 until minOf(parsed.length(), MAX_JSON_ELEMENTS)) {
                    processJsonElement(parsed.opt(i), c, context ?: "Config ${i + 1}")
                }
                "JSON array"
            }
            is JSONObject -> processJsonObject(parsed, c, context)
            else -> {
                c.reject("Unsupported JSON value", context)
                "JSON"
            }
        }

    private fun processJsonElement(element: Any?, c: Collector, context: String) {
        when (element) {
            is JSONObject -> processJsonObject(element, c, context)
            is JSONArray -> processJson(element, c, context)
            is String -> processLine(element.trim(), c, context)
            else -> c.reject("Unsupported entry (expected a config object or a link)", context)
        }
    }

    private fun processJsonObject(obj: JSONObject, c: Collector, context: String?): String {
        val remarks = ConfigParser.remarksOf(obj)
        return when {
            // Full Xray config: primary outbound is extracted at use time.
            obj.optJSONArray("outbounds") != null -> {
                c.add(ConfigParser.RAW_PREFIX + obj.toString(), nameHint = remarks, context = context)
                "JSON config"
            }
            // Custom outbound object.
            obj.optString("protocol").isNotBlank() -> {
                c.add(ConfigParser.RAW_PREFIX + obj.toString(), nameHint = remarks, context = context)
                "JSON outbound"
            }
            // Bare VMess payload object ({add, id, port, ps, ...}).
            obj.optString("add").isNotBlank() && obj.optString("id").isNotBlank() -> {
                c.add("vmess://" + ConfigParser.b64Encode(obj.toString()),
                    nameHint = remarks, context = context)
                "JSON config"
            }
            // sing-box style typed outbound: named, not silently dropped.
            obj.optString("type").isNotBlank() -> {
                c.rejectUnsupported(
                    "sing-box outbound type '${obj.optString("type")}'",
                    remarks, context,
                )
                "JSON"
            }
            // Wrapper object holding a list of configs.
            else -> {
                val wrapperKey = listOf("configs", "servers", "data", "items")
                    .firstOrNull { obj.optJSONArray(it) != null }
                if (wrapperKey != null) {
                    processJson(obj.optJSONArray(wrapperKey)!!, c, context)
                    "JSON array"
                } else {
                    c.reject(
                        "JSON object is neither a full Xray config (no outbounds) " +
                            "nor a custom outbound (no protocol)",
                        context,
                    )
                    "JSON"
                }
            }
        }
    }

    // ------------------------------------------------------------- WireGuard

    private fun processWireGuardFile(text: String, c: Collector) {
        var commentName: String? = null
        var section: String? = null
        val iface = mutableMapOf<String, String>()
        val peers = mutableListOf<MutableMap<String, String>>()

        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#") || line.startsWith(";")) {
                if (commentName == null) {
                    commentName = line.trimStart('#', ';').trim().takeIf { it.isNotEmpty() }
                }
                continue
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.trim('[', ']').trim().lowercase()
                if (section == "peer") peers += mutableMapOf()
                continue
            }
            val eq = line.indexOf('=')
            if (eq < 0) continue
            val key = line.substring(0, eq).trim().lowercase()
            val value = line.substring(eq + 1).trim()
            when (section) {
                "interface" -> iface[key] = value
                "peer" -> peers.lastOrNull()?.put(key, value)
            }
        }

        val privateKey = iface["privatekey"].orEmpty()
        if (privateKey.isBlank()) {
            c.reject("WireGuard file has no [Interface] PrivateKey")
            return
        }
        if (peers.isEmpty()) {
            c.reject("WireGuard file has no [Peer] section")
            return
        }

        if (peers.size > MAX_CONFIGS) {
            c.reject("WireGuard file has too many peers (${peers.size}, max $MAX_CONFIGS)")
            return
        }
        peers.forEachIndexed { index, peer ->
            val context = if (peers.size > 1) "Peer ${index + 1}" else null
            val publicKey = peer["publickey"].orEmpty()
            val endpoint = peer["endpoint"].orEmpty()
            val (host, port) = ConfigParser.splitHostPort(endpoint)
            when {
                publicKey.isBlank() -> c.reject("WireGuard peer public key is missing", context)
                host.isBlank() || port == null ->
                    c.reject("WireGuard peer endpoint is missing or has no port", context)
                else -> {
                    val hostPart = if (host.contains(':')) "[$host]:$port" else "$host:$port"
                    val params = mutableListOf("publickey=" + ConfigParser.urlEncode(publicKey))
                    peer["presharedkey"]?.takeIf { it.isNotBlank() }?.let {
                        params += "presharedkey=" + ConfigParser.urlEncode(it)
                    }
                    iface["address"]?.takeIf { it.isNotBlank() }?.let {
                        params += "address=" + ConfigParser.urlEncode(normalizeList(it))
                    }
                    // DNS has no field in Xray's wireguard outbound; it is kept
                    // in the stored link so nothing from the file is lost.
                    iface["dns"]?.takeIf { it.isNotBlank() }?.let {
                        params += "dns=" + ConfigParser.urlEncode(normalizeList(it))
                    }
                    iface["mtu"]?.takeIf { it.isNotBlank() }?.let {
                        params += "mtu=" + ConfigParser.urlEncode(it)
                    }
                    peer["allowedips"]?.takeIf { it.isNotBlank() }?.let {
                        params += "allowedips=" + ConfigParser.urlEncode(normalizeList(it))
                    }
                    peer["persistentkeepalive"]?.takeIf { it.isNotBlank() }?.let {
                        params += "keepalive=" + ConfigParser.urlEncode(it)
                    }
                    var link = "wireguard://" + ConfigParser.urlEncode(privateKey) +
                        "@" + hostPart + "?" + params.joinToString("&")
                    if (commentName != null) {
                        // Fragments encode spaces as %20, not '+'.
                        link += "#" + ConfigParser.urlEncode(commentName).replace("+", "%20")
                    }
                    c.add(link, nameHint = commentName, context = context)
                }
            }
        }
    }

    private fun normalizeList(value: String): String =
        value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")

    // ---------------------------------------------------------------- Base64

    /**
     * Decodes [text] only when the whole input is base64-looking and the
     * decoded text contains known links, JSON, or a WireGuard file.
     * Returns null otherwise, leaving plain text untouched.
     */
    private fun tryDecodeSubscription(text: String): String? {
        val stripped = text.replace(Regex("\\s"), "")
        if (stripped.length < 16 || stripped.length % 4 == 1) return null
        // Size-check the decoded form BEFORE allocating it.
        if (stripped.length / 4L * 3L > MAX_INPUT_CHARS) return null
        if (!Regex("^[A-Za-z0-9+/_-]+={0,2}$").matches(stripped)) return null
        val decoded = runCatching { ConfigParser.b64DecodeToString(stripped) }.getOrNull()
            ?: return null
        val trimmed = decoded.trim()
        val looksKnown = trimmed.startsWith("{") || trimmed.startsWith("[") ||
            trimmed.contains("[Interface]", ignoreCase = true) ||
            trimmed.lines().any { ConfigParser.isSupportedLink(it.trim()) }
        return if (looksKnown) decoded else null
    }

    // ------------------------------------------------------------ Clash YAML

    private fun isClashYaml(text: String): Boolean =
        text.lines().any { it.trim() == "proxies:" || it.trim().startsWith("proxies: [") }

    /**
     * Clash/Mihomo YAML: only the `proxies:` list is imported (proxy-groups
     * and rules are client policy, not servers). Supported types convert to
     * Xray outbounds; anything the core cannot run (hysteria2, tuic, snell,
     * ss plugins, ...) is rejected by name in the report.
     */
    private fun processClashYaml(text: String, c: Collector) {
        val proxies = runCatching { parseClashProxies(text) }.getOrNull()
        if (proxies.isNullOrEmpty()) {
            c.reject("Clash YAML has no readable proxies list")
            return
        }
        if (proxies.size > MAX_JSON_ELEMENTS) {
            c.reject("Clash YAML has too many proxies (${proxies.size}, " +
                "max $MAX_JSON_ELEMENTS); excess ignored")
        }
        proxies.take(MAX_JSON_ELEMENTS).forEachIndexed { index, proxy ->
            val context = "Proxy ${index + 1}"
            val name = clashStr(proxy, "name")
            val type = clashStr(proxy, "type").lowercase()
            when {
                type.isBlank() -> c.reject("Clash proxy has no type", context)
                type in CLASH_UNSUPPORTED ->
                    c.rejectUnsupported("protocol '$type'", name, context)
                type == "ss" && clashStr(proxy, "plugin").isNotBlank() ->
                    c.rejectUnsupported(
                        "Shadowsocks plugin '${clashStr(proxy, "plugin")}'", name, context)
                else -> {
                    val link = clashToLink(proxy)
                    if (link == null) {
                        c.reject("Clash proxy '$type' is missing server/port or credentials",
                            context)
                    } else {
                        c.add(link, nameHint = name.ifBlank { null }, context = context)
                    }
                }
            }
        }
    }

    private val CLASH_UNSUPPORTED = setOf(
        "hysteria", "hysteria2", "tuic", "snell", "ssr", "anytls", "mieru",
        "direct", "reject", "pass", "dns", "selector", "url-test", "fallback",
        "load-balance", "relay", "ssh",
    )

    private fun clashStr(map: Map<String, Any?>, key: String): String =
        (map[key] as? String)?.trim() ?: map[key]?.toString()?.trim() ?: ""

    private fun clashInt(map: Map<String, Any?>, key: String): Int? =
        (map[key] as? Number)?.toInt() ?: clashStr(map, key).toIntOrNull()

    private fun clashBool(map: Map<String, Any?>, key: String): Boolean =
        map[key] == true || clashStr(map, key).equals("true", ignoreCase = true)

    @Suppress("UNCHECKED_CAST")
    private fun clashMap(map: Map<String, Any?>, key: String): Map<String, Any?> =
        (map[key] as? Map<String, Any?>) ?: emptyMap()

    private fun clashList(map: Map<String, Any?>, key: String): List<String> =
        when (val value = map[key]) {
            is List<*> -> value.map { it.toString().trim() }.filter { it.isNotEmpty() }
            is String -> value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }

    /** Converts one Clash proxy map to a stored link, or null if incomplete. */
    private fun clashToLink(proxy: Map<String, Any?>): String? {
        val type = clashStr(proxy, "type").lowercase()
        val server = clashStr(proxy, "server")
        val port = clashInt(proxy, "port")
        if (server.isBlank() || port == null || port !in 1..65535) return null

        if (type == "wireguard") {
            val privateKey = clashStr(proxy, "private-key")
            val publicKey = clashStr(proxy, "public-key")
            if (privateKey.isBlank() || publicKey.isBlank()) return null
            val hostPart = if (server.contains(':')) "[$server]:$port" else "$server:$port"
            val params = mutableListOf("publickey=" + ConfigParser.urlEncode(publicKey))
            clashStr(proxy, "pre-shared-key").takeIf { it.isNotBlank() }?.let {
                params += "presharedkey=" + ConfigParser.urlEncode(it)
            }
            val addresses = listOf(clashStr(proxy, "ip"), clashStr(proxy, "ipv6"))
                .filter { it.isNotBlank() }
            if (addresses.isNotEmpty()) {
                params += "address=" + ConfigParser.urlEncode(addresses.joinToString(","))
            }
            val dns = clashList(proxy, "dns")
            if (dns.isNotEmpty()) {
                params += "dns=" + ConfigParser.urlEncode(dns.joinToString(","))
            }
            clashInt(proxy, "mtu")?.let { params += "mtu=$it" }
            val allowed = clashList(proxy, "allowed-ips")
            if (allowed.isNotEmpty()) {
                params += "allowedips=" + ConfigParser.urlEncode(allowed.joinToString(","))
            }
            clashInt(proxy, "persistent-keepalive")?.let { params += "keepalive=$it" }
            return "wireguard://" + ConfigParser.urlEncode(privateKey) +
                "@" + hostPart + "?" + params.joinToString("&")
        }

        val settings = JSONObject()
        when (type) {
            "ss" -> {
                val cipher = clashStr(proxy, "cipher")
                val password = clashStr(proxy, "password")
                if (cipher.isBlank() || password.isBlank()) return null
                settings.put("servers", JSONArray().put(JSONObject().apply {
                    put("address", server); put("port", port)
                    put("method", cipher); put("password", password)
                }))
            }
            "vmess", "vless" -> {
                val uuid = clashStr(proxy, "uuid")
                if (uuid.isBlank()) return null
                val user = JSONObject().put("id", uuid)
                if (type == "vless") {
                    user.put("encryption", "none")
                    clashStr(proxy, "flow").takeIf { it.isNotBlank() }
                        ?.let { user.put("flow", it) }
                } else {
                    user.put("alterId", clashInt(proxy, "alterId") ?: 0)
                    user.put("security",
                        clashStr(proxy, "cipher").ifBlank { "auto" })
                }
                settings.put("vnext", JSONArray().put(JSONObject().apply {
                    put("address", server); put("port", port)
                    put("users", JSONArray().put(user))
                }))
            }
            "trojan" -> {
                val password = clashStr(proxy, "password")
                if (password.isBlank()) return null
                settings.put("servers", JSONArray().put(JSONObject().apply {
                    put("address", server); put("port", port); put("password", password)
                }))
            }
            "http", "https", "socks5", "socks" -> {
                val serverObj = JSONObject().apply {
                    put("address", server); put("port", port)
                }
                val username = clashStr(proxy, "username")
                if (username.isNotBlank()) {
                    serverObj.put("users", JSONArray().put(JSONObject().apply {
                        put("user", username)
                        put("pass", clashStr(proxy, "password"))
                    }))
                }
                settings.put("servers", JSONArray().put(serverObj))
            }
            else -> return null
        }

        val protocol = when (type) {
            "ss" -> "shadowsocks"
            "https" -> "http"
            "socks5" -> "socks"
            else -> type
        }
        val outbound = JSONObject().apply {
            put("tag", "proxy")
            put("protocol", protocol)
            put("settings", settings)
            clashStreamSettings(proxy, server, type)?.let { put("streamSettings", it) }
            if (clashBool(clashMap(proxy, "smux"), "enabled")) {
                put("mux", JSONObject().put("enabled", true).put("concurrency", 8))
            }
        }
        return ConfigParser.RAW_PREFIX + outbound.toString()
    }

    private fun clashStreamSettings(
        proxy: Map<String, Any?>,
        server: String,
        type: String,
    ): JSONObject? {
        val network = clashStr(proxy, "network").ifBlank { "tcp" }.lowercase()
        val reality = clashMap(proxy, "reality-opts")
        val security = when {
            reality.isNotEmpty() -> "reality"
            type == "trojan" || type == "https" || clashBool(proxy, "tls") -> "tls"
            else -> "none"
        }
        if (network == "tcp" && security == "none") return null
        val sni = clashStr(proxy, "sni")
            .ifBlank { clashStr(proxy, "servername") }
            .ifBlank { server }
        return JSONObject().apply {
            put("network", network)
            put("security", security)
            when (security) {
                "tls" -> put("tlsSettings", JSONObject().apply {
                    put("serverName", sni)
                    if (clashBool(proxy, "skip-cert-verify")) put("allowInsecure", true)
                    val alpn = clashList(proxy, "alpn")
                    if (alpn.isNotEmpty()) put("alpn", JSONArray(alpn))
                    clashStr(proxy, "client-fingerprint")
                        .ifBlank { clashStr(proxy, "fingerprint") }
                        .takeIf { it.isNotBlank() }?.let { put("fingerprint", it) }
                })
                "reality" -> put("realitySettings", JSONObject().apply {
                    put("serverName", sni)
                    put("publicKey", clashStr(reality, "public-key"))
                    put("shortId", clashStr(reality, "short-id"))
                    put("fingerprint", clashStr(proxy, "client-fingerprint")
                        .ifBlank { "chrome" })
                })
            }
            when (network) {
                "ws" -> {
                    val ws = clashMap(proxy, "ws-opts")
                    put("wsSettings", JSONObject().apply {
                        put("path", clashStr(ws, "path").ifBlank { "/" })
                        val host = clashStr(clashMap(ws, "headers"), "Host")
                            .ifBlank { clashStr(clashMap(ws, "headers"), "host") }
                        if (host.isNotBlank()) {
                            put("headers", JSONObject().put("Host", host))
                        }
                    })
                }
                "grpc" -> put("grpcSettings", JSONObject().apply {
                    put("serviceName",
                        clashStr(clashMap(proxy, "grpc-opts"), "grpc-service-name"))
                })
                "h2" -> {
                    val h2 = clashMap(proxy, "h2-opts")
                    put("httpSettings", JSONObject().apply {
                        put("path", clashStr(h2, "path").ifBlank { "/" })
                        val hosts = clashList(h2, "host")
                        if (hosts.isNotEmpty()) put("host", JSONArray(hosts))
                    })
                }
                "http" -> {
                    val http = clashMap(proxy, "http-opts")
                    put("tcpSettings", JSONObject().apply {
                        put("header", JSONObject().apply {
                            put("type", "http")
                            put("request", JSONObject().apply {
                                put("path", JSONArray().put(
                                    clashStr(http, "path").ifBlank { "/" }))
                                val hosts = clashList(http, "host")
                                if (hosts.isNotEmpty()) {
                                    put("headers", JSONObject().put(
                                        "Host", JSONArray(hosts)))
                                }
                            })
                        })
                    })
                }
            }
        }
    }

    // Minimal YAML subset: block maps/lists, inline [..]/{..}, quoted and
    // plain scalars. Enough for Clash proxy entries; not a general parser.
    private data class YamlLine(val indent: Int, val content: String)

    private fun parseClashProxies(text: String): List<Map<String, Any?>> {
        val all = text.lines().mapNotNull { raw ->
            val noComment = stripYamlComment(raw)
            if (noComment.isBlank()) return@mapNotNull null
            YamlLine(noComment.length - noComment.trimStart().length, noComment.trim())
        }
        val start = all.indexOfFirst { it.content == "proxies:" }
        if (start < 0) return emptyList()
        val section = mutableListOf<YamlLine>()
        for (i in start + 1 until all.size) {
            val line = all[i]
            // A new top-level key ends the proxies section.
            if (line.indent == 0 && !line.content.startsWith("-")) break
            section += line
        }
        if (section.isEmpty()) return emptyList()
        val parser = YamlParser(section)
        val parsed = parser.parseNode(section.first().indent)
        @Suppress("UNCHECKED_CAST")
        return (parsed as? List<*>)?.mapNotNull { it as? Map<String, Any?> }
            ?: emptyList()
    }

    private fun stripYamlComment(raw: String): String {
        var inSingle = false
        var inDouble = false
        for (i in raw.indices) {
            when (raw[i]) {
                '\'' -> if (!inDouble) inSingle = !inSingle
                '"' -> if (!inSingle) inDouble = !inDouble
                '#' -> if (!inSingle && !inDouble &&
                    (i == 0 || raw[i - 1] == ' ' || raw[i - 1] == '\t')
                ) {
                    return raw.substring(0, i).trimEnd()
                }
            }
        }
        return raw.trimEnd()
    }

    private class YamlParser(private val lines: MutableList<YamlLine>) {
        private var pos = 0

        fun parseNode(indent: Int): Any? {
            if (pos >= lines.size) return null
            val line = lines[pos]
            return if (line.content.startsWith("- ") || line.content == "-") {
                parseList(indent)
            } else {
                parseMap(indent)
            }
        }

        private fun parseList(indent: Int): List<Any?> {
            val out = mutableListOf<Any?>()
            while (pos < lines.size) {
                val line = lines[pos]
                if (line.indent != indent ||
                    !(line.content.startsWith("- ") || line.content == "-")
                ) {
                    break
                }
                val rest = line.content.removePrefix("-").trim()
                if (rest.isEmpty()) {
                    pos++
                    out += if (pos < lines.size && lines[pos].indent > indent) {
                        parseNode(lines[pos].indent)
                    } else {
                        null
                    }
                } else if (isKeyLine(rest)) {
                    // "- name: x" starts a map whose keys align after "- ".
                    lines[pos] = YamlLine(indent + 2, rest)
                    out += parseMap(indent + 2)
                } else {
                    pos++
                    out += parseScalar(rest)
                }
            }
            return out
        }

        private fun parseMap(indent: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            while (pos < lines.size) {
                val line = lines[pos]
                if (line.indent != indent || !isKeyLine(line.content)) break
                val (key, rawValue) = splitKey(line.content)
                pos++
                out[key] = when {
                    rawValue.isNotEmpty() -> parseScalar(rawValue)
                    pos < lines.size && lines[pos].indent > indent ->
                        parseNode(lines[pos].indent)
                    // Block list at the same indent as its key (YAML allows).
                    pos < lines.size && lines[pos].indent == indent &&
                        (lines[pos].content.startsWith("- ") || lines[pos].content == "-") ->
                        parseList(indent)
                    else -> null
                }
            }
            return out
        }

        private fun isKeyLine(content: String): Boolean {
            val colon = keyColon(content)
            return colon > 0
        }

        private fun keyColon(content: String): Int {
            var inSingle = false
            var inDouble = false
            for (i in content.indices) {
                when (content[i]) {
                    '\'' -> if (!inDouble) inSingle = !inSingle
                    '"' -> if (!inSingle) inDouble = !inDouble
                    ':' -> if (!inSingle && !inDouble &&
                        (i == content.lastIndex || content[i + 1] == ' ')
                    ) {
                        return i
                    }
                }
            }
            return -1
        }

        private fun splitKey(content: String): Pair<String, String> {
            val colon = keyColon(content)
            val key = unquote(content.substring(0, colon).trim())
            val value = content.substring(colon + 1).trim()
            return key to value
        }

        private fun parseScalar(raw: String): Any? {
            val value = raw.trim()
            return when {
                value.startsWith("[") && value.endsWith("]") ->
                    splitInline(value.substring(1, value.length - 1))
                        .map { parseScalar(it) }
                value.startsWith("{") && value.endsWith("}") -> {
                    val map = LinkedHashMap<String, Any?>()
                    splitInline(value.substring(1, value.length - 1)).forEach { part ->
                        if (isKeyLine(part)) {
                            val (k, v) = splitKey(part)
                            map[k] = parseScalar(v)
                        }
                    }
                    map
                }
                value == "true" || value == "True" -> true
                value == "false" || value == "False" -> false
                value == "null" || value == "~" -> null
                else -> value.toIntOrNull() ?: unquote(value)
            }
        }

        private fun splitInline(inner: String): List<String> {
            if (inner.isBlank()) return emptyList()
            val parts = mutableListOf<String>()
            var depth = 0
            var inSingle = false
            var inDouble = false
            var current = StringBuilder()
            for (ch in inner) {
                when {
                    ch == '\'' && !inDouble -> { inSingle = !inSingle; current.append(ch) }
                    ch == '"' && !inSingle -> { inDouble = !inDouble; current.append(ch) }
                    !inSingle && !inDouble && (ch == '[' || ch == '{') -> {
                        depth++; current.append(ch)
                    }
                    !inSingle && !inDouble && (ch == ']' || ch == '}') -> {
                        depth--; current.append(ch)
                    }
                    ch == ',' && !inSingle && !inDouble && depth == 0 -> {
                        parts += current.toString().trim()
                        current = StringBuilder()
                    }
                    else -> current.append(ch)
                }
            }
            if (current.isNotBlank()) parts += current.toString().trim()
            return parts
        }

        private fun unquote(value: String): String = when {
            value.length >= 2 && value.first() == '"' && value.last() == '"' ->
                value.substring(1, value.length - 1)
                    .replace("\\\"", "\"").replace("\\\\", "\\")
            value.length >= 2 && value.first() == '\'' && value.last() == '\'' ->
                value.substring(1, value.length - 1).replace("''", "'")
            else -> value
        }
    }
}
