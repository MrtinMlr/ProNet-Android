package com.pronet.android
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
/** Single global permit: Libv2ray.measureOutboundDelay is not concurrency-safe. */
object NativeProbeGate {
    private val sem = Semaphore(1)
    suspend fun <T> withPermit(block: suspend () -> T): T = sem.withPermit { block() }
}
