package com.pronet.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Universal import engine + parser validation. All hosts/credentials are
 * synthetic fixtures (example.com, fake keys) — never real configs.
 */
class ImportEngineTest {

    private val uuid = "11111111-2222-3333-4444-555555555555"
    private val vless = "vless://$uuid@vless.example.com:443?security=tls&type=ws&path=%2Fws#VLESS%20One"
    private val trojan = "trojan://fake-password@trojan.example.com:443?security=tls#Trojan%20One"

    // ------------------------------------------------------------ JSON input

    @Test
    fun jsonArrayOfFullConfigsWithHttpOutbound() {
        // Iwana-style shape: array of full configs, remarks carry the country,
        // the proxy is an http outbound with TLS streamSettings.
        val input = """
        [
          {
            "remarks": "🇩🇪 Germany 1",
            "log": {"loglevel": "warning"},
            "inbounds": [{"tag": "socks", "port": 10808, "protocol": "socks"}],
            "outbounds": [
              {
                "tag": "proxy",
                "protocol": "http",
                "settings": {"servers": [{
                  "address": "de1.example.com", "port": 8443,
                  "users": [{"user": "fake-user", "pass": "fake-pass"}]
                }]},
                "streamSettings": {
                  "network": "tcp", "security": "tls",
                  "tlsSettings": {"serverName": "de1.example.com"}
                }
              },
              {"tag": "direct", "protocol": "freedom"}
            ]
          },
          {
            "remarks": "🇳🇱 Netherlands 1",
            "outbounds": [
              {
                "tag": "proxy", "protocol": "socks",
                "settings": {"servers": [{"address": "nl1.example.com", "port": 1080}]}
              },
              {"tag": "block", "protocol": "blackhole"}
            ]
          }
        ]
        """.trimIndent()

        val report = ImportEngine.parse(input)
        assertEquals("JSON array", report.format)
        assertEquals(2, report.candidates.size)
        assertEquals(0, report.invalid)

        val germany = report.candidates[0]
        assertEquals("🇩🇪 Germany 1", germany.name)
        assertEquals("HTTPS", germany.protocol)
        assertEquals("de1.example.com", germany.host)
        assertTrue(germany.link.startsWith("xray-json:"))

        val outbound = ConfigParser.toOutbound(germany.link)
        assertNotNull(outbound)
        assertEquals("proxy", outbound!!.optString("tag"))
        assertEquals("http", outbound.optString("protocol"))
        val server = outbound.getJSONObject("settings").getJSONArray("servers").getJSONObject(0)
        assertEquals("de1.example.com", server.optString("address"))
        assertEquals(8443, server.optInt("port"))
        val user = server.getJSONArray("users").getJSONObject(0)
        assertEquals("fake-user", user.optString("user"))
        assertEquals("fake-pass", user.optString("pass"))
        val stream = outbound.getJSONObject("streamSettings")
        assertEquals("tls", stream.optString("security"))
        assertEquals("de1.example.com", stream.getJSONObject("tlsSettings").optString("serverName"))

        assertEquals("🇳🇱 Netherlands 1", report.candidates[1].name)
        assertEquals("SOCKS", report.candidates[1].protocol)
    }

    @Test
    fun singleFullConfigExtractsPrimaryOutbound() {
        // freedom/dns listed first: the primary proxy outbound must be picked.
        val input = """
        {
          "remarks": "Full Config One",
          "outbounds": [
            {"tag": "direct", "protocol": "freedom"},
            {"tag": "dns-out", "protocol": "dns"},
            {
              "tag": "my-proxy", "protocol": "vless",
              "settings": {"vnext": [{
                "address": "full.example.com", "port": 443,
                "users": [{"id": "$uuid", "encryption": "none"}]
              }]},
              "streamSettings": {"network": "tcp", "security": "tls",
                "tlsSettings": {"serverName": "full.example.com"}}
            },
            {"tag": "block", "protocol": "blackhole"}
          ]
        }
        """.trimIndent()

        val report = ImportEngine.parse(input)
        assertEquals("JSON config", report.format)
        assertEquals(1, report.candidates.size)
        val candidate = report.candidates[0]
        assertEquals("Full Config One", candidate.name)
        assertEquals("VLESS", candidate.protocol)
        assertEquals("full.example.com", candidate.host)

        val outbound = ConfigParser.toOutbound(candidate.link)!!
        assertEquals("proxy", outbound.optString("tag")) // tag normalized
        assertEquals("vless", outbound.optString("protocol"))
    }

    @Test
    fun customOutboundObject() {
        val input = """
        {
          "tag": "whatever", "protocol": "trojan",
          "settings": {"servers": [{
            "address": "custom.example.com", "port": 443, "password": "fake-password"
          }]},
          "streamSettings": {"network": "tcp", "security": "tls",
            "tlsSettings": {"serverName": "custom.example.com"}}
        }
        """.trimIndent()

        val report = ImportEngine.parse(input)
        assertEquals("JSON outbound", report.format)
        assertEquals(1, report.candidates.size)
        assertEquals("Trojan", report.candidates[0].protocol)
        assertEquals("custom.example.com", report.candidates[0].host)
        assertTrue(report.candidates[0].link.startsWith("xray-json:"))

        val outbound = ConfigParser.toOutbound(report.candidates[0].link)!!
        assertEquals("proxy", outbound.optString("tag"))
        assertEquals("trojan", outbound.optString("protocol"))
    }

    @Test
    fun arrayOfOutbounds() {
        val input = """
        [
          {"protocol": "http", "settings": {"servers": [
            {"address": "a.example.com", "port": 8080}]}},
          {"protocol": "socks", "settings": {"servers": [
            {"address": "b.example.com", "port": 1080,
             "users": [{"user": "u", "pass": "p"}]}]}}
        ]
        """.trimIndent()

        val report = ImportEngine.parse(input)
        assertEquals(2, report.candidates.size)
        assertEquals("HTTP", report.candidates[0].protocol)
        assertEquals("a.example.com", report.candidates[0].name)
        assertEquals("SOCKS", report.candidates[1].protocol)
    }

    @Test
    fun jsonObjectWithoutOutboundsOrProtocolIsInvalid() {
        val report = ImportEngine.parse("""{"hello": "world"}""")
        assertEquals(0, report.candidates.size)
        assertEquals(1, report.invalid)
        assertTrue(report.errors.isNotEmpty())
    }

    // ------------------------------------------------------- http/socks links

    @Test
    fun httpAndSocksLinks() {
        val input = listOf(
            "http://fake-user:fake-pass@http.example.com:8080#HTTP%20Proxy",
            "https://https.example.com:8443",
            "socks5://fake-user:fake-pass@socks.example.com:1080#SOCKS%20Proxy",
            "socks://socks2.example.com:1081",
        ).joinToString("\n")

        val report = ImportEngine.parse(input)
        assertEquals("share links", report.format)
        assertEquals(4, report.candidates.size)
        assertEquals(listOf("HTTP", "HTTPS", "SOCKS", "SOCKS"),
            report.candidates.map { it.protocol })
        assertEquals("HTTP Proxy", report.candidates[0].name)

        val http = ConfigParser.toOutbound(report.candidates[0].link)!!
        assertEquals("http", http.optString("protocol"))
        val httpServer = http.getJSONObject("settings").getJSONArray("servers").getJSONObject(0)
        assertEquals("http.example.com", httpServer.optString("address"))
        assertEquals(8080, httpServer.optInt("port"))
        assertEquals("fake-user",
            httpServer.getJSONArray("users").getJSONObject(0).optString("user"))
        assertEquals("fake-pass",
            httpServer.getJSONArray("users").getJSONObject(0).optString("pass"))

        val https = ConfigParser.toOutbound(report.candidates[1].link)!!
        assertEquals("tls", https.getJSONObject("streamSettings").optString("security"))
        assertEquals("https.example.com",
            https.getJSONObject("streamSettings").getJSONObject("tlsSettings")
                .optString("serverName"))

        val socks = ConfigParser.toOutbound(report.candidates[2].link)!!
        assertEquals("socks", socks.optString("protocol"))
        val socksServer = socks.getJSONObject("settings").getJSONArray("servers").getJSONObject(0)
        assertEquals(1080, socksServer.optInt("port"))
        assertEquals("fake-pass",
            socksServer.getJSONArray("users").getJSONObject(0).optString("pass"))
    }

    // ------------------------------------------------------------ WireGuard

    @Test
    fun wireGuardConfFile() {
        val input = """
        # Fake WG Server
        [Interface]
        PrivateKey = FAKEPRIVATEKEY00000000000000000000000000000=
        Address = 10.0.0.2/32, fd00::2/128
        DNS = 1.1.1.1, 8.8.8.8
        MTU = 1280

        [Peer]
        PublicKey = FAKEPUBLICKEY000000000000000000000000000000=
        PresharedKey = FAKEPRESHAREDKEY000000000000000000000000000=
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = wg.example.com:51820
        PersistentKeepalive = 25
        """.trimIndent()

        val report = ImportEngine.parse(input)
        assertEquals("WireGuard file", report.format)
        assertEquals(1, report.candidates.size)
        val candidate = report.candidates[0]
        assertEquals("Fake WG Server", candidate.name)
        assertEquals("WireGuard", candidate.protocol)
        assertEquals("wg.example.com", candidate.host)
        assertTrue(candidate.link.startsWith("wireguard://"))
        assertTrue(candidate.link.contains("dns=")) // DNS preserved in stored link

        val outbound = ConfigParser.toOutbound(candidate.link)!!
        assertEquals("wireguard", outbound.optString("protocol"))
        val settings = outbound.getJSONObject("settings")
        assertEquals("FAKEPRIVATEKEY00000000000000000000000000000=",
            settings.optString("secretKey"))
        assertEquals(1280, settings.optInt("mtu"))
        val addresses = settings.getJSONArray("address")
        assertEquals("10.0.0.2/32", addresses.optString(0))
        assertEquals("fd00::2/128", addresses.optString(1))
        val peer = settings.getJSONArray("peers").getJSONObject(0)
        assertEquals("FAKEPUBLICKEY000000000000000000000000000000=",
            peer.optString("publicKey"))
        assertEquals("FAKEPRESHAREDKEY000000000000000000000000000=",
            peer.optString("preSharedKey"))
        assertEquals("wg.example.com:51820", peer.optString("endpoint"))
        assertEquals("0.0.0.0/0", peer.getJSONArray("allowedIPs").optString(0))
        assertEquals(25, peer.optInt("keepAlive"))
    }

    // ------------------------------------------------- base64 / plain / misc

    @Test
    fun base64Subscription() {
        val plain = "$vless\n$trojan\n"
        val encoded = Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

        val report = ImportEngine.parse(encoded)
        assertEquals("Base64 subscription", report.format)
        assertEquals(2, report.candidates.size)
        assertEquals("VLESS One", report.candidates[0].name)
        assertEquals("Trojan One", report.candidates[1].name)

        // Wrapped base64 (line breaks) works too.
        val wrapped = encoded.chunked(24).joinToString("\n")
        assertEquals(2, ImportEngine.parse(wrapped).candidates.size)
    }

    @Test
    fun plainTextIsNotMangled() {
        // Plain share links are parsed as-is, never base64-decoded.
        val report = ImportEngine.parse("$vless\n$trojan")
        assertEquals("share links", report.format)
        assertEquals(2, report.candidates.size)
        assertEquals(vless, report.candidates[0].link)

        // A plain English sentence is unknown, not "decoded".
        val sentence = ImportEngine.parse("hello world this is not a config at all")
        assertEquals("unknown", sentence.format)
        assertEquals(0, sentence.candidates.size)
        assertTrue(sentence.invalid >= 1)
        assertTrue(sentence.errors.isNotEmpty())

        // Base64-looking text whose decoding holds no known links stays unknown.
        val helloWorld = Base64.getEncoder()
            .encodeToString("hello world, no configs here".toByteArray(Charsets.UTF_8))
        val decoded = ImportEngine.parse(helloWorld)
        assertEquals("unknown", decoded.format)
        assertEquals(0, decoded.candidates.size)
    }

    @Test
    fun singleLink() {
        val report = ImportEngine.parse("  $vless  ")
        assertEquals("single link", report.format)
        assertEquals(1, report.candidates.size)
        assertEquals("VLESS", report.candidates[0].protocol)
        assertEquals("vless.example.com", report.candidates[0].host)
    }

    @Test
    fun unknownInput() {
        val report = ImportEngine.parse("not a config\nstill not a config")
        assertEquals("unknown", report.format)
        assertEquals(0, report.candidates.size)
        assertEquals(2, report.invalid)
        assertTrue(report.errors.isNotEmpty())

        val empty = ImportEngine.parse("   ")
        assertEquals(0, empty.candidates.size)
        assertTrue(empty.errors.isNotEmpty())
    }

    @Test
    fun duplicatesWithinInputAndExisting() {
        val report = ImportEngine.parse("$vless\n$vless\n$trojan", existingLinks = setOf(trojan))
        assertEquals(1, report.candidates.size)
        assertEquals(2, report.duplicates)
        assertEquals(0, report.invalid)
    }

    // ------------------------------------------------------------ validation

    @Test
    fun invalidUuidPortAndReality() {
        val badUuid = "vless://not-a-uuid@vless.example.com:443?security=tls#Bad"
        assertNotNull(ConfigParser.validate(badUuid))
        assertNull(ConfigParser.toOutbound(badUuid))

        val badPort = "vless://$uuid@vless.example.com:99999?security=tls#Bad"
        assertNotNull(ConfigParser.validate(badPort))
        assertNull(ConfigParser.toOutbound(badPort))

        val noPort = "trojan://fake-password@trojan.example.com?security=tls#Bad"
        assertNotNull(ConfigParser.validate(noPort))

        val realityNoPbk =
            "vless://$uuid@reality.example.com:443?security=reality&sni=example.com#Bad"
        assertTrue(ConfigParser.validate(realityNoPbk)!!.contains("pbk"))
        assertNull(ConfigParser.toOutbound(realityNoPbk))

        val realityOddSid = "vless://$uuid@reality.example.com:443?security=reality" +
            "&pbk=FAKEPUBLICKEY&sid=abc#Bad"
        assertTrue(ConfigParser.validate(realityOddSid)!!.contains("sid"))

        val realityBadSid = "vless://$uuid@reality.example.com:443?security=reality" +
            "&pbk=FAKEPUBLICKEY&sid=zz11#Bad"
        assertNotNull(ConfigParser.validate(realityBadSid))

        val realityOk = "vless://$uuid@reality.example.com:443?security=reality" +
            "&pbk=FAKEPUBLICKEY&sid=ab12&sni=example.com#Reality%20One"
        assertNull(ConfigParser.validate(realityOk))
        assertEquals("REALITY", ConfigParser.protocolOf(realityOk))
        assertNotNull(ConfigParser.toOutbound(realityOk))

        // Import counts them invalid and keeps the good one.
        val report = ImportEngine.parse("$badUuid\n$badPort\n$vless")
        assertEquals(1, report.candidates.size)
        assertEquals(2, report.invalid)
        assertEquals(2, report.errors.size)
    }

    @Test
    fun validLinksValidateClean() {
        val vmessPayload = JSONObject()
            .put("v", "2").put("ps", "VMess One").put("add", "vmess.example.com")
            .put("port", "443").put("id", uuid).put("aid", "0")
            .put("net", "ws").put("type", "none").put("host", "vmess.example.com")
            .put("path", "/ws").put("tls", "tls").put("sni", "vmess.example.com")
            .toString()
        val vmess = "vmess://" + Base64.getEncoder()
            .encodeToString(vmessPayload.toByteArray(Charsets.UTF_8))

        val ssUserInfo = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("aes-256-gcm:fake-password".toByteArray(Charsets.UTF_8))
        val ss = "ss://$ssUserInfo@ss.example.com:8388#SS%20One"

        val wg = "wireguard://FAKEPRIVATEKEY%3D@wg.example.com:51820" +
            "?publickey=FAKEPUBLICKEY%3D&address=10.0.0.2%2F32#WG%20One"

        for (link in listOf(vless, trojan, vmess, ss, wg,
            "http://http.example.com:8080", "socks5://socks.example.com:1080")) {
            assertNull("expected valid: $link", ConfigParser.validate(link))
            assertNotNull("expected outbound: $link", ConfigParser.toOutbound(link))
        }

        assertEquals("VMess One", ConfigParser.nameOf(vmess, "fallback"))
        assertEquals("vmess.example.com", ConfigParser.hostOf(vmess))
        assertEquals("ss.example.com", ConfigParser.hostOf(ss))
        assertEquals("Shadowsocks", ConfigParser.protocolOf(ss))
        val ssOutbound = ConfigParser.toOutbound(ss)!!
        val ssServer = ssOutbound.getJSONObject("settings")
            .getJSONArray("servers").getJSONObject(0)
        assertEquals("aes-256-gcm", ssServer.optString("method"))
        assertEquals("fake-password", ssServer.optString("password"))
        assertEquals(8388, ssServer.optInt("port"))
    }

    @Test
    fun invalidRawJsonAndSsAndWireGuard() {
        assertNotNull(ConfigParser.validate("xray-json:{not json"))
        assertNotNull(ConfigParser.validate(
            """xray-json:{"outbounds":[{"tag":"direct","protocol":"freedom"}]}"""))
        assertNotNull(ConfigParser.validate("ss://@ss.example.com:8388"))
        assertNotNull(ConfigParser.validate(
            "wireguard://FAKEPRIVATEKEY%3D@wg.example.com:51820")) // no publickey
        assertNotNull(ConfigParser.validate("unknown://whatever.example.com:443"))
    }

    // ------------------------------------------------------ subscription API

    @Test
    fun parseSubscriptionDelegatesToImportEngine() {
        // JSON array body now works through the old API.
        val jsonBody = """
        [{"remarks": "🇩🇪 Germany 1", "outbounds": [
          {"protocol": "http", "settings": {"servers": [
            {"address": "de1.example.com", "port": 8080}]}},
          {"tag": "direct", "protocol": "freedom"}
        ]}]
        """.trimIndent()
        val fromJson = ConfigParser.parseSubscription(jsonBody)
        assertEquals(1, fromJson.size)
        assertTrue(fromJson[0].startsWith("xray-json:"))

        // Base64 and plain bodies keep working.
        val encoded = Base64.getEncoder()
            .encodeToString("$vless\n$trojan".toByteArray(Charsets.UTF_8))
        assertEquals(listOf(vless, trojan), ConfigParser.parseSubscription(encoded))
        assertEquals(listOf(vless, trojan), ConfigParser.parseSubscription("$vless\n$trojan"))
    }

    // ------------------------------------------------------------ XrayConfig

    @Test
    fun xrayConfigRoutesTcpAndUdpDns() {
        val outbound = ConfigParser.toOutbound(vless)!!
        val config = JSONObject(XrayConfig.build(outbound, "1.1.1.1", ipv6 = false))
        val rules = config.getJSONObject("routing").getJSONArray("rules")
        val dnsNetworks = mutableSetOf<String>()
        for (i in 0 until rules.length()) {
            val rule = rules.getJSONObject(i)
            if (rule.optInt("port") == 53 && rule.optString("outboundTag") == "dns-out") {
                dnsNetworks += rule.optString("network")
            }
        }
        assertEquals(setOf("udp", "tcp"), dnsNetworks)
    }
}
