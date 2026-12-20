package com.vistra.app.video360

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.vistra.app.AppState
import com.vistra.app.Prefs
import com.vistra.app.camera.CameraController
import com.vistra.app.hud.InfoBar
import com.vistra.app.input.ControllerAction
import com.vistra.app.media.MediaGrid
import com.vistra.app.media.MediaStoreUtil
import com.vistra.app.media.TabChips
import com.vistra.app.pano.PANO_FRAG
import com.vistra.app.pano.PANO_VERT
import com.vistra.app.ui.*
import com.vistra.app.vistra
import com.vistra.app.voice.VoiceAction
import com.vistra.app.vr.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

private const val HP = "#ifdef GL_FRAGMENT_PRECISION_HIGH\nprecision highp float;\n#else\nprecision mediump float;\n#endif\n"

/** Paints the current video frame into an equirectangular canvas at the orientation the camera had. */
private const val ACC_FRAG = "#extension GL_OES_EGL_image_external : require\n$HP" + """
varying vec2 vNdc;
uniform samplerExternalOES uTex;
uniform mat4 uTexM;
uniform vec3 uC0; uniform vec3 uC1; uniform vec3 uC2;
uniform vec2 uTan;
const float PI = 3.14159265;
void main() {
  float az = vNdc.x * PI;
  float el = -vNdc.y * PI * 0.5;
  vec3 d = vec3(sin(az) * cos(el), cos(az) * cos(el), sin(el));
  vec3 dev = vec3(dot(uC0, d), dot(uC1, d), dot(uC2, d));
  float depth = -dev.z;
  if (depth < 0.05) discard;
  vec2 n = vec2(dev.x / depth / uTan.x, dev.y / depth / uTan.y);
  if (abs(n.x) > 1.0 || abs(n.y) > 1.0) discard;
  vec2 e = 1.0 - abs(n);
  float a = smoothstep(0.0, 0.06, min(e.x, e.y));
  vec4 tc = uTexM * vec4(n * 0.5 + 0.5, 0.0, 1.0);
  gl_FragColor = vec4(texture2D(uTex, tc.xy).rgb, a);
}
"""

/** Shows a plain equirectangular 360 video (e.g. from a 360 camera) directly. */
private const val OES_VIEW_FRAG = "#extension GL_OES_EGL_image_external : require\n$HP" + """
varying vec2 vNdc;
uniform samplerExternalOES uTex;
uniform mat4 uTexM;
uniform vec3 uR; uniform vec3 uU; uniform vec3 uF;
uniform vec2 uTan; uniform vec2 uOff;
uniform float uK; uniform float uAsp; uniform float uMask;
const float PI = 3.14159265;
void main() {
  vec2 p0 = vNdc - uOff;
  float mk = pow(abs(p0.x), 4.0) + pow(abs(p0.y), 4.0);
  float edge = mix(1.0, 1.0 - smoothstep(0.80, 1.0, mk), uMask);
  vec2 pa = vec2(p0.x * uAsp, p0.y);
  vec2 p = p0 * (1.0 + uK * dot(pa, pa));
  vec3 d = normalize(uF + uR * (p.x * uTan.x) + uU * (p.y * uTan.y));
  float az = atan(d.x, d.y);
  float el = asin(clamp(d.z, -1.0, 1.0));
  vec4 tc = uTexM * vec4(az / (2.0 * PI) + 0.5, 0.5 + el / PI, 0.0, 1.0);
  gl_FragColor = vec4(texture2D(uTex, tc.xy).rgb * edge, 1.0);
}
"""

private const val FBO_W = 2048
private const val FBO_H = 1024

class Video360Renderer(private val prefs: Prefs, private val glView: GLSurfaceView) : GLSurfaceView.Renderer {
    @Volatile var sensorMode = true
    @Volatile var yaw = 0f
    @Volatile var pitch = 0f
    @Volatile var fovY = 1.3f
    @Volatile var vr = false
    @Volatile var curM: FloatArray? = null
    @Volatile var tanH = 0.6f
    @Volatile var tanV = 0.4f
    @Volatile var clearRequested = false
    @Volatile var onVideoSurface: ((Surface) -> Unit)? = null

    private var st: SurfaceTexture? = null
    private var texId = 0
    private var fboTex = 0
    private var fbo = 0
    private var accProg = 0
    private var progOes = 0
    private var prog2d = 0
    private val texM = FloatArray(16)
    private var hasFrame = false
    @Volatile private var frameReady = false
    private var w = 1
    private var h = 1
    private val quad = quadBuffer()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0); texId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
        val s = SurfaceTexture(texId)
        s.setOnFrameAvailableListener { frameReady = true; glView.requestRender() }
        st?.release(); st = s; hasFrame = false

        // equirect canvas (framebuffer texture)
        GLES20.glGenTextures(1, ids, 0); fboTex = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, FBO_W, FBO_H, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR,
            GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE))
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v)
        GLES20.glGenFramebuffers(1, ids, 0); fbo = ids[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, fboTex, 0)
        clearCanvas()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)

        accProg = buildProgram(PANO_VERT, ACC_FRAG)
        progOes = buildProgram(PANO_VERT, OES_VIEW_FRAG)
        prog2d = buildProgram(PANO_VERT, PANO_FRAG)
        onVideoSurface?.let { cb -> val surf = Surface(s); glView.post { cb(surf) } }
    }

    private fun clearCanvas() {
        GLES20.glViewport(0, 0, FBO_W, FBO_H)
        GLES20.glClearColor(0.03f, 0.04f, 0.06f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height }

    private fun accumulate() {
        val m = curM ?: return
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glViewport(0, 0, FBO_W, FBO_H)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(accProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(accProg, "uTex"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(accProg, "uTexM"), 1, false, texM, 0)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(accProg, "uC0"), m[0], m[3], m[6])
        GLES20.glUniform3f(GLES20.glGetUniformLocation(accProg, "uC1"), m[1], m[4], m[7])
        GLES20.glUniform3f(GLES20.glGetUniformLocation(accProg, "uC2"), m[2], m[5], m[8])
        GLES20.glUniform2f(GLES20.glGetUniformLocation(accProg, "uTan"), tanH, tanV)
        drawQuad(accProg)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    private fun drawQuad(prog: Int) {
        val aPos = GLES20.glGetAttribLocation(prog, "aPos")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
    }

    private fun display(oes: Boolean) {
        val prog = if (oes) progOes else prog2d
        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        if (oes) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uTexM"), 1, false, texM, 0)
        } else GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0)
        val y = yaw; val p = pitch
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uR"), cos(y), -sin(y), 0f)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uU"), -sin(y) * sin(p), -cos(y) * sin(p), cos(p))
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uF"), sin(y) * cos(p), cos(y) * cos(p), sin(p))
        val uTan = GLES20.glGetUniformLocation(prog, "uTan"); val uOff = GLES20.glGetUniformLocation(prog, "uOff")
        val uK = GLES20.glGetUniformLocation(prog, "uK"); val uAsp = GLES20.glGetUniformLocation(prog, "uAsp")
        val uMask = GLES20.glGetUniformLocation(prog, "uMask")
        if (!vr) {
            GLES20.glViewport(0, 0, w, h)
            val ty = tan(fovY / 2f); val asp = w.toFloat() / h
            GLES20.glUniform2f(uTan, ty * asp, ty); GLES20.glUniform2f(uOff, 0f, 0f)
            GLES20.glUniform1f(uK, 0f); GLES20.glUniform1f(uAsp, asp); GLES20.glUniform1f(uMask, 0f)
            drawQuad(prog)
        } else {
            val ew = w / 2; val asp = ew.toFloat() / h; val ty = tan(0.75f)
            GLES20.glUniform2f(uTan, ty * asp, ty); GLES20.glUniform1f(uK, prefs.calDistortion); GLES20.glUniform1f(uAsp, asp)
            GLES20.glUniform1f(uMask, if (prefs.lensMask) 1f else 0f)
            for (eye in 0..1) {
                GLES20.glViewport(eye * ew, 0, ew, h)
                GLES20.glUniform2f(uOff, (if (eye == 0) -1f else 1f) * prefs.calSep, prefs.calOffY)
                drawQuad(prog)
            }
        }
    }

    override fun onDrawFrame(gl: GL10?) {
        val s = st ?: return
        if (clearRequested) {
            clearRequested = false
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo); clearCanvas(); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }
        if (frameReady) {
            frameReady = false
            try { s.updateTexImage(); s.getTransformMatrix(texM); hasFrame = true } catch (e: Exception) { return }
            if (sensorMode) accumulate()
        }
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (!hasFrame && !sensorMode) return
        display(oes = !sensorMode)
    }
}

class Video360GlView(ctx: Context, prefs: Prefs) : GLSurfaceView(ctx) {
    val renderer = Video360Renderer(prefs, this)
    init { setEGLContextClientVersion(2); setRenderer(renderer); renderMode = RENDERMODE_WHEN_DIRTY }
}

// ------------------------------------------------------------------ recorder

@Composable
fun Video360RecorderScreen() {
    RequirePermissions(CAMERA_PERMS, listOf(android.Manifest.permission.CAMERA)) { RecorderContent() }
}

@Composable
private fun RecorderContent() {
    val ctx = LocalContext.current
    val prefs = ctx.vistra.prefs
    val owner = LocalLifecycleOwner.current
    val cam = remember { CameraController(ctx, prefs) }
    val tracker = remember { OrientationTracker(ctx) }
    val session = remember { Video360Session(ctx, cam, tracker, prefs) }
    var msg by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { tracker.start(); onDispose { tracker.stop(); cam.release() } }
    DisplayRotationEffect { cam.setRotation(it); tracker.displayRotation = it }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(500); tick++ } }

    fun toggle() { if (cam.isRecording) session.stop() else session.start { msg = it } }
    val handlePad = rememberUpdatedState<(ControllerAction) -> Boolean> { c ->
        when (c) { ControllerAction.SELECT, ControllerAction.VIDEO -> { toggle(); true }; ControllerAction.BACK -> { AppState.back(); true }; else -> false }
    }
    DisposableEffect(Unit) {
        AppState.controllerHandler = { handlePad.value(it) }
        AppState.voiceHandler = { a -> when (a) { VoiceAction.StartRec -> { if (!cam.isRecording) toggle(); true }; VoiceAction.StopRec -> { if (cam.isRecording) toggle(); true }; else -> false } }
        onDispose { AppState.controllerHandler = null; AppState.voiceHandler = null }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c -> PreviewView(c).also { pv -> cam.bind(owner, pv.surfaceProvider) } })
        IconButton({ AppState.back() }, Modifier.align(Alignment.TopStart).statusBarsPadding()) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = Color.White)
        }
        // coverage map: filled cells = directions already filmed
        val cols = session.grid.cols; val rows = session.grid.rows
        Canvas(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(10.dp).size(180.dp, 90.dp)) {
            tick.let { }
            drawRect(Color(0x99000000), Offset.Zero, size)
            val cw = size.width / cols; val ch = size.height / rows
            for (r in 0 until rows) for (c in 0 until cols) if (session.grid.seen[r * cols + c]) drawRect(VColors.Blue.copy(alpha = 0.7f), Offset(c * cw, r * ch), Size(cw, ch))
            // where the camera points now
            val yaw = tracker.yaw; val pitch = tracker.pitch
            val x = ((yaw / (2 * Math.PI)) + 0.5).toFloat() * size.width; val y = (0.5 - pitch / Math.PI).toFloat() * size.height
            drawCircle(Color.White, 4.dp.toPx(), Offset(x, y))
        }
        GlassPanel(Modifier.align(Alignment.BottomCenter).padding(12.dp).navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    if (cam.isRecording) "REC %02d:%02d".format(Locale.US, cam.recSeconds / 60, cam.recSeconds % 60) else "READY",
                    color = if (cam.isRecording) VColors.Red else VColors.Text, fontSize = 14.sp,
                )
                Text("${(session.coverage * 100).toInt()}% of sphere", color = VColors.Blue, fontSize = 14.sp)
                VButton(if (cam.isRecording) "Stop" else "Record 360\u00B0", icon = if (cam.isRecording) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord, accent = true, onClick = { toggle() })
            }
        }
        val hint = msg ?: if (!tracker.available) "No rotation sensor - cannot map the video" else if (cam.isRecording) "Slowly turn on the spot to fill the map" else "Stand still, hold the phone landscape, then record and turn slowly in a full circle"
        Text(hint, color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    }
}

// ------------------------------------------------------------------ player

@Composable
fun Video360Screen() {
    val uri = AppState.video360Uri
    if (uri == null) Video360Picker() else Video360Content(uri)
}

@Composable
private fun Video360Picker() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val store = listOf(3, 1, 4)[tab]
    val entries by produceState(emptyList<com.vistra.app.media.MediaEntry>(), store) { value = withContext(Dispatchers.IO) { MediaStoreUtil.query(ctx, store) } }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) AppState.video360Uri = u }
    ScreenScaffold("360\u00B0 Video", { AppState.back() }, scroll = false) {
        BodyText("Play a video recorded with VISTRA's 360\u00B0 recorder (frames are painted back onto the sphere where they were filmed), or any equirectangular 360\u00B0 video from a 360 camera.")
        TabChips(listOf("VISTRA 360", "Videos", "Imported"), tab) { tab = it }
        VButton("Open a video file...", icon = Icons.Outlined.FolderOpen, onClick = { opener.launch(arrayOf("video/*")) })
        MediaGrid(entries.filter { it.video }, Modifier.weight(1f)) { AppState.video360Uri = it.uri }
    }
}

@Composable
private fun Video360Content(uri: android.net.Uri) {
    val ctx = LocalContext.current
    val app = ctx.vistra
    val prefs = app.prefs
    val player = remember { ExoPlayer.Builder(ctx).build() }
    val tracker = remember { OrientationTracker(ctx) }
    val glHolder = remember { arrayOfNulls<Video360GlView>(1) }
    val track = remember(uri) { TrackStore.load(ctx, uri) }
    var sensorMode by remember(uri) { mutableStateOf(track != null) }
    var playing by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(1L) }
    var yawZero by remember { mutableFloatStateOf(0f) }
    var dragYaw by remember { mutableFloatStateOf(0f) }
    var dragPitch by remember { mutableFloatStateOf(0f) }
    var fov by remember { mutableFloatStateOf(1.3f) }
    var controls by remember { mutableStateOf(true) }
    var recenterKey by remember { mutableIntStateOf(0) }

    DisposableEffect(uri) {
        tracker.start()
        player.setMediaItem(MediaItem.fromUri(uri)); player.repeatMode = Player.REPEAT_MODE_OFF; player.prepare(); player.playWhenReady = true
        val l = object : Player.Listener { override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying } }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release(); tracker.stop() }
    }
    GlLifecycle { glHolder[0] }
    fun recenter() { yawZero = tracker.yaw; dragYaw = 0f; dragPitch = 0f; recenterKey++ }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(400); yawZero = tracker.yaw }
    LaunchedEffect(Unit) {
        val buf = FloatArray(9)
        while (true) {
            withFrameNanos { }
            val gl = glHolder[0] ?: continue
            val r = gl.renderer
            pos = player.currentPosition; dur = player.duration.coerceAtLeast(1L)
            r.sensorMode = sensorMode && track != null
            if (track != null) {
                r.tanH = tan(Math.toRadians(track.hFov / 2.0)).toFloat(); r.tanV = tan(Math.toRadians(track.vFov / 2.0)).toFloat()
                if (track.matrixAt(pos.toFloat() + prefs.trackSyncMs, buf)) r.curM = buf.copyOf()
            }
            val gyro = prefs.viewerGyro && tracker.available
            r.yaw = if (gyro) wrapAngle(tracker.yaw - yawZero) + dragYaw else dragYaw
            r.pitch = ((if (gyro) tracker.pitch else 0f) + dragPitch).coerceIn(-1.55f, 1.55f)
            r.fovY = fov; r.vr = prefs.viewerVr
            gl.requestRender()
        }
    }
    val handlePad = rememberUpdatedState<(ControllerAction) -> Boolean> { c ->
        when (c) {
            ControllerAction.SELECT -> { if (player.isPlaying) player.pause() else player.play(); true }
            ControllerAction.LEFT -> { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)); true }
            ControllerAction.RIGHT -> { player.seekTo(player.currentPosition + 10_000); true }
            ControllerAction.RECENTER -> { recenter(); true }
            ControllerAction.MENU -> { prefs.viewerVr = !prefs.viewerVr; true }
            ControllerAction.BACK -> { if (prefs.viewerVr) prefs.viewerVr = false else { AppState.video360Uri = null; AppState.back() }; true }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        AppState.controllerHandler = { handlePad.value(it) }
        AppState.voiceHandler = { a -> when (a) { VoiceAction.Play -> { player.play(); true }; VoiceAction.Pause -> { player.pause(); true }; VoiceAction.Recenter -> { recenter(); true }; else -> false } }
        onDispose { AppState.controllerHandler = null; AppState.voiceHandler = null }
    }
    fun exit() { AppState.video360Uri = null; AppState.back() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val k = fov / size.height
                        dragYaw -= pan.x * k; dragPitch += pan.y * k
                        fov = (fov / zoom).coerceIn(0.6f, 1.9f)
                    }
                }
                .pointerInput(Unit) { detectTapGestures { controls = !controls } },
            factory = { c -> Video360GlView(c, prefs).also { v -> glHolder[0] = v; v.renderer.onVideoSurface = { s -> player.setVideoSurface(s) } } },
        )
        if (prefs.viewerVr) {
            val rows = listOf(
                listOf(
                    VrItem("play", if (playing) "Pause" else "Play", if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, active = playing) { if (player.isPlaying) player.pause() else player.play() },
                    VrItem("b10", "-10s", Icons.Outlined.Replay10) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) },
                    VrItem("f10", "+10s", Icons.Outlined.Forward10) { player.seekTo(player.currentPosition + 10_000) },
                    VrItem("gyro", "Gyro", Icons.Outlined.Explore, active = prefs.viewerGyro) { prefs.viewerGyro = !prefs.viewerGyro },
                    VrItem("center", "Recenter", Icons.Outlined.GpsFixed) { recenter() },
                    VrItem("flat", "Flat", Icons.Outlined.Fullscreen) { prefs.viewerVr = false },
                    VrItem("exit", "Exit", Icons.Outlined.Close) { exit() },
                ),
                listOf(
                    VrItem("clear", "Clear", Icons.Outlined.Delete) { glHolder[0]?.renderer?.clearRequested = true },
                    VrItem("sy-", "Sync -", Icons.Outlined.Remove, repeat = true) { prefs.trackSyncMs = (prefs.trackSyncMs - 20).coerceIn(-1500, 1500) },
                    VrItem("sy+", "Sync +", Icons.Outlined.Add, repeat = true) { prefs.trackSyncMs = (prefs.trackSyncMs + 20).coerceIn(-1500, 1500) },
                    VrItem("info", "Info", Icons.Outlined.Info, active = prefs.hudVisible) { prefs.hudEnabled = true; prefs.hudVisible = !prefs.hudVisible },
                ),
            )
            VrStereoOverlay(tracker, rows, recenterKey, panelDrop = 0.45f, statusLine = "%d:%02d / %d:%02d".format(Locale.US, pos / 60000, (pos / 1000) % 60, dur / 60000, (dur / 1000) % 60), padIndex = null)
        } else {
            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(10.dp)) {
                InfoBar(app.hud, prefs, Modifier.align(if (prefs.hudTop) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth().padding(top = if (prefs.hudTop) 36.dp else 0.dp, bottom = if (prefs.hudTop) 0.dp else 120.dp))
                if (controls) {
                    GlassPanel(Modifier.align(if (prefs.hudTop) Alignment.BottomCenter else Alignment.TopCenter)) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Slider(
                                value = (pos.toFloat() / dur).coerceIn(0f, 1f), onValueChange = { player.seekTo((it * dur).toLong()) },
                                colors = SliderDefaults.colors(thumbColor = VColors.Blue, activeTrackColor = VColors.Blue, inactiveTrackColor = VColors.Line),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Tool(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, playing) { if (player.isPlaying) player.pause() else player.play() }
                                Tool(Icons.Outlined.Explore, prefs.viewerGyro) { prefs.viewerGyro = !prefs.viewerGyro }
                                Tool(Icons.Outlined.Vrpano, false) { prefs.viewerVr = true }
                                Tool(Icons.Outlined.GpsFixed, false) { recenter() }
                                if (track != null) {
                                    Tool(Icons.Outlined.Public, sensorMode) { sensorMode = !sensorMode }
                                    Tool(Icons.Outlined.Delete, false) { glHolder[0]?.renderer?.clearRequested = true }
                                    Tool(Icons.Outlined.Remove, false) { prefs.trackSyncMs = (prefs.trackSyncMs - 50).coerceIn(-1500, 1500) }
                                    Tool(Icons.Outlined.Add, false) { prefs.trackSyncMs = (prefs.trackSyncMs + 50).coerceIn(-1500, 1500) }
                                }
                                Tool(Icons.Outlined.Close, false) { exit() }
                            }
                            Text(
                                if (track != null) (if (sensorMode) "Sensor-mapped 360 video  \u2022  sync ${prefs.trackSyncMs} ms" else "Playing as flat equirectangular video")
                                else "Equirectangular 360 video (no VISTRA orientation track found)",
                                color = VColors.Muted, fontSize = 10.sp, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, null, tint = if (active) VColors.Blue else VColors.Text) }
}
