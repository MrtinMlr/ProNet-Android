package com.pronet.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** Connect must never wait for a ping sweep: candidate cap + order. */
class ConnectCandidatesTest {

    private fun cfg(id: String, ping: Long?) = ServerConfig(
        id = id, name = id, link = "ss://synthetic-$id",
        protocol = "Shadowsocks", pingMs = ping,
    )

    @Test
    fun hugeListIsCappedAtFiveAttempts() {
        val all = (1..851).map { cfg("s$it", it.toLong()) }
        val picked = ConnectCandidates.select(all, null, "s851", true, false)
        assertEquals(ConnectCandidates.MAX_ATTEMPTS, picked.size)
        // Selected server (shown on Home) connects first, immediately.
        assertEquals("s851", picked[0].id)
        assertEquals("s1", picked[1].id)
    }

    @Test
    fun preferredThenSelectedThenBestKnownPing() {
        val all = listOf(cfg("a", 300), cfg("b", 100), cfg("c", null), cfg("d", 200))
        val picked = ConnectCandidates.select(all, "d", "a", true, false)
        assertEquals(listOf("d", "a", "b", "c"), picked.map { it.id })
    }

    @Test
    fun unknownPingNeverBlocksOrLeads() {
        val all = listOf(cfg("x", null), cfg("y", null), cfg("z", 115))
        val picked = ConnectCandidates.select(all, null, null, true, false)
        assertEquals("z", picked[0].id)
        assertTrue(picked.size <= ConnectCandidates.MAX_ATTEMPTS)
    }

    @Test
    fun shadowsocksOutboundBuildsSynthetic() {
        val userInfo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("aes-256-gcm:synthetic-pass".toByteArray())
        val link = "ss://$userInfo@203.0.113.10:8388#synthetic"
        val json = XrayConfig.buildForLink(link, "1.1.1.1", ipv6 = true)
        assertNotNull(json)
        val outbounds = JSONObject(json!!).getJSONArray("outbounds")
        var found = false
        for (i in 0 until outbounds.length()) {
            val o = outbounds.getJSONObject(i)
            if (o.optString("protocol") == "shadowsocks") {
                found = true
                val server = o.getJSONObject("settings")
                    .getJSONArray("servers").getJSONObject(0)
                assertEquals("203.0.113.10", server.getString("address"))
                assertEquals(8388, server.getInt("port"))
                assertEquals("aes-256-gcm", server.getString("method"))
            }
        }
        assertTrue("shadowsocks outbound present", found)
    }
}

class AuditFixesTest {
    @Test
    fun plusInTrojanPasswordIsNotSpace() {
        val json = XrayConfig.buildForLink(
            "trojan://pa+ss@203.0.113.10:443?security=tls&sni=example.com#x",
            "1.1.1.1", ipv6 = true,
        )
        assertNotNull(json)
        assertTrue(json!!.contains("pa+ss"))
    }

    @Test
    fun deepJsonRejectedAndNamesSanitized() {
        val deep = "[".repeat(200) + "]".repeat(200)
        val report = ImportEngine.parse(deep)
        assertEquals(0, report.candidates.size)
        assertEquals("abc", ConfigParser.sanitizeName("a\u202Eb\u2066c"))
        assertTrue(ConfigParser.hasInsecureTls(
            "vless://11111111-2222-3333-4444-555555555555@203.0.113.1:443?security=tls&allowInsecure=1#x"
        ))
    }
}
