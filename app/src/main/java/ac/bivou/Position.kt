package ac.bivou

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.location.LocationListenerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.geometry.LatLng
import kotlin.coroutines.resume

val locationPermissions = arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)

fun Context.isLocationAllowed() =
    locationPermissions.any { checkSelfPermission(it) == PERMISSION_GRANTED }

fun Context.isPreciseLocationAllowed() =
    checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

@SuppressLint("MissingPermission")
suspend fun Context.currentPosition(): LatLng? {
    if (!isLocationAllowed()) return null
    val manager = getSystemService(LocationManager::class.java)
    val latest = manager.latestLocation()
    if (latest != null && latest.isFresh()) return latest.toLatLng()

    val found = withTimeoutOrNull(10_000) { manager.nextLocation() } ?: latest
    return found?.toLatLng()
}

fun Context.lastPosition(): LatLng? {
    if (!isLocationAllowed()) return null
    return getSystemService(LocationManager::class.java).latestLocation()?.toLatLng()
}

@SuppressLint("MissingPermission")
private fun LocationManager.latestLocation(): Location? = getProviders(true)
    .mapNotNull(::getLastKnownLocation)
    .maxByOrNull { it.elapsedRealtimeNanos }

private fun Location.isFresh() =
    SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos < 10_000_000_000

private fun Location.toLatLng() = LatLng(latitude, longitude)

@SuppressLint("MissingPermission")
private suspend fun LocationManager.nextLocation(): Location? =
    suspendCancellableCoroutine { waiting ->
        val listener = object : LocationListenerCompat {
            override fun onLocationChanged(location: Location) {
                removeUpdates(this)
                if (waiting.isActive) waiting.resume(location)
            }
        }
        getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }.forEach {
            requestLocationUpdates(it, 0, 0f, listener, Looper.getMainLooper())
        }
        waiting.invokeOnCancellation { removeUpdates(listener) }
    }
