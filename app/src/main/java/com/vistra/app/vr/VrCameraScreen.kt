package com.vistra.app.vr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vistra.app.AppState
import com.vistra.app.Screen
import com.vistra.app.camera.CameraController
import com.vistra.app.gesture.Gesture
import com.vistra.app.input.ControllerAction
import com.vistra.app.video360.Video360Session
import com.vistra.app.ui.CAMERA_PERMS
import com.vistra.app.ui.RequirePermissions
import com.vistra.app.vistra
import com.vistra.app.voice.VoiceAction
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun VrCameraScreen() {
    RequirePermissions(CAMERA_PERMS, listOf(android.Manifest.permission.CAMERA)) { VrCameraContent() }
}

@Composable
private fun VrCameraContent() {
    val ctx = LocalContext.current
    val app = ctx.vistra
    val prefs = app.prefs
    val owner = LocalLifecycleOwner.current
    val cam = remember { CameraController(ctx, prefs) }
    val tracker = remember { OrientationTracker(ctx) }
    val glHolder = remember { arrayOfNulls<StereoGlView>(1) }
    var recenter by remember { mutableIntStateOf(0) }
    var sub by remember { mutableStateOf<String?>(null) }
    var pad by remember { mutableStateOf<Int?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var uiHidden by remember { mutableStateOf(false) }
    var rec360 by remember { mutableStateOf(false) }
    val session = remember { Video360Session(ctx, cam, tracker, prefs) }
    val gestures = app.gestures

    DisposableEffect(Unit) {
        tracker.start()
        onDispose { tracker.stop(); cam.release() }
    }
    GlLifecycle { glHolder[0] }
    DisplayRotationEffect { cam.setRotation(it); tracker.displayRotation = it }
    LaunchedEffect(toast) { if (toast != null) { delay(2500); toast = null } }

    fun photo() {
        when (prefs.captureFormat) {
            1 -> { AppState.go(Screen.PANORAMA); return }
            else -> cam.takePhoto { _, msg -> toast = msg; if (prefs.captureFormat == 2) AppState.go(Screen.PANORAMA) }
        }
    }
    fun toggleRec() {
        if (cam.isRecording) { if (rec360) session.stop() else cam.stopRecording() }
        else if (rec360) session.start { toast = it }
        else cam.startRecording { toast = it }
    }
    fun torch() { if (!cam.hasFlash) toast = "No flash unit" else cam.toggleTorch() }

    val main = listOf(
        VrItem("photo", "Photo", Icons.Outlined.CameraAlt) { photo() },
        VrItem(
            "video", if (cam.isRecording) "Stop" else "Video",
            if (cam.isRecording) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord,
            active = cam.isRecording, danger = true,
        ) { toggleRec() },
        VrItem("flash", "Flash", if (cam.torch) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff, active = cam.torch) { torch() },
        VrItem("zoom", "Zoom", Icons.Outlined.ZoomIn, active = sub == "zoom") { sub = if (sub == "zoom") null else "zoom" },
        VrItem("focus", "Focus", Icons.Outlined.CenterFocusStrong, active = sub == "focus" || cam.afLocked) { sub = if (sub == "focus") null else "focus" },
        VrItem("gallery", "Gallery", Icons.Outlined.PhotoLibrary) { AppState.go(Screen.GALLERY) },
        VrItem("more", "More", Icons.Outlined.MoreHoriz, active = sub == "more") { sub = if (sub == "more") null else "more" },
    )
    val zoomRow = listOf(
        VrItem("z-", "Out", Icons.Outlined.Remove, repeat = true) { cam.zoomBy(1f / 1.12f) },
        VrItem("z1", "1x", Icons.Outlined.ZoomOutMap) { cam.resetZoom() },
        VrItem("z2", "2x", Icons.Outlined.ZoomIn) { cam.setZoom(2f) },
        VrItem("z+", "In", Icons.Outlined.Add, repeat = true) { cam.zoomBy(1.12f) },
    )
    val focusRow = listOf(
        VrItem("f-auto", "Auto", Icons.Outlined.CenterFocusWeak) { cam.focusCenter(false) },
        VrItem("f-lock", "Lock", Icons.Outlined.Lock, active = cam.afLocked) { cam.focusCenter(true); toast = "Focus locked" },
        VrItem("f-unlock", "Unlock", Icons.Outlined.LockOpen) { cam.unlockFocus(); toast = "Focus unlocked" },
    )
    val moreRow = listOf(
        VrItem("m-info", "Info", if (prefs.hudVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, active = prefs.hudVisible) {
            prefs.hudEnabled = true; prefs.hudVisible = !prefs.hudVisible
        },
        VrItem("m-exp", "Expand", if (prefs.hudExpanded) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore, active = prefs.hudExpanded) { prefs.hudExpanded = !prefs.hudExpanded },
        VrItem("m-pos", "Info pos", Icons.Outlined.SwapVert) { prefs.hudTop = !prefs.hudTop },
        VrItem("m-center", "Recenter", Icons.Outlined.GpsFixed) { recenter++ },
        VrItem("m-pano", "360 photo", Icons.Outlined.Panorama) { AppState.go(Screen.PANORAMA) },
        VrItem("m-360v", "360 video", Icons.Outlined.ThreeDRotation, active = rec360) { if (!cam.isRecording) rec360 = !rec360 },
        VrItem("m-exit", "Exit", Icons.Outlined.Close) { AppState.back() },
    )
    val rows = buildList {
        add(main)
        when (sub) { "zoom" -> add(zoomRow); "focus" -> add(focusRow); "more" -> add(moreRow) }
    }

    val handleVoice = rememberUpdatedState<(VoiceAction) -> Boolean> { a ->
        when (a) {
            VoiceAction.Photo -> { photo(); true }
            VoiceAction.StartRec -> { if (!cam.isRecording) toggleRec(); true }
            VoiceAction.StopRec -> { if (cam.isRecording) toggleRec(); true }
            is VoiceAction.Torch -> { if (a.on == null) torch() else cam.setTorch(a.on); true }
            VoiceAction.ZoomIn -> { cam.zoomBy(1.4f); true }
            VoiceAction.ZoomOut -> { cam.zoomBy(1f / 1.4f); true }
            VoiceAction.ZoomReset -> { cam.resetZoom(); true }
            is VoiceAction.ZoomTo -> { cam.setZoom(a.x); true }
            VoiceAction.Focus -> { cam.focusCenter(false); true }
            VoiceAction.FocusLock -> { cam.focusCenter(true); true }
            VoiceAction.FocusUnlock -> { cam.unlockFocus(); true }
            VoiceAction.Recenter -> { recenter++; true }
            else -> false
        }
    }
    val handlePad = rememberUpdatedState<(ControllerAction) -> Boolean> { c ->
        when (c) {
            ControllerAction.LEFT -> { pad = ((pad ?: 1) - 1).coerceAtLeast(0); true }
            ControllerAction.RIGHT -> { pad = ((pad ?: -1) + 1).coerceAtMost(main.size - 1); true }
            ControllerAction.SELECT -> { val p = pad; if (p != null) main[p].onClick() else photo(); true }
            ControllerAction.BACK -> { if (pad != null || sub != null) { pad = null; sub = null } else AppState.back(); true }
            ControllerAction.VIDEO -> { toggleRec(); true }
            ControllerAction.RECENTER -> { recenter++; true }
            ControllerAction.ZOOM_IN -> { cam.zoomBy(1.15f); true }
            ControllerAction.ZOOM_OUT -> { cam.zoomBy(1f / 1.15f); true }
            ControllerAction.TORCH -> { torch(); true }
            ControllerAction.FOCUS -> { cam.focusCenter(false); true }
            ControllerAction.MENU -> { sub = if (sub == "more") null else "more"; true }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        if (prefs.gestures) gestures.prepare()
        gestures.onGesture = { g ->
            when (g) {
                Gesture.OPEN_PALM -> uiHidden = !uiHidden
                Gesture.PINCH -> handlePad.value(ControllerAction.SELECT)
                Gesture.FIST -> recenter++
                else -> {}
            }
        }
        onDispose { gestures.onGesture = null }
    }
    DisposableEffect(Unit) {
        AppState.voiceHandler = { handleVoice.value(it) }
        AppState.controllerHandler = { handlePad.value(it) }
        onDispose { AppState.voiceHandler = null; AppState.controllerHandler = null }
    }

    val status = buildList {
        if (cam.isRecording) add("REC %02d:%02d".format(Locale.US, cam.recSeconds / 60, cam.recSeconds % 60))
        add("%.1fx".format(Locale.US, cam.zoom))
        if (cam.afLocked) add("AF LOCK")
        if (rec360) add(if (cam.isRecording) "360 VIDEO %d%%".format(Locale.US, (session.coverage * 100).toInt()) else "360 VIDEO MODE")
        if (prefs.gestures) add(if (!gestures.modelReady) gestures.status else if (!cam.analysisActive) "HAND: unavailable" else if (uiHidden) "HAND: palm = show UI" else "HAND: ${gestures.gesture.name.lowercase()}")
        if (prefs.hdr && cam.hdrSupported) add("HDR")
        cam.error?.let { add(it) }
        toast?.let { add(it) }
        val v = app.voice
        if (prefs.voiceEnabled && v.lastHeard.isNotEmpty()) add("\"${v.lastHeard}\"")
    }.joinToString("  \u2022  ")

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                StereoGlView(c, prefs, StereoMode.CAMERA, tracker).also { v ->
                    glHolder[0] = v
                    cam.bind(owner, v.surfaceProvider, analysis = if (prefs.gestures) ({ img -> gestures.analyze(img) }) else null, lowLatency = true)
                }
            },
        )
        VrStereoOverlay(tracker, rows, recenter, panelDrop = 0.42f, statusLine = status, padIndex = pad, uiHidden = uiHidden)
    }
}
