package com.pronet.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app update check against GitHub Releases (MrtinMlr/pronet).
 * A release is newer when its versionCode (from the APK asset name
 * `pronet-1.0.0-<versionCode>.apk` or a `versionCode: N` line in the
 * release body) is greater than the installed one. When no versionCode
 * is published, the tag's version name is compared semver-style.
 * Nothing here fakes success: every failure is returned to the caller.
 */
object Updater {

    data class Release(
        val versionName: String,
        val versionCode: Long,
        val apkUrl: String,
        val apkSize: Long,
        val notes: String,
        val tag: String,
    )

    private const val LATEST_URL =
        "https://api.github.com/repos/MrtinMlr/pronet/releases/latest"
    private const val MAX_JSON_BYTES = 1_000_000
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
    suspend fun check(ctx: Context): Release? = withContext(Dispatchers.IO) {
        val conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "ProNet/${currentVersionName(ctx)}")
        }
        try {
            val code = conn.responseCode
            if (code != 200) throw IllegalStateException("GitHub returned HTTP $code")
            val body = conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                val out = java.io.ByteArrayOutputStream()
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_JSON_BYTES) throw IllegalStateException("Release data too large")
                }
                out.toString("UTF-8")
            }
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
        var codeFromAsset: Long? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val m = Regex("""pronet-.+-(\d+)\.apk$""", RegexOption.IGNORE_CASE).find(name)
            if (m != null) {
                codeFromAsset = m.groupValues[1].toLongOrNull()
                apkUrl = a.optString("browser_download_url")
                apkSize = a.optLong("size")
                break
            }
            if (apkUrl.isEmpty()) {
                apkUrl = a.optString("browser_download_url")
                apkSize = a.optLong("size")
            }
        }
        if (apkUrl.isBlank()) return null
        val codeFromBody = Regex("""versionCode\s*[:=]\s*(\d+)""").find(body)
            ?.groupValues?.get(1)?.toLongOrNull()
        val releaseCode = codeFromAsset ?: codeFromBody ?: 0L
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
     * -1f when the size is unknown). Verifies the final size against the
     * release metadata when known; a partial file is deleted on failure.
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
        val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ProNet/${currentVersionName(ctx)}")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("Download failed: HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
            var done = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done > MAX_APK_BYTES) throw IllegalStateException("Update file too large")
                        onProgress(if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f)
                    }
                }
            }
            if (release.apkSize > 0 && done != release.apkSize) {
                throw IllegalStateException("Download incomplete: $done of ${release.apkSize} bytes")
            }
            if (done == 0L) throw IllegalStateException("Download was empty")
            dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true); part.delete()
            }
            onProgress(1f)
            dest
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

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

    /** Hands the downloaded APK to the system installer. */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "com.pronet.android.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }
}
