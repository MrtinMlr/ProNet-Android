package com.pronet.android

import android.content.Context
import java.io.File

/**
 * Crash log with bounded rotation: at most two files are kept
 * (`crash.log` and the previous `crash.prev.log`), each capped at
 * [MAX_FILE_BYTES], so repeated crashes cannot grow storage without
 * bound and the previous crash survives a new one overwriting it.
 * Writes go through a temp file + rename so a process death mid-write
 * cannot leave a torn log. All content is redacted before it hits disk.
 */
object CrashLog {

    private const val MAX_FILE_BYTES = 16_384
    private const val MAX_STACK_CHARS = 6_000
    private val lock = Any()

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val text = buildString {
                    append("time=").append(System.currentTimeMillis()).append('\n')
                    append("thread=").append(t.name).append('\n')
                    append(Diagnostics.redact(e.stackTraceToString().take(MAX_STACK_CHARS)))
                }
                write(app, text)
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** Current log followed by the previous one, each size-capped. */
    fun read(ctx: Context): String = runCatching {
        synchronized(lock) {
            val current = readCapped(File(ctx.filesDir, "crash.log"))
            val previous = readCapped(File(ctx.filesDir, "crash.prev.log"))
            when {
                current.isBlank() -> previous
                previous.isBlank() -> current
                else -> current + "\n--- previous crash ---\n" + previous
            }
        }
    }.getOrNull().orEmpty()

    fun record(ctx: Context, where: String, e: Throwable) {
        runCatching {
            write(
                ctx,
                "time=${System.currentTimeMillis()}\nwhere=$where\n" +
                    Diagnostics.redact(e.stackTraceToString().take(MAX_STACK_CHARS)),
            )
        }
    }

    private fun readCapped(file: File): String {
        if (!file.exists() || file.length() == 0L) return ""
        // Never read an unbounded file into memory, even if something
        // else wrote to it: cap the bytes actually consumed.
        val bytes = file.inputStream().use { it.readNBytesCompat(MAX_FILE_BYTES) }
        return String(bytes, Charsets.UTF_8)
    }

    private fun write(ctx: Context, text: String) {
        synchronized(lock) {
            val dir = ctx.filesDir
            val current = File(dir, "crash.log")
            val previous = File(dir, "crash.prev.log")
            val tmp = File(dir, "crash.log.tmp")
            val capped = text.toByteArray(Charsets.UTF_8)
                .let { if (it.size > MAX_FILE_BYTES) it.copyOf(MAX_FILE_BYTES) else it }
            tmp.writeBytes(capped)
            // Rotate: keep exactly one previous generation.
            if (current.exists() && current.length() > 0L) {
                previous.delete()
                if (!current.renameTo(previous)) {
                    runCatching {
                        current.inputStream().use { input ->
                            previous.outputStream().use { output ->
                                val buf = ByteArray(8_192)
                                var remaining = MAX_FILE_BYTES
                                while (remaining > 0) {
                                    val n = input.read(buf, 0, minOf(buf.size, remaining))
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    remaining -= n
                                }
                            }
                        }
                    }
                    current.delete()
                }
            }
            if (!tmp.renameTo(current)) {
                tmp.copyTo(current, overwrite = true)
                tmp.delete()
            }
            // A stale temp from a crashed write must not linger.
            if (tmp.exists()) tmp.delete()
        }
    }

    /** InputStream.readNBytes is API 33+; minSdk is lower. */
    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(max, 8_192))
        val buf = ByteArray(8_192)
        var remaining = max
        while (remaining > 0) {
            val n = read(buf, 0, minOf(buf.size, remaining))
            if (n < 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }
}
