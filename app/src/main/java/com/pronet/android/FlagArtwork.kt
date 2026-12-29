package com.pronet.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Circular flag artwork drawn in code (our own simplified vector
 * flags, no third-party assets or emoji). Full-bleed circle like the
 * reference design: the flag fills the whole badge.
 */
@Composable
internal fun FlagArtwork(code: String, size: Dp = 46.dp) {
    Canvas(Modifier.size(size).clip(CircleShape)) {
        drawFlag(code.uppercase())
    }
}

private fun DrawScope.hStripes(colors: List<Color>) {
    val h = size.height / colors.size
    colors.forEachIndexed { i, c ->
        drawRect(c, Offset(0f, i * h), Size(size.width, h + 1f))
    }
}

private fun DrawScope.vStripes(colors: List<Color>) {
    val w = size.width / colors.size
    colors.forEachIndexed { i, c ->
        drawRect(c, Offset(i * w, 0f), Size(w + 1f, size.height))
    }
}

private fun DrawScope.hStripes(a: Color, b: Color) = hStripes(listOf(a, b))
private fun DrawScope.hStripes(a: Color, b: Color, c: Color) = hStripes(listOf(a, b, c))
private fun DrawScope.hStripes(a: Color, b: Color, c: Color, d: Color, e: Color) =
    hStripes(listOf(a, b, c, d, e))
private fun DrawScope.vStripes(a: Color, b: Color, c: Color) = vStripes(listOf(a, b, c))
private fun DrawScope.vStripes(a: Color, b: Color, c: Color, d: Color) =
    vStripes(listOf(a, b, c, d))

private fun DrawScope.nordicCross(bg: Color, cross: Color, inner: Color? = null) {
    drawRect(bg)
    val cx = size.width * 0.36f
    val t = size.width * 0.20f
    drawRect(cross, Offset(cx - t / 2, 0f), Size(t, size.height))
    drawRect(cross, Offset(0f, size.height / 2 - t / 2), Size(size.width, t))
    if (inner != null) {
        val t2 = size.width * 0.10f
        drawRect(inner, Offset(cx - t2 / 2, 0f), Size(t2, size.height))
        drawRect(inner, Offset(0f, size.height / 2 - t2 / 2), Size(size.width, t2))
    }
}

private fun DrawScope.disc(color: Color, cx: Float = 0.5f, cy: Float = 0.5f, r: Float = 0.30f) {
    drawCircle(color, size.width * r, Offset(size.width * cx, size.height * cy))
}

private fun DrawScope.star(color: Color, cx: Float, cy: Float, r: Float) {
    val path = Path()
    for (i in 0 until 10) {
        val angle = -PI / 2 + i * PI / 5
        val rad = if (i % 2 == 0) r else r * 0.45f
        val x = size.width * cx + (rad * cos(angle)).toFloat() * size.width
        val y = size.height * cy + (rad * sin(angle)).toFloat() * size.height
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}

private fun DrawScope.crescent(bg: Color, fg: Color) {
    drawRect(bg)
    disc(fg, 0.42f, 0.5f, 0.32f)
    disc(bg, 0.50f, 0.5f, 0.26f)
    star(fg, 0.64f, 0.5f, 0.13f)
}

private fun DrawScope.unionJack() {
    drawRect(Color(0xFF012169))
    val w = size.width; val h = size.height
    // White diagonals, then red diagonals offset (simplified).
    drawLine(Color.White, Offset(0f, 0f), Offset(w, h), w * 0.20f)
    drawLine(Color.White, Offset(w, 0f), Offset(0f, h), w * 0.20f)
    drawLine(Color(0xFFC8102E), Offset(0f, 0f), Offset(w, h), w * 0.07f)
    drawLine(Color(0xFFC8102E), Offset(w, 0f), Offset(0f, h), w * 0.07f)
    // White then red cross.
    drawRect(Color.White, Offset(w * 0.36f, 0f), Size(w * 0.28f, h))
    drawRect(Color.White, Offset(0f, h * 0.36f), Size(w, h * 0.28f))
    drawRect(Color(0xFFC8102E), Offset(w * 0.41f, 0f), Size(w * 0.18f, h))
    drawRect(Color(0xFFC8102E), Offset(0f, h * 0.41f), Size(w, h * 0.18f))
}

private fun DrawScope.usa() {
    val stripeH = size.height / 13f
    for (i in 0 until 13) {
        drawRect(
            if (i % 2 == 0) Color(0xFFB22234) else Color.White,
            Offset(0f, i * stripeH), Size(size.width, stripeH + 1f),
        )
    }
    drawRect(Color(0xFF3C3B6E), Offset(0f, 0f), Size(size.width * 0.46f, stripeH * 7))
    for (row in 0 until 5) for (col in 0 until 6) {
        disc(
            Color.White,
            0.045f + col * 0.075f, 0.055f + row * 0.105f, 0.020f,
        )
    }
}

private fun DrawScope.drawFlag(code: String) {
    val white = Color.White
    when (code) {
        "DE" -> hStripes(Color(0xFF151515), Color(0xFFDD0000), Color(0xFFFFCC00))
        "NL", "LU" -> hStripes(Color(0xFFAE1C28), white, Color(0xFF21468B))
        "FR" -> vStripes(Color(0xFF0055A4), white, Color(0xFFEF4135))
        "IT" -> vStripes(Color(0xFF009246), white, Color(0xFFCE2B37))
        "BE" -> vStripes(Color(0xFF151515), Color(0xFFFFD90C), Color(0xFFEF3340))
        "RO" -> vStripes(Color(0xFF002B7F), Color(0xFFFCD116), Color(0xFFCE1126))
        "IE" -> vStripes(Color(0xFF169B62), white, Color(0xFFFF883E))
        "FI" -> nordicCross(white, Color(0xFF002F6C))
        "SE" -> nordicCross(Color(0xFF006AA7), Color(0xFFFECC00))
        "NO" -> nordicCross(Color(0xFFBA0C2F), white, Color(0xFF00205B))
        "DK" -> nordicCross(Color(0xFFC8102E), white)
        "IS" -> nordicCross(Color(0xFF02529C), white, Color(0xFFDC1E35))
        "TR" -> crescent(Color(0xFFE30A17), white)
        "PK" -> {
            drawRect(Color(0xFF01411C))
            drawRect(white, size = Size(size.width * 0.25f, size.height))
            disc(white, 0.60f, 0.5f, 0.26f)
            disc(Color(0xFF01411C), 0.67f, 0.46f, 0.22f)
            star(white, 0.74f, 0.34f, 0.10f)
        }
        "AE" -> {
            hStripes(Color(0xFF00732F), white, Color(0xFF151515))
            drawRect(Color(0xFFFF0000), size = Size(size.width * 0.34f, size.height))
        }
        "KW" -> {
            hStripes(Color(0xFF007A3D), white, Color(0xFFCE1126))
            val path = Path().apply {
                moveTo(0f, 0f); lineTo(size.width * 0.34f, size.height * 0.34f)
                lineTo(size.width * 0.34f, size.height * 0.66f); lineTo(0f, size.height)
                close()
            }
            drawPath(path, Color(0xFF151515))
        }
        "QA" -> {
            drawRect(white)
            drawRect(Color(0xFF8A1538), Offset(size.width * 0.38f, 0f), Size(size.width * 0.62f, size.height))
        }
        "SA" -> {
            drawRect(Color(0xFF165D31))
            drawRect(white, Offset(size.width * 0.18f, size.height * 0.42f), Size(size.width * 0.64f, size.height * 0.10f))
            drawRect(white, Offset(size.width * 0.24f, size.height * 0.62f), Size(size.width * 0.52f, size.height * 0.06f))
        }
        "JP" -> { drawRect(white); disc(Color(0xFFBC002D), r = 0.30f) }
        "KR" -> {
            drawRect(white)
            disc(Color(0xFFCD2E3A), 0.5f, 0.5f, 0.30f)
            drawArc(Color(0xFF0047A0), 0f, 180f, true,
                Offset(size.width * 0.20f, size.height * 0.20f),
                Size(size.width * 0.60f, size.height * 0.60f))
        }
        "US" -> usa()
        "GB" -> unionJack()
        "CA" -> {
            vStripes(Color(0xFFFF0000), white, white, Color(0xFFFF0000))
            star(Color(0xFFFF0000), 0.5f, 0.5f, 0.24f)
        }
        "CH" -> {
            drawRect(Color(0xFFDA291C))
            drawRect(white, Offset(size.width * 0.42f, size.height * 0.20f), Size(size.width * 0.16f, size.height * 0.60f))
            drawRect(white, Offset(size.width * 0.20f, size.height * 0.42f), Size(size.width * 0.60f, size.height * 0.16f))
        }
        "ES" -> {
            drawRect(Color(0xFFAA151B))
            drawRect(Color(0xFFF1BF00), Offset(0f, size.height * 0.25f), Size(size.width, size.height * 0.50f))
        }
        "PL" -> hStripes(white, Color(0xFFDC143C))
        "AT" -> hStripes(Color(0xFFED2939), white, Color(0xFFED2939))
        "HU" -> hStripes(Color(0xFFCE2939), white, Color(0xFF477050))
        "BG" -> hStripes(white, Color(0xFF00966E), Color(0xFFD62612))
        "LT" -> hStripes(Color(0xFFFDB913), Color(0xFF006A44), Color(0xFFC1272D))
        "LV" -> {
            drawRect(Color(0xFF9E3039))
            drawRect(white, Offset(0f, size.height * 0.40f), Size(size.width, size.height * 0.20f))
        }
        "EE" -> hStripes(Color(0xFF0072CE), Color(0xFF151515), white)
        "UA" -> hStripes(Color(0xFF005BBB), Color(0xFFFFD500))
        "RU" -> hStripes(white, Color(0xFF0039A6), Color(0xFFD52B1E))
        "IR" -> {
            hStripes(Color(0xFF239F40), white, Color(0xFFDA0000))
            disc(Color(0xFFDA0000), r = 0.13f)
        }
        "IQ" -> {
            hStripes(Color(0xFFCE1126), white, Color(0xFF151515))
            drawRect(Color(0xFF007A3D), Offset(size.width * 0.36f, size.height * 0.44f), Size(size.width * 0.28f, size.height * 0.12f))
        }
        "EG" -> {
            hStripes(Color(0xFFCE1126), white, Color(0xFF151515))
            disc(Color(0xFFC09300), r = 0.12f)
        }
        "IN" -> {
            hStripes(Color(0xFFFF9933), white, Color(0xFF138808))
            drawCircle(Color(0xFF000080), size.width * 0.14f,
                Offset(size.width / 2, size.height / 2), style = Stroke(size.width * 0.035f))
        }
        "SG" -> {
            hStripes(Color(0xFFEF3340), white)
            disc(white, 0.26f, 0.25f, 0.16f)
            disc(Color(0xFFEF3340), 0.32f, 0.25f, 0.13f)
        }
        "ID" -> hStripes(Color(0xFFE70011), white)
        "TH" -> {
            hStripes(Color(0xFFA51931), white, Color(0xFF2D2A4A), white, Color(0xFFA51931))
        }
        "VN" -> { drawRect(Color(0xFFDA251D)); star(Color(0xFFFFFF00), 0.5f, 0.5f, 0.26f) }
        "CN" -> {
            drawRect(Color(0xFFDE2910))
            star(Color(0xFFFFDE00), 0.28f, 0.30f, 0.17f)
            star(Color(0xFFFFDE00), 0.48f, 0.18f, 0.08f)
            star(Color(0xFFFFDE00), 0.54f, 0.34f, 0.08f)
            star(Color(0xFFFFDE00), 0.54f, 0.52f, 0.08f)
            star(Color(0xFFFFDE00), 0.48f, 0.66f, 0.08f)
        }
        "HK" -> { drawRect(Color(0xFFDE2910)); star(white, 0.5f, 0.5f, 0.28f) }
        "TW" -> {
            drawRect(Color(0xFFFE0000))
            drawRect(Color(0xFF000095), size = Size(size.width * 0.5f, size.height * 0.5f))
            disc(white, 0.25f, 0.25f, 0.13f)
        }
        "AU", "NZ" -> {
            drawRect(Color(0xFF00247D))
            // Simplified Union canton + stars.
            drawRect(Color(0xFF012169), size = Size(size.width * 0.5f, size.height * 0.5f))
            drawLine(white, Offset(0f, 0f), Offset(size.width * 0.5f, size.height * 0.5f), size.width * 0.06f)
            drawLine(white, Offset(size.width * 0.5f, 0f), Offset(0f, size.height * 0.5f), size.width * 0.06f)
            drawRect(Color(0xFFC8102E), Offset(size.width * 0.20f, 0f), Size(size.width * 0.10f, size.height * 0.5f))
            drawRect(Color(0xFFC8102E), Offset(0f, size.height * 0.20f), Size(size.width * 0.5f, size.height * 0.10f))
            star(white, 0.72f, 0.30f, 0.09f)
            star(white, 0.78f, 0.58f, 0.09f)
            star(white, 0.64f, 0.76f, 0.09f)
            star(white, 0.28f, 0.76f, 0.11f)
        }
        "BR" -> {
            drawRect(Color(0xFF009739))
            val path = Path().apply {
                moveTo(size.width * 0.5f, size.height * 0.12f)
                lineTo(size.width * 0.92f, size.height * 0.5f)
                lineTo(size.width * 0.5f, size.height * 0.88f)
                lineTo(size.width * 0.08f, size.height * 0.5f)
                close()
            }
            drawPath(path, Color(0xFFFEDD00))
            disc(Color(0xFF012169), r = 0.20f)
        }
        "MX" -> {
            vStripes(Color(0xFF006847), white, Color(0xFFCE1126))
            disc(Color(0xFF8C6A3F), r = 0.12f)
        }
        "AR" -> {
            hStripes(Color(0xFF74ACDF), white, Color(0xFF74ACDF))
            disc(Color(0xFFF6B40E), r = 0.12f)
        }
        "CL" -> {
            hStripes(white, Color(0xFFD52B1E))
            drawRect(Color(0xFF0039A6), size = Size(size.width * 0.38f, size.height * 0.5f))
            star(white, 0.19f, 0.25f, 0.11f)
        }
        "CO" -> {
            drawRect(Color(0xFFFCD116), size = Size(size.width, size.height * 0.5f))
            drawRect(Color(0xFF003893), Offset(0f, size.height * 0.5f), Size(size.width, size.height * 0.25f))
            drawRect(Color(0xFFCE1126), Offset(0f, size.height * 0.75f), Size(size.width, size.height * 0.25f))
        }
        "ZA" -> {
            hStripes(Color(0xFFE03C31), white, Color(0xFF001489))
            val path = Path().apply {
                moveTo(0f, 0f); lineTo(size.width * 0.42f, size.height * 0.5f)
                lineTo(0f, size.height); close()
            }
            drawPath(path, Color(0xFF007749))
            val inner = Path().apply {
                moveTo(0f, size.height * 0.14f); lineTo(size.width * 0.30f, size.height * 0.5f)
                lineTo(0f, size.height * 0.86f); close()
            }
            drawPath(inner, Color(0xFFFFB81C))
        }
        "GR" -> {
            val stripeH = size.height / 9f
            for (i in 0 until 9) {
                drawRect(if (i % 2 == 0) Color(0xFF0D5EAF) else white,
                    Offset(0f, i * stripeH), Size(size.width, stripeH + 1f))
            }
            drawRect(Color(0xFF0D5EAF), size = Size(size.width * 0.42f, stripeH * 5))
            drawRect(white, Offset(size.width * 0.16f, 0f), Size(size.width * 0.10f, stripeH * 5))
            drawRect(white, Offset(0f, stripeH * 2), Size(size.width * 0.42f, stripeH))
        }
        "PT" -> {
            drawRect(Color(0xFFDA291C))
            drawRect(Color(0xFF046A38), size = Size(size.width * 0.4f, size.height))
            disc(Color(0xFFFFE900), 0.4f, 0.5f, 0.16f)
        }
        "CZ" -> {
            hStripes(white, Color(0xFFD7141A))
            val path = Path().apply {
                moveTo(0f, 0f); lineTo(size.width * 0.46f, size.height * 0.5f)
                lineTo(0f, size.height); close()
            }
            drawPath(path, Color(0xFF11457E))
        }
        "AF" -> {
            vStripes(Color(0xFF151515), Color(0xFFD32011), Color(0xFF007A36))
            disc(white, r = 0.14f)
        }
        "MY" -> {
            val stripeH = size.height / 7f
            for (i in 0 until 7) {
                drawRect(if (i % 2 == 0) Color(0xFFCC0001) else white,
                    Offset(0f, i * stripeH), Size(size.width, stripeH + 1f))
            }
            drawRect(Color(0xFF010066), size = Size(size.width * 0.5f, stripeH * 4))
            disc(Color(0xFFFFCC00), 0.22f, 0.28f, 0.13f)
            disc(Color(0xFF010066), 0.27f, 0.28f, 0.11f)
        }
        "PH" -> {
            hStripes(Color(0xFF0038A8), Color(0xFFCE1126))
            val path = Path().apply {
                moveTo(0f, 0f); lineTo(size.width * 0.42f, size.height * 0.5f)
                lineTo(0f, size.height); close()
            }
            drawPath(path, white)
            disc(Color(0xFFFCD116), 0.15f, 0.5f, 0.09f)
        }
        else -> {
            // Unknown code: clean blue globe disc, never emoji.
            drawRect(Color(0xFF2E7CF6))
            drawCircle(white, size.width * 0.30f,
                Offset(size.width / 2, size.height / 2),
                style = Stroke(size.width * 0.045f))
            drawLine(white, Offset(size.width * 0.20f, size.height / 2),
                Offset(size.width * 0.80f, size.height / 2), size.width * 0.04f)
            drawArc(white, -90f, 360f, false,
                Offset(size.width * 0.36f, size.height * 0.20f),
                Size(size.width * 0.28f, size.height * 0.60f),
                style = Stroke(size.width * 0.04f))
        }
    }
}
