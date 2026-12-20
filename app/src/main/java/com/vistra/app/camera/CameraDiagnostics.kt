package com.vistra.app.camera

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlin.math.atan

/** Live performance counters filled in by the GL renderers. */
object PerfStats {
    @Volatile var cameraFps = 0f
    @Volatile var renderFps = 0f
    @Volatile var latencyMs = -1f      // sensor timestamp -> app, only when the sensor clock is REALTIME
    @Volatile var frames = 0L
}

object CameraDiagnostics {
    private fun manager(ctx: Context) = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    fun mainBackId(ctx: Context): String? = runCatching {
        val cm = manager(ctx)
        cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
    }.getOrNull()

    fun hdrSupported(ctx: Context): Boolean = runCatching {
        val id = mainBackId(ctx) ?: return false
        manager(ctx).getCameraCharacteristics(id).get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)
            ?.contains(CaptureRequest.CONTROL_SCENE_MODE_HDR) == true
    }.getOrDefault(false)

    /** Steady 30 fps range for low-latency passthrough (Samsung A-series can drift to 15-30 in dim light otherwise). */
    fun pickFpsRange(ctx: Context): android.util.Range<Int>? = runCatching {
        val id = mainBackId(ctx) ?: return null
        val r = manager(ctx).getCameraCharacteristics(id).get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return null
        r.firstOrNull { it.lower == 30 && it.upper == 30 } ?: r.filter { it.upper == 30 }.maxByOrNull { it.lower }
    }.getOrNull()

    fun timestampIsRealtime(ctx: Context): Boolean = runCatching {
        val id = mainBackId(ctx) ?: return false
        manager(ctx).getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
    }.getOrDefault(false)

    /** Horizontal/vertical FOV (degrees) of an UPRIGHT PORTRAIT image from the main back camera. */
    fun portraitFov(ctx: Context, id: String?): Pair<Float, Float> {
        try {
            val cid = id?.takeIf { it.isNotEmpty() } ?: mainBackId(ctx) ?: return 62f to 80f
            val c = manager(ctx).getCameraCharacteristics(cid)
            val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return 62f to 80f
            val f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return 62f to 80f
            // sensor "width" is its long side; in an upright portrait image the long side is vertical
            val longFov = Math.toDegrees(2.0 * atan(size.width / (2.0 * f))).toFloat()
            val shortFov = Math.toDegrees(2.0 * atan(size.height / (2.0 * f))).toFloat()
            return shortFov to longFov
        } catch (e: Exception) {
            return 62f to 80f
        }
    }

    fun report(ctx: Context): String = buildString {
        appendLine("VISTRA DIAGNOSTICS")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}  (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
        appendLine("Target device check: " + if (Build.MODEL.contains("A256", true) || Build.MODEL.contains("A25", true)) "Galaxy A25 family detected" else "NOT a Galaxy A25 (compatibility not verified here)")
        appendLine()
        appendLine("== CAMERAS ==")
        try {
            val cm = manager(ctx)
            for (id in cm.cameraIdList) {
                val c = cm.getCameraCharacteristics(id)
                val facing = when (c.get(CameraCharacteristics.LENS_FACING)) { 0 -> "FRONT"; 1 -> "BACK"; 2 -> "EXTERNAL"; else -> "?" }
                val level = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) { 0 -> "LIMITED"; 1 -> "FULL"; 2 -> "LEGACY"; 3 -> "LEVEL_3"; 4 -> "EXTERNAL"; else -> "?" }
                appendLine("Camera $id  [$facing]  hardware level: $level")
                val f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.joinToString { "%.2f".format(it) }
                val size = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                appendLine("  focal length mm: $f   sensor mm: ${size?.width}x${size?.height}")
                if (size != null && f != null) {
                    val fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!![0]
                    appendLine("  FOV (long/short side): %.1f / %.1f deg".format(
                        Math.toDegrees(2.0 * atan(size.width / (2.0 * fl))), Math.toDegrees(2.0 * atan(size.height / (2.0 * fl)))))
                }
                appendLine("  pixel array: ${c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)}   sensor orientation: ${c.get(CameraCharacteristics.SENSOR_ORIENTATION)}")
                appendLine("  max digital zoom: ${c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)}   flash: ${c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)}")
                appendLine("  min focus distance (diopters): ${c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)}")
                appendLine("  AF modes: ${c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.joinToString()}")
                appendLine("  AE fps ranges: ${c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString()}")
                appendLine("  ISO range: ${c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)}   shutter ns: ${c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)}")
                appendLine("  AE compensation: ${c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)} step ${c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)}")
                appendLine("  AWB modes: ${c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.joinToString()}")
                appendLine("  scene modes (18 = HDR): ${c.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)?.joinToString()}")
                appendLine("  OIS: ${c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.joinToString()}   timestamp source: ${c.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)} (1 = REALTIME)")
                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                if (map != null) {
                    appendLine("  preview sizes (top): " + map.getOutputSizes(SurfaceTexture::class.java)?.sortedByDescending { it.width * it.height }?.take(6)?.joinToString())
                    appendLine("  JPEG sizes (top): " + map.getOutputSizes(ImageFormat.JPEG)?.sortedByDescending { it.width * it.height }?.take(6)?.joinToString())
                    appendLine("  video sizes (top): " + map.getOutputSizes(android.media.MediaRecorder::class.java)?.sortedByDescending { it.width * it.height }?.take(6)?.joinToString())
                }
                appendLine()
            }
        } catch (e: Exception) {
            appendLine("Camera query failed: ${e.message}")
        }
        appendLine("== SENSORS ==")
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        for ((n, t) in listOf("Gyroscope" to Sensor.TYPE_GYROSCOPE, "Accelerometer" to Sensor.TYPE_ACCELEROMETER,
            "Magnetic field" to Sensor.TYPE_MAGNETIC_FIELD, "Rotation vector" to Sensor.TYPE_ROTATION_VECTOR,
            "Game rotation vector" to Sensor.TYPE_GAME_ROTATION_VECTOR)) {
            val s = sm.getDefaultSensor(t)
            appendLine(if (s == null) "$n: MISSING" else "$n: ${s.name} (${s.vendor}) minDelay=${s.minDelay}us (~${if (s.minDelay > 0) 1_000_000 / s.minDelay else 0} Hz) range=${s.maximumRange}")
        }
        appendLine()
        appendLine("== SYSTEM ==")
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
        appendLine("RAM: ${mi.availMem / 1048576} MB free of ${mi.totalMem / 1048576} MB   app heap limit: ${Runtime.getRuntime().maxMemory() / 1048576} MB   used: ${(Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576} MB")
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        appendLine("Thermal status (0 none .. 6 shutdown): ${pm.currentThermalStatus}")
        val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (b != null) {
            val lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            appendLine("Battery: ${lvl * 100 / scale}%   temperature: ${b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f} C")
        }
        appendLine()
        appendLine("== LAST VR SESSION (live counters) ==")
        appendLine("camera frames/s: %.1f   render frames/s: %.1f   total frames: ${PerfStats.frames}".format(PerfStats.cameraFps, PerfStats.renderFps))
        appendLine("sensor-to-app latency (excl. display): " + if (PerfStats.latencyMs >= 0) "%.0f ms".format(PerfStats.latencyMs) else "n/a (sensor clock not REALTIME or no session yet)")
    }
}
