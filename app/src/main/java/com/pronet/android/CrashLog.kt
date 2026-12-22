package com.pronet.android
import android.content.Context
import java.io.File
object CrashLog {
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val text = buildString {
                    append("time=").append(System.currentTimeMillis()).append('\n')
                    append("thread=").append(t.name).append('\n')
                    append(Diagnostics.redact(e.stackTraceToString().take(6000)))
                }
                File(app.filesDir, "crash.log").writeText(text)
            }
            prev?.uncaughtException(t, e)
        }
    }
    fun read(ctx: Context): String = runCatching {
        File(ctx.filesDir, "crash.log").takeIf { it.exists() }?.readText()?.take(6000)
    }.getOrNull().orEmpty()
    fun record(ctx: Context, where: String, e: Throwable) {
        runCatching {
            File(ctx.filesDir, "crash.log").writeText(
                "time=${System.currentTimeMillis()}\nwhere=$where\n" +
                    Diagnostics.redact(e.stackTraceToString().take(6000)))
        }
    }
}
