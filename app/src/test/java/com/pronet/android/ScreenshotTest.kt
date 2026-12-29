package com.pronet.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

/** Parity gate: renders the real Compose screens at phone width, FA/EN, light/dark. */
class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    private fun actions() = Actions(
        onToast = {}, onSheet = {}, onDialog = {},
        onPreviewImport = { _, _, _ -> }, onConfirmImport = { _, _, _, _ -> },
        onFetchSub = {}, onAddSubscription = {}, onRestore = { _, _, _ -> },
        onExportBackup = {}, onCheckUpdate = {}, onPingOne = {}, onPingAll = {},
        onPersist = {}, onSelect = {}, onUpdateSettings = {},
        onFileImport = {}, onFileExport = {}, onGoServers = {},
    )

    private fun sampleConfigs() = mutableStateListOf(
        ServerConfig(
            id = "de", name = "Germany · Frankfurt",
            link = "vless://x@de.example.com:443?security=reality&type=tcp#DE",
            protocol = "REALITY", pingMs = 42,
        ),
        ServerConfig(
            id = "nl", name = "⭐🇳🇱 | NL",
            link = "vless://x@nl.example.com:443?security=reality&type=grpc#NL",
            protocol = "VLESS", pingMs = 55,
        ),
        ServerConfig(
            id = "tr", name = "Türkiye · Istanbul",
            link = "vmess://x@tr.example.com:443?type=ws&security=tls#TR",
            protocol = "VMess", pingMs = 71,
        ),
        ServerConfig(
            id = "ae", name = "UAE · Dubai",
            link = "trojan://x@ae.example.com:443?security=tls#AE",
            protocol = "Trojan", pingMs = 96,
        ),
        ServerConfig(
            id = "us", name = "USA VIP 1🇺🇸🚀",
            link = "vless://x@us.example.com:443?security=reality&type=xhttp#US",
            protocol = "REALITY", pingMs = null, lastTestAt = 1,
        ),
        ServerConfig(
            id = "gb", name = "UK · London",
            link = "trojan://x@gb.example.com:443?security=tls#GB",
            protocol = "Trojan", pingMs = 81,
        ),
    )

    private fun shot(name: String, lang: String, dark: Boolean, page: Int, developer: Boolean = false, connected: Boolean = false) {
        paparazzi.snapshot(name = name) {
            CompositionLocalProvider(
                LocalPerformanceMode provides true,
                LocalTokens provides tokens(dark),
                LocalLayoutDirection provides
                    if (lang == "fa") LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                ProNetBackground {
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                            HeaderBubble(lang)
                            when (page) {
                                0 -> ServersScreen(
                                    lang, sampleConfigs(), mutableStateListOf(),
                                    "de", "all", {}, actions(),
                                )
                                1 -> HomeScreen(
                                    lang,
                                    if (connected) ConnState.CONNECTED else ConnState.DISCONNECTED,
                                    null, null, null,
                                    if (connected) System.currentTimeMillis() - 4000 else 0,
                                    current = sampleConfigs().first(),
                                    session = 640L * 1024 * 1024,
                                    speedDown = if (connected) 100_000 else 0, speedUp = 0,
                                    onToggle = {}, onServerCard = {},
                                )
                                else -> SettingsScreen(
                                    lang, Settings(), mutableStateListOf(), actions(),
                                    initialDeveloperMode = developer,
                                )
                            }
                        }
                        TabBar(
                            lang, page, {},
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                        )
                    }
                }
            }
        }
    }

    @Test fun homeFaLight() = shot("home-fa-light", "fa", false, 1)
    @Test fun homeFaDark() = shot("home-fa-dark", "fa", true, 1)
    @Test fun homeEnLight() = shot("home-en-light", "en", false, 1)
    @Test fun homeEnDark() = shot("home-en-dark", "en", true, 1)
    @Test fun serversFaLight() = shot("servers-fa-light", "fa", false, 0)
    @Test fun serversEnDark() = shot("servers-en-dark", "en", true, 0)
    @Test fun settingsFaLight() = shot("settings-fa-light", "fa", false, 2)
    @Test fun settingsEnDark() = shot("settings-en-dark", "en", true, 2)
    @Test fun settingsDevFaDark() = shot("settings-dev-fa-dark", "fa", true, 2, developer = true)
    @Test fun settingsDevEnLight() = shot("settings-dev-en-light", "en", false, 2, developer = true)
    @Test fun homeConnectedEnLight() = shot("home-connected-en-light", "en", false, 1, connected = true)
    @Test fun homeConnectedFaDark() = shot("home-connected-fa-dark", "fa", true, 1, connected = true)

    // LazyColumn cannot init under layoutlib here; rows render directly.
    @Test fun serversRowsEnLight() {
        paparazzi.snapshot(name = "servers-rows-en-light") {
            CompositionLocalProvider(
                LocalPerformanceMode provides true,
                LocalTokens provides tokens(false),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                ProNetBackground {
                    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                        HeaderBubble("en")
                        sampleConfigs().forEachIndexed { i, cfg ->
                            ServerRow(
                                "en", cfg, selected = cfg.id == "de",
                                actions = actions(),
                                isFirst = i == 0,
                                isLast = i == sampleConfigs().lastIndex,
                            )
                        }
                    }
                }
            }
        }
    }
}
