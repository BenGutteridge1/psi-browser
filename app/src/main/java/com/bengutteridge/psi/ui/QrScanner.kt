package com.bengutteridge.psi.ui

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.engine.QrDecode
import java.util.concurrent.Executors

/**
 * Scan a QR code (from the address chips). The camera is on only while this screen is open, and the
 * image never leaves the phone: codes are read on the device.
 */
@Composable
fun QrScanner(b: Browser) {
    val c = LocalPsi.current
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val preview = androidx.compose.runtime.remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    DisposableEffect(owner) {
        val worker = Executors.newSingleThreadExecutor()
        var provider: ProcessCameraProvider? = null
        var done = false
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val p = runCatching { future.get() }.getOrNull() ?: run { b.say("The camera isn't available"); b.overlay = Overlay.ADDRESS; return@addListener }
            provider = p
            val shown = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(worker) { img ->
                img.use {
                    if (done) return@use
                    val plane = it.planes[0]
                    val buf = plane.buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                    QrDecode.decode(bytes, it.width, it.height, plane.rowStride)?.let { text ->
                        done = true
                        ContextCompat.getMainExecutor(ctx).execute { b.onScanned(text) }
                    }
                }
            }
            runCatching { p.unbindAll(); p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, shown, analysis) }
                .onFailure { b.say("The camera isn't available"); b.overlay = Overlay.ADDRESS }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { provider?.unbindAll(); worker.shutdown() }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("qrScanner")) {
        AndroidView({ preview }, Modifier.fillMaxSize())
        // The viewfinder: a rounded square in the theme's accent.
        Box(Modifier.align(Alignment.Center).size(220.dp).border(3.dp, c.acc, RoundedCornerShape(28.dp)))
        Column(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.glass(c.glassSolid, c.edge, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 9.dp)) {
                PsiText("Point at a QR code", size = 13.sp)
            }
        }
        PsiIconButton(PsiIcons.Close, "Close scanner", 48.dp, 22.dp, background = c.glassSolid,
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 28.dp)) { b.overlay = Overlay.ADDRESS }
        Spacer(Modifier.height(0.dp))
    }
}
