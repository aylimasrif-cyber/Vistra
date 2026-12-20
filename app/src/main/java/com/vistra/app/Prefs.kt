package com.vistra.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** A persisted, Compose-observable preference. */
private class Pref<T : Any>(
    private val sp: SharedPreferences,
    private val key: String,
    private val def: T,
) : ReadWriteProperty<Any?, T> {
    private var state by mutableStateOf(load())

    @Suppress("UNCHECKED_CAST")
    private fun load(): T = when (def) {
        is Boolean -> sp.getBoolean(key, def)
        is Int -> sp.getInt(key, def)
        is Float -> sp.getFloat(key, def)
        is String -> sp.getString(key, def) ?: def
        else -> def
    } as T

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = state

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        state = value
        val e = sp.edit()
        when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            is Float -> e.putFloat(key, value)
            is String -> e.putString(key, value)
        }
        e.apply()
    }
}

/** All persisted settings. Every value survives app restarts. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("vistra_prefs", Context.MODE_PRIVATE)

    // Information HUD
    var hudEnabled by Pref(sp, "hud_enabled", true)       // feature fully on/off
    var hudVisible by Pref(sp, "hud_visible", true)       // show/hide quickly
    var hudExpanded by Pref(sp, "hud_expanded", false)
    var hudTop by Pref(sp, "hud_top", true)
    var hud24h by Pref(sp, "hud_24h", true)
    var hudFahrenheit by Pref(sp, "hud_f", false)
    var hudDeviceLoc by Pref(sp, "hud_device_loc", true)
    var hudManualName by Pref(sp, "hud_manual_name", "")
    var hudManualLat by Pref(sp, "hud_manual_lat", 0f)
    var hudManualLon by Pref(sp, "hud_manual_lon", 0f)
    var lastWeather by Pref(sp, "last_weather", "")

    // VR calibration
    var calSep by Pref(sp, "cal_sep", 0f)                 // eye separation, fraction of half-width
    var calOffX by Pref(sp, "cal_offx", 0f)
    var calOffY by Pref(sp, "cal_offy", 0f)
    var calScale by Pref(sp, "cal_scale", 1f)
    var calDistortion by Pref(sp, "cal_dist", 0.30f)
    var calRot180 by Pref(sp, "cal_rot180", false)
    var calRotAdjust by Pref(sp, "cal_rot_adj", 0)        // 0/90/180/270 safety net
    var calMirror by Pref(sp, "cal_mirror", false)
    var calGrid by Pref(sp, "cal_grid", false)
    var lensMask by Pref(sp, "lens_mask", true)           // rounded lens-window look with black surround

    // VR interaction
    var gazeEnabled by Pref(sp, "gaze", true)
    var dwellMs by Pref(sp, "dwell", 1500)

    // Camera
    var captureFormat by Pref(sp, "capture_format", 0)    // 0 normal, 1 360, 2 both
    var hdr by Pref(sp, "hdr", false)
    var photoMaxQuality by Pref(sp, "photo_max", true)
    var videoQuality by Pref(sp, "video_q", 2)            // 0 SD 1 HD 2 FHD 3 UHD
    var recordAudio by Pref(sp, "rec_audio", true)

    // Voice / controller
    var voiceEnabled by Pref(sp, "voice", false)
    var voiceLang by Pref(sp, "voice_lang", "en-US")
    var voiceSpeak by Pref(sp, "voice_speak", true)
    var controllerEnabled by Pref(sp, "controller", true)

    // Panorama
    var panoShots by Pref(sp, "pano_shots", 0)            // 0 = automatic from the camera field of view
    var panoRows by Pref(sp, "pano_rows", 1)              // 1 = level ring, 3 = + up/down rings
    var panoRes by Pref(sp, "pano_res", 4096)
    var panoFovScale by Pref(sp, "pano_fov", 1f)

    // Theatre / viewer
    var theatreScale by Pref(sp, "theatre_scale", 0.8f)
    var theatreAnchored by Pref(sp, "theatre_anchor", true)
    var viewerGyro by Pref(sp, "viewer_gyro", true)
    var viewerVr by Pref(sp, "viewer_vr", false)

    // General
    var keepScreenOn by Pref(sp, "keep_on", true)
    var locAsked by Pref(sp, "loc_asked", false)

    // Hand gestures / mixed reality / device compatibility
    var gestures by Pref(sp, "gestures", false)
    var perfMode by Pref(sp, "perf_mode", false)           // 720p preview: cooler, lower latency on the Galaxy A25
    var vrFps30 by Pref(sp, "vr_fps30", true)              // lock passthrough to a steady 30 fps
    var timewarp by Pref(sp, "timewarp", false)            // rotational latency compensation
    var lensFov by Pref(sp, "lens_fov", 80f)               // vertical lens field of view of the headset, degrees
    var hudPinned by Pref(sp, "hud_pinned", false)         // info bar pinned in space instead of head-locked
    var trackSyncMs by Pref(sp, "track_sync", 0)           // sensor-mapped 360 video sync offset
    var voiceMuteBeep by Pref(sp, "voice_mute_beep", true)

    fun resetCalibration() {
        calSep = 0f; calOffX = 0f; calOffY = 0f; calScale = 1f; calDistortion = 0.30f; lensMask = true
        calRot180 = false; calRotAdjust = 0; calMirror = false
    }

    fun resetAll() {
        sp.edit().clear().apply()
        // re-apply defaults to in-memory state
        hudEnabled = true; hudVisible = true; hudExpanded = false; hudTop = true; hud24h = true
        hudFahrenheit = false; hudDeviceLoc = true; hudManualName = ""; hudManualLat = 0f; hudManualLon = 0f
        lastWeather = ""; resetCalibration(); calGrid = false
        gazeEnabled = true; dwellMs = 1500; captureFormat = 0; hdr = false; photoMaxQuality = true
        videoQuality = 2; recordAudio = true; voiceEnabled = false; voiceLang = "en-US"; voiceSpeak = true
        controllerEnabled = true; panoShots = 0; panoRows = 1; panoRes = 4096; panoFovScale = 1f
        theatreScale = 0.8f; theatreAnchored = true; viewerGyro = true; viewerVr = false; keepScreenOn = true
        gestures = false; perfMode = false; vrFps30 = true; timewarp = false; lensFov = 80f; hudPinned = false; trackSyncMs = 0; voiceMuteBeep = true
    }
}
