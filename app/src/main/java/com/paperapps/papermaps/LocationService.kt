package com.paperapps.papermaps

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class LocationService(private val context: Context) {

    private val locationManager: LocationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private var locationListener: LocationListener? = null

    /**
     * Returns the best available location using a two-step strategy:
     * 1. Use the newest last-known location from GPS or NETWORK providers, if present.
     * 2. Fallback to actively requesting a fresh location fix.
     */
    suspend fun getBestLocationOrNull(forceRefresh: Boolean = false): Location? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null
        }

        val candidates = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        ).mapNotNull { provider ->
            if (locationManager.isProviderEnabled(provider)) {
                locationManager.getLastKnownLocation(provider)
            } else {
                null
            }
        }

        val newestLastKnown = candidates.maxByOrNull { it.time }
        // If not forcing refresh and last known location is fresh (< 5 minutes), use it immediately
        if (!forceRefresh && newestLastKnown != null && (System.currentTimeMillis() - newestLastKnown.time) < 5 * 60 * 1000) {
            return newestLastKnown
        }

        // Actively request a fresh location fix
        val freshLocation = kotlinx.coroutines.withTimeoutOrNull(3000L) {
            getCurrentLocation()
        }

        // Return fresh location if acquired, otherwise fall back to newest last known (better than null)
        return freshLocation ?: newestLastKnown
    }

    suspend fun getCurrentLocation(): Location? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null
        }

        val providers = listOfNotNull(
            LocationManager.GPS_PROVIDER.takeIf { locationManager.isProviderEnabled(it) },
            LocationManager.NETWORK_PROVIDER.takeIf { locationManager.isProviderEnabled(it) }
        )
        if (providers.isEmpty()) return null

        for (provider in providers) {
            val location = kotlinx.coroutines.withTimeoutOrNull(2500L) {
                suspendCancellableCoroutine { continuation ->
                    val cancellationSignal = CancellationSignal()
                    continuation.invokeOnCancellation {
                        cancellationSignal.cancel()
                    }
                    LocationManagerCompat.getCurrentLocation(
                        locationManager,
                        provider,
                        cancellationSignal,
                        ContextCompat.getMainExecutor(context)
                    ) { loc: Location? ->
                        continuation.resume(loc)
                    }
                }
            }
            if (location != null && !(location.latitude == 0.0 && location.longitude == 0.0)) {
                return location
            }
        }
        return null
    }

    fun startLocationUpdates(listener: LocationListener) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        locationListener = listener
        if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                5000L, // 5 seconds
                10f,   // 10 meters
                listener
            )
        }
        if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER,
                5000L, // 5 seconds
                10f,   // 10 meters
                listener
            )
        }
    }

    fun stopLocationUpdates() {
        locationListener?.let {
            locationManager.removeUpdates(it)
        }
        locationListener = null
    }
}