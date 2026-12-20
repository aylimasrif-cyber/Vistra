package com.vistra.app.vr

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2

fun wrapAngle(a: Float): Float {
    var x = a
    val twoPi = (2 * PI).toFloat()
    while (x > PI) x -= twoPi
    while (x < -PI) x += twoPi
    return x
}

/**
 * Head / device orientation from the gyro-fused rotation vector.
 * The "forward" direction is the direction the BACK camera looks at (-Z of the device),
 * which is exactly where a user looks when the phone sits in a VR headset.
 * yaw: radians clockwise from the reference north; pitch: radians, positive = looking up.
 */
class OrientationTracker(ctx: Context) : SensorEventListener {
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    var yaw by mutableFloatStateOf(0f); private set
    var pitch by mutableFloatStateOf(0f); private set
    var available by mutableStateOf(true); private set
    var sensorName by mutableStateOf(""); private set

    /** device -> world rotation matrix (row-major 3x3), latest sample. */
    val matrix = FloatArray(9).also { it[0] = 1f; it[4] = 1f; it[8] = 1f }
    /** Same, re-mapped to the screen orientation: x = screen right, y = screen up, -z = where the camera looks. */
    val smatrix = FloatArray(9).also { it[0] = 1f; it[4] = 1f; it[8] = 1f }
    @Volatile var displayRotation = Surface.ROTATION_0
    @Volatile var speed = 0f; private set       // rad/s
    @Volatile var hz = 0f; private set
    @Volatile var lastYaw = 0f; private set
    @Volatile var lastPitch = 0f; private set
    @Volatile var lastTs = 0L; private set
    /** Called on the main thread for every sample: (sensor timestamp ns, screen-aligned matrix). */
    @Volatile var onSample: ((Long, FloatArray) -> Unit)? = null

    private var lastT = 0L
    private var px = 0f; private var py = 1f; private var pz = 0f
    private var cnt = 0; private var cntT = 0L
    private var running = false

    // short history of orientation (for rotational time-warp of the camera image)
    private val hN = 512
    private val hT = LongArray(hN); private val hY = FloatArray(hN); private val hP = FloatArray(hN)
    private var hHead = 0; private var hCount = 0
    private val hLock = Any()

    fun start() {
        if (running) return
        val s = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (s == null) { available = false; return }
        sensorName = s.name
        running = sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
        available = running
    }

    fun stop() {
        sm.unregisterListener(this)
        running = false
    }

    /** Orientation (yaw, pitch) at sensor time [tNs]; false if the history does not cover it. Safe from any thread. */
    fun orientationAt(tNs: Long, out: FloatArray): Boolean = synchronized(hLock) {
        if (hCount < 2) return false
        var i = (hHead - 1 + hN) % hN
        var n = 0
        while (n < hCount - 1) {
            val j = (i - 1 + hN) % hN
            if (hT[j] <= tNs && tNs <= hT[i]) {
                val a = if (hT[i] == hT[j]) 1f else (tNs - hT[j]).toFloat() / (hT[i] - hT[j]).toFloat()
                out[0] = hY[j] + wrapAngle(hY[i] - hY[j]) * a
                out[1] = hP[j] + (hP[i] - hP[j]) * a
                return true
            }
            i = j; n++
        }
        false
    }

    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, e.values)
        when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, smatrix)
            Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, smatrix)
            Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(matrix, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, smatrix)
            else -> System.arraycopy(matrix, 0, smatrix, 0, 9)
        }
        val fx = -matrix[2]; val fy = -matrix[5]; val fz = -matrix[8]
        val yw = atan2(fx, fy)
        val pt = asin(fz.coerceIn(-1f, 1f))
        yaw = yw; pitch = pt
        lastYaw = yw; lastPitch = pt; lastTs = e.timestamp
        synchronized(hLock) {
            hT[hHead] = e.timestamp; hY[hHead] = yw; hP[hHead] = pt
            hHead = (hHead + 1) % hN; if (hCount < hN) hCount++
        }
        if (lastT != 0L) {
            val dt = (e.timestamp - lastT) / 1e9f
            if (dt > 0f) {
                val dot = (fx * px + fy * py + fz * pz).coerceIn(-1f, 1f)
                speed = acos(dot) / dt
            }
        }
        lastT = e.timestamp; px = fx; py = fy; pz = fz
        cnt++
        if (cntT == 0L) cntT = e.timestamp
        if (e.timestamp - cntT > 1_000_000_000L) { hz = cnt * 1e9f / (e.timestamp - cntT); cnt = 0; cntT = e.timestamp }
        onSample?.invoke(e.timestamp, smatrix)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
