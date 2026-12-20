package com.vistra.app.hud

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vistra.app.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class WeatherStatus { IDLE, LOADING, OK, OFFLINE, ERROR, NEEDS_PERMISSION, LOCATION_OFF, NO_LOCATION }

class HudController(
    private val app: Application,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
) {
    var weather by mutableStateOf(WeatherSnapshot.fromJson(prefs.lastWeather))
        private set
    var status by mutableStateOf(WeatherStatus.IDLE)
        private set
    var now by mutableLongStateOf(System.currentTimeMillis())
        private set

    private var job: Job? = null
    private var lastAttempt = 0L

    companion object {
        const val REFRESH_MS = 15 * 60_000L   // refresh interval (limits API traffic)
        const val STALE_MS = 60 * 60_000L     // older than this is shown as OUTDATED, never as current
        const val MIN_RETRY_MS = 60_000L
    }

    fun tick() { now = System.currentTimeMillis() }

    fun ageMs(): Long? = weather?.let { now - it.fetchedAt }
    fun isStale(): Boolean = (ageMs() ?: Long.MAX_VALUE) > STALE_MS

    fun statusLabel(): String = when (status) {
        WeatherStatus.LOADING -> "UPDATING"
        WeatherStatus.OFFLINE -> "OFFLINE"
        WeatherStatus.ERROR -> "WEATHER ERROR"
        WeatherStatus.NEEDS_PERMISSION -> "LOCATION PERMISSION NEEDED"
        WeatherStatus.LOCATION_OFF -> "LOCATION SERVICES OFF"
        WeatherStatus.NO_LOCATION -> "LOCATION UNAVAILABLE"
        else -> ""
    }

    fun fmtTemp(c: Double): String =
        if (prefs.hudFahrenheit) "${Math.round(c * 9 / 5 + 32)}\u00B0F" else "${Math.round(c)}\u00B0C"

    fun fmtClock(epochMs: Long, seconds: Boolean = false): String {
        val pattern = (if (prefs.hud24h) "HH:mm" else "h:mm") + (if (seconds) ":ss" else "") + (if (prefs.hud24h) "" else " a")
        return DateTimeFormatter.ofPattern(pattern, Locale.getDefault()).format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
    }

    fun fmtShortDate(epochMs: Long): String =
        DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()).format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())).uppercase()

    fun fmtLongDate(epochMs: Long): String =
        DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault()).format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    private fun online(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun manualCoords(): Pair<Double, Double>? =
        if (prefs.hudManualName.isNotBlank()) prefs.hudManualLat.toDouble() to prefs.hudManualLon.toDouble() else null

    /** Refreshes weather only when needed. Safe to call often. */
    fun refresh(force: Boolean = false) {
        if (!prefs.hudEnabled) return
        if (job?.isActive == true) return
        val t = System.currentTimeMillis()
        val w = weather
        val sourceChanged = w != null && !prefs.hudDeviceLoc && manualCoords()?.let {
            Math.abs(it.first - w.lat) > 0.01 || Math.abs(it.second - w.lon) > 0.01
        } == true
        if (!force && !sourceChanged && w != null && t - w.fetchedAt < REFRESH_MS) return
        if (t - lastAttempt < (if (force) 10_000L else MIN_RETRY_MS)) return
        lastAttempt = t

        job = scope.launch {
            status = WeatherStatus.LOADING
            var coords: Pair<Double, Double>? = null
            var knownName: String? = null
            if (prefs.hudDeviceLoc) {
                when (val r = LocationHelper.get(app)) {
                    is LocResult.Ok -> coords = r.lat to r.lon
                    LocResult.NoPermission -> status = WeatherStatus.NEEDS_PERMISSION
                    LocResult.Disabled -> status = WeatherStatus.LOCATION_OFF
                    LocResult.Unavailable -> status = WeatherStatus.NO_LOCATION
                }
            }
            if (coords == null) {
                val m = manualCoords()
                if (m != null) { coords = m; knownName = prefs.hudManualName }
            }
            val c = coords ?: return@launch // status already describes why
            if (!online()) { status = WeatherStatus.OFFLINE; return@launch }
            try {
                val snap = withContext(Dispatchers.IO) {
                    val name = knownName ?: WeatherRepository.reverse(app, c.first, c.second)
                    WeatherRepository.fetch(c.first, c.second, name)
                }
                weather = snap
                prefs.lastWeather = snap.toJson()
                status = WeatherStatus.OK
            } catch (e: IOException) {
                status = if (online()) WeatherStatus.ERROR else WeatherStatus.OFFLINE
            } catch (e: Exception) {
                status = WeatherStatus.ERROR
            }
            tick()
        }
    }

    /** Text used for the voice answer to "what's the weather?". */
    fun weatherSentence(): String {
        val w = weather
        return if (w == null || isStale()) {
            "Weather information is not available right now."
        } else {
            val unit = if (prefs.hudFahrenheit) "Fahrenheit" else "Celsius"
            val t = if (prefs.hudFahrenheit) Math.round(w.tempC * 9 / 5 + 32) else Math.round(w.tempC)
            "It is $t degrees $unit and ${w.condition.lowercase()} in ${w.place}."
        }
    }

    fun timeSentence(): String {
        val t = System.currentTimeMillis()
        return "It is ${fmtClock(t)}."
    }
}
