package com.vistra.app.pano

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.vistra.app.AppState
import com.vistra.app.Prefs
import com.vistra.app.hud.InfoBar
import com.vistra.app.input.ControllerAction
import com.vistra.app.media.MediaStoreUtil
import com.vistra.app.media.MediaGrid
import com.vistra.app.media.TabChips
import com.vistra.app.ui.*
import com.vistra.app.vistra
import com.vistra.app.voice.VoiceAction
import com.vistra.app.vr.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

internal const val PANO_FRAG = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vNdc;
uniform sampler2D uTex;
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
  gl_FragColor = vec4(texture2D(uTex, vec2(az / (2.0 * PI) + 0.5, 0.5 - el / PI)).rgb * edge, 1.0);
}
"""

internal const val PANO_VERT = """
attribute vec2 aPos;
varying vec2 vNdc;
void main() { vNdc = aPos; gl_Position = vec4(aPos, 0.0, 1.0); }
"""

class PanoRenderer(private val prefs: Prefs) : GLSurfaceView.Renderer {
    @Volatile var yaw = 0f
    @Volatile var pitch = 0f
    @Volatile var fovY = 1.3f
    @Volatile var vr = false
    @Volatile private var bitmap: Bitmap? = null
    @Volatile private var dirty = false
    private var tex = 0
    private var hasTex = false
    private var prog = 0
    private var maxTex = 2048
    private var w = 1
    private var h = 1
    private val quad = quadBuffer()

    fun setBitmap(b: Bitmap) { bitmap = b; dirty = true }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val ids = IntArray(1); GLES20.glGenTextures(1, ids, 0); tex = ids[0]
        val mt = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, mt, 0); maxTex = mt[0]
        prog = buildProgram(PANO_VERT, PANO_FRAG)
        hasTex = false
        if (bitmap != null) dirty = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height }

    private fun upload() {
        var b = bitmap ?: return
        val m = maxOf(b.width, b.height)
        if (m > maxTex) {
            val s = maxTex.toFloat() / m
            b = Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
        hasTex = true; dirty = false
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (dirty) upload()
        if (!hasTex) return
        val y = yaw; val p = pitch
        val fx = sin(y) * cos(p); val fy = cos(y) * cos(p); val fz = sin(p)
        val rx = cos(y); val ry = -sin(y); val rz = 0f
        val ux = -sin(y) * sin(p); val uy = -cos(y) * sin(p); val uz = cos(p)

        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uR"), rx, ry, rz)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uU"), ux, uy, uz)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(prog, "uF"), fx, fy, fz)
        val aPos = GLES20.glGetAttribLocation(prog, "aPos")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
        val uTan = GLES20.glGetUniformLocation(prog, "uTan"); val uOff = GLES20.glGetUniformLocation(prog, "uOff")
        val uK = GLES20.glGetUniformLocation(prog, "uK"); val uAsp = GLES20.glGetUniformLocation(prog, "uAsp")
        val uMask = GLES20.glGetUniformLocation(prog, "uMask")
        if (!vr) {
            GLES20.glViewport(0, 0, w, h)
            val ty = tan(fovY / 2f); val asp = w.toFloat() / h
            GLES20.glUniform2f(uTan, ty * asp, ty); GLES20.glUniform2f(uOff, 0f, 0f)
            GLES20.glUniform1f(uK, 0f); GLES20.glUniform1f(uAsp, asp); GLES20.glUniform1f(uMask, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } else {
            val ew = w / 2; val asp = ew.toFloat() / h; val ty = tan(0.75f)
            GLES20.glUniform2f(uTan, ty * asp, ty); GLES20.glUniform1f(uK, prefs.calDistortion); GLES20.glUniform1f(uAsp, asp)
            GLES20.glUniform1f(uMask, if (prefs.lensMask) 1f else 0f)
            for (eye in 0..1) {
                GLES20.glViewport(eye * ew, 0, ew, h)
                GLES20.glUniform2f(uOff, (if (eye == 0) -1f else 1f) * prefs.calSep, prefs.calOffY)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            }
        }
        GLES20.glDisableVertexAttribArray(aPos)
    }
}

class PanoGlView(ctx: Context, prefs: Prefs) : GLSurfaceView(ctx) {
    val renderer = PanoRenderer(prefs)
    init { setEGLContextClientVersion(2); setRenderer(renderer); renderMode = RENDERMODE_WHEN_DIRTY }
}

private fun decodeSampled(ctx: Context, uri: Uri, maxW: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
    var s = 1
    while (o.outWidth / s > maxW) s *= 2
    val o2 = BitmapFactory.Options().apply { inSampleSize = s }
    return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
}

@Composable
fun ViewerScreen() {
    val uri = AppState.viewerUri
    if (uri == null) ViewerPicker() else ViewerContent(uri)
}

@Composable
private fun ViewerPicker() {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val storeTab = listOf(2, 4, 0)[tab]
    val entries by produceState(emptyList<com.vistra.app.media.MediaEntry>(), storeTab) {
        value = withContext(Dispatchers.IO) { MediaStoreUtil.query(ctx, storeTab) }
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) AppState.viewerUri = u }
    ScreenScaffold("360\u00B0 Viewer", { AppState.back() }, scroll = false) {
        BodyText("Choose a 360\u00B0 image to explore. Drag to look around, pinch to zoom, or use the phone's gyroscope.")
        TabChips(listOf("360", "Imported", "Photos"), tab) { tab = it }
        VButton("Open a file...", icon = Icons.Outlined.FolderOpen, onClick = { opener.launch(arrayOf("image/*")) })
        MediaGrid(entries.filter { !it.video }, Modifier.weight(1f)) { AppState.viewerUri = it.uri }
    }
}

@Composable
private fun ViewerContent(uri: Uri) {
    val ctx = LocalContext.current
    val app = ctx.vistra
    val prefs = app.prefs
    val tracker = remember { OrientationTracker(ctx) }
    val glHolder = remember { arrayOfNulls<PanoGlView>(1) }
    val bmp by produceState<Bitmap?>(null, uri) { value = withContext(Dispatchers.IO) { runCatching { decodeSampled(ctx, uri, 4096) }.getOrNull() } }
    var loadFailed by remember { mutableStateOf(false) }
    var yawZero by remember { mutableFloatStateOf(0f) }
    var dragYaw by remember { mutableFloatStateOf(0f) }
    var dragPitch by remember { mutableFloatStateOf(0f) }
    var fov by remember { mutableFloatStateOf(1.3f) }
    var controls by remember { mutableStateOf(true) }
    var recenterKey by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) { tracker.start(); onDispose { tracker.stop() } }
    GlLifecycle { glHolder[0] }
    fun recenter() { yawZero = tracker.yaw; dragYaw = 0f; dragPitch = 0f; recenterKey++ }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(400); yawZero = tracker.yaw }
    LaunchedEffect(bmp) { bmp?.let { glHolder[0]?.renderer?.setBitmap(it); glHolder[0]?.requestRender() } }
    LaunchedEffect(Unit) {
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            val r = glHolder[0]?.renderer ?: continue
            val gyro = prefs.viewerGyro && tracker.available
            r.yaw = if (gyro) wrapAngle(tracker.yaw - yawZero) + dragYaw else dragYaw
            r.pitch = ((if (gyro) tracker.pitch else 0f) + dragPitch).coerceIn(-1.55f, 1.55f)
            r.fovY = fov
            r.vr = prefs.viewerVr
            glHolder[0]?.requestRender()
        }
    }

    val handleVoice = rememberUpdatedState<(VoiceAction) -> Boolean> { a ->
        when (a) { VoiceAction.Recenter -> { recenter(); true }; VoiceAction.Back -> { AppState.viewerUri = null; AppState.back(); true }; else -> false }
    }
    val handlePad = rememberUpdatedState<(ControllerAction) -> Boolean> { c ->
        when (c) {
            ControllerAction.RECENTER -> { recenter(); true }
            ControllerAction.SELECT -> { prefs.viewerGyro = !prefs.viewerGyro; true }
            ControllerAction.MENU -> { prefs.viewerVr = !prefs.viewerVr; true }
            ControllerAction.ZOOM_IN -> { fov = (fov - 0.08f).coerceIn(0.6f, 1.9f); true }
            ControllerAction.ZOOM_OUT -> { fov = (fov + 0.08f).coerceIn(0.6f, 1.9f); true }
            ControllerAction.BACK -> { if (prefs.viewerVr) prefs.viewerVr = false else { AppState.viewerUri = null; AppState.back() }; true }
            else -> false
        }
    }
    DisposableEffect(Unit) {
        AppState.voiceHandler = { handleVoice.value(it) }
        AppState.controllerHandler = { handlePad.value(it) }
        onDispose { AppState.voiceHandler = null; AppState.controllerHandler = null }
    }

    fun exit() { AppState.viewerUri = null; AppState.back() }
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
            factory = { c -> PanoGlView(c, prefs).also { glHolder[0] = it; bmp?.let { b -> it.renderer.setBitmap(b) } } },
        )
        if (bmp == null) Text("Loading...", color = VColors.Muted, modifier = Modifier.align(Alignment.Center))

        if (prefs.viewerVr) {
            val rows = listOf(
                listOf(
                    VrItem("gyro", "Gyro", Icons.Outlined.Explore, active = prefs.viewerGyro) { prefs.viewerGyro = !prefs.viewerGyro },
                    VrItem("info", "Info", if (prefs.hudVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, active = prefs.hudVisible) { prefs.hudEnabled = true; prefs.hudVisible = !prefs.hudVisible },
                    VrItem("exp", "Expand", Icons.Outlined.UnfoldMore, active = prefs.hudExpanded) { prefs.hudExpanded = !prefs.hudExpanded },
                    VrItem("pos", "Info pos", Icons.Outlined.SwapVert) { prefs.hudTop = !prefs.hudTop },
                    VrItem("center", "Recenter", Icons.Outlined.GpsFixed) { recenter() },
                    VrItem("novr", "Flat", Icons.Outlined.Fullscreen) { prefs.viewerVr = false },
                    VrItem("exit", "Exit", Icons.Outlined.Close) { exit() },
                )
            )
            VrStereoOverlay(tracker, rows, recenterKey, panelDrop = 0.45f, statusLine = null, padIndex = null)
        } else {
            Box(Modifier.fillMaxSize().statusBarsPadding().padding(10.dp)) {
                InfoBar(app.hud, prefs, Modifier.align(if (prefs.hudTop) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth().padding(top = if (prefs.hudTop) 36.dp else 0.dp, bottom = if (prefs.hudTop) 0.dp else 60.dp))
                if (controls) {
                    GlassPanel(Modifier.align(if (prefs.hudTop) Alignment.BottomCenter else Alignment.TopCenter)) {
                        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Tool(Icons.Outlined.Explore, prefs.viewerGyro) { prefs.viewerGyro = !prefs.viewerGyro }
                            Tool(Icons.Outlined.Vrpano, false) { prefs.viewerVr = true }
                            Tool(Icons.Outlined.GpsFixed, false) { recenter() }
                            Tool(if (prefs.hudVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, prefs.hudVisible) { prefs.hudEnabled = true; prefs.hudVisible = !prefs.hudVisible }
                            Tool(Icons.Outlined.UnfoldMore, prefs.hudExpanded) { prefs.hudExpanded = !prefs.hudExpanded }
                            Tool(Icons.Outlined.SwapVert, false) { prefs.hudTop = !prefs.hudTop }
                            Tool(Icons.Outlined.Close, false) { exit() }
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
