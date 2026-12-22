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
        if (VpnService.prepare(ctx) != null) return false
        val cfg = candidate(ctx) ?: return false
        val settings = Store.loadSettings(ctx)
        val outbound = ConfigParser.toOutbound(cfg.link) ?: return false
        val json = XrayConfig.build(
            outbound, settings.customDns,
            ipv6 = settings.ipVersion != "ipv4",
            sniffing = settings.sniffing, mux = settings.mux,
            fragment = settings.fragment,
            bypassLan = settings.routingMode == "bypassLan",
        )
        val intent = Intent(ctx, ProNetVpnService::class.java).apply {
            action = ProNetVpnService.ACTION_START
            putExtra(ProNetVpnService.EXTRA_CONFIG, json)
            putExtra(ProNetVpnService.EXTRA_NAME, cfg.name)
            putExtra(ProNetVpnService.EXTRA_ID, cfg.id)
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
        tile.state = when (state) {
            ConnState.CONNECTED -> Tile.STATE_ACTIVE
            ConnState.CONNECTING, ConnState.RECONNECTING, ConnState.DISCONNECTING ->
                Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "ProNet"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_launcher_monochrome)
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = VpnState.activeConfigName.value ?: when (state) {
                ConnState.CONNECTED -> "Connected"
                ConnState.CONNECTING, ConnState.RECONNECTING -> "Connecting"
                ConnState.ERROR -> "Connection failed"
                else -> "Not connected"
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            tile.contentDescription = "ProNet VPN: ${tile.subtitle ?: state.name}"
        }
        tile.updateTile()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != "android.intent.action.QUICKBOOT_POWERON"
        ) return
        val settings = Store.loadSettings(context)
        if (!settings.autoConnect) return
        // Parsing/building a config can touch disk; keep it off the
        // broadcast's main thread and finish the pending result after.
        val pending = goAsync()
        Thread {
            try {
                QuickConnect.start(context.applicationContext)
            } catch (_: Exception) {
                // No permission/config yet: the app UI handles it on open.
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/**
 * Home-screen widget: a single power button (1x1, resizable). Blue
 * when disconnected, green with a bright ring when connected, amber
 * while connecting. Tapping broadcasts [ACTION_TOGGLE] back to this
 * provider, which toggles through [QuickConnect] — the same path as
 * the QS tile, so VPN permission/config rules are identical; when
 * permission or a config is missing it opens the app instead.
 */
class ProNetWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_TOGGLE) {
            // QuickConnect.start parses a config off disk; keep it off
            // the broadcast thread like BootReceiver does.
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
                    // The service flips state asynchronously; repaint
                    // once more so the button settles on the real state
                    // instead of the pre-toggle one.
                    Thread.sleep(1_400)
                    refreshProNetWidgets(appCtx)
                    requestTileRefresh(appCtx)
                } catch (_: Exception) {
                    // State repaint on next update still applies.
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
        val (bg, label) = when (state) {
            ConnState.CONNECTED ->
                R.drawable.widget_bg_connected to "Connected"
            ConnState.CONNECTING, ConnState.RECONNECTING ->
                R.drawable.widget_bg_connecting to "Connecting"
            ConnState.DISCONNECTING ->
                R.drawable.widget_bg_connecting to "Disconnecting"
            ConnState.ERROR ->
                R.drawable.widget_bg_disconnected to "Failed"
            ConnState.DISCONNECTED ->
                R.drawable.widget_bg_disconnected to "Off"
        }
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_pronet)
            views.setInt(R.id.widget_power, "setBackgroundResource", bg)
            views.setTextViewText(R.id.widget_state, label)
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

    companion object {
        const val ACTION_TOGGLE = "com.pronet.android.WIDGET_TOGGLE"
    }
}
