package com.vistra.app.hud

import android.content.Context
import android.location.Geocoder
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class WeatherSnapshot(
    val tempC: Double, val feelsC: Double, val code: Int, val humidity: Int,
    val windKmh: Double, val pressureHpa: Double, val precipMm: Double, val isDay: Boolean,
    val highC: Double, val lowC: Double, val sunrise: String, val sunset: String,
    val place: String, val lat: Double, val lon: Double, val fetchedAt: Long,
) {
    val condition: String get() = WeatherCodes.text(code)

    fun toJson(): String = JSONObject().apply {
        put("tempC", tempC); put("feelsC", feelsC); put("code", code); put("humidity", humidity)
        put("windKmh", windKmh); put("pressureHpa", pressureHpa); put("precipMm", precipMm)
        put("isDay", isDay); put("highC", highC); put("lowC", lowC); put("sunrise", sunrise)
        put("sunset", sunset); put("place", place); put("lat", lat); put("lon", lon); put("fetchedAt", fetchedAt)
    }.toString()

    companion object {
        fun fromJson(s: String): WeatherSnapshot? {
            if (s.isBlank()) return null
            return try {
                val o = JSONObject(s)
                WeatherSnapshot(
                    o.getDouble("tempC"), o.getDouble("feelsC"), o.getInt("code"), o.getInt("humidity"),
                    o.getDouble("windKmh"), o.getDouble("pressureHpa"), o.getDouble("precipMm"), o.getBoolean("isDay"),
                    o.getDouble("highC"), o.getDouble("lowC"), o.getString("sunrise"), o.getString("sunset"),
                    o.getString("place"), o.getDouble("lat"), o.getDouble("lon"), o.getLong("fetchedAt"),
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

object WeatherCodes {
    fun text(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing rain"
        71, 73, 75 -> "Snow"
        77 -> "Snow grains"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow showers"
        95 -> "Thunderstorm"
        96, 99 -> "Thunderstorm, hail"
        else -> "Unknown"
    }
}

data class GeoResult(val name: String, val detail: String, val lat: Double, val lon: Double)

/** Real data from Open-Meteo (no API key). Blocking calls: run on Dispatchers.IO. */
object WeatherRepository {
    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Vistra/1.0 (Android)")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun fetch(lat: Double, lon: Double, place: String): WeatherSnapshot {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,surface_pressure,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset&timezone=auto&forecast_days=1"
        val root = JSONObject(httpGet(url))
        val cur = root.getJSONObject("current")
        val daily = root.getJSONObject("daily")
        return WeatherSnapshot(
            tempC = cur.getDouble("temperature_2m"),
            feelsC = cur.getDouble("apparent_temperature"),
            code = cur.getInt("weather_code"),
            humidity = cur.getInt("relative_humidity_2m"),
            windKmh = cur.getDouble("wind_speed_10m"),
            pressureHpa = cur.getDouble("surface_pressure"),
            precipMm = cur.getDouble("precipitation"),
            isDay = cur.getInt("is_day") == 1,
            highC = daily.getJSONArray("temperature_2m_max").getDouble(0),
            lowC = daily.getJSONArray("temperature_2m_min").getDouble(0),
            sunrise = daily.getJSONArray("sunrise").getString(0).substringAfter('T'),
            sunset = daily.getJSONArray("sunset").getString(0).substringAfter('T'),
            place = place, lat = lat, lon = lon, fetchedAt = System.currentTimeMillis(),
        )
    }

    fun geocode(query: String): List<GeoResult> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val root = JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=6&language=en&format=json"))
        val arr = root.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val detail = listOf(o.optString("admin1"), o.optString("country")).filter { s -> s.isNotBlank() }.joinToString(", ")
            GeoResult(o.getString("name"), detail, o.getDouble("latitude"), o.getDouble("longitude"))
        }
    }

    /** Best-effort place name from coordinates; falls back to rounded coordinates. */
    @Suppress("DEPRECATION")
    fun reverse(ctx: Context, lat: Double, lon: Double): String {
        try {
            if (Geocoder.isPresent()) {
                val a = Geocoder(ctx, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()
                val n = a?.locality ?: a?.subAdminArea ?: a?.adminArea
                if (!n.isNullOrBlank()) return n
            }
        } catch (_: Exception) {
        }
        return String.format(Locale.US, "%.2f, %.2f", lat, lon)
    }
}
