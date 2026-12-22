package com.pronet.android
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
/** Single permit + VPN-state block: measureOutboundDelay is not concurrency-safe
 *  and must never run while tunnel active. Null when blocked. */
object NativeProbeGate {
    private val sem = Semaphore(1)
    fun vpnActive(): Boolean = VpnState.state.value in setOf(ConnState.CONNECTING, ConnState.CONNECTED, ConnState.RECONNECTING, ConnState.DISCONNECTING)
    suspend fun <T> withPermit(block: suspend () -> T): T? {
        if (vpnActive()) return null
        return sem.withPermit { if (vpnActive()) null else try { block() } catch (e: CancellationException) { throw e } }
    }
}
