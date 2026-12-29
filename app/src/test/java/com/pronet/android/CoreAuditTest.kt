package com.pronet.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.URL
import java.util.Base64
import java.util.concurrent.TimeoutException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Core audit fixes: HTTP-outbound subscription shapes, chained outbounds,
 * probe config, Clash YAML, DNS/DoH, diagnostics redaction, watchdog,
 * backup KDF iterations, HTTP policy, updater digests, health score.
 * All hosts/credentials are synthetic fixtures.
 */
class CoreAuditTest {

    private val uuid = "11111111-2222-3333-4444-555555555555"

    // ------------------------------------------- HTTP outbound JSON shapes

    @Test
    fun httpOutboundStringPortAndUsernamePasswordNormalized() {
        // Generator quirks that made the core refuse to start: port as a
        // string, username/password instead of user/pass, tlsSettings
        // without an explicit security field.
        val link = "xray-json:" + """
        {"remarks":"DE http","outbounds":[
          {"tag":"proxy","protocol":"http",
           "settings":{"servers":[{"address":"de1.example.com","port":"8443",
             "username":"fake-user","password":"fake-pass"}]},
           "streamSettings":{"network":"raw",
             "tlsSettings":{"serverName":"","alpn":"h2,http/1.1","allowInsecure":"false"}},
           "mux":{"enabled":true,"concurrency":"4"},
           "sendThrough":"0.0.0.0"},
          {"tag":"direct","protocol":"freedom"}
        ]}
        """.trimIndent()
        assertNull(ConfigParser.validate(link))
        val outbound = ConfigParser.toOutbound(link)!!
        val server = outbound.getJSONObject("settings")
            .getJSONArray("servers").getJSONObject(0)
        assertEquals(8443, server.get("port")) // Int, not String
        val user = server.getJSONArray("users").getJSONObject(0)
        assertEquals("fake-user", user.optString("user"))
        assertEquals("fake-pass", user.optString("pass"))
        val stream = outbound.getJSONObject("streamSettings")
        assertEquals("tcp", stream.optString("network")) // raw -> tcp
        assertEquals("tls", stream.optString("security")) // inferred
        val tls = stream.getJSONObject("tlsSettings")
        assertEquals("de1.example.com", tls.optString("serverName")) // filled
        assertEquals("h2", tls.getJSONArray("alpn").optString(0))
        assertEquals(false, tls.get("allowInsecure"))
        // mux preserved; sendThrough stripped (bypass risk).
        assertEquals(4, outbound.getJSONObject("mux").get("concurrency"))
        assertFalse(outbound.has("sendThrough"))
        assertEquals("HTTPS", ConfigParser.protocolOf(link))
    }

    @Test
    fun httpOutboundFlatSettingsShapeNormalized() {
        val link = "xray-json:" + """
        {"protocol":"http","settings":{"address":"flat.example.com","port":8080,
          "user":"fake-user","pass":"fake-pass"}}
        """.trimIndent()
        assertNull(ConfigParser.validate(link))
        val server = ConfigParser.toOutbound(link)!!.getJSONObject("settings")
            .getJSONArray("servers").getJSONObject(0)
        assertEquals("flat.example.com", server.optString("address"))
        assertEquals("fake-pass",
            server.getJSONArray("users").getJSONObject(0).optString("pass"))
    }

    @Test
    fun chainedOutboundPreservedAndDanglingStripped() {
        val link = "xray-json:" + """
        {"remarks":"chained","outbounds":[
          {"tag":"proxy","protocol":"http",
           "settings":{"servers":[{"address":"de1.example.com","port":8443,
             "users":[{"user":"fake-user","pass":"fake-pass"}]}]},
           "streamSettings":{"network":"tcp","security":"tls",
             "tlsSettings":{"serverName":"de1.example.com"},
             "sockopt":{"dialerProxy":"chain-out"}},
           "proxySettings":{"tag":"chain-out"}},
          {"tag":"chain-out","protocol":"socks",
           "settings":{"servers":[{"address":"chain.example.com","port":1080}]}},
          {"tag":"direct","protocol":"freedom"}
        ]}
        """.trimIndent()
        val chain = ConfigParser.toOutboundChain(link)
        assertEquals(2, chain.size)
        assertEquals("chain-out", chain[1].optString("tag"))

        val config = JSONObject(XrayConfig.buildForLink(link, "1.1.1.1", ipv6 = true)!!)
        val tags = config.getJSONArray("outbounds").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).optString("tag") }
        }
        assertTrue("chain-out" in tags)

        // Building from the lone primary strips the dangling reference
        // (and reports it) instead of handing the core a broken config.
        val notes = mutableListOf<String>()
        val lone = JSONObject(XrayConfig.build(
            ConfigParser.toOutbound(link)!!, "1.1.1.1", ipv6 = true,
            onDiagnostic = { notes += it },
        ))
        val primary = lone.getJSONArray("outbounds").getJSONObject(0)
        assertFalse(primary.has("proxySettings"))
        assertTrue(notes.isNotEmpty())
    }

    @Test
    fun buildDoesNotMutateCallerOutbound() {
        val outbound = ConfigParser.toOutbound(
            "vless://$uuid@vless.example.com:443?security=tls#One")!!
        XrayConfig.build(outbound, "1.1.1.1", ipv6 = false, mux = true, fragment = true)
        assertFalse(outbound.has("mux"))
        assertFalse(outbound.getJSONObject("streamSettings")
            .optJSONObject("sockopt")?.has("dialerProxy") == true)
    }

    @Test
    fun probeConfigStripsMuxSendThroughAndHasDns() {
        val outbound = JSONObject().apply {
            put("tag", "proxy"); put("protocol", "http")
            put("settings", JSONObject().put("servers", JSONArray().put(
                JSONObject().put("address", "de1.example.com").put("port", 8443)
                    .put("users", JSONArray().put(
                        JSONObject().put("user", "u").put("pass", "p"))))))
            put("mux", JSONObject().put("enabled", true))
            put("sendThrough", "192.168.1.50")
        }
        val probe = JSONObject(XrayConfig.probeConfig(outbound))
        val copy = probe.getJSONArray("outbounds").getJSONObject(0)
        assertFalse(copy.has("mux"))
        assertFalse(copy.has("sendThrough"))
        assertEquals("1.1.1.1",
            probe.getJSONObject("dns").getJSONArray("servers").optString(0))
        // Original untouched.
        assertTrue(outbound.has("mux"))
    }

    @Test
    fun xrayConfigSocksAuthMtuAndRoutingDomains() {
        val outbound = ConfigParser.toOutbound(
            "trojan://fake-password@trojan.example.com:443?security=tls#One")!!
        val config = JSONObject(XrayConfig.build(
            outbound, "https://dns.example.com/dns-query", ipv6 = true,
            mtu = 1280, socksPort = 19090, socksUser = "tooluser",
            socksPass = "toolpass", bypassDomains = listOf("example.org"),
            blockDomains = listOf("ads.example.com"),
        ))
        val inbounds = config.getJSONArray("inbounds")
        assertEquals(1280, inbounds.getJSONObject(0)
            .getJSONObject("settings").optInt("mtu"))
        val socks = inbounds.getJSONObject(1)
        assertEquals(19090, socks.optInt("port"))
        assertEquals("127.0.0.1", socks.optString("listen"))
        val account = socks.getJSONObject("settings")
            .getJSONArray("accounts").getJSONObject(0)
        assertEquals("tooluser", account.optString("user"))
        assertEquals("https://dns.example.com/dns-query",
            config.getJSONObject("dns").getJSONArray("servers").optString(0))
        val rules = config.getJSONObject("routing").getJSONArray("rules")
        val ruleTags = (0 until rules.length()).map {
            rules.getJSONObject(it).optString("outboundTag")
        }
        assertTrue("block" in ruleTags && "direct" in ruleTags)
    }

    // ------------------------------------------------- unsupported / plugin

    @Test
    fun unsupportedProtocolAndSsPluginRejectedByName() {
        val hysteria = "xray-json:" + """
        {"protocol":"hysteria2","settings":{"servers":[
          {"address":"hy.example.com","port":443}]}}
        """.trimIndent()
        val error = ConfigParser.validate(hysteria)
        assertNotNull(error)
        assertTrue(error!!.contains("hysteria2"))

        val report = ImportEngine.parse(
            """[{"remarks":"Tokyo","protocol":"hysteria2","settings":{"servers":[
              {"address":"hy.example.com","port":443}]}}]""")
        assertEquals(0, report.candidates.size)
        assertEquals(1, report.unsupported.size)

        val plugin = "ss://YWVzLTI1Ni1nY206ZmFrZS1wYXNz@ss.example.com:8388" +
            "?plugin=obfs-local%3Bobfs%3Dhttp#SS"
        val pluginError = ConfigParser.validate(plugin)
        assertNotNull(pluginError)
        assertTrue(pluginError!!.contains("obfs-local"))
    }

    @Test
    fun identityDedupeAcrossNames() {
        val a = "vless://$uuid@vless.example.com:443?security=tls#Germany%201"
        val b = "vless://$uuid@vless.example.com:443?security=tls#Germany%202"
        val report = ImportEngine.parse("$a\n$b")
        assertEquals(1, report.candidates.size)
        assertEquals(1, report.duplicates)
    }

    // ------------------------------------------------------------ Clash YAML

    @Test
    fun clashYamlImport() {
        val yaml = """
        port: 7890
        proxies:
          - name: "DE SS"
            type: ss
            server: ss.example.com
            port: 8388
            cipher: aes-256-gcm
            password: "fake-password"
          - name: NL VLESS
            type: vless
            server: vless.example.com
            port: 443
            uuid: $uuid
            network: ws
            tls: true
            servername: vless.example.com
            ws-opts:
              path: /ws
              headers:
                Host: vless.example.com
          - name: HTTP TLS
            type: http
            server: http.example.com
            port: 8443
            username: fake-user
            password: fake-pass
            tls: true
            sni: http.example.com
          - name: HY2
            type: hysteria2
            server: hy.example.com
            port: 443
            password: fake
          - name: SS Plugin
            type: ss
            server: ss2.example.com
            port: 8388
            cipher: aes-256-gcm
            password: fake
            plugin: obfs
        proxy-groups:
          - name: PROXY
            type: select
        """.trimIndent()
        val report = ImportEngine.parse(yaml)
        assertEquals("Clash YAML", report.format)
        assertEquals(3, report.candidates.size)
        assertEquals(2, report.unsupported.size)
        assertEquals("DE SS", report.candidates[0].name)
        assertEquals("Shadowsocks", report.candidates[0].protocol)
        assertEquals("HTTPS", report.candidates[2].protocol)
        val ws = ConfigParser.toOutbound(report.candidates[1].link)!!
        assertEquals("/ws", ws.getJSONObject("streamSettings")
            .getJSONObject("wsSettings").optString("path"))
        val http = ConfigParser.toOutbound(report.candidates[2].link)!!
        assertEquals("fake-pass", http.getJSONObject("settings")
            .getJSONArray("servers").getJSONObject(0)
            .getJSONArray("users").getJSONObject(0).optString("pass"))
    }

    // ------------------------------------------------------------------ DNS

    @Test
    fun dnsValidationDohAndLeak() {
        assertNull(DnsConfig.validateDnsServer("1.1.1.1"))
        assertNull(DnsConfig.validateDnsServer("2606:4700:4700::1111"))
        assertNull(DnsConfig.validateDnsServer("https://dns.example.com/dns-query"))
        assertNotNull(DnsConfig.validateDnsServer("http://dns.example.com/dns-query"))
        assertNotNull(DnsConfig.validateDnsServer("999.1.1.1"))
        assertNotNull(DnsConfig.validateDnsServer(""))

        val doh = DnsConfig.parseDoh("https://dns.example.com:8443/custom")!!
        assertEquals("dns.example.com", doh.host)
        assertEquals(8443, doh.port)
        assertEquals("/custom", doh.path)
        assertEquals(
            "https://dns.example.com/dns-query?name=example.com&type=A",
            DnsConfig.dohQueryUrl("https://dns.example.com/dns-query", "example.com"),
        )
        assertEquals("1.1.1.1", DnsConfig.builderDnsServer(
            listOf("https://dns.example.com/dns-query")))
        assertEquals("8.8.8.8", DnsConfig.builderDnsServer(
            listOf("https://dns.example.com/dns-query", "8.8.8.8")))
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), DnsConfig.normalizeDnsServers(
            listOf("1.1.1.1, 8.8.8.8", "1.1.1.1", "bogus!!")))

        assertEquals(DnsConfig.LeakVerdict.NO_LEAK,
            DnsConfig.evaluateLeak(listOf("1.1.1.1"), listOf("1.1.1.1")))
        assertEquals(DnsConfig.LeakVerdict.LEAK,
            DnsConfig.evaluateLeak(listOf("192.168.1.1"), listOf("1.1.1.1")))
        assertEquals(DnsConfig.LeakVerdict.UNKNOWN,
            DnsConfig.evaluateLeak(emptyList(), listOf("1.1.1.1")))
    }

    @Test
    fun wireGuardDnsMtuHelpers() {
        val link = "wireguard://FAKEPRIVATEKEY%3D@wg.example.com:51820" +
            "?publickey=FAKEPUBLICKEY%3D&address=10.0.0.2%2F32" +
            "&dns=1.1.1.1%2C8.8.8.8&mtu=1280#WG"
        assertNull(ConfigParser.validate(link))
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), ConfigParser.dnsOf(link))
        assertEquals(1280, ConfigParser.mtuOf(link))
        val badMtu = link.replace("mtu=1280", "mtu=100")
        assertNotNull(ConfigParser.validate(badMtu))
        val badDns = link.replace("dns=1.1.1.1%2C8.8.8.8", "dns=999.1.1.1")
        assertNotNull(ConfigParser.validate(badDns))
    }

    // ------------------------------------------------------- subscription API

    @Test
    fun subscriptionDetectionAndUserInfo() {
        assertTrue(ImportEngine.looksLikeSubscriptionUrl(
            "https://sub.example.com/api/v1/client/subscribe?token=fake"))
        assertTrue(ImportEngine.looksLikeSubscriptionUrl(
            "https://sub.example.com/sub/fake-token"))
        assertFalse(ImportEngine.looksLikeSubscriptionUrl(
            "http://fake-user:fake-pass@http.example.com:8080"))
        assertFalse(ImportEngine.looksLikeSubscriptionUrl(
            "vless://$uuid@vless.example.com:443?security=tls"))
        assertFalse(ImportEngine.looksLikeSubscriptionUrl("not a url"))

        val info = ImportEngine.parseSubscriptionUserInfo(
            "upload=100; download=200; total=1000; expire=1893456000")
        assertEquals(300L, info.usedBytes)
        assertEquals(1000L, info.totalBytes)
        assertEquals(1893456000000L, info.expiresAtMillis)
        assertEquals(-1L, ImportEngine.parseSubscriptionUserInfo(null).usedBytes)
    }

    // ------------------------------------------------ diagnostics / watchdog

    @Test
    fun diagnosticsRedactionAndRingBuffer() {
        val line = Diagnostics.redact(
            "dial vless://$uuid@vless.example.com:443 password=fake-pass " +
                "\"pass\":\"hunter2\" token=abcdefghijklmnopqrstuvwxyz0123456789")
        assertFalse(line.contains(uuid))
        assertFalse(line.contains("fake-pass"))
        assertFalse(line.contains("hunter2"))
        assertFalse(line.contains("abcdefghijklmnopqrstuvwxyz"))
        assertTrue(line.contains("vless.example.com"))

        val buffer = DiagnosticsRingBuffer(capacity = 3)
        repeat(5) { buffer.add("core", "line $it") }
        val snapshot = buffer.snapshot()
        assertEquals(3, snapshot.size)
        assertTrue(snapshot.last().contains("line 4"))
        assertTrue(snapshot.first().contains("[core]"))
    }

    @Test
    fun watchdogTimeoutAndSuccess() {
        assertEquals(42, Watchdog.runBlockingWithTimeout(5_000, "fast") { 42 })
        try {
            Watchdog.runBlockingWithTimeout(100, "slow") {
                Thread.sleep(10_000)
                1
            }
            fail("expected TimeoutException")
        } catch (expected: TimeoutException) {
            assertTrue(expected.message!!.contains("slow"))
        }
        try {
            Watchdog.runBlockingWithTimeout(5_000, "boom") {
                throw IllegalStateException("nope")
            }
            fail("expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertEquals("nope", expected.message)
        }
    }

    @Test
    fun requestIdAndGenerationAreIndependent() {
        val machine = ConnectionStateMachine()
        val request = machine.nextRequestId()
        val gen1 = machine.nextGeneration()
        val gen2 = machine.nextGeneration() // reconnect: same request
        assertTrue(machine.isCurrentRequest(request))
        assertFalse(machine.isCurrent(gen1))
        assertTrue(machine.isCurrent(gen2))
        assertEquals("req-777", machine.adoptRequestId("req-777"))
        assertTrue(machine.isCurrentRequest("req-777"))
        assertFalse(machine.isCurrentRequest(request))
    }

    // ------------------------------------------------------------- backup KDF

    @Test
    fun backupCrypto600kAndLegacyIterationsReadFromFile() {
        val encrypted = BackupCrypto.encrypt("hello backup", "fake-password")
        assertEquals(600_000, BackupCrypto.iterationsOf(encrypted))
        assertTrue(BackupCrypto.isEncryptedBackup(encrypted))
        assertEquals("hello backup", BackupCrypto.decrypt(encrypted, "fake-password"))
        assertNull(BackupCrypto.decrypt(encrypted, "wrong-password"))

        // Legacy file: 120k iterations recorded in the file must be used.
        val legacy = craftBackup("legacy plain", "fake-password", 120_000)
        assertEquals("legacy plain", BackupCrypto.decrypt(legacy, "fake-password"))

        // Hostile iteration count is clamped, not honoured literally
        // (decrypt then fails the GCM tag instead of hanging).
        val hostile = JSONObject(encrypted).put("iterations", 999_999_999).toString()
        assertNull(BackupCrypto.decrypt(hostile, "fake-password"))
    }

    private fun craftBackup(plain: String, password: String, iterations: Int): String {
        val salt = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { (it + 1).toByte() }
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val key = SecretKeySpec(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject().apply {
            put("app", "ProNet"); put("kind", "backup-enc")
            put("format", "pronet-backup-enc"); put("version", 1)
            put("kdf", "PBKDF2WithHmacSHA256"); put("iterations", iterations)
            put("salt", Base64.getEncoder().encodeToString(salt))
            put("iv", Base64.getEncoder().encodeToString(iv))
            put("data", Base64.getEncoder().encodeToString(data))
        }.toString()
    }

    // ------------------------------------------------------------ HTTP policy

    @Test
    fun httpPolicyRedirectHeaderStripping() {
        val headers = mapOf(
            "Authorization" to "Bearer fake",
            "Cookie" to "session=fake",
            "User-Agent" to "ProNet",
            "X-Custom" to "keep",
        )
        val sameHost = HttpPolicy.headersForRedirect(
            URL("https://sub.example.com/a"), URL("https://sub.example.com/b"), headers)
        assertEquals(headers, sameHost)

        val crossHost = HttpPolicy.headersForRedirect(
            URL("https://sub.example.com/a"), URL("https://cdn.example.net/b"), headers)
        assertFalse(crossHost.containsKey("Authorization"))
        assertFalse(crossHost.containsKey("Cookie"))
        assertEquals("keep", crossHost["X-Custom"])

        assertNull(HttpPolicy.validateUrl("https://example.com/sub"))
        assertNotNull(HttpPolicy.validateUrl("http://example.com/sub"))
        assertNull(HttpPolicy.validateUrl("http://example.com/sub", allowHttp = true))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HttpPolicy.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun resolvedHostGuardBlocksPrivateLiteralsWithoutDns() {
        // Literal/local forms must be refused before any resolution,
        // so these assertions never touch the network.
        assertNotNull(HttpPolicy.resolvedHostError("127.0.0.1"))
        assertNotNull(HttpPolicy.resolvedHostError("10.0.0.5"))
        assertNotNull(HttpPolicy.resolvedHostError("192.168.1.1"))
        assertNotNull(HttpPolicy.resolvedHostError("169.254.169.254"))
        assertNotNull(HttpPolicy.resolvedHostError("2130706433"))
        assertNotNull(HttpPolicy.resolvedHostError("localhost"))
        assertNotNull(HttpPolicy.resolvedHostError("::1"))
        assertNotNull(HttpPolicy.resolvedHostError("[fe80::1]"))
        assertNull(HttpPolicy.resolvedHostError("1.1.1.1"))
        assertNull(HttpPolicy.resolvedHostError("8.8.8.8"))
    }

    @Test
    fun serverRowDisplayCleaning() {
        assertEquals("USA VIP 1", cleanConfigName("USA VIP 1🇺🇸🚀"))
        assertEquals("NL", cleanConfigName("⭐🇳🇱 | NL"))
        assertEquals("جمنای", cleanConfigName("جمنای 🇩🇪"))
        assertEquals("GitHub", cleanGroupTitle("raw.githubusercontent.com"))
        assertEquals("My Sub", cleanGroupTitle("My Sub"))
        val cfg = ServerConfig(
            name = "DE",
            link = "vless://00000000-0000-0000-0000-000000000000@de.example.com:443" +
                "?security=reality&type=tcp#DE",
            protocol = "REALITY",
        )
        assertEquals("VLESS · Reality · TCP", configSubtitle(cfg))
        assertEquals("NL", countryCodeOf("⭐🇳🇱 | NL"))
        assertEquals("DE", countryCodeOf("جمنای"))
    }

    @Test
    fun updaterParsesDigestAndChecksumAsset() {
        val sha = "a".repeat(64)
        val json = """
        {"tag_name":"v1.0.0","body":"versionCode: 9","assets":[
          {"name":"pronet-1.0.0-9.apk","size":1234,
           "browser_download_url":"https://example.com/pronet-1.0.0-9.apk",
           "digest":"sha256:$sha"},
          {"name":"pronet-1.0.0-9.apk.sha256","size":80,
           "browser_download_url":"https://example.com/pronet-1.0.0-9.apk.sha256"}
        ]}
        """.trimIndent()
        val release = Updater.parseRelease(json, installedCode = 4, installedName = "1.0.0")!!
        assertEquals(9L, release.versionCode)
        assertEquals(sha, release.sha256)
        assertTrue(release.checksumUrl.endsWith(".sha256"))
        assertNull(Updater.parseRelease(json, installedCode = 9, installedName = "1.0.0"))
    }

    // ------------------------------------------------------- settings / health

    @Test
    @Suppress("DEPRECATION")
    fun settingsJsonRoundTripAndRestoreTolerance() {
        val settings = Settings(mtu = 1280, doh = "https://dns.example.com/dns-query")
        val restored = Store.settingsFromJson(Store.settingsToJson(settings))
        assertEquals(1280, restored.mtu)
        assertEquals("https://dns.example.com/dns-query", restored.doh)
        assertEquals(
            listOf("https://dns.example.com/dns-query", "1.1.1.1"),
            restored.dnsServers(),
        )

        // Hand-edited backup: string numbers, bad enum, bad DNS, huge MTU.
        val messy = JSONObject().apply {
            put("mtu", "99999")
            put("ipVersion", "ipv9")
            put("customDns", "not a dns!!")
            put("mux", "true")
            put("updateIntervalHours", "6")
            put("unknownKey", "ignored")
        }
        val cleaned = Store.settingsFromJson(messy)
        assertEquals(9000, cleaned.mtu)
        assertEquals("dual", cleaned.ipVersion)
        assertEquals("1.1.1.1", cleaned.customDns)
        assertTrue(cleaned.mux)
        assertEquals(6, cleaned.updateIntervalHours)
    }

    @Test
    fun healthScoreMovesSensibly() {
        assertTrue(Store.computeHealthScore(-1, success = true, pingMs = 50) > 50)
        assertTrue(Store.computeHealthScore(90, success = false, pingMs = null) < 90)
        assertTrue(Store.computeHealthScore(100, success = true, pingMs = 5000) <= 100)
        assertTrue(Store.computeHealthScore(0, success = false, pingMs = null) >= 0)
        assertNull(Store.daysUntilExpiry(0L))
        assertTrue(Store.daysUntilExpiry(1_000L, nowMillis = 86_401_000L)!! < 0)
    }

    @Test
    fun geoRulesOnlyWhenGeoDataExtracted() {
        // v16 breakage: geosite:category-ir with no geosite.dat in filesDir
        // killed core start. Without geo data, fallback rules only.
        val link = "vless://$uuid@example.com:443?security=tls#DE"
        try {
            XrayConfig.geoDataAvailable = false
            val noGeo = XrayConfig.buildForLink(link, "1.1.1.1", true)!!
            assertFalse(noGeo.contains("geosite:"))
            assertFalse(noGeo.contains("geoip:"))
            assertTrue(noGeo.contains("domain:ir"))
            XrayConfig.geoDataAvailable = true
            val withGeo = XrayConfig.buildForLink(link, "1.1.1.1", true)!!
            assertTrue(withGeo.contains("geosite:category-ir"))
        } finally {
            XrayConfig.geoDataAvailable = false
        }
    }

    @Test
    fun destOverrideNeverContainsBittorrent() {
        // v18 breakage: destOverride=["http","tls","quic","bittorrent"]
        // made the core reject the whole config ("unknown protocol:
        // bittorrent"). BitTorrent is only valid as routing protocol.
        val link = "vless://$uuid@example.com:443?security=tls#DE"
        val json = org.json.JSONObject(
            XrayConfig.buildForLink(link, "1.1.1.1", true, bypassBittorrent = true)!!
        )
        val inbounds = json.getJSONArray("inbounds")
        for (i in 0 until inbounds.length()) {
            val dest = inbounds.getJSONObject(i).optJSONObject("sniffing")
                ?.optJSONArray("destOverride") ?: continue
            val values = (0 until dest.length()).map { dest.getString(it) }
            assertTrue(values.all { it in setOf("http", "tls", "quic", "fakedns") })
            assertFalse(values.contains("bittorrent"))
        }
        // Routing rule still matches sniffed bittorrent -> direct.
        assertTrue(json.toString().contains("\"protocol\":[\"bittorrent\"]"))
        // Sanitizer also repairs an imported config carrying the bad value.
        val dirty = org.json.JSONObject(
            """{"log":{"loglevel":"loud"},"dns":{"queryStrategy":"UseEverything"},
            "inbounds":[{"tag":"tun-in","protocol":"tun","sniffing":{"enabled":true,
            "destOverride":["http","bittorrent","https","bogus"]}}],
            "routing":{"domainStrategy":"Whatever","rules":[
            {"type":"field","network":"sctp","protocol":["bittorrent","bogus"],"outboundTag":"direct"}]},
            "outbounds":[{"tag":"proxy","protocol":"vless","mux":{"enabled":true,"xudpProxyUDP443":"maybe"},
            "streamSettings":{"network":"splithttp","security":"bogus",
            "tlsSettings":{"fingerprint":"netscape"}}}]}"""
        )
        val clean = XrayConfig.sanitize(dirty)
        val dest = clean.getJSONArray("inbounds").getJSONObject(0)
            .getJSONObject("sniffing").getJSONArray("destOverride")
        assertEquals(listOf("http", "tls"), (0 until dest.length()).map { dest.getString(it) })
        assertEquals("warning", clean.getJSONObject("log").getString("loglevel"))
        assertEquals("UseIP", clean.getJSONObject("dns").getString("queryStrategy"))
        assertEquals("IPIfNonMatch", clean.getJSONObject("routing").getString("domainStrategy"))
        val rule = clean.getJSONObject("routing").getJSONArray("rules").getJSONObject(0)
        assertFalse(rule.has("network"))
        assertEquals("bittorrent", rule.getJSONArray("protocol").getString(0))
        val outbound = clean.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("reject", outbound.getJSONObject("mux").getString("xudpProxyUDP443"))
        assertEquals("xhttp", outbound.getJSONObject("streamSettings").getString("network"))
        assertEquals("none", outbound.getJSONObject("streamSettings").getString("security"))
        assertFalse(outbound.getJSONObject("streamSettings")
            .getJSONObject("tlsSettings").has("fingerprint"))
    }
}
