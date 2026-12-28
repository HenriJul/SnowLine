package com.snowline.skitracker.sensors

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.altitude.AltitudeConverterCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.snowline.engine.sensors.RawGnssFix
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class GnssConstellationStats(
    val satellitesUsed: Int = 0,
    val satellitesVisible: Int = 0,
    val geoidOffsetM: Float = 0f
)

/**
 * Multi-constellation GNSS pipeline using [FusedLocationProviderClient],
 * [GnssStatus.Callback], and worker-thread [AltitudeConverterCompat] to convert
 * WGS84 ellipsoid altitude into accurate Mean Sea Level (MSL) altitude.
 */
class AndroidLocationSource(
    private val context: Context,
    private val onFix: (RawGnssFix) -> Unit
) {
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val workerThread = HandlerThread("snowline-gnss-worker").apply { start() }
    private val workerHandler = Handler(workerThread.looper)

    private val _gnssStats = MutableStateFlow(GnssConstellationStats())
    val gnssStats: StateFlow<GnssConstellationStats> = _gnssStats.asStateFlow()

    @Volatile
    private var active = false
    private var currentIntervalMs: Long = 1_000L
    private var currentMinDistanceM: Float = 1.5f

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            val total = status.satelliteCount
            for (i in 0 until total) {
                if (status.usedInFix(i)) used++
            }
            _gnssStats.value = _gnssStats.value.copy(
                satellitesUsed = used,
                satellitesVisible = total
            )
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            handleLocationOnWorker(location)
        }
    }

    @SuppressLint("MissingPermission")
    fun start(intervalMs: Long = 1_000L, minDistanceM: Float = 1.5f) {
        currentIntervalMs = intervalMs
        currentMinDistanceM = minDistanceM
        if (active) {
            reconfigure(intervalMs, minDistanceM)
            return
        }
        active = true
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locationManager.registerGnssStatusCallback(
                    ContextCompat.getMainExecutor(context),
                    gnssCallback
                )
            } else {
                @Suppress("DEPRECATION")
                locationManager.registerGnssStatusCallback(
                    gnssCallback,
                    Handler(Looper.getMainLooper())
                )
            }
        }
        requestUpdates(intervalMs, minDistanceM)
    }

    @SuppressLint("MissingPermission")
    fun reconfigure(intervalMs: Long, minDistanceM: Float) {
        if (!active) return
        if (intervalMs == currentIntervalMs && minDistanceM == currentMinDistanceM) return
        currentIntervalMs = intervalMs
        currentMinDistanceM = minDistanceM
        fusedClient.removeLocationUpdates(locationCallback)
        requestUpdates(intervalMs, minDistanceM)
    }

    fun stop() {
        if (!active) return
        active = false
        runCatching { fusedClient.removeLocationUpdates(locationCallback) }
        runCatching { locationManager.unregisterGnssStatusCallback(gnssCallback) }
    }

    fun release() {
        stop()
        workerThread.quitSafely()
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(intervalMs: Long, minDistanceM: Float) {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis((intervalMs / 2).coerceAtLeast(500L))
            .setMinUpdateDistanceMeters(minDistanceM)
            .setWaitForAccurateLocation(false)
            .build()
        runCatching {
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
        }
    }

    private fun handleLocationOnWorker(location: Location) {
        workerHandler.post {
            val ellipsoidAlt = if (location.hasAltitude()) location.altitude else 0.0
            var mslAlt = ellipsoidAlt
            if (location.hasAltitude()) {
                runCatching {
                    AltitudeConverterCompat.addMslAltitudeToLocation(context, location)
                    if (LocationCompat.hasMslAltitude(location)) {
                        mslAlt = LocationCompat.getMslAltitudeMeters(location)
                        val offset = (ellipsoidAlt - mslAlt).toFloat()
                        _gnssStats.value = _gnssStats.value.copy(geoidOffsetM = offset)
                    }
                }
            }
            val stats = _gnssStats.value
            val fix = RawGnssFix(
                timestampMs = if (location.time > 0L) location.time else System.currentTimeMillis(),
                latitude = location.latitude,
                longitude = location.longitude,
                altitudeMslM = mslAlt,
                rawEllipsoidAltitudeM = ellipsoidAlt,
                accuracyM = if (location.hasAccuracy()) location.accuracy else 99f,
                speedMps = if (location.hasSpeed()) location.speed else -1f,
                bearingDeg = if (location.hasBearing()) location.bearing else 0f,
                hasBearing = location.hasBearing(),
                satellitesUsed = if (stats.satellitesUsed > 0) stats.satellitesUsed else -1
            )
            onFix(fix)
        }
    }
}
