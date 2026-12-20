package com.vistra.app.vr

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.view.Surface
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.core.content.ContextCompat
import com.vistra.app.Prefs
import com.vistra.app.camera.CameraDiagnostics
import com.vistra.app.camera.PerfStats
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.tan

enum class StereoMode { CAMERA, THEATRE }

private const val VERT = """
attribute vec2 aPos;
varying vec2 vNdc;
void main() { vNdc = aPos; gl_Position = vec4(aPos, 0.0, 1.0); }
"""

private const val FRAG = """
#extension GL_OES_EGL_image_external : require
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vNdc;
uniform samplerExternalOES uTex;
uniform mat4 uTexM;
uniform vec2 uScale;
uniform vec2 uOff;
uniform vec2 uFlip;
uniform float uK;
uniform float uAsp;
uniform float uMask;
uniform vec2 uMaskC;
void main() {
  vec2 mc = vNdc - uMaskC;
  float mk = pow(abs(mc.x), 4.0) + pow(abs(mc.y), 4.0);
  float edge = mix(1.0, 1.0 - smoothstep(0.80, 1.0, mk), uMask);
  vec2 p = vNdc;
  vec2 pa = vec2(p.x * uAsp, p.y);
  p = p * (1.0 + uK * dot(pa, pa));
  vec2 q = (p - uOff) / uScale;
  q = q * uFlip;
  if (abs(q.x) > 1.0 || abs(q.y) > 1.0) { gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0); return; }
  vec2 uv = q * 0.5 + 0.5;
  vec4 tc = uTexM * vec4(uv, 0.0, 1.0);
  gl_FragColor = vec4(texture2D(uTex, tc.xy).rgb * edge, 1.0);
}
"""

fun buildProgram(vs: String, fs: String): Int {
    fun sh(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
        val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) throw RuntimeException("Shader error: " + GLES20.glGetShaderInfoLog(s))
        return s
    }
    val p = GLES20.glCreateProgram()
    GLES20.glAttachShader(p, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(p, sh(GLES20.GL_FRAGMENT_SHADER, fs))
    GLES20.glLinkProgram(p)
    return p
}

fun quadBuffer(): FloatBuffer =
    ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0)
    }

/**
 * Draws a live external texture (camera preview or video) twice (left/right eye) with
 * calibration: eye separation, offsets, scale, lens pre-distortion, rotation fixes.
 */
class StereoRenderer(
    private val ctx: Context,
    private val prefs: Prefs,
    private val mode: StereoMode,
    private val glView: GLSurfaceView,
    private val tracker: OrientationTracker? = null,
) : GLSurfaceView.Renderer {
    private val lock = Any()
    private var st: SurfaceTexture? = null
    private var texId = 0
    private var prog = 0
    private var pending: SurfaceRequest? = null
    private val quad = quadBuffer()
    private val texM = FloatArray(16)
    private val comb = FloatArray(16)
    private var hasFrame = false
    @Volatile private var frameReady = false
    private var w = 1
    private var h = 1
    private val realtimeClock = CameraDiagnostics.timestampIsRealtime(ctx)
    @Volatile private var lastFrameTs = 0L
    private val fovPair by lazy { CameraDiagnostics.portraitFov(ctx, null) } // (short side, long side) degrees
    private val ypThen = FloatArray(2)
    private val warp = FloatArray(2)

    @Volatile var rotationDeg = 0
    @Volatile var contentW = 16
    @Volatile var contentH = 9
    @Volatile var shiftX = 0f
    @Volatile var shiftY = 0f
    /** Theatre only: delivers a Surface for the video player once GL is ready. */
    @Volatile var onVideoSurface: ((Surface) -> Unit)? = null

    // stats
    private var camFrames = 0
    private var drawFrames = 0
    private var statT = SystemClock.elapsedRealtime()
    private var latSum = 0.0
    private var latN = 0

    fun onSurfaceRequest(req: SurfaceRequest) {
        synchronized(lock) { pending?.willNotProvideSurface(); pending = req }
        tryProvide()
    }

    private fun tryProvide() {
        val (s, req) = synchronized(lock) {
            val a = st
            val b = pending
            if (a == null || b == null) return
            pending = null
            a to b
        }
        val res = req.resolution
        s.setDefaultBufferSize(res.width, res.height)
        contentW = res.width; contentH = res.height
        val exec = ContextCompat.getMainExecutor(ctx)
        req.setTransformationInfoListener(exec) { info -> rotationDeg = info.rotationDegrees }
        val surface = Surface(s)
        req.provideSurface(surface, exec) { surface.release() }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texId = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val s = SurfaceTexture(texId)
        s.setOnFrameAvailableListener { t ->
            camFrames++
            if (realtimeClock) { latSum += (SystemClock.elapsedRealtimeNanos() - t.timestamp) / 1e6; latN++ }
            frameReady = true
            glView.requestRender()
        }
        synchronized(lock) { st?.release(); st = s }
        hasFrame = false
        prog = buildProgram(VERT, FRAG)
        tryProvide()
        onVideoSurface?.let { cb -> val surf = Surface(s); glView.post { cb(surf) } }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val s = st ?: return
        if (frameReady) {
            frameReady = false
            try { s.updateTexImage(); s.getTransformMatrix(texM); lastFrameTs = s.timestamp; hasFrame = true } catch (e: Exception) { return }
        }
        if (!hasFrame) return

        // rotate sampling coordinates by the camera's rotation (+ user safety-net adjust)
        val rot = ((rotationDeg + prefs.calRotAdjust) % 360 + 360) % 360
        System.arraycopy(texM, 0, comb, 0, 16)
        Matrix.translateM(comb, 0, 0.5f, 0.5f, 0f)
        Matrix.rotateM(comb, 0, rot.toFloat(), 0f, 0f, 1f)
        Matrix.translateM(comb, 0, -0.5f, -0.5f, 0f)
        val swap = rot == 90 || rot == 270
        val dispW = (if (swap) contentH else contentW).toFloat()
        val dispH = (if (swap) contentW else contentH).toFloat()
        val ca = dispW / dispH

        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uTex"), 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uTexM"), 1, false, comb, 0)
        val aPos = GLES20.glGetAttribLocation(prog, "aPos")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad)

        val eyeW = w / 2
        val va = eyeW.toFloat() / h
        var sx: Float; var sy: Float
        if (mode == StereoMode.CAMERA) { // cover: fill the eye view
            if (ca > va) { sx = ca / va; sy = 1f } else { sx = 1f; sy = va / ca }
            sx *= prefs.calScale; sy *= prefs.calScale
        } else { // theatre: contain
            if (ca > va) { sx = 1f; sy = va / ca } else { sx = ca / va; sy = 1f }
            sx *= prefs.theatreScale; sy *= prefs.theatreScale
        }
        val flipX = (if (prefs.calRot180) -1f else 1f) * (if (prefs.calMirror) -1f else 1f)
        val flipY = if (prefs.calRot180) -1f else 1f
        GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uScale"), sx, sy)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(prog, "uFlip"), flipX, flipY)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uK"), prefs.calDistortion)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uAsp"), va)
        val uOff = GLES20.glGetUniformLocation(prog, "uOff")
        val uMaskC = GLES20.glGetUniformLocation(prog, "uMaskC")
        GLES20.glUniform1f(GLES20.glGetUniformLocation(prog, "uMask"), if (prefs.lensMask) 1f else 0f)
        // rotational time-warp: shift the (old) camera frame by how far the head has turned since it was captured
        var wx = 0f; var wy = 0f
        val tr = tracker
        if (mode == StereoMode.CAMERA && prefs.timewarp && tr != null && realtimeClock && lastFrameTs > 0L && tr.orientationAt(lastFrameTs, ypThen)) {
            val landscape = dispW > dispH
            val hF = if (landscape) fovPair.second else fovPair.first
            val vF = if (landscape) fovPair.first else fovPair.second
            Warp.shift(
                wrapAngle(tr.lastYaw - ypThen[0]), tr.lastPitch - ypThen[1],
                tan(Math.toRadians(hF / 2.0)).toFloat(), tan(Math.toRadians(vF / 2.0)).toFloat(), sx, sy, flipX, flipY, warp,
            )
            wx = warp[0].coerceIn(-0.5f, 0.5f); wy = warp[1].coerceIn(-0.5f, 0.5f)
        }
        for (eye in 0..1) {
            val sign = if (eye == 0) -1f else 1f
            val ox = sign * prefs.calSep + prefs.calOffX + wx + (if (mode == StereoMode.THEATRE) shiftX else 0f)
            val oy = prefs.calOffY + wy + (if (mode == StereoMode.THEATRE) shiftY else 0f)
            GLES20.glViewport(eye * eyeW, 0, eyeW, h)
            GLES20.glUniform2f(uOff, ox, oy)
            GLES20.glUniform2f(uMaskC, sign * prefs.calSep, 0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
        GLES20.glDisableVertexAttribArray(aPos)

        drawFrames++
        val now = SystemClock.elapsedRealtime()
        if (now - statT >= 1000) {
            val dt = (now - statT) / 1000f
            PerfStats.cameraFps = camFrames / dt; PerfStats.renderFps = drawFrames / dt
            PerfStats.frames += camFrames
            if (latN > 0) PerfStats.latencyMs = (latSum / latN).toFloat()
            camFrames = 0; drawFrames = 0; latSum = 0.0; latN = 0; statT = now
        }
    }
}

class StereoGlView(ctx: Context, prefs: Prefs, mode: StereoMode, tracker: OrientationTracker? = null) : GLSurfaceView(ctx) {
    val renderer = StereoRenderer(ctx, prefs, mode, this, tracker)
    val surfaceProvider = Preview.SurfaceProvider { req -> renderer.onSurfaceRequest(req) }

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }
}
