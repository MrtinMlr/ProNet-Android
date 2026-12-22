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
import app.cash.paparazzi.agent.AgentTestRule
import org.junit.Rule
import org.junit.Test

/** Parity gate: renders the real Compose screens at phone width, FA/EN, light/dark. */
class ScreenshotTest {
    @get:Rule(order = 0)
    val agent = AgentTestRule()

    @get:Rule(order = 1)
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
            name = "آلمان · فرانکفورت", link = "vless://x@de.example.com:443#DE",
            protocol = "VLESS", pingMs = 42,
        ),
        ServerConfig(
            name = "Netherlands · Amsterdam", link = "vless://x@nl.example.com:443#NL",
            protocol = "REALITY", pingMs = 68,
        ),
    )

    private fun shot(name: String, lang: String, dark: Boolean, page: Int) {
        paparazzi.snapshot(name = name) {
            CompositionLocalProvider(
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
                                    null, "all", {}, actions(),
                                )
                                1 -> HomeScreen(
                                    lang, ConnState.DISCONNECTED, null, 0,
                                    current = sampleConfigs().first(),
                                    usage = 640L * 1024 * 1024, session = 0,
                                    speedDown = 0, speedUp = 0,
                                    onToggle = {}, onServerCard = {},
                                )
                                else -> SettingsScreen(
                                    lang, Settings(), mutableStateListOf(), actions(),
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
}
