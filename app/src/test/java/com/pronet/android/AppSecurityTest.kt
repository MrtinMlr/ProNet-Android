package com.pronet.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSecurityTest {
    @Test fun intentSanitizeRejectsControlsAndOversize() {
        assertNull(IntentValidator.sanitize("vless://x\u0000y"))
        assertNull(IntentValidator.sanitize("a".repeat(IntentValidator.MAX_CHARS + 1)))
        assertEquals("vless://a", IntentValidator.sanitize(" vless://a "))
    }
    @Test fun intentSchemesAllowlist() {
        assertTrue(IntentValidator.isAcceptable("vless://host"))
        assertTrue(IntentValidator.isAcceptable("pronet://import?data=x"))
        assertFalse(IntentValidator.isAcceptable("pronet://evil?data=x"))
        assertFalse(IntentValidator.isAcceptable("javascript://x"))
        assertTrue(IntentValidator.isAcceptable("plain shared text"))
    }
    @Test fun subscriptionHealth() {
        fun cfg(ping: Long?, tested: Long) =
            ServerConfig(name = "n", link = "vless://x", protocol = "vless", pingMs = ping, lastTestAt = tested)
        assertNull(SubscriptionHealth.deadPercent(listOf(cfg(null, 0))))
        assertEquals(50, SubscriptionHealth.deadPercent(listOf(cfg(10, 1), cfg(null, 1))))
        assertTrue(SubscriptionHealth.isUnhealthy(listOf(cfg(null, 1), cfg(10, 1), cfg(null, 1))))
        assertFalse(SubscriptionHealth.isUnhealthy(listOf(cfg(10, 1), cfg(20, 1))))
    }
}
