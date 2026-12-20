package com.vistra.app.hud

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed interface LocResult {
    data class Ok(val lat: Double, val lon: Double) : LocResult
    data object NoPermission : LocResult
    data object Disabled : LocResult
    data object Unavailable : LocResult
}

@SuppressLint("MissingPermission")
object LocationHelper {
    private var cached: LocResult.Ok? = null
    private var cachedAt = 0L

    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    suspend fun get(ctx: Context): LocResult {
        if (!hasPermission(ctx)) return LocResult.NoPermission
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return LocResult.Unavailable
        if (!LocationManagerCompat.isLocationEnabled(lm)) return LocResult.Disabled
        val now = System.currentTimeMillis()
        cached?.let { if (now - cachedAt < 30 * 60_000L) return it }

        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        for (p in providers) {
            val loc = withTimeoutOrNull(8000) { current(ctx, lm, p) }
            if (loc != null) return remember(loc)
        }
        var best: Location? = null
        for (p in runCatching { lm.getProviders(true) }.getOrDefault(emptyList())) {
            val l = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || l.time > best.time) best = l
        }
        return best?.let { remember(it) } ?: LocResult.Unavailable
    }

    private fun remember(l: Location): LocResult.Ok {
        val ok = LocResult.Ok(l.latitude, l.longitude)
        cached = ok
        cachedAt = System.currentTimeMillis()
        return ok
    }

    private suspend fun current(ctx: Context, lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            val cs = CancellationSignal()
            cont.invokeOnCancellation { cs.cancel() }
            LocationManagerCompat.getCurrentLocation(lm, provider, cs, ContextCompat.getMainExecutor(ctx)) { l ->
                if (cont.isActive) cont.resume(l)
            }
        }
}
