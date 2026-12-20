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
import com.vistra.app.camera.CameraController
import com.vistra.app.input.ControllerAction
import com.vistra.app.ui.CAMERA_PERMS
import com.vistra.app.ui.RequirePermissions
import com.vistra.app.vistra
import java.util.Locale

@Composable
fun CalibrationScreen() {
    RequirePermissions(CAMERA_PERMS, listOf(android.Manifest.permission.CAMERA)) { CalibrationContent() }
}

/** Live headset calibration: every change is applied immediately and saved. */
@Composable
private fun CalibrationContent() {
    val ctx = LocalContext.current
    val prefs = ctx.vistra.prefs
    val owner = LocalLifecycleOwner.current
    val cam = remember { CameraController(ctx, prefs) }
    val tracker = remember { OrientationTracker(ctx) }
    val glHolder = remember { arrayOfNulls<StereoGlView>(1) }
    var recenter by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { tracker.start(); onDispose { tracker.stop(); cam.release() } }
    GlLifecycle { glHolder[0] }
    DisplayRotationEffect { cam.setRotation(it); tracker.displayRotation = it }
    fun trueSize() {
        val dm = ctx.resources.displayMetrics
        val va = (maxOf(dm.widthPixels, dm.heightPixels) / 2f) / minOf(dm.widthPixels, dm.heightPixels)
        val vImg = com.vistra.app.camera.CameraDiagnostics.portraitFov(ctx, cam.cameraId).first
        prefs.calScale = Warp.trueScale(vImg, prefs.lensFov, 16f / 9f, va)
    }

    fun clamp(v: Float, a: Float, b: Float) = v.coerceIn(a, b)
    val step = 0.01f
    val adjust = listOf(
        VrItem("sep-", "Closer", Icons.Outlined.ChevronRight, repeat = true) { prefs.calSep = clamp(prefs.calSep + step, -0.3f, 0.3f) },
        VrItem("sep+", "Apart", Icons.Outlined.ChevronLeft, repeat = true) { prefs.calSep = clamp(prefs.calSep - step, -0.3f, 0.3f) },
        VrItem("x-", "Left", Icons.Outlined.ChevronLeft, repeat = true) { prefs.calOffX = clamp(prefs.calOffX - step, -0.5f, 0.5f) },
        VrItem("x+", "Right", Icons.Outlined.ChevronRight, repeat = true) { prefs.calOffX = clamp(prefs.calOffX + step, -0.5f, 0.5f) },
        VrItem("y+", "Up", Icons.Outlined.ArrowUpward, repeat = true) { prefs.calOffY = clamp(prefs.calOffY + step, -0.5f, 0.5f) },
        VrItem("y-", "Down", Icons.Outlined.ArrowDownward, repeat = true) { prefs.calOffY = clamp(prefs.calOffY - step, -0.5f, 0.5f) },
    )
    val adjust2 = listOf(
        VrItem("s-", "Smaller", Icons.Outlined.Remove, repeat = true) { prefs.calScale = clamp(prefs.calScale - step, 0.5f, 1.6f) },
        VrItem("s+", "Larger", Icons.Outlined.Add, repeat = true) { prefs.calScale = clamp(prefs.calScale + step, 0.5f, 1.6f) },
        VrItem("d-", "Lens-", Icons.Outlined.Remove, repeat = true) { prefs.calDistortion = clamp(prefs.calDistortion - 0.01f, 0f, 0.6f) },
        VrItem("d+", "Lens+", Icons.Outlined.Add, repeat = true) { prefs.calDistortion = clamp(prefs.calDistortion + 0.01f, 0f, 0.6f) },
        VrItem("rot", "Rot 180", Icons.Outlined.RotateRight, active = prefs.calRot180) { prefs.calRot180 = !prefs.calRot180 },
        VrItem("mir", "Mirror", Icons.Outlined.Flip, active = prefs.calMirror) { prefs.calMirror = !prefs.calMirror },
    )
    val actions = listOf(
        VrItem("grid", "Grid", Icons.Outlined.GridOn, active = prefs.calGrid) { prefs.calGrid = !prefs.calGrid },
        VrItem("fix", "Fix rot", Icons.Outlined.ScreenRotation, active = prefs.calRotAdjust != 0) { prefs.calRotAdjust = (prefs.calRotAdjust + 90) % 360 },
        VrItem("info", "Info", Icons.Outlined.Info, active = prefs.hudVisible) { prefs.hudEnabled = true; prefs.hudVisible = !prefs.hudVisible },
        VrItem("reset", "Reset", Icons.Outlined.RestartAlt) { prefs.resetCalibration() },
        VrItem("center", "Recenter", Icons.Outlined.GpsFixed) { recenter++ },
        VrItem("done", "Done", Icons.Outlined.Check) { AppState.back() },
    )
    val rows = listOf(actions, if (page == 0) adjust else adjust2) + listOf(
        listOf(
            VrItem("page", if (page == 0) "Page 2" else "Page 1", Icons.Outlined.SwapHoriz) { page = 1 - page },
            VrItem("true", "True size", Icons.Outlined.Straighten) { trueSize() },
            VrItem("warp", "Warp", Icons.Outlined.Speed, active = prefs.timewarp) { prefs.timewarp = !prefs.timewarp },
            VrItem("mask", "Lens look", Icons.Outlined.PanoramaFishEye, active = prefs.lensMask) { prefs.lensMask = !prefs.lensMask },
        )
    )

    val handlePad = rememberUpdatedState<(ControllerAction) -> Boolean> { c ->
        when (c) {
            ControllerAction.LEFT -> { prefs.calOffX = clamp(prefs.calOffX - step, -0.5f, 0.5f); true }
            ControllerAction.RIGHT -> { prefs.calOffX = clamp(prefs.calOffX + step, -0.5f, 0.5f); true }
            ControllerAction.ZOOM_IN -> { prefs.calOffY = clamp(prefs.calOffY + step, -0.5f, 0.5f); true }
            ControllerAction.ZOOM_OUT -> { prefs.calOffY = clamp(prefs.calOffY - step, -0.5f, 0.5f); true }
            ControllerAction.SELECT -> { prefs.calGrid = !prefs.calGrid; true }
            ControllerAction.BACK -> { AppState.back(); true }
            ControllerAction.RECENTER -> { recenter++; true }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        AppState.controllerHandler = { handlePad.value(it) }
        onDispose { AppState.controllerHandler = null }
    }

    val status = "SEP %.2f  X %.2f  Y %.2f  SCALE %.2f  LENS %.2f  ROT %d  WARP %s".format(
        Locale.US, prefs.calSep, prefs.calOffX, prefs.calOffY, prefs.calScale, prefs.calDistortion, prefs.calRotAdjust, if (prefs.timewarp) "ON" else "off"
    )
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            StereoGlView(c, prefs, StereoMode.CAMERA, tracker).also { v -> glHolder[0] = v; cam.bind(owner, v.surfaceProvider, lowLatency = true) }
        })
        VrStereoOverlay(tracker, rows, recenter, panelDrop = 0.30f, statusLine = status, padIndex = null, crosshair = prefs.calGrid)
    }
}
