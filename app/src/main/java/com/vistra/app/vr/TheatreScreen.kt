package com.vistra.app.vr

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.vistra.app.AppState
import com.vistra.app.input.ControllerAction
import com.vistra.app.vistra
import com.vistra.app.voice.VoiceAction
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.tan

/** Private video theatre: video on a large virtual screen, split for the headset. */
@Composable
fun TheatreScreen() {
    val ctx = LocalContext.current
    val prefs = ctx.vistra.prefs
    val player = remember { ExoPlayer.Builder(ctx).build() }
    val tracker = remember { OrientationTracker(ctx) }
    val glHolder = remember { arrayOfNulls<StereoGlView>(1) }
    var recenter by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }
    val uri = AppState.theatreUri

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(u, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            AppState.theatreUri = u
        }
    }
    LaunchedEffect(Unit) { if (AppState.theatreUri == null) picker.launch(arrayOf("video/*")) }

    DisposableEffect(Unit) {
        tracker.start()
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onVideoSizeChanged(vs: VideoSize) {
                glHolder[0]?.renderer?.let {
                    it.contentW = (vs.width * vs.pixelWidthHeightRatio).toInt().coerceAtLeast(1)
                    it.contentH = vs.height.coerceAtLeast(1)
                }
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release(); tracker.stop() }
    }
    GlLifecycle { glHolder[0] }
    LaunchedEffect(uri) {
        if (uri != null) { player.setMediaItem(MediaItem.fromUri(uri)); player.prepare(); player.playWhenReady = true }
    }
    LaunchedEffect(Unit) {
        while (true) { posMs = player.currentPosition; durMs = player.duration.coerceAtLeast(0L); delay(500) }
    }
    // head-anchored screen: the picture stays fixed in space while you turn your head
    var anchorYaw by remember { mutableFloatStateOf(tracker.yaw) }
    var anchorPitch by remember { mutableFloatStateOf(tracker.pitch) }
    LaunchedEffect(recenter) { anchorYaw = tracker.yaw; anchorPitch = tracker.pitch }
    LaunchedEffect(Unit) {
        while (true) {
            delay(16)
            val r = glHolder[0]?.renderer ?: continue
            if (prefs.theatreAnchored) {
                r.shiftX = (tan(wrapAngle(anchorYaw - tracker.yaw)) / 0.93f).coerceIn(-3f, 3f)
                r.shiftY = (tan(anchorPitch - tracker.pitch) / 0.93f).coerceIn(-3f, 3f)
            } else { r.shiftX = 0f; r.shiftY = 0f }
            glHolder[0]?.requestRender()
        }
    }

    fun toggle() { if (player.isPlaying) player.pause() else player.play() }
    val rows = listOf(
        listOf(
            VrItem("play", if (playing) "Pause" else "Play", if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, active = playing) { toggle() },
            VrItem("b10", "-10s", Icons.Outlined.Replay10) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) },
            VrItem("f10", "+10s", Icons.Outlined.Forward10) { player.seekTo(player.currentPosition + 10_000) },
            VrItem("s-", "Smaller", Icons.Outlined.Remove, repeat = true) { prefs.theatreScale = (prefs.theatreScale - 0.02f).coerceIn(0.3f, 1.6f) },
            VrItem("s+", "Larger", Icons.Outlined.Add, repeat = true) { prefs.theatreScale = (prefs.theatreScale + 0.02f).coerceIn(0.3f, 1.6f) },
            VrItem("anchor", "Lock", Icons.Outlined.Lock, active = prefs.theatreAnchored) { prefs.theatreAnchored = !prefs.theatreAnchored },
            VrItem("open", "Open", Icons.Outlined.FolderOpen) { picker.launch(arrayOf("video/*")) },
        ),
        listOf(
            VrItem("info", "Info", Icons.Outlined.Info, active = prefs.hudVisible) { prefs.hudEnabled = true; prefs.hudVisible = !prefs.hudVisible },
            VrItem("center", "Recenter", Icons.Outlined.GpsFixed) { recenter++ },
            VrItem("exit", "Exit", Icons.Outlined.Close) { AppState.back() },
        ),
    )
    val handleVoice = rememberUpdatedState<(VoiceAction) -> Boolean> { a ->
        when (a) {
            VoiceAction.Play -> { player.play(); true }
            VoiceAction.Pause -> { player.pause(); true }
            VoiceAction.Recenter -> { recenter++; true }
            else -> false
        }
    }
    val handlePad = rememberUpdatedState<(ControllerAction) -> Boolean> { c ->
        when (c) {
            ControllerAction.SELECT -> { toggle(); true }
            ControllerAction.LEFT -> { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)); true }
            ControllerAction.RIGHT -> { player.seekTo(player.currentPosition + 10_000); true }
            ControllerAction.ZOOM_IN -> { prefs.theatreScale = (prefs.theatreScale + 0.05f).coerceIn(0.3f, 1.6f); true }
            ControllerAction.ZOOM_OUT -> { prefs.theatreScale = (prefs.theatreScale - 0.05f).coerceIn(0.3f, 1.6f); true }
            ControllerAction.RECENTER -> { recenter++; true }
            ControllerAction.BACK -> { AppState.back(); true }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        AppState.voiceHandler = { handleVoice.value(it) }
        AppState.controllerHandler = { handlePad.value(it) }
        onDispose { AppState.voiceHandler = null; AppState.controllerHandler = null }
    }
    fun mmss(ms: Long) = "%d:%02d".format(Locale.US, ms / 60000, (ms / 1000) % 60)
    val status = if (uri == null) "NO VIDEO SELECTED - tap Open" else "${mmss(posMs)} / ${mmss(durMs)}"

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            StereoGlView(c, prefs, StereoMode.THEATRE).also { v ->
                glHolder[0] = v
                v.renderer.onVideoSurface = { s -> player.setVideoSurface(s) }
            }
        })
        VrStereoOverlay(tracker, rows, recenter, panelDrop = 0.55f, statusLine = status, padIndex = null)
    }
}
