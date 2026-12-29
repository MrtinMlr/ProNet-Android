package com.pronet.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import android.content.Intent
import android.graphics.drawable.Icon
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import java.util.UUID

/**
 * Entry points outside the main UI: Quick Settings tile and boot receiver.
 * Both only ever start the user's already-selected (or fastest tested)
 * config, and only when VPN permission is already granted; otherwise the
 * tile opens the app so permission/selection happens in the UI. Nothing
 * here imports configs or connects to anything the user did not choose.
 */
internal object QuickConnect {
    fun candidate(ctx: Context): ServerConfig? {
        val configs = Store.loadConfigs(ctx).filter { it.link.isNotBlank() }
        val selectedId = Store.getSelectedId(ctx)
        return configs.firstOrNull { it.id == selectedId }
            ?: configs.sortedBy { it.pingMs ?: Long.MAX_VALUE }.firstOrNull()
    }

    /** True when a start was issued; false when the UI must take over. */
    fun start(ctx: Context): Boolean {
        val cfg = candidate(ctx) ?: return false
        val settings = Store.loadSettings(ctx)
        // Proxy-only needs no VPN permission; VPN mode still does.
        if (settings.proxyMode != "proxy" && VpnService.prepare(ctx) != null) return false
        // Same builder and settings as the in-app connect path:
        // buildForLink preserves chained outbounds (toOutbound dropped
        // them, so chained configs broke from tile/widget/boot) and
        // every routing/TLS/tunnel setting applies identically.
        val json = XrayConfig.buildForLink(
            cfg.link, settings.customDns,
            ipv6 = settings.ipVersion != "ipv4" && !settings.preventIpv6Leak,
            sniffing = settings.sniffing, mux = settings.mux,
            fragment = settings.fragment,
            bypassLan = settings.routingMode == "bypassLan",
            mtu = settings.mtu,
            socksPort = settings.socksProxyPort,
            dnsServers = settings.dnsServers(),
            routingMode = settings.routingMode,
            directDomains = settings.directDomains,
            tlsSniOverride = settings.tlsSniOverride,
            tlsAlpn = settings.tlsAlpn,
            tlsFingerprint = settings.tlsFingerprint,
            tlsAllowInsecure = settings.tlsAllowInsecure,
            adBlock = settings.adBlock,
            preventIpv6Leak = settings.preventIpv6Leak,
            bypassBittorrent = settings.bypassBittorrent,
            blockUdp443 = settings.blockUdp443,
            blockAdsGeosite = settings.blockAdsGeosite,
            directLan = settings.directLan,
            bypassIran = settings.bypassIran,
            httpProxy = settings.httpProxy,
            httpProxyPort = settings.httpProxyPort,
            autoOptimize = settings.autoOptimize,
            obfuscation = settings.obfuscation,
            muxConcurrency = settings.muxConcurrency,
            muxXudpConcurrency = settings.muxXudpConcurrency,
            muxQuicReject = settings.muxQuicReject,
        ) ?: return false
        val intent = Intent(ctx, ProNetVpnService::class.java).apply {
            action = if (settings.proxyMode == "proxy") {
                ProNetVpnService.ACTION_PROXY_START
            } else {
                ProNetVpnService.ACTION_START
            }
            putExtra(ProNetVpnService.EXTRA_CONFIG, json)
            putExtra(ProNetVpnService.EXTRA_NAME, cfg.name)
            putExtra(ProNetVpnService.EXTRA_ID, cfg.id)
            putExtra(ProNetVpnService.EXTRA_LINK, cfg.link)
            // Harmless if the service does not read it yet; lets a future
            // request-id aware service reject stale starts.
            putExtra(EXTRA_REQUEST_ID, UUID.randomUUID().toString())
        }
        // FGS launch restrictions can reject tile/boot starts on some
        // Android versions; report failure so the tile opens the app
        // instead of crashing.
        return runCatching {
            ContextCompat.startForegroundService(ctx, intent)
            true
        }.getOrDefault(false)
    }

    fun stop(ctx: Context) {
        runCatching {
            ctx.startService(Intent(ctx, ProNetVpnService::class.java).apply {
                action = ProNetVpnService.ACTION_STOP
            })
        }
    }

    const val EXTRA_REQUEST_ID = "requestId"
}

/** Repaint every placed widget from the current [VpnState]. */
internal fun refreshProNetWidgets(ctx: Context) {
    runCatching {
        val manager = AppWidgetManager.getInstance(ctx)
        val ids = manager.getAppWidgetIds(
            ComponentName(ctx, ProNetWidgetProvider::class.java)
        )
        if (ids.isNotEmpty()) {
            ProNetWidgetProvider().onUpdate(ctx, manager, ids)
        }
    }
}

/** Ask the system to rebind the QS tile so its state catches up. */
internal fun requestTileRefresh(ctx: Context) {
    runCatching {
        TileService.requestListeningState(
            ctx, ComponentName(ctx, ProNetTileService::class.java)
        )
    }
}

class ProNetTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        when (VpnState.state.value) {
            ConnState.CONNECTED, ConnState.CONNECTING, ConnState.RECONNECTING ->
                QuickConnect.stop(this)
            ConnState.DISCONNECTING -> Unit
            else -> if (!QuickConnect.start(this)) openApp()
        }
        refreshTile()
        refreshProNetWidgets(this)
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val state = VpnState.state.value
        tile.label = "ProNet"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when (state) {
                ConnState.CONNECTED -> "Connected"
                ConnState.CONNECTING, ConnState.RECONNECTING -> "Connecting"
                ConnState.DISCONNECTING -> "Disconnecting"
                ConnState.ERROR -> "Failed"
                ConnState.DISCONNECTED -> "Off"
            }
        }
        tile.icon = Icon.createWithResource(this, R.drawable.pronet_logo)
        tile.state = when (state) {
            ConnState.CONNECTED, ConnState.CONNECTING, ConnState.RECONNECTING ->
                Tile.STATE_ACTIVE
            ConnState.DISCONNECTING -> Tile.STATE_UNAVAILABLE
            else -> Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }

    private fun openApp() {
        runCatching {
            val intent = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    this, 2, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION") startActivityAndCollapse(intent)
            }
        }
    }
}

class ProNetWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_TOGGLE) {
            val pending = goAsync()
            val appCtx = context.applicationContext
            Thread {
                try {
                    when (VpnState.state.value) {
                        ConnState.CONNECTED, ConnState.CONNECTING,
                        ConnState.RECONNECTING -> QuickConnect.stop(appCtx)
                        ConnState.DISCONNECTING -> Unit
                        else -> if (!QuickConnect.start(appCtx)) {
                            runCatching {
                                appCtx.startActivity(
                                    Intent(appCtx, MainActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    }
                    refreshProNetWidgets(appCtx)
                    requestTileRefresh(appCtx)
                    Thread.sleep(1_400)
                    refreshProNetWidgets(appCtx)
                    requestTileRefresh(appCtx)
                } catch (_: Exception) {
                } finally {
                    pending.finish()
                }
            }.start()
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(
        context: Context, manager: AppWidgetManager, ids: IntArray,
    ) {
        val toggle = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, ProNetWidgetProvider::class.java)
                .setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val state = VpnState.state.value
        val label = when (state) {
            ConnState.CONNECTED -> "Connected"
            ConnState.CONNECTING, ConnState.RECONNECTING -> "Connecting"
            ConnState.DISCONNECTING -> "Disconnecting"
            ConnState.ERROR -> "Failed"
            ConnState.DISCONNECTED -> "Off"
        }
        ids.forEach { id ->
            val opts = manager.getAppWidgetOptions(id)
            val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 80)
            val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 80)
            val density = context.resources.displayMetrics.density
            val sizePx = (minOf(wDp, hDp).coerceIn(56, 320) * density).toInt()
            val views = RemoteViews(context.packageName, R.layout.widget_pronet)
            views.setImageViewBitmap(
                R.id.widget_power,
                renderWidgetButton(sizePx, state, label),
            )
            views.setOnClickPendingIntent(R.id.widget_root, toggle)
            if (Build.VERSION.SDK_INT >= 31) {
                views.setContentDescription(
                    R.id.widget_root,
                    "ProNet VPN $label. Tap to " +
                        if (state == ConnState.CONNECTED) "disconnect" else "connect",
                )
            }
            manager.updateAppWidget(id, views)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int,
        newOptions: android.os.Bundle?,
    ) {
        onUpdate(context, manager, intArrayOf(id))
    }

    /** Square rendered button: circle never stretches when the widget
     *  is resized non-square; gradient face, bright ring when
     *  connected (green), amber while connecting, blue when off,
     *  power glyph + state label drawn inside. */
    private fun renderWidgetButton(size: Int, state: ConnState, label: String): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = size / 2f; val cy = size / 2f
        val r = size * 0.46f
        val (top, mid, bottom, ring) = when (state) {
            ConnState.CONNECTED -> listOf(0xFF35C759.toInt(), 0xFF12805C.toInt(), 0xFF063D2A.toInt(), 0xFF3DFF7A.toInt())
            ConnState.CONNECTING, ConnState.RECONNECTING, ConnState.DISCONNECTING ->
                listOf(0xFFFFC65C.toInt(), 0xFFE8890C.toInt(), 0xFF9A5A00.toInt(), 0xFFFFE3B3.toInt())
            else -> listOf(0xFF6FB1FF.toInt(), 0xFF1D5FE0.toInt(), 0xFF0B2E7A.toInt(), 0xFFBFD9FF.toInt())
        }
        val face = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(cx - r, cy - r, cx + r, cy + r,
                intArrayOf(top, mid, bottom), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawCircle(cx, cy, r, face)
        // soft top highlight
        val hi = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, cy - r, 0f, cy,
                intArrayOf(0x59FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        }
        c.save(); c.clipPath(android.graphics.Path().apply { addCircle(cx, cy, r, android.graphics.Path.Direction.CW) })
        c.drawOval(RectF(cx - r * 0.72f, cy - r * 0.92f, cx + r * 0.72f, cy - r * 0.05f), hi)
        c.restore()
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.035f
            color = ring
        }
        c.drawCircle(cx, cy, r - ringPaint.strokeWidth / 2, ringPaint)
        // power glyph
        val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size * 0.055f
            strokeCap = Paint.Cap.ROUND
            color = Color.WHITE
            setShadowLayer(size * 0.02f, 0f, size * 0.012f, 0x66000000)
        }
        val gr = size * 0.20f; val gy = cy - size * 0.06f
        c.drawArc(RectF(cx - gr, gy - gr, cx + gr, gy + gr), -55f, 290f, false, glyph)
        c.drawLine(cx, gy - gr * 1.25f, cx, gy - gr * 0.25f, glyph)
        // state label
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = size * 0.105f
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            setShadowLayer(size * 0.015f, 0f, size * 0.008f, 0x66000000)
        }
        c.drawText(label, cx, cy + size * 0.34f, text)
        return bmp
    }

    companion object {
        const val ACTION_TOGGLE = "com.pronet.android.WIDGET_TOGGLE"
    }
}

/** Reconnect after boot only when the user enabled auto-connect and
 *  VPN permission is already granted; never opens UI from boot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != "android.intent.action.QUICKBOOT_POWERON"
        ) return
        val pending = goAsync()
        val appCtx = context.applicationContext
        Thread {
            try {
                if (Store.loadSettings(appCtx).autoConnect) {
                    QuickConnect.start(appCtx)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }.start()
    }
}
