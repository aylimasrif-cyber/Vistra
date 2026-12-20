package com.vistra.app.vr

import android.content.Context
import android.hardware.display.DisplayManager
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vistra.app.hud.InfoBar
import com.vistra.app.ui.VColors
import com.vistra.app.vistra
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

data class VrItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val active: Boolean = false,
    val repeat: Boolean = false,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

private const val ITEM_W = 52f
private const val ROW_H = 60f
private const val ROW_GAP = 8f

private fun hitTest(rows: List<List<VrItem>>, lx: Float, ly: Float, d: Float): VrItem? {
    val itemW = ITEM_W * d; val rowH = ROW_H * d; val pitch = (ROW_H + ROW_GAP) * d
    for ((r, row) in rows.withIndex()) {
        if (row.isEmpty()) continue
        val cy = -r * pitch
        if (abs(ly - cy) <= rowH / 2) {
            val half = row.size * itemW / 2
            if (lx >= -half && lx < half) return row[((lx + half) / itemW).toInt().coerceIn(0, row.size - 1)]
        }
    }
    return null
}

/** Pauses/resumes a GLSurfaceView with the activity lifecycle. */
@Composable
fun GlLifecycle(get: () -> GLSurfaceView?) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> get()?.onResume()
                Lifecycle.Event.ON_PAUSE -> get()?.onPause()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
}

@Suppress("DEPRECATION")
fun currentRotation(ctx: Context): Int =
    (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation

@Composable
fun DisplayRotationEffect(onRotation: (Int) -> Unit) {
    val ctx = LocalContext.current
    val cb = rememberUpdatedState(onRotation)
    DisposableEffect(Unit) {
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) { cb.value(currentRotation(ctx)) }
        }
        dm.registerDisplayListener(l, Handler(Looper.getMainLooper()))
        cb.value(currentRotation(ctx))
        onDispose { dm.unregisterDisplayListener(l) }
    }
}

/**
 * Split-screen VR user interface drawn identically for both eyes:
 *  - information HUD (head-locked, top or bottom)
 *  - a world-anchored button panel that you "look at" with the centre gaze cursor (dwell select)
 *  - touch also works on every button (for testing before the phone is in the headset)
 */
@Composable
fun VrStereoOverlay(
    tracker: OrientationTracker,
    allRows: List<List<VrItem>>,
    recenterKey: Int,
    panelDrop: Float,
    statusLine: String?,
    padIndex: Int?,
    modifier: Modifier = Modifier,
    showHud: Boolean = true,
    crosshair: Boolean = false,
    uiHidden: Boolean = false,
) {
    val rows = if (uiHidden) emptyList() else allRows
    val ctx = LocalContext.current
    val app = ctx.vistra
    val prefs = app.prefs
    val density = LocalDensity.current.density

    BoxWithConstraints(modifier.fillMaxSize()) {
        val eyeWpx = constraints.maxWidth / 2f
        val eyeHpx = constraints.maxHeight.toFloat()
        val pxPerRad = eyeHpx / 1.6f

        var anchorYaw by remember { mutableFloatStateOf(tracker.yaw) }
        var anchorPitch by remember { mutableFloatStateOf(tracker.pitch - panelDrop) }
        var hudPitch by remember { mutableFloatStateOf(tracker.pitch + 0.5f) }
        LaunchedEffect(recenterKey) { anchorYaw = tracker.yaw; anchorPitch = tracker.pitch - panelDrop; hudPitch = tracker.pitch + 0.5f }

        var hover by remember { mutableStateOf<String?>(null) }
        var progress by remember { mutableFloatStateOf(0f) }
        val rowsNow = rememberUpdatedState(rows)

        // gaze dwell selection
        LaunchedEffect(Unit) {
            var hoverId: String? = null
            var since = 0L
            var fired = false
            while (true) {
                delay(33)
                if (!prefs.gazeEnabled) { hover = null; progress = 0f; hoverId = null; continue }
                val lx = -wrapAngle(anchorYaw - tracker.yaw) * pxPerRad
                val ly = (anchorPitch - tracker.pitch) * pxPerRad
                val item = hitTest(rowsNow.value, lx, ly, density)
                val t = SystemClock.uptimeMillis()
                if (item?.id != hoverId) {
                    hoverId = item?.id; hover = hoverId; since = t; fired = false; progress = 0f
                } else if (item != null) {
                    val dwell = prefs.dwellMs.toFloat()
                    val p = (t - since) / dwell
                    progress = p.coerceIn(0f, 1f)
                    if (p >= 1f && (!fired || item.repeat)) {
                        item.onClick()
                        if (item.repeat) since = t - (dwell - 450f).toLong() else fired = true
                    }
                }
            }
        }

        Row(Modifier.fillMaxSize()) {
            for (eye in 0..1) {
                val sign = if (eye == 0) -1f else 1f
                Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                    Box(
                        Modifier.fillMaxSize().offset { IntOffset((sign * prefs.calSep * eyeWpx / 2f).roundToInt(), 0) }
                    ) {
                        if (showHud && !uiHidden && prefs.hudEnabled && prefs.hudVisible) {
                            if (prefs.hudPinned) {
                                // mixed-reality style: the info panel is pinned in space above the horizon
                                Box(
                                    Modifier.align(Alignment.Center).graphicsLayer {
                                        translationX = wrapAngle(anchorYaw - tracker.yaw) * pxPerRad
                                        translationY = -(hudPitch - tracker.pitch) * pxPerRad
                                    }
                                ) {
                                    InfoBar(app.hud, prefs, Modifier.width((eyeWpx / density * 0.9f).dp), drive = eye == 0)
                                }
                            } else {
                                InfoBar(
                                    app.hud, prefs,
                                    Modifier.align(if (prefs.hudTop) Alignment.TopCenter else Alignment.BottomCenter)
                                        .fillMaxWidth(0.72f).padding(vertical = 26.dp),
                                    drive = eye == 0,
                                )
                            }
                        }
                        if (statusLine != null) {
                            Text(
                                statusLine, color = VColors.Text, fontSize = 10.sp, letterSpacing = 1.sp,
                                modifier = Modifier.align(if (prefs.hudTop) Alignment.BottomCenter else Alignment.TopCenter)
                                    .padding(vertical = 10.dp).clip(RoundedCornerShape(8.dp))
                                    .background(VColors.Glass).padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        // world-anchored panel
                        Box(
                            Modifier.align(Alignment.Center).graphicsLayer {
                                val dx = wrapAngle(anchorYaw - tracker.yaw)
                                val dy = anchorPitch - tracker.pitch
                                translationX = dx * pxPerRad
                                translationY = -dy * pxPerRad
                                // clean real view: the panel only appears when you look towards it
                                val d = kotlin.math.sqrt(dx * dx + dy * dy)
                                alpha = ((0.62f - d) / 0.30f).coerceIn(0f, 1f)
                            }
                        ) {
                            Column(
                                Modifier.offset(y = (-(rows.size - 1) * (ROW_H + ROW_GAP) / 2f).dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp),
                            ) {
                                rows.indices.reversed().forEach { r ->
                                    val shape = RoundedCornerShape(16.dp)
                                    Row(Modifier.clip(shape).background(VColors.Glass).border(1.dp, VColors.BlueDim, shape)) {
                                        rows[r].forEachIndexed { i, item ->
                                            VrButton(item, hover == item.id, r == 0 && padIndex == i)
                                        }
                                    }
                                }
                            }
                        }
                        if (crosshair) {
                            Canvas(Modifier.align(Alignment.Center).fillMaxSize()) {
                                val c = Offset(size.width / 2, size.height / 2)
                                val col = VColors.Blue.copy(alpha = 0.55f)
                                drawLine(col, Offset(c.x - 30.dp.toPx(), c.y), Offset(c.x + 30.dp.toPx(), c.y), 1.dp.toPx())
                                drawLine(col, Offset(c.x, c.y - 30.dp.toPx()), Offset(c.x, c.y + 30.dp.toPx()), 1.dp.toPx())
                                drawCircle(col, size.height / 2 - 4.dp.toPx(), c, style = Stroke(1.dp.toPx()))
                                drawCircle(col, size.height / 4, c, style = Stroke(1.dp.toPx()))
                                drawRect(col, Offset(1f, 1f), Size(size.width - 2f, size.height - 2f), style = Stroke(1.dp.toPx()))
                            }
                        }
                        // gaze cursor
                        Canvas(Modifier.align(Alignment.Center).size(44.dp)) {
                            val c = Offset(size.width / 2, size.height / 2)
                            drawCircle(VColors.Blue, 2.5.dp.toPx(), c)
                            drawCircle(Color.White.copy(alpha = 0.55f), 13.dp.toPx(), c, style = Stroke(1.2.dp.toPx()))
                            if (progress > 0f) {
                                drawArc(
                                    VColors.Blue, -90f, 360f * progress, false,
                                    topLeft = Offset(c.x - 13.dp.toPx(), c.y - 13.dp.toPx()),
                                    size = Size(26.dp.toPx(), 26.dp.toPx()),
                                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VrButton(item: VrItem, hovered: Boolean, padSelected: Boolean) {
    val tint = when {
        item.danger && item.active -> VColors.Red
        item.active || hovered -> VColors.Blue
        else -> VColors.Text
    }
    Column(
        Modifier.size(ITEM_W.dp, ROW_H.dp)
            .background(if (hovered || padSelected) VColors.BlueDim else Color.Transparent)
            .then(if (padSelected) Modifier.border(1.5.dp, VColors.Blue) else Modifier)
            .clickable { item.onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(item.icon, item.label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(3.dp))
        Text(item.label, color = tint, fontSize = 9.sp, maxLines = 1)
    }
}
