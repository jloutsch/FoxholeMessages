package dev.octoshrimpy.quik.common.util

import android.os.CancellationSignal
import android.os.Build
import android.location.LocationRequest
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import timber.log.Timber
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Your current location as a maps link (#172). Uses Android's own location service, not Google Play
 * services, so the F-Droid build works the same. Only a one-time fix, only after you pick Location.
 */
object LocationShare {

    /** Android 12's combined source (`LocationManager.FUSED_PROVIDER`); older phones don't have it. */
    const val FUSED = "fused"

    private const val RECENT_MS = 2 * 60 * 1000L
    private const val TIMEOUT_MS = 30 * 1000L

    /** A plain link, so it opens in the maps app on any phone. Always decimal points: a comma would split it. */
    fun mapsLink(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", latitude, longitude)

    /** The source to ask, fastest first; GPS only with precise location, since Android refuses it otherwise. */
    fun pickProvider(fine: Boolean, enabled: Set<String>): String? =
        listOfNotNull(FUSED, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER.takeIf { fine })
            .firstOrNull { it in enabled }

    /** Whether a location Android already has is recent enough to share as "here". */
    fun recent(fixTime: Long?, now: Long): Boolean = fixTime != null && now - fixTime <= RECENT_MS

    fun hasPermission(context: Context): Boolean = fine(context) || ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Null when location is off or no fix arrives (Android gives up after about 30 seconds). */
    suspend fun current(context: Context): Location? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (!LocationManagerCompat.isLocationEnabled(manager)) return null
        val enabled = manager.getProviders(true).toSet()
        val provider = pickProvider(fine(context), enabled) ?: return null
        return try {
            manager.getLastKnownLocation(provider)
                ?.takeIf { recent(it.elapsedRealtimeNanos / 1_000_000, SystemClock.elapsedRealtime()) }
                ?: suspendCancellableCoroutine { continuation ->
                    val done = { location: Location? -> if (continuation.isActive) continuation.resume(location) }
                    val executor = ContextCompat.getMainExecutor(context)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        // The default request is "balanced", which never turns GPS on: with Wi-Fi off (or on an
                        // emulator) no fix came. Ask for GPS-level accuracy when precise location is allowed.
                        val request = LocationRequest.Builder(0)
                            .setQuality(if (fine(context)) LocationRequest.QUALITY_HIGH_ACCURACY else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                            .setDurationMillis(TIMEOUT_MS)
                            .build()
                        val cancel = CancellationSignal()
                        continuation.invokeOnCancellation { cancel.cancel() }
                        manager.getCurrentLocation(provider, request, cancel, executor, done)
                    } else {
                        val cancel = androidx.core.os.CancellationSignal()
                        continuation.invokeOnCancellation { cancel.cancel() }
                        LocationManagerCompat.getCurrentLocation(manager, provider, cancel, executor, done)
                    }
                }
        } catch (e: SecurityException) {
            // Permission taken away between the check and the request
            Timber.w(e)
            null
        }
    }

    private fun fine(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
}
