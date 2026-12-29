package com.pronet.android

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Shared HTTP policy for update checks, subscription fetches and tools:
 * https by default, manual redirect handling so credentials/custom headers
 * are stripped when a redirect crosses hosts (and https->http downgrades
 * are refused), bounded reads, and cooperative cancellation.
 */
object HttpPolicy {

    data class Policy(
        val connectTimeoutMs: Int = 15_000,
        val readTimeoutMs: Int = 20_000,
        val maxBytes: Long = 5_000_000L,
        val allowHttp: Boolean = false,
        val userAgent: String = "ProNet",
        val maxRedirects: Int = 5,
        // SSRF guard: private/loopback/link-local/metadata hosts are
        // refused unless a caller explicitly opts in (none does today).
        val allowPrivateHosts: Boolean = false,
    )

    private val SENSITIVE_HEADERS = setOf(
        "authorization", "cookie", "proxy-authorization", "x-api-key",
    )

    /**
     * Headers a caller may never set: Host (must match the URL or the
     * request can be routed to a different vhost than the one validated)
     * and hop-by-hop headers (meaningful only to the next hop; forwarding
     * them enables request-smuggling style confusion). Stripped on the
     * first request and on every redirect hop.
     */
    private val FORBIDDEN_HEADERS = setOf(
        "host", "connection", "keep-alive", "proxy-connection",
        "content-length", "transfer-encoding", "te", "trailer", "trailers",
        "upgrade", "proxy-authenticate", "expect",
    )

    const val MAX_URL_CHARS = 8_192
    const val MAX_HEADERS = 32
    const val MAX_HEADER_NAME_CHARS = 128
    const val MAX_HEADER_VALUE_CHARS = 8_192
    private val HEADER_NAME_RE = Regex("""^[!#$%&'*+\-.^_`|~0-9A-Za-z]+$""")

    fun isSensitiveHeader(name: String): Boolean =
        name.lowercase() in SENSITIVE_HEADERS

    fun isForbiddenHeader(name: String): Boolean =
        name.lowercase() in FORBIDDEN_HEADERS

    /**
     * Drops forbidden/oversized/malformed headers. Throws when the header
     * count itself is unreasonable, so a hostile header map fails loudly
     * instead of being silently truncated into a different request.
     */
    fun sanitizeHeaders(headers: Map<String, String>): Map<String, String> {
        require(headers.size <= MAX_HEADERS) { "Too many headers (max $MAX_HEADERS)" }
        return headers.filter { (name, value) ->
            name.length in 1..MAX_HEADER_NAME_CHARS &&
                HEADER_NAME_RE.matches(name) &&
                !isForbiddenHeader(name) &&
                value.length <= MAX_HEADER_VALUE_CHARS &&
                value.none { it == '\r' || it == '\n' || (it.code < 0x20 && it != '\t') }
        }
    }

    /** Null when [url] may be fetched under this policy, else the reason. */
    fun validateUrl(
        url: String,
        allowHttp: Boolean = false,
        allowPrivateHosts: Boolean = false,
    ): String? {
        if (url.length > MAX_URL_CHARS) return "URL too long (max $MAX_URL_CHARS chars)"
        val parsed = runCatching { URL(url.trim()) }.getOrNull()
            ?: return "Invalid URL"
        val schemeError = when {
            parsed.protocol == "https" -> null
            parsed.protocol == "http" && allowHttp -> null
            parsed.protocol == "http" -> "Plain http is not allowed here (use https)"
            else -> "Unsupported URL scheme '${parsed.protocol}'"
        }
        if (schemeError != null) return schemeError
        val host = parsed.host.orEmpty()
        if (host.isBlank()) return "URL has no host"
        if (!allowPrivateHosts && isPrivateOrLocalHost(host)) {
            return "Refused private/local/metadata host '$host'"
        }
        return null
    }

    /**
     * True for loopback, private, link-local (incl. the cloud metadata
     * address 169.254.169.254), CGNAT, benchmarking, multicast/reserved
     * and unspecified literal addresses, localhost names, and inet_aton
     * style encodings of them (2130706433, 0x7f000001, 0177.0.0.1,
     * 127.1). Hostnames are NOT resolved here: resolution inside
     * validation would race the connection's own resolution (DNS
     * rebinding), so this blocks literal/name forms only; a public name
     * that resolves privately is a documented residual risk.
     */
    fun isPrivateOrLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimEnd('.').lowercase()
            .removeSurrounding("[", "]")
        if (host.isEmpty()) return true
        if (host == "localhost" || host.endsWith(".localhost")) return true
        if (host.contains(':')) return isPrivateIpv6(host)
        val ipv4 = parseIpv4Loose(host)
        if (ipv4 != null) return isPrivateIpv4(ipv4)
        // Numeric-looking but unparsable (overflow, bad octal, ...):
        // some resolver would still interpret it as an address, so fail
        // closed instead of treating it as a hostname.
        if (host.all { it.isDigit() || it == '.' || it in "abcdefx" } &&
            host.any { it.isDigit() }
        ) {
            return true
        }
        return false
    }

    /** inet_aton forms: 1-4 dot parts, each decimal/octal(0..)/hex(0x..). */
    private fun parseIpv4Loose(host: String): Long? {
        val parts = host.split('.')
        if (parts.size !in 1..4 || parts.any { it.isEmpty() }) return null
        val values = parts.map { part ->
            val value = when {
                part.startsWith("0x") -> part.drop(2).toLongOrNull(16)
                part.length > 1 && part.startsWith("0") -> part.toLongOrNull(8)
                part.all { it.isDigit() } -> part.toLongOrNull(10)
                else -> null
            } ?: return null
            if (value < 0) return null
            value
        }
        // Last part carries the remaining bytes; earlier parts are bytes.
        for (i in 0 until values.lastIndex) if (values[i] > 255) return null
        val lastMax = when (values.size) {
            1 -> 0xFFFF_FFFFL
            2 -> 0xFF_FFFFL
            3 -> 0xFFFFL
            else -> 0xFFL
        }
        if (values.last() > lastMax) return null
        var addr = values.last()
        for (i in 0 until values.lastIndex) {
            addr = addr or (values[i] shl (24 - 8 * i))
        }
        return addr
    }

    private fun isPrivateIpv4(addr: Long): Boolean {
        val a = (addr shr 24) and 0xFF
        val b = (addr shr 16) and 0xFF
        return when {
            a == 0L -> true                       // 0.0.0.0/8 "this host"
            a == 10L -> true                      // private
            a == 127L -> true                     // loopback
            a == 169L && b == 254L -> true        // link-local + metadata
            a == 172L && b in 16..31 -> true      // private
            a == 192L && b == 168L -> true        // private
            a == 192L && b == 0L -> true          // 192.0.0.0/24 special
            a == 100L && b in 64..127 -> true     // CGNAT shared space
            a == 198L && (b == 18L || b == 19L) -> true // benchmarking
            a >= 224L -> true                     // multicast + reserved
            else -> false
        }
    }

    private fun isPrivateIpv6(host: String): Boolean {
        // Zone ids (fe80::1%25wlan0) never belong in a fetched URL.
        if (host.contains('%')) return true
        // Only literal characters: never let getByName fall back to DNS.
        if (!host.all { it in "0123456789abcdef:." }) return true
        val addr = runCatching { java.net.InetAddress.getByName(host) }.getOrNull()
            ?: return true // unparsable colon host: fail closed
        val bytes = addr.address
        if (bytes.size == 4) { // mapped/compatible form resolved to IPv4
            var v = 0L
            for (byte in bytes) v = (v shl 8) or (byte.toLong() and 0xFF)
            return isPrivateIpv4(v)
        }
        if (bytes.size != 16) return true
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF
        val allZeroExceptLast = bytes.dropLast(1).all { it.toInt() == 0 }
        return when {
            bytes.all { it.toInt() == 0 } -> true            // :: unspecified
            allZeroExceptLast && bytes[15].toInt() == 1 -> true // ::1 loopback
            first == 0xFE && (second and 0xC0) == 0x80 -> true  // fe80::/10
            (first and 0xFE) == 0xFC -> true                    // fc00::/7 ULA
            first == 0xFF -> true                               // multicast
            // IPv4-mapped ::ffff:a.b.c.d and NAT64 64:ff9b::/96 embedding
            // a private IPv4 must not slip through as "public IPv6".
            isEmbeddedIpv4(bytes, mapped = true) ||
                isEmbeddedIpv4(bytes, mapped = false) -> {
                var v = 0L
                for (i in 12..15) v = (v shl 8) or (bytes[i].toLong() and 0xFF)
                isPrivateIpv4(v)
            }
            else -> false
        }
    }

    private fun isEmbeddedIpv4(bytes: ByteArray, mapped: Boolean): Boolean =
        if (mapped) {
            bytes.take(10).all { it.toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
        } else {
            (bytes[0].toInt() and 0xFF) == 0x00 &&
                (bytes[1].toInt() and 0xFF) == 0x64 &&
                (bytes[2].toInt() and 0xFF) == 0xFF &&
                (bytes[3].toInt() and 0xFF) == 0x9B &&
                bytes.slice(4..11).all { it.toInt() == 0 }
        }

    /**
     * Headers to send on a redirect hop: sensitive headers survive only a
     * same-host https hop. Everything else (User-Agent, Accept, custom
     * subscription headers) is kept.
     */
    fun headersForRedirect(
        from: URL,
        to: URL,
        headers: Map<String, String>,
    ): Map<String, String> {
        // Host/hop-by-hop headers are stripped on every hop, same-host
        // included: the new request's Host must come from its own URL.
        val cleaned = sanitizeHeaders(headers)
        val sameHost = from.host.equals(to.host, ignoreCase = true)
        val downgrade = from.protocol == "https" && to.protocol == "http"
        if (sameHost && !downgrade) return cleaned
        return cleaned.filterKeys { !isSensitiveHeader(it) }
    }

    fun isRedirect(code: Int): Boolean = code in setOf(301, 302, 303, 307, 308)

    /**
     * DNS-rebinding guard: resolve [host] now and refuse when any
     * answer is private/local/metadata, so a public name pointing
     * inside is blocked before connecting. Honest limit: the
     * connection resolves again, so a resolver answering differently
     * microseconds later (classic TOCTOU rebinding) is narrowed, not
     * mathematically closed; Android's DNS cache makes the second
     * answer the same in practice. Literal hosts are already covered
     * by [isPrivateOrLocalHost] and skip resolution. Blocking I/O:
     * call off the main thread. Null = allowed.
     */
    fun resolvedHostError(host: String): String? {
        val h = host.trim().trimEnd('.').removeSurrounding("[", "]")
        if (h.isEmpty()) return "URL has no host"
        if (isPrivateOrLocalHost(h)) return "Refused private/local/metadata host '$h'"
        val isLiteral = h.contains(':') || h.all { it.isDigit() || it == '.' }
        if (isLiteral) return null
        val addresses = runCatching {
            java.net.InetAddress.getAllByName(h).toList()
        }.getOrNull() ?: return "Could not resolve host '$h'"
        if (addresses.isEmpty()) return "Could not resolve host '$h'"
        val bad = addresses.firstOrNull { addr ->
            val ip = addr.hostAddress?.substringBefore('%') ?: return@firstOrNull true
            isPrivateOrLocalHost(ip)
        }
        return if (bad != null) {
            "Refused host '$h': it resolves to a private/local address"
        } else null
    }

    /**
     * Opens [url] following redirects manually under [policy]. The returned
     * connection is positioned at the final response (caller reads status
     * and body, then disconnects). Throws on policy violations.
     */
    fun open(
        url: String,
        headers: Map<String, String> = emptyMap(),
        policy: Policy = Policy(),
        method: String = "GET",
    ): HttpURLConnection {
        validateUrl(url, policy.allowHttp, policy.allowPrivateHosts)
            ?.let { throw IllegalStateException(it) }
        var current = URL(url.trim())
        var currentHeaders = sanitizeHeaders(headers)
        var redirects = 0
        while (true) {
            if (!policy.allowPrivateHosts) {
                resolvedHostError(current.host.orEmpty())
                    ?.let { throw IllegalStateException(it) }
            }
            val conn = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = policy.connectTimeoutMs
                readTimeout = policy.readTimeoutMs
                instanceFollowRedirects = false
                requestMethod = method
                setRequestProperty(
                    "User-Agent",
                    policy.userAgent.filter { it.code >= 0x20 && it.code != 0x7F }
                        .take(MAX_HEADER_VALUE_CHARS).ifBlank { "ProNet" },
                )
                currentHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = conn.responseCode
            if (!isRedirect(code)) return conn
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (location.isNullOrBlank()) {
                throw IllegalStateException("Redirect without a Location header")
            }
            if (location.length > MAX_URL_CHARS) {
                throw IllegalStateException("Redirect Location too long")
            }
            if (++redirects > policy.maxRedirects) {
                throw IllegalStateException("Too many redirects")
            }
            val next = URL(current, location)
            if (current.protocol == "https" && next.protocol == "http" &&
                !policy.allowHttp
            ) {
                throw IllegalStateException("Refused https -> http redirect downgrade")
            }
            // Every hop is re-validated, so a public URL cannot redirect
            // into a private/local/metadata address (SSRF via redirect).
            validateUrl(next.toString(), policy.allowHttp, policy.allowPrivateHosts)
                ?.let { throw IllegalStateException(it) }
            currentHeaders = headersForRedirect(current, next, currentHeaders)
            current = next
        }
    }

    /** Reads at most [maxBytes] from [input]; throws when the cap is hit. */
    fun readLimitedBytes(input: InputStream, maxBytes: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > maxBytes) {
                throw IllegalStateException("Response too large (over $maxBytes bytes)")
            }
        }
        return out.toByteArray()
    }

    fun readLimitedText(input: InputStream, maxBytes: Long): String =
        String(readLimitedBytes(input, maxBytes), Charsets.UTF_8)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * In-app update check against GitHub Releases (MrtinMlr/ProNet-Android).
 * A release is newer when its versionCode (from the APK asset name
 * `pronet-1.0.0-<versionCode>.apk` or a `versionCode: N` line in the
 * release body) is greater than the installed one. When no versionCode
 * is published, the tag's version name is compared semver-style.
 * Downloads are cancellable, checksum-verified against a digest the release
 * must publish (fail-closed: no digest, no download), and signature-verified against the installed app before the
 * installer is invoked. Nothing here fakes success.
 */
object Updater {

    data class Release(
        val versionName: String,
        val versionCode: Long,
        val apkUrl: String,
        val apkSize: Long,
        val notes: String,
        val tag: String,
        // Appended fields (defaults keep existing construction working):
        val sha256: String = "",        // expected APK digest, "" = unpublished
        val checksumUrl: String = "",   // .sha256 asset URL, "" = none
    )

    private const val LATEST_URL =
        "https://api.github.com/repos/MrtinMlr/ProNet-Android/releases/latest"
    private const val MAX_JSON_BYTES = 1_000_000L
    private const val MAX_APK_BYTES = 300_000_000L

    fun currentVersionName(ctx: Context): String = runCatching {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
    }.getOrNull() ?: "1.0.0"

    fun currentVersionCode(ctx: Context): Long = runCatching {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(1L)

    /** Returns the newer release, null when up to date; throws on failure. */
    suspend fun check(ctx: Context, force: Boolean = false): Release? = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val prefs = ctx.getSharedPreferences("pronet", Context.MODE_PRIVATE)
        val cachedAt = prefs.getLong("update_cache_at", 0L)
        val cachedBody = prefs.getString("update_cache_body", null)
        if (!force && cachedBody != null && System.currentTimeMillis() - cachedAt < 6 * 3600_000L) {
            return@withContext parseRelease(cachedBody, currentVersionCode(ctx), currentVersionName(ctx))
        }
        val conn = HttpPolicy.open(
            LATEST_URL,
            headers = mapOf("Accept" to "application/vnd.github+json"),
            policy = HttpPolicy.Policy(
                maxBytes = MAX_JSON_BYTES,
                userAgent = "ProNet/${currentVersionName(ctx)}",
            ),
        )
        try {
            val code = conn.responseCode
            if (code != 200) throw IllegalStateException("GitHub returned HTTP $code")
            val body = conn.inputStream.use {
                HttpPolicy.readLimitedText(it, MAX_JSON_BYTES)
            }
            currentCoroutineContext().ensureActive()
            prefs.edit().putLong("update_cache_at", System.currentTimeMillis())
                .putString("update_cache_body", body).apply()
            parseRelease(body, currentVersionCode(ctx), currentVersionName(ctx))
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseRelease(json: String, installedCode: Long, installedName: String): Release? {
        val root = JSONObject(json)
        if (root.optBoolean("draft")) return null
        val tag = root.optString("tag_name")
        val body = root.optString("body")
        val versionName = tag.removePrefix("v").ifBlank { root.optString("name") }
        val assets = root.optJSONArray("assets") ?: return null
        var apkUrl = ""
        var apkSize = 0L
        var sha256 = ""
        var checksumUrl = ""
        var codeFromAsset: Long? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (name.endsWith(".sha256", ignoreCase = true) ||
                name.endsWith(".sha256sum", ignoreCase = true)
            ) {
                if (checksumUrl.isEmpty()) {
                    checksumUrl = a.optString("browser_download_url")
                }
                continue
            }
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val digest = a.optString("digest")
                .removePrefix("sha256:").trim().lowercase()
                .takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: ""
            val m = Regex("""pronet-.+-(\d+)(?:-[a-z0-9_]+)?\.apk$""", RegexOption.IGNORE_CASE).find(name)
            if (m != null) {
                codeFromAsset = m.groupValues[1].toLongOrNull()
                apkUrl = a.optString("browser_download_url")
                apkSize = a.optLong("size")
                sha256 = digest
                // Keep scanning: a .sha256 asset may follow the APK.
            }
            if (apkUrl.isEmpty()) {
                apkUrl = a.optString("browser_download_url")
                apkSize = a.optLong("size")
                sha256 = digest
            }
        }
        if (apkUrl.isBlank()) return null
        if (sha256.isEmpty()) {
            sha256 = Regex("""(?i)sha256\s*[:=]\s*([0-9a-f]{64})""").find(body)
                ?.groupValues?.get(1)?.lowercase() ?: ""
        }
        val codeFromBody = Regex("""versionCode\s*[:=]\s*(\d+)""").find(body)
            ?.groupValues?.get(1)?.toLongOrNull()
        val codeFromTag = Regex("""-(\d+)$""").find(tag)?.groupValues?.get(1)?.toLongOrNull()
        val releaseCode = codeFromAsset ?: codeFromBody ?: codeFromTag ?: 0L
        val newer = when {
            releaseCode > 0 -> releaseCode > installedCode
            else -> compareVersionNames(versionName, installedName) > 0
        }
        if (!newer) return null
        return Release(
            versionName = versionName.ifBlank { tag },
            versionCode = releaseCode,
            apkUrl = apkUrl,
            apkSize = apkSize,
            notes = body.take(2_000),
            tag = tag,
            sha256 = sha256,
            checksumUrl = checksumUrl,
        )
    }

    internal fun compareVersionNames(a: String, b: String): Int {
        fun parts(v: String) = v.removePrefix("v").split('.', '-', '_')
            .map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /**
     * Downloads the APK into cacheDir/updates with progress (0f..1f, or
     * -1f when the size is unknown). Cooperative cancellation: cancelling
     * the calling coroutine aborts the transfer and deletes the partial
     * file. Verifies size, SHA-256 (required; fetched from the .sha256
     * asset before downloading when not inline) and the APK signing certificate before returning.
     */
    suspend fun download(
        ctx: Context,
        release: Release,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val safeName = "pronet-${release.versionName}-${release.versionCode}.apk"
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dest = File(dir, safeName)
        val part = File(dir, "$safeName.part")
        part.delete()
        var conn: HttpURLConnection? = null
        try {
            currentCoroutineContext().ensureActive()
            // Fail closed BEFORE downloading: a release that publishes no
            // usable SHA-256 (neither inline digest nor a fetchable
            // .sha256 asset) is not downloaded at all. Signature checks
            // after the fact do not substitute for a digest pinned by the
            // release metadata.
            val expectedSha = release.sha256.trim().lowercase().ifBlank {
                fetchChecksum(ctx, release.checksumUrl)
            }
            if (!expectedSha.matches(Regex("[0-9a-f]{64}"))) {
                throw IllegalStateException(
                    "Update has no published SHA-256 digest; refusing to download"
                )
            }
            if (release.apkSize > MAX_APK_BYTES) {
                throw IllegalStateException("Update file too large")
            }
            conn = HttpPolicy.open(
                release.apkUrl,
                policy = HttpPolicy.Policy(
                    connectTimeoutMs = 20_000,
                    readTimeoutMs = 30_000,
                    maxBytes = MAX_APK_BYTES,
                    userAgent = "ProNet/${currentVersionName(ctx)}",
                ),
            )
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Download failed: HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
            var done = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (done > MAX_APK_BYTES) {
                            throw IllegalStateException("Update file too large")
                        }
                        onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f)
                    }
                }
            }
            if (release.apkSize > 0 && done != release.apkSize) {
                throw IllegalStateException("Download incomplete: $done of ${release.apkSize} bytes")
            }
            if (done == 0L) throw IllegalStateException("Download was empty")

            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expectedSha, ignoreCase = true)) {
                throw IllegalStateException(
                    "Update checksum mismatch (expected $expectedSha, got $actual)"
                )
            }
            verifyApkSignature(ctx, part)?.let { throw IllegalStateException(it) }

            dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true); part.delete()
            }
            onProgress(1f)
            dest
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            conn?.disconnect()
        }
    }

    /** Fetches a .sha256 asset and extracts the hex digest; "" on failure. */
    private suspend fun fetchChecksum(ctx: Context, checksumUrl: String): String {
        if (checksumUrl.isBlank()) return ""
        return runCatching {
            currentCoroutineContext().ensureActive()
            val conn = HttpPolicy.open(
                checksumUrl,
                policy = HttpPolicy.Policy(
                    maxBytes = 10_000L,
                    userAgent = "ProNet/${currentVersionName(ctx)}",
                ),
            )
            try {
                if (conn.responseCode !in 200..299) return@runCatching ""
                val text = conn.inputStream.use {
                    HttpPolicy.readLimitedText(it, 10_000L)
                }
                Regex("[0-9a-fA-F]{64}").find(text)?.value?.lowercase() ?: ""
            } finally {
                conn.disconnect()
            }
        }.getOrDefault("")
    }

    /**
     * Null when [apk] is signed with the same certificate as the installed
     * app, else the reason it must not be installed. A different signer
     * would be rejected by Android anyway; failing here gives a clear
     * message instead of a cryptic installer error.
     */
    fun verifyApkSignature(ctx: Context, apk: File): String? {
        val pm = ctx.packageManager
        val installed = signingDigests { flags ->
            pm.getPackageInfo(ctx.packageName, flags)
        }
        val archive = signingDigests { flags ->
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, flags)
        }
        return when {
            archive.isEmpty() -> "Downloaded file is not a readable APK"
            installed.isEmpty() -> null // cannot compare; installer will decide
            archive.intersect(installed).isEmpty() ->
                "Update is signed with a different certificate than the installed app"
            else -> null
        }
    }

    private fun signingDigests(
        load: (Int) -> android.content.pm.PackageInfo?,
    ): Set<String> = runCatching {
        val digests = mutableSetOf<String>()
        if (Build.VERSION.SDK_INT >= 28) {
            val info = load(PackageManager.GET_SIGNING_CERTIFICATES)
            val signers = info?.signingInfo?.let {
                if (it.hasMultipleSigners()) it.apkContentsSigners
                else it.signingCertificateHistory
            }
            signers?.forEach { sig ->
                digests += HttpPolicy.sha256Hex(sig.toByteArray())
            }
        } else {
            @Suppress("DEPRECATION")
            val info = load(PackageManager.GET_SIGNATURES)
            @Suppress("DEPRECATION")
            info?.signatures?.forEach { sig ->
                digests += HttpPolicy.sha256Hex(sig.toByteArray())
            }
        }
        digests
    }.getOrDefault(emptySet())

    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Opens the system "install unknown apps" screen for ProNet. */
    fun requestInstallPermission(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            runCatching {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    /**
     * Hands the downloaded APK to the system installer after re-verifying
     * its signature. The FileProvider authority derives from the package
     * name so a renamed applicationId cannot break (or spoof) it.
     */
    fun install(ctx: Context, apk: File) {
        verifyApkSignature(ctx, apk)?.let { throw IllegalStateException(it) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }
}
