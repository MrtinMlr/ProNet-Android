package com.pronet.android

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import java.io.File
import java.security.MessageDigest

/** Device-integrity and app-lock helpers (audit v7). Warnings only: a
 * rooted or re-signed device is never blocked from using the VPN. */
object AppSecurity {
    fun isRooted(): Boolean {
        if (Build.TAGS?.contains("test-keys") == true) return true
        val paths = listOf(
            "/system/app/Superuser.apk", "/sbin/su", "/system/bin/su",
            "/system/xbin/su", "/data/local/xbin/su", "/data/local/bin/su",
            "/system/sd/xbin/su", "/system/bin/failsafe/su",
            "/data/local/su", "/su/bin/su", "/system/xbin/busybox",
        )
        return paths.any { runCatching { File(it).exists() }.getOrDefault(false) }
    }

    /** SHA-256 of the first signing certificate, hex. Null if unreadable. */
    fun signatureHash(ctx: Context): String? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= 28)
            PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, flags)
        val certs = if (Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") info.signatures
        val first = certs?.firstOrNull() ?: return null
        MessageDigest.getInstance("SHA-256").digest(first.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }.getOrNull()

    /** True when the signing key differs from the one first seen on this
     * install (re-signed/tampered APK). First run records the hash. */
    fun signatureChanged(ctx: Context): Boolean {
        val hash = signatureHash(ctx) ?: return false
        val prefs = Store.prefs(ctx)
        val known = prefs.getString("signingHash", null)
        if (known == null) {
            prefs.edit().putString("signingHash", hash).apply()
            return false
        }
        return known != hash
    }

    fun biometricAvailable(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val bm = ctx.getSystemService(BiometricManager::class.java) ?: return false
        return bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
    }

    /** Framework biometric prompt (no extra dependency); device credential
     * is allowed as fallback so the user can never be locked out. */
    fun authenticate(activity: Activity, title: String, subtitle: String, onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 28) { onResult(true); return }
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(title).setSubtitle(subtitle)
            .apply { @Suppress("DEPRECATION") setDeviceCredentialAllowed(true) }
            .build()
        prompt.authenticate(
            CancellationSignal(), activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult?) = onResult(true)
                override fun onAuthenticationError(code: Int, msg: CharSequence?) = onResult(false)
            },
        )
    }
}

/** Validation for text arriving via share/deep-link intents. Import preview
 * only, but oversized/control-char payloads are rejected up front. */
object IntentValidator {
    const val MAX_CHARS = 1_000_000
    private val schemes = setOf(
        "vless", "vmess", "trojan", "ss", "ssr", "hysteria2", "hy2",
        "tuic", "wireguard", "wg", "https", "pronet",
    )

    fun sanitize(raw: String?): String? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty() || text.length > MAX_CHARS) return null
        // Reject NUL and other C0 controls except tab/newline/CR.
        if (text.any { it.code < 0x20 && it !in "\t\n\r" }) return null
        return text
    }

    /** A pronet:// link must target the import host; other schemes must be
     * known config/subscription schemes. Plain multi-line text is allowed
     * (share sheets send batches) and still only opens the preview. */
    fun isAcceptable(text: String): Boolean {
        val first = text.lineSequence().firstOrNull()?.trim().orEmpty()
        val scheme = first.substringBefore("://", "").lowercase()
        if (scheme.isEmpty() || scheme == first.lowercase()) return true
        if (scheme !in schemes) return false
        if (scheme == "pronet") {
            val host = first.removePrefix("pronet://").substringBefore('/').substringBefore('?')
            return host == "import"
        }
        return true
    }
}

/** Subscription health: share of configs whose last ping failed. */
object SubscriptionHealth {
    /** 0..100 percent dead among tested configs; null when none tested. */
    fun deadPercent(configs: List<ServerConfig>): Int? {
        val tested = configs.filter { it.lastTestAt > 0 }
        if (tested.isEmpty()) return null
        val dead = tested.count { it.pingMs == null }
        return dead * 100 / tested.size
    }

    fun isUnhealthy(configs: List<ServerConfig>): Boolean =
        (deadPercent(configs) ?: 0) >= 30
}
