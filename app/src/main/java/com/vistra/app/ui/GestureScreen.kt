package com.vistra.app.ui

import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vistra.app.AppState
import com.vistra.app.camera.CameraController
import com.vistra.app.vistra
import com.vistra.app.vr.DisplayRotationEffect

@Composable
fun GestureScreen() {
    RequirePermissions(CAMERA_PERMS, listOf(android.Manifest.permission.CAMERA)) { GestureContent() }
}

private val BONES = listOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 4, 0 to 5, 5 to 6, 6 to 7, 7 to 8, 5 to 9, 9 to 10, 10 to 11, 11 to 12,
    9 to 13, 13 to 14, 14 to 15, 15 to 16, 13 to 17, 17 to 18, 18 to 19, 19 to 20, 0 to 17,
)

@Composable
private fun GestureContent() {
    val ctx = LocalContext.current
    val app = ctx.vistra
    val prefs = app.prefs
    val g = app.gestures
    val owner = LocalLifecycleOwner.current
    val cam = remember { CameraController(ctx, prefs) }
    var fired by remember { mutableStateOf("-") }
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        g.onGesture = { fired = it.name }
        onDispose { g.onGesture = null; cam.release() }
    }
    DisplayRotationEffect { cam.setRotation(it) }
    LaunchedEffect(prefs.gestures) { if (prefs.gestures) g.prepare() }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(80); tick++ } }

    ScreenScaffold("Hand Gestures", { AppState.back() }) {
        ToggleRow("Enable hand gestures", "Uses the rear camera; works in VR Camera", prefs.gestures) { prefs.gestures = it }
        BodyText("Gestures (show your hand in front of the rear camera):")
        BodyText("\u2022 OPEN PALM held 0.7 s \u2192 show / hide the interface\n\u2022 PINCH (thumb + index) \u2192 select highlighted button, or take a photo\n\u2022 FIST held 0.7 s \u2192 recenter the view", false)
        BodyText("Status: ${g.status}", false)
        if (prefs.gestures) {
            if (!cam.videoSupported && cam.ready) Text("This phone cannot run hand tracking together with photo + video. Video recording is switched off while gestures are on.", color = VColors.Red, fontSize = 12.sp)
            if (cam.ready && !cam.analysisActive) Text("Hand tracking could not start on this camera configuration.", color = VColors.Red, fontSize = 12.sp)
        }
        key(prefs.gestures) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)),
                factory = { c -> PreviewView(c).also { pv -> cam.bind(owner, pv.surfaceProvider, analysis = if (prefs.gestures) ({ img -> g.analyze(img) }) else null) } },
            )
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Canvas(Modifier.size(120.dp).background(VColors.Panel)) {
                    tick.let { }
                    val lm = g.landmarks
                    if (lm != null) {
                        fun pt(i: Int) = Offset(lm[i * 3] * size.width, lm[i * 3 + 1] * size.height)
                        for ((a, b) in BONES) drawLine(VColors.Blue, pt(a), pt(b), 2.dp.toPx())
                        for (i in 0 until 21) drawCircle(VColors.Text, 2.5.dp.toPx(), pt(i))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    tick.let { }
                    Text("Hand: ${if (g.handVisible) "visible" else "not seen"}", color = VColors.Text, fontSize = 13.sp)
                    Text("Detected: ${g.gesture.name}", color = VColors.Blue, fontSize = 15.sp)
                    Text("Last action: $fired", color = VColors.Muted, fontSize = 12.sp)
                }
            }
        }
        BodyText("Tip: good light and a plain background help. Gestures are intentionally slow (held) to avoid accidents.")
    }
}
