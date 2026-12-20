package com.vistra.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import com.vistra.app.camera.CameraDiagnostics
import com.vistra.app.hud.WeatherRepository
import com.vistra.app.media.MediaStoreUtil
import com.vistra.app.vistra
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class TestResult(val name: String, val status: String, val detail: String)

/** Automatic checks that can run on the phone. They do NOT replace testing in the physical headset. */
object SelfTest {
    suspend fun run(ctx: Context): List<TestResult> = withContext(Dispatchers.IO) {
        val out = ArrayList<TestResult>()
        fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
        out += TestResult("Camera permission", if (granted(Manifest.permission.CAMERA)) "PASS" else "FAIL", "")
        out += TestResult("Microphone permission", if (granted(Manifest.permission.RECORD_AUDIO)) "PASS" else "INFO", "needed for video audio and voice commands")
        out += TestResult("Location permission", if (com.vistra.app.hud.LocationHelper.hasPermission(ctx)) "PASS" else "INFO", "optional; manual location works without it")
        val id = CameraDiagnostics.mainBackId(ctx)
        out += TestResult("Rear camera present", if (id != null) "PASS" else "FAIL", "id=$id")
        out += TestResult("HDR scene mode", if (CameraDiagnostics.hdrSupported(ctx)) "PASS" else "INFO", "HDR toggle is disabled if unsupported")
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        out += TestResult("Gyroscope", if (sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) "PASS" else "FAIL", "")
        val rv = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        out += TestResult("Head-tracking sensor", if (rv != null) "PASS" else "FAIL", rv?.name ?: "none")
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val online = cm?.getNetworkCapabilities(cm.activeNetwork ?: return@withContext out)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        out += TestResult("Internet", if (online) "PASS" else "INFO", if (online) "" else "weather will show OFFLINE")
        if (online) {
            out += try {
                val w = WeatherRepository.fetch(59.3293, 18.0686, "Stockholm")
                TestResult("Weather API (Open-Meteo)", "PASS", "Stockholm ${w.tempC} C, ${w.condition}")
            } catch (e: Exception) { TestResult("Weather API (Open-Meteo)", "FAIL", e.message ?: "error") }
            out += try {
                val g = WeatherRepository.geocode("Stockholm")
                TestResult("Location search", if (g.isNotEmpty()) "PASS" else "FAIL", g.firstOrNull()?.let { "${it.name}, ${it.detail}" } ?: "no results")
            } catch (e: Exception) { TestResult("Location search", "FAIL", e.message ?: "error") }
        }
        out += try {
            val bos = ByteArrayOutputStream()
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, bos)
            val u = MediaStoreUtil.saveJpeg(ctx, bos.toByteArray(), "Pictures/Vistra/Imported", "SELFTEST")
            if (u != null) { ctx.contentResolver.delete(u, null, null); TestResult("Media storage write/delete", "PASS", "") }
            else TestResult("Media storage write/delete", "FAIL", "insert failed")
        } catch (e: Exception) { TestResult("Media storage write/delete", "FAIL", e.message ?: "error") }
        val v = ctx.vistra.voice
        out += TestResult("Speech recognition service", if (v.available()) "PASS" else "FAIL", "")
        out
    }
}
