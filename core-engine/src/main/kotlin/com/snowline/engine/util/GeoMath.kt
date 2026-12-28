package com.snowline.engine.util

import com.snowline.engine.model.GeoPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin geodetic and computational geometry utilities.
 * Optimized for zero-allocation hot-loop calculations on tracks and spatial indexes.
 */
object GeoMath {
    const val EARTH_RADIUS_M = 6_371_000.0
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI
    private const val METERS_PER_DEG_LAT = 111_194.9266

    /** Great-circle 2D distance in meters via Haversine formula. */
    fun haversineMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = (lat2 - lat1) * DEG_TO_RAD
        val dLon = (lon2 - lon1) * DEG_TO_RAD
        val rLat1 = lat1 * DEG_TO_RAD
        val rLat2 = lat2 * DEG_TO_RAD

        val sinDLat = sin(dLat * 0.5)
        val sinDLon = sin(dLon * 0.5)
        val a = sinDLat * sinDLat + cos(rLat1) * cos(rLat2) * sinDLon * sinDLon
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_M * c
    }

    /** Fast local equirectangular 2D distance (accurate to <0.1% within 20 km). */
    fun fastDistanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val meanLatRad = ((lat1 + lat2) * 0.5) * DEG_TO_RAD
        val dx = (lon2 - lon1) * DEG_TO_RAD * cos(meanLatRad) * EARTH_RADIUS_M
        val dy = (lat2 - lat1) * DEG_TO_RAD * EARTH_RADIUS_M
        return hypot(dx, dy)
    }

    /**
     * 3D slope-corrected distance in meters: sqrt(dHoriz^2 + dAlt^2).
     * Prevents under-measuring steep downhill runs compared to flat 2D GPS distance.
     */
    fun distance3DMeters(
        lat1: Double,
        lon1: Double,
        alt1M: Double,
        lat2: Double,
        lon2: Double,
        alt2M: Double
    ): Double {
        val horiz = haversineMeters(lat1, lon1, lat2, lon2)
        val dAlt = alt2M - alt1M
        return hypot(horiz, dAlt)
    }

    /** Initial bearing in degrees [0, 360). */
    fun bearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val phi1 = lat1 * DEG_TO_RAD
        val phi2 = lat2 * DEG_TO_RAD
        val dLon = (lon2 - lon1) * DEG_TO_RAD
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        val deg = atan2(y, x) * RAD_TO_DEG
        return (deg + 360.0) % 360.0
    }

    /** Smallest angular difference between two bearings in degrees [0, 180]. */
    fun angularDifferenceDeg(a: Double, b: Double): Double {
        val diff = abs(a - b) % 360.0
        return if (diff > 180.0) 360.0 - diff else diff
    }

    /** Slope pitch in degrees [0, 90] from horizontal distance and altitude delta. */
    fun slopePitchDegrees(horizontalDistanceM: Double, deltaAltM: Double): Float {
        if (horizontalDistanceM < 1.0) return 0f
        return (atan2(abs(deltaAltM), horizontalDistanceM) * RAD_TO_DEG).toFloat()
    }

    /** Approximate degree buffer corresponding to [meters] at [latitudeDeg]. */
    fun metersToDegreesLat(meters: Double): Double = meters / METERS_PER_DEG_LAT

    fun metersToDegreesLon(meters: Double, latitudeDeg: Double): Double {
        val cosLat = cos(latitudeDeg * DEG_TO_RAD).coerceAtLeast(0.01)
        return meters / (METERS_PER_DEG_LAT * cosLat)
    }

    /** Ray-casting point-in-polygon check. Works for convex and concave polygons. */
    fun pointInPolygon(lat: Double, lon: Double, polygon: List<GeoPoint>): Boolean {
        val n = polygon.size
        if (n < 3) return false
        var inside = false
        var j = n - 1
        for (i in 0 until n) {
            val pi = polygon[i]
            val pj = polygon[j]
            val intersects = ((pi.lon > lon) != (pj.lon > lon)) &&
                (lat < (pj.lat - pi.lat) * (lon - pi.lon) / (pj.lon - pi.lon + 1e-12) + pi.lat)
            if (intersects) inside = !inside
            j = i
        }
        return inside
    }

    /** Minimum distance in meters from point (lat, lon) to a polyline segment sequence. */
    fun distanceToPolylineMeters(lat: Double, lon: Double, line: List<GeoPoint>): Double {
        if (line.isEmpty()) return Double.POSITIVE_INFINITY
        if (line.size == 1) return fastDistanceMeters(lat, lon, line[0].lat, line[0].lon)

        val cosLat = cos(lat * DEG_TO_RAD)
        val xScale = DEG_TO_RAD * EARTH_RADIUS_M * cosLat
        val yScale = DEG_TO_RAD * EARTH_RADIUS_M

        var minDist = Double.POSITIVE_INFINITY
        for (i in 0 until line.size - 1) {
            val a = line[i]
            val b = line[i + 1]
            val ax = (a.lon - lon) * xScale
            val ay = (a.lat - lat) * yScale
            val bx = (b.lon - lon) * xScale
            val by = (b.lat - lat) * yScale
            val abx = bx - ax
            val aby = by - ay
            val abLenSq = abx * abx + aby * aby
            val dist = if (abLenSq < 1e-6) {
                hypot(ax, ay)
            } else {
                val t = (-(ax * abx + ay * aby) / abLenSq).coerceIn(0.0, 1.0)
                val cx = ax + t * abx
                val cy = ay + t * aby
                hypot(cx, cy)
            }
            if (dist < minDist) minDist = dist
        }
        return minDist
    }
}
