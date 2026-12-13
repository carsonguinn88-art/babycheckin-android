package com.babycheckin.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class ProviderAvailability(
    val gpsEnabled: Boolean = false,
    val networkEnabled: Boolean = false,
    val fusedEnabled: Boolean = false,
    val listeningProviders: List<String> = emptyList(),
)

class NativeLocationTracker(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _currentSample = MutableStateFlow<LocationSample?>(null)
    val currentSample: StateFlow<LocationSample?> = _currentSample.asStateFlow()

    private val _rawSamples = MutableSharedFlow<LocationSample>(extraBufferCapacity = 32)
    val rawSamples: SharedFlow<LocationSample> = _rawSamples.asSharedFlow()

    private val _providerAvailability = MutableStateFlow(readAvailability(emptyList()))
    val providerAvailability: StateFlow<ProviderAvailability> = _providerAvailability.asStateFlow()

    private val _isTracking = MutableStateFlow(false)
    val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

    private var activeProviders: List<String> = emptyList()

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) {
            _providerAvailability.value = readAvailability(activeProviders)
        }

        override fun onProviderDisabled(provider: String) {
            _providerAvailability.value = readAvailability(activeProviders)
        }
    }

    fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasAnyLocationPermission(): Boolean {
        return hasFineLocationPermission() ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!hasAnyLocationPermission()) {
            _providerAvailability.value = readAvailability(emptyList())
            return false
        }
        if (_isTracking.value) {
            return true
        }

        val candidates = buildList {
            val all = runCatching { locationManager.allProviders }.getOrDefault(emptyList())
            if (all.contains(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (all.contains(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                all.contains(LocationManager.FUSED_PROVIDER)
            ) {
                add(LocationManager.FUSED_PROVIDER)
            }
        }

        val registered = mutableListOf<String>()
        for (provider in candidates) {
            try {
                locationManager.requestLocationUpdates(
                    provider,
                    MIN_TIME_MS,
                    MIN_DISTANCE_M,
                    listener,
                    Looper.getMainLooper(),
                )
                registered.add(provider)
            } catch (_: SecurityException) {
                // Ignore if permission revoked concurrently
            } catch (_: IllegalArgumentException) {
                // Provider unavailable on this device
            }
        }

        activeProviders = registered
        _providerAvailability.value = readAvailability(registered)
        _isTracking.value = registered.isNotEmpty()

        // 预热最近 60 秒内的缓存点
        val now = System.currentTimeMillis()
        for (provider in registered) {
            try {
                val cached = locationManager.getLastKnownLocation(provider)
                if (cached != null && now - cached.time <= CACHED_MAX_AGE_MS) {
                    handleLocation(cached)
                }
            } catch (_: SecurityException) {
                // Ignore
            }
        }
        return _isTracking.value
    }

    fun stop() {
        try {
            locationManager.removeUpdates(listener)
        } catch (_: SecurityException) {
            // Ignore
        }
        activeProviders = emptyList()
        _isTracking.value = false
        _providerAvailability.value = readAvailability(emptyList())
    }

    private fun handleLocation(location: Location) {
        val sample = LocationSample(
            lat = location.latitude,
            lng = location.longitude,
            accuracyM = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE,
            timestampMillis = if (location.time > 0L) location.time else System.currentTimeMillis(),
            provider = location.provider ?: "unknown",
        )
        _rawSamples.tryEmit(sample)
        val current = _currentSample.value
        if (current == null || isBetterSample(sample, current)) {
            _currentSample.value = sample
        }
    }

    private fun isBetterSample(candidate: LocationSample, current: LocationSample): Boolean {
        val timeDelta = candidate.timestampMillis - current.timestampMillis
        if (timeDelta > STALE_WINDOW_MS) return true
        if (timeDelta < -STALE_WINDOW_MS) return false

        val accuracyDelta = candidate.accuracyM - current.accuracyM
        val isMoreAccurate = accuracyDelta < 0f
        val isSignificantlyLessAccurate = accuracyDelta > 25f
        val isFromGps = candidate.provider == LocationManager.GPS_PROVIDER

        return when {
            isMoreAccurate -> true
            timeDelta >= 0L && !isSignificantlyLessAccurate -> true
            timeDelta >= 0L && isFromGps && candidate.accuracyM <= current.accuracyM + 10f -> true
            else -> false
        }
    }

    private fun readAvailability(listening: List<String>): ProviderAvailability {
        val gps = runCatching {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
        val network = runCatching {
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
        val fused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER)
            }.getOrDefault(false)
        } else {
            false
        }
        return ProviderAvailability(
            gpsEnabled = gps,
            networkEnabled = network,
            fusedEnabled = fused,
            listeningProviders = listening,
        )
    }

    companion object {
        private const val MIN_TIME_MS = 2_000L
        private const val MIN_DISTANCE_M = 0f
        private const val CACHED_MAX_AGE_MS = 60_000L
        private const val STALE_WINDOW_MS = 10_000L
    }
}
