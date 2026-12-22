package com.pronet.android

import org.json.JSONArray
import org.json.JSONObject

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
    private const val MAX_BASE64_DEPTH = 2

    fun parse(input: String, existingLinks: Set<String> = emptySet()): ImportReport {
        val collector = Collector(existingLinks)
        val format = parseInto(input, collector, depth = 0)
        return ImportReport(
            format = format,
            candidates = collector.candidates,
            invalid = collector.invalid,
            duplicates = collector.duplicates,
            errors = collector.errors,
        )
    }

    private class Collector(existingLinks: Set<String>) {
        val candidates = mutableListOf<ImportCandidate>()
        val errors = mutableListOf<String>()
        var invalid = 0
        var duplicates = 0
        private val seen = existingLinks.map { it.trim() }.toMutableSet()

        fun add(link: String, nameHint: String? = null, context: String? = null) {
            val t = link.trim()
            if (t in seen) {
                duplicates++
                return
            }
            val error = ConfigParser.validate(t)
            if (error != null) {
                invalid++
                addError(if (context != null) "$context: $error" else error)
                return
            }
            seen += t
            val host = ConfigParser.hostOf(t)
            val protocol = ConfigParser.protocolOf(t)
            val name = nameHint?.takeIf { it.isNotBlank() }
                ?: ConfigParser.nameOf(t, host.ifBlank { protocol })
            candidates += ImportCandidate(name = name, link = t, protocol = protocol, host = host)
        }

        fun reject(reason: String, context: String? = null) {
            invalid++
            addError(if (context != null) "$context: $reason" else reason)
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

        // 2. WireGuard .conf file.
        if (text.contains("[Interface]", ignoreCase = true)) {
            processWireGuardFile(text, c)
            return "WireGuard file"
        }

        // 3. Plain share-link lines / single link, when any line is recognized.
        val lines = nonBlankLines(text)
        val recognized = lines.any { isRecognizedLine(it) }
        if (recognized) {
            lines.forEachIndexed { index, line -> processLine(line, c, "Line ${index + 1}") }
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
            "wireguard/http/https/socks), a JSON Xray config or outbound, a WireGuard " +
            ".conf file, or a Base64 subscription"
        return "unknown"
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
                for (i in 0 until parsed.length()) {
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
        if (!Regex("^[A-Za-z0-9+/_-]+={0,2}$").matches(stripped)) return null
        val decoded = runCatching { ConfigParser.b64DecodeToString(stripped) }.getOrNull()
            ?: return null
        val trimmed = decoded.trim()
        val looksKnown = trimmed.startsWith("{") || trimmed.startsWith("[") ||
            trimmed.contains("[Interface]", ignoreCase = true) ||
            trimmed.lines().any { ConfigParser.isSupportedLink(it.trim()) }
        return if (looksKnown) decoded else null
    }
}
