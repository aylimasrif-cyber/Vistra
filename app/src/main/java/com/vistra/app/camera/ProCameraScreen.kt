package com.vistra.app.camera

import android.hardware.camera2.CaptureRequest
import androidx.camera.view.PreviewView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vistra.app.AppState
import com.vistra.app.ui.*
import com.vistra.app.vistra
import com.vistra.app.vr.DisplayRotationEffect
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln

@Composable
fun ProCameraScreen() {
    RequirePermissions(CAMERA_PERMS, listOf(android.Manifest.permission.CAMERA)) { ProContent() }
}

@Composable
private fun ProContent() {
    val ctx = LocalContext.current
    val prefs = ctx.vistra.prefs
    val owner = LocalLifecycleOwner.current
    val cam = remember { CameraController(ctx, prefs) }
    val pvHolder = remember { arrayOfNulls<PreviewView>(1) }
    var toast by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { cam.release() } }
    DisplayRotationEffect { cam.setRotation(it) }
    LaunchedEffect(toast) { if (toast != null) { delay(2500); toast = null } }

    ScreenScaffold("Pro Camera", { AppState.back() }, scroll = false) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp))) {
            AndroidView(
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures { o ->
                        val pv = pvHolder[0] ?: return@detectTapGestures
                        cam.focusAt(pv.meteringPointFactory.createPoint(o.x, o.y))
                        toast = "Focus / exposure point set"
                    }
                },
                factory = { c -> PreviewView(c).also { pvHolder[0] = it; cam.bind(owner, it.surfaceProvider) } },
            )
            val label = buildList {
                if (cam.isRecording) add("REC %02d:%02d".format(Locale.US, cam.recSeconds / 60, cam.recSeconds % 60))
                add("%.1fx".format(Locale.US, cam.zoom))
                if (prefs.hdr && cam.hdrSupported) add("HDR")
                toast?.let { add(it) }
                cam.error?.let { add(it) }
            }.joinToString("  \u2022  ")
            GlassPanel(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Text(label, color = VColors.Text, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 250.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VButton("Photo", Modifier.weight(1f), Icons.Outlined.CameraAlt) { cam.takePhoto { _, m -> toast = m } }
                VButton(if (cam.isRecording) "Stop" else "Record", Modifier.weight(1f), if (cam.isRecording) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord, accent = cam.isRecording) {
                    if (cam.isRecording) cam.stopRecording() else cam.startRecording { toast = it }
                }
                VButton("Torch", Modifier.weight(1f), if (cam.torch) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff, accent = cam.torch, enabled = cam.hasFlash) { cam.toggleTorch() }
            }
            if (cam.maxZoom > cam.minZoom) {
                SliderRow("Zoom", cam.zoom, cam.minZoom..cam.maxZoom, "%.1fx".format(Locale.US, cam.zoom)) { cam.applyZoom(it) }
            }
            if (cam.expMax > cam.expMin) {
                SliderRow("Exposure compensation", cam.expIndex.toFloat(), cam.expMin.toFloat()..cam.expMax.toFloat(),
                    "%+.1f EV".format(Locale.US, cam.expIndex * cam.expStep)) { cam.setExposureIndex(it.toInt()) }
            }
            val wbNames = mapOf(
                CaptureRequest.CONTROL_AWB_MODE_AUTO to "Auto", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT to "Incandescent",
                CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT to "Fluorescent", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT to "Daylight",
                CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to "Cloudy", CaptureRequest.CONTROL_AWB_MODE_SHADE to "Shade",
            )
            val avail = wbNames.keys.filter { it in cam.awbModes }
            if (avail.size > 1) {
                SectionTitle("White balance")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    avail.forEach { m -> VButton(wbNames[m]!!, accent = cam.awbMode == m) { cam.setAwb(m) } }
                }
            }
            val ir = cam.isoRange; val sr = cam.shutterRange
            if (ir != null && sr != null) {
                ToggleRow("Manual exposure", "ISO and shutter speed", cam.manualExposure) { cam.applyManualExposure(it) }
                if (cam.manualExposure) {
                    SliderRow("ISO", cam.iso.toFloat(), ir.start.toFloat()..ir.endInclusive.toFloat(), "${cam.iso}") { cam.applyIso(it.toInt()) }
                    val lo = ln(sr.start.toDouble()); val hi = ln(minOf(sr.endInclusive, 250_000_000L).toDouble())
                    val cur = ((ln(cam.shutterNs.toDouble()) - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
                    val denom = 1_000_000_000.0 / cam.shutterNs
                    SliderRow("Shutter", cur, 0f..1f, if (denom >= 2) "1/${denom.toInt()} s" else "%.2f s".format(Locale.US, cam.shutterNs / 1e9)) {
                        cam.setShutter(exp(lo + (hi - lo) * it).toLong())
                    }
                }
            }
            if (cam.minFocusDiopter > 0f) {
                ToggleRow("Manual focus", "Far to near", cam.manualFocus) { cam.applyManualFocus(it) }
                if (cam.manualFocus) SliderRow("Focus distance", cam.focusDiopter, 0f..cam.minFocusDiopter, "%.1f D".format(Locale.US, cam.focusDiopter)) { cam.applyFocusDiopter(it) }
            }
            ToggleRow("Focus lock", "Locks focus and exposure at centre", cam.afLocked) { if (it) cam.focusCenter(true) else cam.unlockFocus() }
        }
    }
}
