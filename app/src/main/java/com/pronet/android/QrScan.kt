package com.pronet.android

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private fun Context.findActivityForQr(): ComponentActivity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is ComponentActivity) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? ComponentActivity
}

/**
 * Real camera QR scanner: CameraX frames decoded with ZXing.
 * Only this scanner's use cases are unbound on dispose, the analyzer runs
 * on its own executor, and a result is delivered exactly once.
 */
@Composable
fun QrScanner(
    onResult: (String) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    onError: ((String) -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val lifecycleOwner = remember(ctx) { ctx.findActivityForQr() }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(ctx) }
    val latestResult = rememberUpdatedState(onResult)
    val latestError = rememberUpdatedState(onError)

    DisposableEffect(lifecycleOwner) {
        val owner = lifecycleOwner
        if (owner == null) {
            latestError.value?.invoke("Camera is unavailable in this context")
            onDispose { executor.shutdown() }
        } else {
            val future = ProcessCameraProvider.getInstance(ctx)
            val done = AtomicBoolean(false)
            var preview: Preview? = null
            var analysis: ImageAnalysis? = null
            future.addListener({
                val provider = runCatching { future.get() }.getOrNull()
                if (provider == null) {
                    latestError.value?.invoke("Camera provider is unavailable")
                    return@addListener
                }
                val p = Preview.Builder().build()
                    .also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val a = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                preview = p
                analysis = a
                a.setAnalyzer(executor) { proxy ->
                    try {
                        if (!done.get()) {
                            decodeQr(proxy)?.let { text ->
                                if (done.compareAndSet(false, true)) {
                                    ContextCompat.getMainExecutor(ctx).execute {
                                        latestResult.value(text)
                                    }
                                }
                            }
                        }
                    } finally {
                        proxy.close()
                    }
                }
                runCatching {
                    provider.bindToLifecycle(
                        owner, CameraSelector.DEFAULT_BACK_CAMERA, p, a,
                    )
                }.onFailure {
                    latestError.value?.invoke(it.message ?: "Camera could not start")
                }
            }, ContextCompat.getMainExecutor(ctx))
            onDispose {
                runCatching {
                    val provider = ProcessCameraProvider.getInstance(ctx).get()
                    listOfNotNull(preview, analysis).forEach { provider.unbind(it) }
                }
                analysis?.clearAnalyzer()
                executor.shutdown()
            }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier.fillMaxSize().then(
            if (contentDescription != null) {
                Modifier.semantics { this.contentDescription = contentDescription }
            } else Modifier
        ),
    )
}

// One reader reused for every frame (creating one per frame churns GC).
private val qrReader = MultiFormatReader().apply {
    setHints(
        mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true,
        )
    )
}
private val lastQrFrameAt = java.util.concurrent.atomic.AtomicLong(0)

private fun decodeQr(proxy: ImageProxy): String? {
    // At most ~7 frames/sec: enough for aiming, far less battery/GC.
    val now = System.currentTimeMillis()
    val last = lastQrFrameAt.get()
    if (now - last < 150 || !lastQrFrameAt.compareAndSet(last, now)) return null
    val plane = proxy.planes.firstOrNull() ?: return null
    val buffer = plane.buffer.duplicate()
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    // Center crop: QR codes are aimed at the middle, and a smaller bitmap
    // decodes faster and with fewer false positives from the background.
    val cropW = (proxy.width * 3 / 4).coerceAtLeast(1)
    val cropH = (proxy.height * 3 / 4).coerceAtLeast(1)
    val left = (proxy.width - cropW) / 2
    val top = (proxy.height - cropH) / 2
    val source = PlanarYUVLuminanceSource(
        data, plane.rowStride, proxy.height, left, top, cropW, cropH, false,
    )
    val reader = qrReader
    return runCatching {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
    }.getOrNull() ?: runCatching {
        // Inverted (white-on-dark) codes.
        val inverted = PlanarYUVLuminanceSource(
            data, plane.rowStride, proxy.height, left, top, cropW, cropH, false,
        ).invert()
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(inverted))).text
    }.getOrNull()
}

/** QR bitmap for sharing a config link. */
fun qrBitmap(text: String, sizePx: Int = 640): Bitmap? = runCatching {
    val matrix = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, sizePx, sizePx,
        mapOf(
            com.google.zxing.EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            com.google.zxing.EncodeHintType.MARGIN to 2,
        ),
    )
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        val row = y * sizePx
        for (x in 0 until sizePx) {
            pixels[row + x] = if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE
        }
    }
    Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
}.getOrNull()
