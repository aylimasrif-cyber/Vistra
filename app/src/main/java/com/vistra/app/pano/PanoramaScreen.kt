package com.vistra.app.pano

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vistra.app.AppState
import com.vistra.app.Screen
import com.vistra.app.camera.CameraController
import com.vistra.app.camera.CameraDiagnostics
import com.vistra.app.media.MediaEntry
import com.vistra.app.media.MediaStoreUtil
import com.vistra.app.ui.*
import com.vistra.app.vistra
import com.vistra.app.vr.DisplayRotationEffect
import com.vistra.app.vr.OrientationTracker
import com.vistra.app.vr.wrapAngle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

private class PanoTarget(val yaw: Float, val pitch: Float) { var done by mutableStateOf(false) }
private enum class Phase { READY, CAPTURING, STITCHING, DONE }

@Composable
fun PanoramaScreen() {
    RequirePermissions(CAMERA_PERMS, listOf(android.Manifest.permission.CAMERA)) { PanoContent() }
}

@Composable
private fun PanoContent() {
    val ctx = LocalContext.current
    val prefs = ctx.vistra.prefs
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val cam = remember { CameraController(ctx, prefs) }
    val tracker = remember { OrientationTracker(ctx) }
    var phase by remember { mutableStateOf(Phase.READY) }
    val targets: SnapshotStateList<PanoTarget> = remember { mutableStateListOf() }
    val shots = remember { mutableListOf<Stitcher.Shot>() }
    var yaw0 by remember { mutableFloatStateOf(0f) }
    var busy by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var resultUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var shotCount by remember { mutableIntStateOf(0) }
    var lastShot by remember { mutableLongStateOf(0L) }

    DisposableEffect(Unit) { tracker.start(); onDispose { tracker.stop(); cam.release() } }
    DisplayRotationEffect { cam.setRotation(it) }

    fun pending(): PanoTarget? = targets.filter { !it.done }.minByOrNull {
        val dy = wrapAngle(it.yaw - tracker.yaw); val dp = it.pitch - tracker.pitch; dy * dy + dp * dp
    }

    fun finish() {
        if (phase != Phase.CAPTURING) return
        if (shots.size < 2) { msg = "Capture at least 2 photos first"; return }
        phase = Phase.STITCHING; progress = 0f
        val taken = shots.toList()
        val y0 = yaw0
        scope.launch {
            val uriAndBmp = withContext(Dispatchers.Default) {
                try {
                    val (hf, vf) = CameraDiagnostics.portraitFov(ctx, cam.cameraId)
                    val outW = prefs.panoRes; val outH = outW / 2
                    val bmp = Stitcher.stitch(taken, hf * prefs.panoFovScale, vf * prefs.panoFovScale, y0, outW, outH) { p -> progress = p }
                    val bos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos)
                    val bytes = Xmp.injectGPano(bos.toByteArray(), outW, outH)
                    val uri = MediaStoreUtil.saveJpeg(ctx, bytes, "Pictures/Vistra/360", "VISTRA_360")
                    val preview = Bitmap.createScaledBitmap(bmp, 1024, 512, true)
                    bmp.recycle()
                    uri to preview
                } catch (e: Throwable) { null }
            }
            taken.forEach { it.bmp.recycle() }
            shots.clear()
            if (uriAndBmp == null) { msg = "Stitching failed (out of memory?). Try a lower panorama resolution."; phase = Phase.READY }
            else { resultUri = uriAndBmp.first; result = uriAndBmp.second; phase = Phase.DONE
                if (uriAndBmp.first == null) msg = "Stitched but could not save" }
        }
    }

    fun capture() {
        if (busy || phase != Phase.CAPTURING) return
        busy = true
        val m = tracker.matrix.copyOf()
        val yw = tracker.yaw; val pt = tracker.pitch
        cam.captureBitmap(if (targets.size > 16) 1024 else 1400) { bmp ->
            busy = false; lastShot = SystemClock.uptimeMillis()
            if (bmp == null) { msg = "Capture failed"; return@captureBitmap }
            shots.add(Stitcher.Shot(bmp, m)); shotCount = shots.size
            if (shots.size == 1) cam.lockAeAwb(true) // same exposure + white balance for every shot = invisible seams
            targets.filter { !it.done }.minByOrNull { val dy = wrapAngle(it.yaw - yw); val dp = it.pitch - pt; dy * dy + dp * dp }?.done = true
            flash = true
            if (targets.all { it.done }) finish()
        }
    }

    fun start() {
        shots.clear(); targets.clear(); shotCount = 0; msg = null
        // shots per ring: automatic = ~35% overlap for this camera's real field of view
        val hf = CameraDiagnostics.portraitFov(ctx, cam.cameraId).first * prefs.panoFovScale
        val n = if (prefs.panoShots == 0) ceil(360f / (hf * 0.65f)).toInt().coerceIn(8, 18) else prefs.panoShots.coerceIn(6, 18)
        yaw0 = tracker.yaw
        val pitches = if (prefs.panoRows == 3) listOf(0f, 0.87f, -0.87f) else listOf(0f)
        pitches.forEachIndexed { ri, p ->
            val nRow = if (ri == 0) n else maxOf(5, ceil(n * cos(p.toDouble())).toInt() + 1)   // fewer shots near the poles
            for (k in 0 until nRow) targets.add(PanoTarget(wrapAngle(yaw0 + (k + if (ri % 2 == 1) 0.5f else 0f) * (2 * Math.PI.toFloat() / nRow)), p))
        }
        phase = Phase.CAPTURING
    }

    LaunchedEffect(flash) { if (flash) { delay(150); flash = false } }
    LaunchedEffect(phase) {
        if (phase == Phase.CAPTURING) {
            while (true) {
                delay(60)
                if (busy || SystemClock.uptimeMillis() - lastShot < 700) continue
                val t = pending() ?: continue
                if (abs(wrapAngle(t.yaw - tracker.yaw)) < 0.07f && abs(t.pitch - tracker.pitch) < 0.09f && tracker.speed < 0.12f) capture()
            }
        }
    }

    ScreenScaffold("Panorama Assistant", { AppState.back() }, scroll = false) {
        when (phase) {
            Phase.READY -> {
                BodyText("Hold the phone upright (portrait) and stay in one spot. VISTRA guides you around a full circle and captures automatically when you are aligned and steady. The photos are then stitched into one 360\u00B0 panorama using the phone's motion sensors.", false)
                BodyText("Shots per ring: ${if (prefs.panoShots == 0) "automatic (from your camera's field of view)" else prefs.panoShots.toString()}   Rings: ${prefs.panoRows}   Output: ${prefs.panoRes} px wide")
                if (!tracker.available) BodyText("This phone has no rotation sensor, so guided capture is unavailable.", false)
                msg?.let { Text(it, color = VColors.Red, fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceMini("Auto", prefs.panoShots == 0) { prefs.panoShots = 0 }
                    ChoiceMini("8", prefs.panoShots == 8) { prefs.panoShots = 8 }
                    ChoiceMini("12", prefs.panoShots == 12) { prefs.panoShots = 12 }
                    ChoiceMini("16", prefs.panoShots == 16) { prefs.panoShots = 16 }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceMini("1 ring", prefs.panoRows == 1) { prefs.panoRows = 1 }
                    ChoiceMini("3 rings (up/down)", prefs.panoRows == 3) { prefs.panoRows = 3 }
                }
                VButton("Start capture", Modifier.fillMaxWidth(), Icons.Outlined.Panorama, accent = true, enabled = tracker.available) { start() }
            }
            Phase.CAPTURING -> {
                val done = targets.count { it.done }
                Text("$done / ${targets.size}", color = VColors.Text, fontSize = 18.sp)
                LinearProgressIndicator(progress = { if (targets.isEmpty()) 0f else done / targets.size.toFloat() }, Modifier.fillMaxWidth(), color = VColors.Blue, trackColor = VColors.Line)
                Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp))) {
                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                        PreviewView(c).also { pv -> cam.bind(owner, pv.surfaceProvider) }
                    })
                    val t = pending()
                    if (t != null) {
                        val dyaw = Math.toDegrees(wrapAngle(t.yaw - tracker.yaw).toDouble()).toInt()
                        val dp = Math.toDegrees((t.pitch - tracker.pitch).toDouble()).toInt()
                        val hint = when {
                            abs(dyaw) > 4 -> if (dyaw > 0) "Turn right ${abs(dyaw)}\u00B0" else "Turn left ${abs(dyaw)}\u00B0"
                            abs(dp) > 5 -> if (dp > 0) "Tilt up ${abs(dp)}\u00B0" else "Tilt down ${abs(dp)}\u00B0"
                            else -> "Hold still..."
                        }
                        GlassPanel(Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                            Text(hint, color = VColors.Text, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
                        }
                    }
                    Canvas(Modifier.align(Alignment.TopEnd).padding(10.dp).size(96.dp)) {
                        val c = Offset(size.width / 2, size.height / 2); val R = size.width / 2 - 6.dp.toPx()
                        drawCircle(Color(0x99000000), R + 6.dp.toPx(), c)
                        drawCircle(VColors.Line, R, c, style = Stroke(1.dp.toPx()))
                        for (tg in targets) {
                            val a = wrapAngle(tg.yaw - tracker.yaw)
                            val r = R * (if (tg.pitch > 0.1f) 0.62f else if (tg.pitch < -0.1f) 0.34f else 1f)
                            drawCircle(if (tg.done) VColors.Green else VColors.Blue, 4.dp.toPx(), Offset(c.x + sin(a) * r, c.y - cos(a) * r))
                        }
                        drawLine(Color.White, Offset(c.x, c.y - R - 4.dp.toPx()), Offset(c.x, c.y - R + 8.dp.toPx()), 2.dp.toPx())
                    }
                    if (flash) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.6f)))
                }
                msg?.let { Text(it, color = VColors.Red, fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VButton("Capture now", Modifier.weight(1f), Icons.Outlined.CameraAlt, enabled = !busy) { capture() }
                    VButton("Finish ($shotCount)", Modifier.weight(1f), Icons.Outlined.Check, accent = true) { finish() }
                }
            }
            Phase.STITCHING -> {
                Text("Stitching panorama...", color = VColors.Text)
                LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth(), color = VColors.Blue, trackColor = VColors.Line)
                BodyText("This can take up to a minute at high resolution. Keep the app open.")
            }
            Phase.DONE -> {
                result?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth) }
                msg?.let { Text(it, color = VColors.Red, fontSize = 12.sp) }
                BodyText(if (resultUri != null) "Saved to Gallery > 360. Black areas are directions you did not capture." else "Not saved.")
                val u = resultUri
                if (u != null) VButton("View in 360\u00B0", Modifier.fillMaxWidth(), Icons.Outlined.Language, accent = true) {
                    AppState.viewerUri = u; AppState.go(Screen.VIEWER)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VButton("New panorama", Modifier.weight(1f)) { result = null; resultUri = null; phase = Phase.READY }
                    VButton("Done", Modifier.weight(1f)) { AppState.back() }
                }
            }
        }
    }
}

@Composable
private fun ChoiceMini(text: String, selected: Boolean, onClick: () -> Unit) {
    VButton(text, accent = selected, onClick = onClick)
}
