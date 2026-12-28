package com.snowline.engine.sensors

import com.snowline.engine.util.GeoMath
import com.snowline.engine.util.TimedFloatWindow
import kotlin.math.abs

/** Raw incoming GNSS fix before outlier rejection and sensor fusion. */
data class RawGnssFix(
    val timestampMs: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMslM: Double,
    val rawEllipsoidAltitudeM: Double,
    val accuracyM: Float,
    val speedMps: Float,
    val bearingDeg: Float,
    val hasBearing: Boolean,
    val satellitesUsed: Int = -1
)

/** Outcome of [GnssQualityFilter.accept]. */
data class FilteredGnssFix(
    val fix: RawGnssFix,
    val horizontalDistanceM: Double,
    val dtSec: Double,
    val derivedSpeedMps: Float,
    val smoothedSpeedMps: Float,
    val effectiveBearingDeg: Float
)

/**
 * Rejects alpine canyon multipath spikes, poor satellite geometry, and impossible velocity jumps.
 * Computes a 3-second smoothed speed to eliminate fake single-sample speed peaks.
 */
class GnssQualityFilter(
    private val maxAccuracyM: Float = 25f,
    private val minSatellites: Int = 4,
    private val maxAccelerationMps2: Float = 16f,
    private val maxPlausibleSpeedMps: Float = 62f // ~223 km/h
) {
    private var lastAccepted: RawGnssFix? = null
    private var lastSpeedMps: Float = 0f
    private var lastBearingDeg: Float = 0f
    private val speedWindow = TimedFloatWindow(capacity = 32)

    var rejectedCount: Int = 0
        private set

    var acceptedCount: Int = 0
        private set

    fun reset() {
        lastAccepted = null
        lastSpeedMps = 0f
        lastBearingDeg = 0f
        speedWindow.clear()
        rejectedCount = 0
        acceptedCount = 0
    }

    fun evaluate(fix: RawGnssFix): FilteredGnssFix? {
        if (!isCoordinateValid(fix.latitude, fix.longitude)) {
            rejectedCount++
            return null
        }
        if (fix.accuracyM.isNaN() || fix.accuracyM <= 0f || fix.accuracyM > maxAccuracyM) {
            rejectedCount++
            return null
        }
        if (fix.satellitesUsed in 0 until minSatellites) {
            rejectedCount++
            return null
        }

        val prev = lastAccepted
        if (prev == null) {
            lastAccepted = fix
            val initialSpeed = fix.speedMps.coerceIn(0f, maxPlausibleSpeedMps)
            lastSpeedMps = initialSpeed
            if (fix.hasBearing && !fix.bearingDeg.isNaN()) {
                lastBearingDeg = fix.bearingDeg
            }
            speedWindow.add(fix.timestampMs, initialSpeed)
            acceptedCount++
            return FilteredGnssFix(
                fix = fix,
                horizontalDistanceM = 0.0,
                dtSec = 0.0,
                derivedSpeedMps = initialSpeed,
                smoothedSpeedMps = initialSpeed,
                effectiveBearingDeg = lastBearingDeg
            )
        }

        val dtMs = fix.timestampMs - prev.timestampMs
        if (dtMs <= 0L) {
            rejectedCount++
            return null
        }
        val dtSec = dtMs / 1000.0
        val distM = GeoMath.haversineMeters(prev.latitude, prev.longitude, fix.latitude, fix.longitude)
        val computedSpeed = (distM / dtSec).toFloat()

        // Prefer Doppler/chipset speed when sensible, otherwise fall back to position-derived speed
        val candidateSpeed = if (fix.speedMps >= 0f && !fix.speedMps.isNaN() && fix.speedMps <= maxPlausibleSpeedMps) {
            if (abs(fix.speedMps - computedSpeed) > 18f && distM > 20.0) {
                rejectedCount++
                return null
            }
            fix.speedMps
        } else {
            computedSpeed
        }

        if (candidateSpeed > maxPlausibleSpeedMps || computedSpeed > maxPlausibleSpeedMps * 1.15f) {
            rejectedCount++
            return null
        }

        // Reject impossible acceleration jumps (multipath teleportation)
        if (dtSec <= 15.0) {
            val accel = abs(candidateSpeed - lastSpeedMps) / dtSec.toFloat()
            if (accel > maxAccelerationMps2) {
                rejectedCount++
                return null
            }
        }

        // Filter tiny stationary GPS drift when reported accuracy dwarfs displacement
        val effectiveSpeed = if (distM < fix.accuracyM * 0.35 && candidateSpeed < 0.8f) 0f else candidateSpeed

        val bearing = when {
            effectiveSpeed > 1.4f && distM > 2.0 -> GeoMath.bearingDegrees(
                prev.latitude,
                prev.longitude,
                fix.latitude,
                fix.longitude
            ).toFloat()
            fix.hasBearing && !fix.bearingDeg.isNaN() && effectiveSpeed > 0.8f -> fix.bearingDeg
            else -> lastBearingDeg
        }

        lastAccepted = fix
        lastSpeedMps = effectiveSpeed
        lastBearingDeg = bearing
        speedWindow.add(fix.timestampMs, effectiveSpeed)
        val smoothed = speedWindow.meanSince(fix.timestampMs, windowMs = 3_000L)
        acceptedCount++

        return FilteredGnssFix(
            fix = fix,
            horizontalDistanceM = distM,
            dtSec = dtSec,
            derivedSpeedMps = effectiveSpeed,
            smoothedSpeedMps = smoothed,
            effectiveBearingDeg = bearing
        )
    }

    private fun isCoordinateValid(lat: Double, lon: Double): Boolean =
        !lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0
}
