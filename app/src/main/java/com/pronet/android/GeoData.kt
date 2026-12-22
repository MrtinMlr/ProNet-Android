package com.pronet.android

import android.content.Context
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts geosite.dat/geoip.dat from APK assets to filesDir, where the
 * core reads them (initCoreEnv dir). v16 shipped routing rules referencing
 * geosite:category-ir but never bundled/extracted the .dat files, so core
 * start failed. Size-checked so app updates refresh stale files.
 * On any failure returns false and routing falls back to plain rules.
 */
object GeoData {
    @Volatile private var done = false

    fun ensure(context: Context): Boolean {
        if (done && XrayConfig.geoDataAvailable) return true
        val ok = runCatching {
            for (name in listOf("geosite.dat", "geoip.dat")) {
                val dest = File(context.filesDir, name)
                val assetSize = context.assets.openFd(name).use { it.length }
                if (!dest.exists() || dest.length() != assetSize) {
                    context.assets.open(name).use { input ->
                        FileOutputStream(dest).use { input.copyTo(it) }
                    }
                }
                check(dest.length() == assetSize && assetSize > 0) { "$name extract mismatch" }
            }
            true
        }.getOrDefault(false)
        XrayConfig.geoDataAvailable = ok
        done = ok
        return ok
    }
}
