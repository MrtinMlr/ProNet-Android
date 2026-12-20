package com.pronet.android

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * Parses share links (vless://, vmess://, trojan://, ss://) into Xray outbound JSON.
 * Written for ProNet; protocol formats follow the public Xray share-link conventions.
 */
object ConfigParser {

    fun protocolOf(link: String): String = when {
        link.startsWith("vless://") -> if (link.contains("security=reality")) "REALITY" else "VLESS"
        link.startsWith("vmess://") -> "VMess"
        link.startsWith("trojan://") -> "Trojan"
        link.startsWith("ss://") -> "Shadowsocks"
        else -> "Unknown"
    }

    fun nameOf(link: String, fallback: String): String {
        val hash = link.substringAfter('#', "")
        if (hash.isNotBlank()) return URLDecoder.decode(hash, "UTF-8")
        if (link.startsWith("vmess://")) {
            runCatching {
                val json = JSONObject(String(Base64.decode(link.removePrefix("vmess://"), Base64.DEFAULT)))
                val ps = json.optString("ps")
                if (ps.isNotBlank()) return ps
            }
        }
        return fallback
    }

    /** Returns the Xray outbound object, or null if the link cannot be parsed. */
    fun toOutbound(link: String): JSONObject? = runCatching {
        when {
            link.startsWith("vless://") -> vlessLike(link, "vless")
            link.startsWith("trojan://") -> vlessLike(link, "trojan")
            link.startsWith("vmess://") -> vmess(link)
            link.startsWith("ss://") -> shadowsocks(link)
            else -> null
        }
    }.getOrNull()

    private fun queryParams(q: String): Map<String, String> =
        q.split('&').filter { it.contains('=') }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }

    private fun vlessLike(link: String, proto: String): JSONObject {
        val body = link.substringAfter("://").substringBefore('#')
        val credential = URLDecoder.decode(body.substringBefore('@'), "UTF-8")
        val hostPort = body.substringAfter('@').substringBefore('?')
        val host = hostPort.substringBeforeLast(':').trim('[', ']')
        val port = hostPort.substringAfterLast(':').toInt()
        val p = queryParams(body.substringAfter('?', ""))

        val user = JSONObject().apply {
            if (proto == "vless") {
                put("id", credential)
                put("encryption", p["encryption"] ?: "none")
                p["flow"]?.let { put("flow", it) }
            } else {
                put("password", credential)
            }
        }
        val settings = JSONObject().apply {
            put("vnext", JSONArray().put(JSONObject().apply {
                put("address", host); put("port", port)
                put("users", JSONArray().put(user))
            }))
        }
        if (proto == "trojan") {
            settings.remove("vnext")
            settings.put("servers", JSONArray().put(JSONObject().apply {
                put("address", host); put("port", port); put("password", credential)
            }))
        }
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", proto); put("settings", settings)
            put("streamSettings", streamSettings(p, host))
        }
    }

    private fun streamSettings(p: Map<String, String>, host: String): JSONObject {
        val network = p["type"] ?: "tcp"
        val security = p["security"] ?: "none"
        return JSONObject().apply {
            put("network", network)
            put("security", security)
            when (security) {
                "tls" -> put("tlsSettings", JSONObject().apply {
                    put("serverName", p["sni"] ?: host)
                    p["fp"]?.let { put("fingerprint", it) }
                    p["alpn"]?.let { put("alpn", JSONArray(it.split(','))) }
                })
                "reality" -> put("realitySettings", JSONObject().apply {
                    put("serverName", p["sni"] ?: host)
                    put("publicKey", p["pbk"] ?: "")
                    put("shortId", p["sid"] ?: "")
                    put("fingerprint", p["fp"] ?: "chrome")
                    p["spx"]?.let { put("spiderX", it) }
                })
            }
            when (network) {
                "ws" -> put("wsSettings", JSONObject().apply {
                    put("path", p["path"] ?: "/")
                    p["host"]?.let { put("headers", JSONObject().put("Host", it)) }
                })
                "grpc" -> put("grpcSettings", JSONObject().apply {
                    put("serviceName", p["serviceName"] ?: "")
                })
                "xhttp", "splithttp" -> put("xhttpSettings", JSONObject().apply {
                    put("path", p["path"] ?: "/")
                    p["host"]?.let { put("host", it) }
                    p["mode"]?.let { put("mode", it) }
                })
                "tcp" -> if (p["headerType"] == "http") {
                    put("tcpSettings", JSONObject().apply {
                        put("header", JSONObject().apply {
                            put("type", "http")
                            put("request", JSONObject().apply {
                                put("path", JSONArray().put(p["path"] ?: "/"))
                                p["host"]?.let {
                                    put("headers", JSONObject().put("Host", JSONArray().put(it)))
                                }
                            })
                        })
                    })
                }
            }
        }
    }

    private fun vmess(link: String): JSONObject {
        val o = JSONObject(String(Base64.decode(link.removePrefix("vmess://"), Base64.DEFAULT)))
        val host = o.optString("add")
        val p = mapOf(
            "type" to o.optString("net", "tcp"),
            "security" to o.optString("tls", "none").ifBlank { "none" },
            "sni" to o.optString("sni", host),
            "path" to o.optString("path", "/"),
            "host" to o.optString("host"),
            "headerType" to o.optString("type"),
        )
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", "vmess")
            put("settings", JSONObject().apply {
                put("vnext", JSONArray().put(JSONObject().apply {
                    put("address", host); put("port", o.optInt("port"))
                    put("users", JSONArray().put(JSONObject().apply {
                        put("id", o.optString("id"))
                        put("alterId", o.optInt("aid"))
                        put("security", o.optString("scy", "auto"))
                    }))
                }))
            })
            put("streamSettings", streamSettings(p, host))
        }
    }

    private fun shadowsocks(link: String): JSONObject {
        val body = link.substringAfter("ss://").substringBefore('#').substringBefore('?')
        val decoded = if (body.contains('@')) body else
            String(Base64.decode(body, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        val userInfo = decoded.substringBeforeLast('@')
        val hostPort = decoded.substringAfterLast('@')
        val methodPass = if (userInfo.contains(':')) userInfo else
            String(Base64.decode(userInfo, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
        return JSONObject().apply {
            put("tag", "proxy"); put("protocol", "shadowsocks")
            put("settings", JSONObject().apply {
                put("servers", JSONArray().put(JSONObject().apply {
                    put("address", hostPort.substringBeforeLast(':').trim('[', ']'))
                    put("port", hostPort.substringAfterLast(':').toInt())
                    put("method", methodPass.substringBefore(':'))
                    put("password", methodPass.substringAfter(':'))
                }))
            })
        }
    }

    /** Decodes a subscription body (base64 or plain lines) into share links. */
    fun parseSubscription(body: String): List<String> {
        val text = runCatching {
            val cleaned = body.trim().replace("\n", "").replace("\r", "")
            String(Base64.decode(cleaned, Base64.DEFAULT))
        }.getOrDefault(body)
        return text.lines().map { it.trim() }
            .filter { it.startsWith("vless://") || it.startsWith("vmess://") ||
                it.startsWith("trojan://") || it.startsWith("ss://") }
    }
}

/** Builds the full Xray JSON config: TUN inbound -> selected outbound, DNS through tunnel. */
object XrayConfig {
    fun build(outbound: JSONObject, dnsServer: String, ipv6: Boolean): String {
        val dns = dnsServer.ifBlank { "1.1.1.1" }
        val config = JSONObject().apply {
            put("log", JSONObject().put("loglevel", "warning"))
            put("dns", JSONObject().apply {
                put("servers", JSONArray().put(dns))
                put("queryStrategy", if (ipv6) "UseIP" else "UseIPv4")
            })
            put("inbounds", JSONArray().apply {
                put(JSONObject().apply {
                    put("tag", "tun-in")
                    put("protocol", "tun")
                    put("settings", JSONObject().apply {
                        put("name", "pronet0")
                        put("mtu", 1500)
                    })
                    put("sniffing", JSONObject().apply {
                        put("enabled", true)
                        put("destOverride", JSONArray(listOf("http", "tls", "quic")))
                    })
                })
                put(JSONObject().apply {
                    put("tag", "socks-in")
                    put("listen", "127.0.0.1")
                    put("port", 10808)
                    put("protocol", "socks")
                    put("settings", JSONObject().put("udp", true))
                })
            })
            put("outbounds", JSONArray().apply {
                put(outbound)
                put(JSONObject().apply { put("tag", "direct"); put("protocol", "freedom") })
                put(JSONObject().apply { put("tag", "block"); put("protocol", "blackhole") })
                put(JSONObject().apply { put("tag", "dns-out"); put("protocol", "dns") })
            })
            put("routing", JSONObject().apply {
                put("domainStrategy", "IPIfNonMatch")
                put("rules", JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "field"); put("port", 53)
                        put("network", "udp"); put("outboundTag", "dns-out")
                    })
                    put(JSONObject().apply {
                        put("type", "field")
                        put("ip", JSONArray(listOf(
                            "10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16",
                            "127.0.0.0/8", "169.254.0.0/16", "::1/128", "fc00::/7", "fe80::/10",
                        )))
                        put("outboundTag", "direct")
                    })
                })
            })
        }
        return config.toString()
    }

    /** Minimal config used only to measure one outbound's delay. */
    fun probeConfig(outbound: JSONObject): String = JSONObject().apply {
        put("log", JSONObject().put("loglevel", "none"))
        put("inbounds", JSONArray())
        put("outbounds", JSONArray().put(outbound))
    }.toString()
}
