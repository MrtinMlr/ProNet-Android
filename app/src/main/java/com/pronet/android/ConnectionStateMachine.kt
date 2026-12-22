package com.pronet.android

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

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
 */
class ConnectionStateMachine {
    private val mutex = Mutex()
    private val generation = AtomicLong(0L)

    /** Generation for a new start/reconnect operation. */
    fun nextGeneration(): Long = generation.incrementAndGet()

    /** Invalidates any pending/in-flight operation; returns the new generation. */
    fun invalidate(): Long = generation.incrementAndGet()

    fun isCurrent(gen: Long): Boolean = generation.get() == gen

    fun currentGeneration(): Long = generation.get()

    /** Runs [block] as the single in-flight connection operation. */
    suspend fun <T> serialized(block: suspend () -> T): T = mutex.withLock { block() }
}
