package com.pronet.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

/**
 * Design tokens extracted from the approved design page (docs/index.html).
 * Same colors, radii and spacing so the app matches the approved design page.
 */
data class Tokens(
    val dark: Boolean,
    val label: Color,
    val label2: Color,
    val label3: Color,
    val accent: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
    val glassSurface: Color,
    val glassSurfaceSoft: Color,
    val hairline: Color,
    val powerFace: Color,
    val powerHalo: Color,
    val powerInk: Color,
    val toggleOff: Color,
    val toggleOn: Color,
    val section: Color,
    val segBg: Color,
    val lensBg: Color,
    val tabbarBg: Color,
    val sheetBg: Color,
    val fieldBg: Color,
    val rowActive: Color,
    val rowSelected: Color,
    val chipDownBg: Color,
    val chipDownInk: Color,
    val chipUpBg: Color,
    val chipUpInk: Color,
    val usageTrack: Color,
    val cardSurface: Color,
    val cardBorder: Color,
)

fun tokens(dark: Boolean): Tokens = if (!dark) Tokens(
    dark = false,
    label = Color(0xFF14161C),
    label2 = Color(0xFF14161C).copy(alpha = 0.72f),
    label3 = Color(0xFF14161C).copy(alpha = 0.60f),
    accent = Color(0xFF0A63D8),
    green = Color(0xFF2F9E44),
    amber = Color(0xFFE8890C),
    red = Color(0xFFE03131),
    glassSurface = Color(0xFFDCE9FD).copy(alpha = 0.55f),
    glassSurfaceSoft = Color(0xFFDCE9FD).copy(alpha = 0.38f),
    hairline = Color(0xFF14161C).copy(alpha = 0.09f),
    powerFace = Color(0xFF2E7CF6),
    powerHalo = Color(0xFF9CC4FF).copy(alpha = 0.45f),
    powerInk = Color.White,
    toggleOff = Color(0xFF788296).copy(alpha = 0.32f),
    toggleOn = Color(0xFF3291FF),
    section = Color(0xFF4A5A78),
    segBg = Color(0xFF788CB4).copy(alpha = 0.16f),
    lensBg = Color(0xFFB9D4FB).copy(alpha = 0.92f),
    tabbarBg = Color(0xFFDCE9FD).copy(alpha = 0.55f),
    sheetBg = Color(0xFFF4F8FF).copy(alpha = 0.97f),
    fieldBg = Color(0xFF788CB4).copy(alpha = 0.14f),
    rowActive = Color.White.copy(alpha = 0.35f),
    rowSelected = Color(0xFFC4D8FA).copy(alpha = 0.50f),
    chipDownBg = Color(0xFFAAC4EE).copy(alpha = 0.55f),
    chipDownInk = Color(0xFF2C4A7C),
    chipUpBg = Color(0xFFBCE4C8).copy(alpha = 0.60f),
    chipUpInk = Color(0xFF1E6B3A),
    usageTrack = Color(0xFF788CB4).copy(alpha = 0.20f),
    cardSurface = Color(0xFFEAF1FE).copy(alpha = 0.94f),
    cardBorder = Color(0xFF2E5AA8).copy(alpha = 0.16f),
) else Tokens(
    dark = true,
    label = Color(0xFFF2F5FB),
    label2 = Color(0xFFE8EEFA).copy(alpha = 0.75f),
    label3 = Color(0xFFE8EEFA).copy(alpha = 0.62f),
    accent = Color(0xFF5EA9FF),
    green = Color(0xFF3DDC74),
    amber = Color(0xFFF5A83D),
    red = Color(0xFFFF6B6B),
    glassSurface = Color(0xFF1D3A73).copy(alpha = 0.62f),
    glassSurfaceSoft = Color(0xFF1D3A73).copy(alpha = 0.46f),
    hairline = Color(0xFF8FB6FF).copy(alpha = 0.16f),
    powerFace = Color(0xFF2E7CF6),
    powerHalo = Color(0xFF1D4FA3).copy(alpha = 0.42f),
    powerInk = Color.White,
    toggleOff = Color(0xFF96A5C3).copy(alpha = 0.30f),
    toggleOn = Color(0xFF3291FF),
    section = Color(0xFF9DB1D4),
    segBg = Color(0xFF8CA0C8).copy(alpha = 0.16f),
    lensBg = Color(0xFF3D6FD1).copy(alpha = 0.78f),
    tabbarBg = Color(0xFF1D3A73).copy(alpha = 0.58f),
    sheetBg = Color(0xFF0E1E48).copy(alpha = 0.98f),
    fieldBg = Color(0xFF8CA0C8).copy(alpha = 0.16f),
    rowActive = Color.White.copy(alpha = 0.08f),
    rowSelected = Color(0xFF2E6BE0).copy(alpha = 0.42f),
    chipDownBg = Color(0xFF5082DC).copy(alpha = 0.34f),
    chipDownInk = Color(0xFFBCD6FF),
    chipUpBg = Color(0xFF3CAA69).copy(alpha = 0.30f),
    chipUpInk = Color(0xFFA9E8C0),
    usageTrack = Color(0xFF96AAD2).copy(alpha = 0.22f),
    cardSurface = Color(0xFF142C63).copy(alpha = 0.95f),
    cardBorder = Color(0xFF9CC4FF).copy(alpha = 0.20f),
)

val LocalTokens = staticCompositionLocalOf<Tokens> { tokens(false) }
val LocalBackdrop = staticCompositionLocalOf<Backdrop> { error("No backdrop provided") }

/** When true, glass becomes a cheap translucent surface (no blur/lens). */
val LocalPerformanceMode = staticCompositionLocalOf { false }

/**
 * Bottom padding scrollable content needs so the floating tab bar
 * (66dp tall, 16dp above the navigation bar) never covers the last
 * card on short screens, where the gesture-bar inset adds on top.
 */
val BottomNavClearance = 132.dp

/** Invisible 48dp minimum touch target without changing the drawn size. */
fun Modifier.minTouchTarget(): Modifier = this.sizeIn(minWidth = 48.dp, minHeight = 48.dp)

/**
 * Real liquid glass via Kyant0/AndroidLiquidGlass (Apache-2.0):
 * refraction (lens) + blur + vibrancy over the recorded background layer,
 * the same material family as the page, rendered natively.
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(26.dp),
    surface: Color? = null,
    lensHeight: Dp = 12.dp,
    lensAmount: Dp = 24.dp,
): Modifier {
    val tk = LocalTokens.current
    val backdrop = LocalBackdrop.current
    val surf = surface ?: tk.glassSurface
    if (LocalPerformanceMode.current) {
        // Cheap path stays cheap: a static vertical sheen, no blur/lens.
        return this
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(surf, surf.copy(alpha = (surf.alpha * 0.82f).coerceIn(0f, 1f)))
                )
            )
            .border(0.5.dp, tk.cardBorder, shape)
    }
    return this
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(5f.dp.toPx())
                if (size.isSpecified) lens(lensHeight.toPx(), lensAmount.toPx())
            },
            onDrawSurface = {
                drawRect(surf)
                // Top-lit sheen, like the web page's glass highlight.
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (tk.dark) 0.13f else 0.34f),
                            Color.Transparent,
                        )
                    )
                )
            },
        )
        .border(
            0.5.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (tk.dark) 0.30f else 0.85f),
                    Color.White.copy(alpha = if (tk.dark) 0.08f else 0.35f),
                )
            ),
            shape,
        )
}


/**
 * Solid card surface for content (Home cards, server groups, settings
 * groups). Liquid glass stays on header, nav, controls and sheets only,
 * matching the design page without stacking glass on glass.
 */
@Composable
fun Modifier.solidCard(shape: Shape = RoundedCornerShape(26.dp)): Modifier {
    val tk = LocalTokens.current
    // Blue glass gradient matching the web cards (bright top-left,
    // deep navy bottom-right in dark; pale blue in light). A static
    // brush, so performance mode pays nothing extra for it.
    val brush = if (tk.dark) Brush.linearGradient(
        listOf(Color(0xFF1E3E7E), Color(0xFF122A5E), Color(0xFF0C1E47))
    ) else Brush.linearGradient(
        listOf(Color(0xFFFFFFFF), Color(0xFFE9F1FE))
    )
    return this
        .clip(shape)
        .background(brush)
        .border(
            0.7.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (tk.dark) 0.28f else 0.90f),
                    tk.cardBorder,
                )
            ),
            shape,
        )
}

/** Page ground: soft color fields over a near-white / deep blue-black base. */
@Composable
fun ProNetBackground(content: @Composable () -> Unit) {
    val tk = LocalTokens.current
    val performance = LocalPerformanceMode.current
    // Performance mode records no graphics layer at all: nothing
    // refracts, so the layer would be pure cost.
    val backdrop: Backdrop = androidx.compose.runtime.key(performance) {
        if (performance) emptyBackdrop() else rememberLayerBackdrop()
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .then(
                    if (performance) Modifier
                    else Modifier.layerBackdrop(
                        backdrop as com.kyant.backdrop.backdrops.LayerBackdrop
                    )
                )
                .background(
                Brush.verticalGradient(
                    if (tk.dark) listOf(Color(0xFF071331), Color(0xFF050B20), Color(0xFF04081A))
                    else listOf(Color(0xFFEAF1FE), Color(0xFFFBFCFE), Color(0xFFF0F5FD))
                )
            )
        ) {
            if (!performance) {
                // Static radial glows the glass refracts, like the web
                // page's blue field. One canvas, no blur pass; skipped
                // entirely in performance mode.
                Canvas(Modifier.fillMaxSize()) {
                    val glow = if (tk.dark) Color(0xFF1D5FE0) else Color(0xFF9CC4FF)
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(
                                glow.copy(alpha = if (tk.dark) 0.34f else 0.30f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.82f, size.height * 0.06f),
                            radius = size.width * 0.85f,
                        ),
                        radius = size.width * 0.85f,
                        center = Offset(size.width * 0.82f, size.height * 0.06f),
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(
                                glow.copy(alpha = if (tk.dark) 0.20f else 0.18f),
                                Color.Transparent,
                            ),
                            center = Offset(size.width * 0.08f, size.height * 0.88f),
                            radius = size.width * 0.75f,
                        ),
                        radius = size.width * 0.75f,
                        center = Offset(size.width * 0.08f, size.height * 0.88f),
                    )
                }
            }
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop) { content() }
    }
}

/** Small stroke icons matching the page's inline SVGs (24 viewBox paths). */
@Composable
fun StrokeIcon(
    paths: List<String>,
    color: Color,
    size: Dp = 22.dp,
    strokeWidth: Float = 2.1f,
    filled: Boolean = false,
    modifierFlip: Boolean = false,
    contentDescription: String? = null,
) {
    // Parse once per icon+size, not on every draw: parseSvgPath runs a
    // Regex over the path data, and icons redraw on every scroll /
    // animation frame, which was a steady CPU tax across all screens.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val parsed = androidx.compose.runtime.remember(paths, size, density) {
        val s = with(density) { size.toPx() } / 24f
        paths.map { parseSvgPath(it, s) }
    }
    Canvas(
        Modifier.size(size)
            .then(
                if (contentDescription != null) Modifier.semantics {
                    this.contentDescription = contentDescription
                } else Modifier
            )
            .then(
            if (modifierFlip) Modifier.graphicsLayer(scaleX = -1f) else Modifier
        )
    ) {
        val s = this.size.minDimension / 24f
        parsed.forEach { p ->
            if (filled) drawPath(p, color)
            else drawPath(p, color, style = Stroke(strokeWidth * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Minimal SVG path parser: M L H V C A Z, absolute and relative, arcs approximated. */
fun parseSvgPath(d: String, scale: Float): Path {
    val path = Path()
    val tokens = Regex("[MLHVCQSTAZmlhvcqstaz]|-?\\d*\\.?\\d+(?:e-?\\d+)?").findAll(d).map { it.value }.toList()
    var i = 0
    var cmd = 'M'
    var cx = 0f; var cy = 0f; var sx = 0f; var sy = 0f
    var pcx = 0f; var pcy = 0f; var pqx = 0f; var pqy = 0f; var prevCmd = ' '
    fun num(): Float = if (i < tokens.size && tokens[i][0].let { it.isDigit() || it == '-' || it == '.' }) tokens[i++].toFloat() else 0f
    fun hasNum(): Boolean = i < tokens.size && tokens[i][0].let { it.isDigit() || it == '-' || it == '.' }
    while (i < tokens.size) {
        if (tokens[i][0].isLetter()) { cmd = tokens[i][0]; i++ }
        when (cmd) {
            'M', 'm' -> {
                val rel = cmd == 'm'
                var first = true
                while (hasNum()) {
                    var x = num(); var y = num()
                    if (rel) { x += cx; y += cy }
                    if (first) { path.moveTo(x * scale, y * scale); sx = x; sy = y; first = false }
                    else path.lineTo(x * scale, y * scale)
                    cx = x; cy = y
                }
                cmd = if (rel) 'l' else 'L'
            }
            'L', 'l' -> while (hasNum()) {
                var x = num(); var y = num()
                if (cmd == 'l') { x += cx; y += cy }
                path.lineTo(x * scale, y * scale); cx = x; cy = y
            }
            'H', 'h' -> while (hasNum()) {
                var x = num(); if (cmd == 'h') x += cx
                path.lineTo(x * scale, cy * scale); cx = x
            }
            'V', 'v' -> while (hasNum()) {
                var y = num(); if (cmd == 'v') y += cy
                path.lineTo(cx * scale, y * scale); cy = y
            }
            'C', 'c' -> while (hasNum()) {
                var x1 = num(); var y1 = num(); var x2 = num(); var y2 = num(); var x = num(); var y = num()
                if (cmd == 'c') { x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy }
                path.cubicTo(x1 * scale, y1 * scale, x2 * scale, y2 * scale, x * scale, y * scale)
                pcx = x2; pcy = y2; cx = x; cy = y
            }
            'A', 'a' -> while (hasNum()) {
                val rx = num(); val ry = num(); num(); val large = num(); val sweep = num()
                var x = num(); var y = num()
                if (cmd == 'a') { x += cx; y += cy }
                arcTo(path, cx, cy, x, y, rx, ry, large > 0.5f, sweep > 0.5f, scale)
                cx = x; cy = y
            }
            'Q', 'q' -> while (hasNum()) {
                var x1 = num(); var y1 = num(); var x = num(); var y = num()
                if (cmd == 'q') { x1 += cx; y1 += cy; x += cx; y += cy }
                path.quadraticBezierTo(x1 * scale, y1 * scale, x * scale, y * scale)
                pqx = x1; pqy = y1; cx = x; cy = y
            }
            'S', 's' -> while (hasNum()) {
                var x2 = num(); var y2 = num(); var x = num(); var y = num()
                if (cmd == 's') { x2 += cx; y2 += cy; x += cx; y += cy }
                val x1 = if (prevCmd in "CcSs") 2 * cx - pcx else cx
                val y1 = if (prevCmd in "CcSs") 2 * cy - pcy else cy
                path.cubicTo(x1 * scale, y1 * scale, x2 * scale, y2 * scale, x * scale, y * scale)
                pcx = x2; pcy = y2; cx = x; cy = y; prevCmd = cmd
            }
            'T', 't' -> while (hasNum()) {
                var x = num(); var y = num()
                if (cmd == 't') { x += cx; y += cy }
                val x1 = if (prevCmd in "QqTt") 2 * cx - pqx else cx
                val y1 = if (prevCmd in "QqTt") 2 * cy - pqy else cy
                path.quadraticBezierTo(x1 * scale, y1 * scale, x * scale, y * scale)
                pqx = x1; pqy = y1; cx = x; cy = y; prevCmd = cmd
            }
            'Z', 'z' -> { path.close(); cx = sx; cy = sy }
            else -> i++
        }
        if (cmd !in "SsTt") prevCmd = cmd
    }
    return path
}

private fun arcTo(
    path: Path, x1: Float, y1: Float, x2: Float, y2: Float,
    rxIn: Float, ryIn: Float, largeArc: Boolean, sweep: Boolean, scale: Float,
) {
    var rx = kotlin.math.abs(rxIn); var ry = kotlin.math.abs(ryIn)
    if (rx == 0f || ry == 0f) { path.lineTo(x2 * scale, y2 * scale); return }
    val dx = (x1 - x2) / 2; val dy = (y1 - y2) / 2
    val lambda = dx * dx / (rx * rx) + dy * dy / (ry * ry)
    if (lambda > 1) { val f = kotlin.math.sqrt(lambda); rx *= f; ry *= f }
    val sign = if (largeArc != sweep) 1f else -1f
    val num = rx * rx * ry * ry - rx * rx * dy * dy - ry * ry * dx * dx
    val den = rx * rx * dy * dy + ry * ry * dx * dx
    val co = sign * kotlin.math.sqrt(maxOf(0f, num / den))
    val cxp = co * rx * dy / ry; val cyp = -co * ry * dx / rx
    val cx = cxp + (x1 + x2) / 2; val cy = cyp + (y1 + y2) / 2
    fun angle(ux: Float, uy: Float, vx: Float, vy: Float): Float {
        val dot = (ux * vx + uy * vy) / (kotlin.math.hypot(ux, uy) * kotlin.math.hypot(vx, vy))
        var a = kotlin.math.acos(dot.coerceIn(-1f, 1f))
        if (ux * vy - uy * vx < 0) a = -a
        return a
    }
    val ux = (dx - cxp) / rx; val uy = (dy - cyp) / ry
    val vx = (-dx - cxp) / rx; val vy = (-dy - cyp) / ry
    val start = angle(1f, 0f, ux, uy)
    var delta = angle(ux, uy, vx, vy)
    if (!sweep && delta > 0) delta -= (2 * Math.PI).toFloat()
    if (sweep && delta < 0) delta += (2 * Math.PI).toFloat()
    path.arcTo(
        androidx.compose.ui.geometry.Rect(
            (cx - rx) * scale, (cy - ry) * scale, (cx + rx) * scale, (cy + ry) * scale
        ),
        Math.toDegrees(start.toDouble()).toFloat(),
        Math.toDegrees(delta.toDouble()).toFloat(),
        false,
    )
}

object Icons {
    val power = listOf("M12 3.2v7.6", "M6.3 6.1a8.2 8.2 0 1 0 11.4 0")
    val pause = listOf("M9 5v14M15 5v14")
    val play = listOf("M8 5.5v13l10-6.5Z")
    val servers = listOf("M4 6.5h16M4 12h16M4 17.5h16", "M7 6.5h.01M7 12h.01M7 17.5h.01")
    val home = listOf("M4 11.2 12 4l8 7.2", "M6.5 9.8V20h11V9.8")
    val settings = listOf(
        "M12 8.8C13.8 8.8 15.2 10.2 15.2 12C15.2 13.8 13.8 15.2 12 15.2C10.2 15.2 8.8 13.8 8.8 12C8.8 10.2 10.2 8.8 12 8.8Z",
        "M19 12a7 7 0 0 0-.1-1.2l2-1.6-2-3.4-2.4 1a7 7 0 0 0-2-1.2L14 3h-4l-.5 2.6a7 7 0 0 0-2 1.2l-2.4-1-2 3.4 2 1.6A7 7 0 0 0 5 12c0 .4 0 .8.1 1.2l-2 1.6 2 3.4 2.4-1a7 7 0 0 0 2 1.2L10 21h4l.5-2.6a7 7 0 0 0 2-1.2l2.4 1 2-3.4-2-1.6c.07-.4.1-.8.1-1.2Z"
    )
    val plus = listOf("M12 5v14M5 12h14")
    val dots = listOf("M12 5h.01M12 12h.01M12 19h.01")
    val chevR = listOf("m9 5 7 7-7 7")
    val check = listOf("m5 12.5 4.5 4.5L19 7.5")
    val globe = listOf(
        "M12 3.4C16.7 3.4 20.6 7.3 20.6 12C20.6 16.7 16.7 20.6 12 20.6C7.3 20.6 3.4 16.7 3.4 12C3.4 7.3 7.3 3.4 12 3.4Z",
        "M3.4 12h17.2M12 3.4c2.4 2.3 3.6 5.2 3.6 8.6s-1.2 6.3-3.6 8.6c-2.4-2.3-3.6-5.2-3.6-8.6s1.2-6.3 3.6-8.6Z"
    )
    val down = listOf("M12 3.5v11", "m7 10 5 5 5-5", "M4.5 19.5h15")
    val up = listOf("M12 14.5v-11", "m7 8.5 5-5 5 5", "M4.5 19.5h15")
    val qr = listOf(
        "M4 4h6v6H4Z", "M14 4h6v6h-6Z", "M4 14h6v6H4Z",
        "M14 14h3v3h-3Z", "M20 14v.01M14 20v.01M20 20v.01"
    )
    val clip = listOf("M9 5H7a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2", "M9 3h6v4H9Z")
    val link = listOf("M10 14a4 4 0 0 0 6 0l3-3a4 4 0 1 0-6-6l-1.5 1.5", "M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 1 0 6 6L12.5 17.5")
    val file = listOf("M7 3h7l4 4v14H7Z", "M14 3v4h4")
    val bolt = listOf("M13 2 4.5 13.5H11L9.5 22 19 10h-6.5L13 2Z")
    val shield = listOf("M12 3 5 5.8v5.4c0 4.6 3 7.7 7 9.3 4-1.6 7-4.7 7-9.3V5.8L12 3Z")
    val shieldCheck = shield + "m9 11.5 2.2 2.2L15.5 9.4"
    val split = listOf("M4 7h13M4 17h13", "M19 4.8a2.2 2.2 0 1 0 0 4.4 2.2 2.2 0 0 0 0-4.4Z", "M5 14.8a2.2 2.2 0 1 0 0 4.4 2.2 2.2 0 0 0 0-4.4Z")
    val bars = listOf("M4 18V9M10 18V5M16 18v-7M21 18H3")
    val refresh = listOf("M20 12a8 8 0 1 1-2.3-5.6", "M20 3v4h-4")
    val lock = listOf("M5 10.5h14V20H5Z", "M8 10.5V8a4 4 0 0 1 8 0v2.5")
    val chat = listOf("M21 11.5a8.5 8.5 0 0 1-12.4 7.5L3 21l2-5.6A8.5 8.5 0 1 1 21 11.5Z")
    val pulse = listOf("M4 13h4l2.5-6 4 11L17 13h3")
    val exportIcon = listOf("M12 15V4M12 4 8 8M12 4l4 4", "M5 13v5a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-5")
    val importIcon = listOf("M12 4v11M12 15l-4-4M12 15l4-4", "M5 17v2a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-2")
    val trash = listOf("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13")
    val edit = listOf("M4 20h4L19.5 8.5a2.1 2.1 0 0 0-3-3L5 17Z", "m13.5 6.5 3 3")
    val copy = listOf("M9 9h11v11H9Z", "M5 15V4h11")
    val pin = listOf("M9 4h6l-1 7 3 3H7l3-3Z", "M12 14v7")
    val star = listOf("m12 3.5 2.6 5.3 5.9.9-4.3 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8L3.5 9.7l5.9-.9Z")
    val sort = listOf("M7 4v13M7 17l-3.5-3.5M7 17l3.5-3.5", "M17 20V7M17 7l-3.5 3.5M17 7l3.5 3.5")
    val gauge = listOf("M4 14a8 8 0 1 1 16 0", "M12 14l4-4", "M4 18h16")
    val listIcon = listOf("M6 4h12M6 9h12M6 14h8M6 19h6")
    val haptic = listOf("M9 5v14M15 5v14M5.5 8.5v7M18.5 8.5v7")
    val proto = listOf("M12 3v3M12 18v3M3 12h3M18 12h3", "M12 8.6C13.9 8.6 15.4 10.1 15.4 12C15.4 13.9 13.9 15.4 12 15.4C10.1 15.4 8.6 13.9 8.6 12C8.6 10.1 10.1 8.6 12 8.6Z")
    val info = listOf("M12 3.4C16.7 3.4 20.6 7.3 20.6 12C20.6 16.7 16.7 20.6 12 20.6C7.3 20.6 3.4 16.7 3.4 12C3.4 7.3 7.3 3.4 12 3.4Z", "M12 11v5M12 7.8h.01")
    val search = listOf("M11 5C14.3 5 17 7.7 17 11C17 14.3 14.3 17 11 17C7.7 17 5 14.3 5 11C5 7.7 7.7 5 11 5Z", "m20 20-4.3-4.3")
    val close = listOf("M6 6l12 12M18 6 6 18")
    val share = listOf("M12 15V4M12 4 8 8M12 4l4 4", "M5 13v5a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-5")
    val moon = listOf("M20 14.5A8.5 8.5 0 1 1 9.5 4a7 7 0 0 0 10.5 10.5Z")
    val database = listOf("M12 3.5C16.4 3.5 20 5 20 6.8C20 8.6 16.4 10.1 12 10.1C7.6 10.1 4 8.6 4 6.8C4 5 7.6 3.5 12 3.5Z","M4 6.8v10.4c0 1.8 3.6 3.3 8 3.3s8-1.5 8-3.3V6.8","M4 12c0 1.8 3.6 3.3 8 3.3s8-1.5 8-3.3")
    val language = listOf("M4 6h9M8.5 4v2c0 4-2.5 7.5-5.5 9.5M6 8.5c1.2 2.8 3.8 5.4 7 6.5","M13 20l4.5-10L22 20M14.8 16h5.4")
    val dns = listOf("M5 4h14v6H5Z","M5 14h14v6H5Z","M8 7h.01M8 17h.01")
    val ip = listOf("M12 21s-6.5-5.3-6.5-10.2C5.5 7 8.4 4.5 12 4.5s6.5 2.5 6.5 6.3C18.5 15.7 12 21 12 21Z","M12 13.2C13.2 13.2 14.2 12.2 14.2 11C14.2 9.8 13.2 8.8 12 8.8C10.8 8.8 9.8 9.8 9.8 11C9.8 12.2 10.8 13.2 12 13.2Z")
    val download = listOf("M12 4v11M12 15l-4.5-4.5M12 15l4.5-4.5","M4.5 19.5h15")
    val route = listOf("M6 19C6 19 6 12 12 12s6-3 6-7","M6 21.2C7.2 21.2 8.2 20.2 8.2 19C8.2 17.8 7.2 16.8 6 16.8C4.8 16.8 3.8 17.8 3.8 19C3.8 20.2 4.8 21.2 6 21.2Z","M18 7.2C19.2 7.2 20.2 6.2 20.2 5C20.2 3.8 19.2 2.8 18 2.8C16.8 2.8 15.8 3.8 15.8 5C15.8 6.2 16.8 7.2 18 7.2Z")
}
