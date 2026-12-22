package com.pronet.android

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Serializes VPN start/stop/reconnect operations and invalidates stale ones.
 *
 * Every operation takes a generation via [nextGeneration] (start/reconnect)
 * or [invalidate] (stop/revoke/destroy) *before* queueing on [mutex]. When
 * the operation finally runs it must check [isCurrent]: if a newer operation
 * was requested meanwhile, the stale one does nothing. This makes rapid
 * connect/disconnect/connect taps and network-triggered restarts safe even
 * though coroutine launch order on a multi-thread dispatcher is not FIFO.
 *
 * Long blocking work (core startLoop) still holds the mutex, so a stop
 * requested mid-start runs right after; the start checks its generation
 * after each blocking step and tears itself down if it was superseded.
 *
 * Request ids are separate from generations: one user connect attempt keeps
 * one request id across failover/reconnect generations, so the UI can wait
 * for *its* attempt to reach CONNECTED/ERROR instead of matching a stale
 * state left over from a previous attempt.
 */
class ConnectionStateMachine {
    private val mutex = Mutex()
    private val generation = AtomicLong(0L)
    private val requestId = AtomicReference<String?>(null)

    /** Generation for a new start/reconnect operation. */
    fun nextGeneration(): Long = generation.incrementAndGet()

    /** Invalidates any pending/in-flight operation; returns the new generation. */
    fun invalidate(): Long = generation.incrementAndGet()

    fun isCurrent(gen: Long): Boolean = generation.get() == gen

    fun currentGeneration(): Long = generation.get()

    /** Id for a new user connect attempt (see class doc). */
    fun nextRequestId(): String =
        java.util.UUID.randomUUID().toString().also { requestId.set(it) }

    /** Adopts a caller-generated request id (e.g. from an intent extra). */
    fun adoptRequestId(id: String?): String {
        val adopted = id?.takeIf { it.isNotBlank() } ?: nextRequestId()
        requestId.set(adopted)
        return adopted
    }

    fun currentRequestId(): String? = requestId.get()

    fun isCurrentRequest(id: String?): Boolean =
        !id.isNullOrBlank() && requestId.get() == id

    /** Runs [block] as the single in-flight connection operation. */
    suspend fun <T> serialized(block: suspend () -> T): T = mutex.withLock { block() }
}

/**
 * Redaction for diagnostics/log lines. Diagnostics must be safe to show in
 * the UI and to paste into a bug report: credentials, UUIDs, tokens and
 * whole config links never survive [redact].
 */
object Diagnostics {

    private val URL_USERINFO = Regex("""([A-Za-z][A-Za-z0-9+.-]*://)[^/@\s]+@""")
    private val UUID = Regex(
        """[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"""
    )
    // "password": "..." / password=... / pass: ... style pairs.
    private val SECRET_PAIR = Regex(
        """(?i)("?(?:password|passwd|pass|pwd|user|username|uuid|id|token|secret|""" +
            """private_?key|secret_?key|pre_?shared_?key|authorization|cookie)"?\s*[:=]\s*)""" +
            """("[^"]*"|'[^']*'|[^\s,;}\]]+)"""
    )
    // Long opaque blobs (base64 keys, tokens). Hostnames contain dots and
    // ordinary words are shorter, so they survive.
    private val LONG_TOKEN = Regex("""[A-Za-z0-9+/=_-]{32,}""")
    private val RAW_JSON = Regex("""xray-json:\{.*""", RegexOption.DOT_MATCHES_ALL)

    fun redact(message: String): String {
        var out = message
        out = RAW_JSON.replace(out, "xray-json:{...}")
        out = URL_USERINFO.replace(out, "$1***@")
        out = SECRET_PAIR.replace(out, "$1***")
        out = UUID.replace(out, "***")
        out = LONG_TOKEN.replace(out, "***")
        return if (out.length > 500) out.take(500) + "…" else out
    }
}

/**
 * Bounded, thread-safe ring buffer of redacted diagnostic lines, newest
 * last. The service publishes [snapshot] into VpnState.diagnostics.
 */
class DiagnosticsRingBuffer(private val capacity: Int = 50) {
    private val entries = ArrayDeque<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(stage: String, message: String, atMillis: Long = System.currentTimeMillis()): List<String> {
        val line = "${timeFmt.format(Date(atMillis))} [$stage] ${Diagnostics.redact(message)}"
        entries.addLast(line)
        while (entries.size > capacity.coerceAtLeast(1)) entries.removeFirst()
        return snapshotLocked()
    }

    @Synchronized
    fun snapshot(): List<String> = snapshotLocked()

    @Synchronized
    fun clear() = entries.clear()

    private fun snapshotLocked(): List<String> = entries.toList()
}

/**
 * Runs blocking native work (core startLoop) on a daemon thread with a hard
 * timeout, so a hung core can never hold the connection mutex forever.
 * On timeout the worker is interrupted (best effort: native code may ignore
 * it) and [TimeoutException] is thrown; the caller is responsible for
 * tearing the half-started resource down (e.g. stopLoop) and for checking
 * its generation before trusting any late success.
 */
object Watchdog {

    fun <T> runBlockingWithTimeout(timeoutMs: Long, name: String, block: () -> T): T {
        val result = AtomicReference<Result<T>?>(null)
        val worker = Thread({
            result.set(runCatching(block))
        }, "pronet-watchdog-$name").apply { isDaemon = true }
        worker.start()
        worker.join(timeoutMs.coerceAtLeast(1L))
        if (worker.isAlive) {
            worker.interrupt()
            throw TimeoutException("$name timed out after ${timeoutMs}ms")
        }
        val outcome = result.get()
            ?: throw IllegalStateException("$name finished without a result")
        return outcome.getOrThrow()
    }
}
