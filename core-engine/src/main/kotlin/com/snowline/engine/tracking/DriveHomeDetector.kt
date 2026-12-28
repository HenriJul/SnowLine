package com.snowline.engine.tracking

import com.snowline.engine.model.GeoPoint
import com.snowline.engine.model.Resort
import com.snowline.engine.model.TrackPoint
import com.snowline.engine.util.GeoMath
import kotlin.math.abs

/** Result emitted by [DriveHomeDetector.evaluate]. */
data class DriveDetectionResult(
    val isDriving: Boolean,
    val driveStartMs: Long
)

/**
 * Ultra-conservative car/highway detector designed to **never** stop tracking while skiing.
 *
 * Triggers ONLY when ALL 3 independent physical invariants hold simultaneously:
 * 1. **Strictly outside ski resort bounds** (`>= 1.5 km` outside the resort boundary/bbox,
 *    or `>= 3.0 km` from the session's skiing anchor when no resort is matched).
 * 2. **Sustained road/highway speed** (`>= 15 m/s` / 54 km/h for `>= 2 min`, covering `>= 1.8 km`,
 *    allowing brief slowdowns down to 40 km/h for `< 10 s`).
 * 3. **Flat road vertical profile** (net vertical rate `< 0.35 m/s`, cumulative drop `< 45 m`,
 *    and cumulative gain `< 45 m` across the entire 2-minute window — physically impossible
 *    during sustained downhill skiing at 54+ km/h or riding a ski lift).
 */
class DriveHomeDetector(
    private val minSustainedSpeedMps: Float = 15.0f,
    private val minBriefDipSpeedMps: Float = 11.0f,
    private val maxBriefDipMs: Long = 10_000L,
    private val confirmDurationMs: Long = 120_000L,
    private val minHorizontalDistanceM: Double = 1800.0,
    private val maxNetVerticalRateMps: Float = 0.35f,
    private val maxCumulativeVerticalM: Float = 45.0f,
    private val resortBufferDeg: Double = 0.015,
    private val resortBufferMeters: Double = 1500.0,
    private val anchorBufferMeters: Double = 3000.0
) {
    private var latched = false
    private var windowStartMs = 0L
    private var windowStartAltM = 0f
    private var windowMinAltM = 0f
    private var windowMaxAltM = 0f
    private var windowHorizDistM = 0.0
    private var lastPoint: TrackPoint? = null
    private var dipStartMs = 0L

    fun reset() {
        latched = false
        clearWindow()
    }

    private fun clearWindow() {
        windowStartMs = 0L
        windowStartAltM = 0f
        windowMinAltM = 0f
        windowMaxAltM = 0f
        windowHorizDistM = 0.0
        lastPoint = null
        dipStartMs = 0L
    }

    fun evaluate(
        point: TrackPoint,
        resort: Resort?,
        skiAreaAnchor: GeoPoint?
    ): DriveDetectionResult {
        if (latched) {
            return DriveDetectionResult(isDriving = true, driveStartMs = windowStartMs)
        }

        if (!isOutsideSkiArea(point.latitude, point.longitude, resort, skiAreaAnchor)) {
            clearWindow()
            return DriveDetectionResult(isDriving = false, driveStartMs = 0L)
        }

        val speed = point.speedMps
        if (speed < minBriefDipSpeedMps) {
            clearWindow()
            return DriveDetectionResult(isDriving = false, driveStartMs = 0L)
        }

        if (windowStartMs == 0L) {
            if (speed < minSustainedSpeedMps) {
                return DriveDetectionResult(isDriving = false, driveStartMs = 0L)
            }
            windowStartMs = point.timestampMs
            windowStartAltM = point.altitudeMslM
            windowMinAltM = point.altitudeMslM
            windowMaxAltM = point.altitudeMslM
            windowHorizDistM = 0.0
            lastPoint = point
            dipStartMs = 0L
            return DriveDetectionResult(isDriving = false, driveStartMs = 0L)
        }

        if (speed < minSustainedSpeedMps) {
            if (dipStartMs == 0L) {
                dipStartMs = point.timestampMs
            } else if (point.timestampMs - dipStartMs >= maxBriefDipMs) {
                clearWindow()
                return DriveDetectionResult(isDriving = false, driveStartMs = 0L)
            }
        } else {
            dipStartMs = 0L
        }

        val prev = lastPoint
        if (prev != null) {
            val dHoriz = GeoMath.haversineMeters(
                prev.latitude,
                prev.longitude,
                point.latitude,
                point.longitude
            )
            windowHorizDistM += dHoriz
        }
        if (point.altitudeMslM < windowMinAltM) windowMinAltM = point.altitudeMslM
        if (point.altitudeMslM > windowMaxAltM) windowMaxAltM = point.altitudeMslM
        lastPoint = point

        // Reject any window that exhibits meaningful vertical excursion (skiing / lifts)
        if ((windowMaxAltM - windowMinAltM) >= maxCumulativeVerticalM) {
            clearWindow()
            return DriveDetectionResult(isDriving = false, driveStartMs = 0L)
        }

        val elapsedMs = point.timestampMs - windowStartMs
        if (elapsedMs >= confirmDurationMs && windowHorizDistM >= minHorizontalDistanceM) {
            val elapsedSec = (elapsedMs / 1000f).coerceAtLeast(1f)
            val netVertRate = abs(point.altitudeMslM - windowStartAltM) / elapsedSec
            if (netVertRate < maxNetVerticalRateMps) {
                latched = true
                return DriveDetectionResult(isDriving = true, driveStartMs = windowStartMs)
            } else {
                clearWindow()
            }
        }

        return DriveDetectionResult(isDriving = false, driveStartMs = 0L)
    }

    private fun isOutsideSkiArea(
        lat: Double,
        lon: Double,
        resort: Resort?,
        skiAreaAnchor: GeoPoint?
    ): Boolean {
        if (resort != null) {
            if (resort.bbox.contains(lat, lon, marginDeg = resortBufferDeg)) {
                return false
            }
            val boundary = resort.boundary
            val minDistM = if (boundary.isNotEmpty()) {
                boundary.minOf { GeoMath.haversineMeters(lat, lon, it.lat, it.lon) }
            } else {
                GeoMath.haversineMeters(lat, lon, resort.centroidLat, resort.centroidLon)
            }
            return minDistM >= resortBufferMeters
        }
        // Without a matched resort, require an established ski anchor before ever triggering
        val anchor = skiAreaAnchor ?: return false
        return GeoMath.haversineMeters(lat, lon, anchor.lat, anchor.lon) >= anchorBufferMeters
    }
}
