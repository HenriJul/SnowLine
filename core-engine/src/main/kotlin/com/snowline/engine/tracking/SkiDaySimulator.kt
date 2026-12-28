package com.snowline.engine.tracking

import com.snowline.engine.sensors.BarometricAltitudeFilter
import com.snowline.engine.sensors.RawGnssFix
import kotlin.math.cos
import kotlin.math.sin

/** One deterministic frame emitted by [SkiDaySimulator]. */
data class SimulatedFrame(
    val fix: RawGnssFix,
    val pressureHpa: Float,
    val accelX: Float,
    val accelY: Float,
    val accelZ: Float,
    val expectedPhase: String
)

/**
 * Generates realistic multi-run + chairlift + chalet-pause telemetry inside Val Thorens
 * (Les 3 Vallées, France) for deterministic unit tests and in-app Demo Mode.
 */
object SkiDaySimulator {

    /**
     * Generates a complete 1 Hz ski day containing:
     * 1. Chairlift ascent ("Funitel de Péclet"): 2300m -> 2850m (140s)
     * 2. Ski Run #1 ("Christine"): 2850m -> 2300m with carving turns (100s)
     * 3. Short mid-slope pause (25s, should not split)
     * 4. Chairlift ascent ("Funitel de Péclet"): 2300m -> 2850m (140s)
     * 5. Ski Run #2 ("Col"): 2850m -> 2300m fast run (85s)
     * 6. Chalet lunch stop (70s stationary)
     */
    fun generateValThorensDay(
        startTimeMs: Long = 1_766_908_800_000L, // 2025-12-28 08:00 UTC
        seaLevelPressureHpa: Float = 1013.25f
    ): List<SimulatedFrame> {
        val frames = mutableListOf<SimulatedFrame>()
        var t = startTimeMs

        // Val Thorens coordinates matching the bundled Val Thorens Resort Pack
        val baseLat = 45.2980
        val baseLon = 6.5800
        val topLat = 45.3115
        val topLon = 6.5970

        val run1MidLat = 45.3055
        val run1MidLon = 6.5865

        val run2MidLat = 45.3030
        val run2MidLon = 6.5930

        fun emit(
            lat: Double,
            lon: Double,
            altM: Double,
            speedMps: Float,
            ax: Float,
            ay: Float,
            az: Float,
            phase: String
        ) {
            val pressure = pressureFromAltitude(altM, seaLevelPressureHpa.toDouble())
            frames.add(
                SimulatedFrame(
                    fix = RawGnssFix(
                        timestampMs = t,
                        latitude = lat,
                        longitude = lon,
                        altitudeMslM = altM,
                        rawEllipsoidAltitudeM = altM + 48.5, // typical Alpine geoid offset
                        accuracyM = 4.2f,
                        speedMps = speedMps,
                        bearingDeg = 0f,
                        hasBearing = false,
                        satellitesUsed = 14
                    ),
                    pressureHpa = pressure.toFloat(),
                    accelX = ax,
                    accelY = ay,
                    accelZ = az,
                    expectedPhase = phase
                )
            )
            t += 1_000L
        }

        // Lift 1: Funitel de Péclet (140s, +550m)
        repeat(140) { i ->
            val u = i / 139.0
            val lat = lerp(baseLat, topLat, u)
            val lon = lerp(baseLon, topLon, u)
            val alt = lerp(2300.0, 2850.0, u)
            emit(lat, lon, alt, speedMps = 4.5f, ax = 0.15f, ay = 0.1f, az = 0.1f, phase = "LIFT_1")
        }

        // Run 1: Christine (100s, -550m) with carving oscillation
        repeat(100) { i ->
            val u = i / 99.0
            val sway = sin(u * Math.PI * 10.0) * 0.0005
            val lat = lerp(topLat, baseLat, u) + sway
            val lon = lerp(topLon, run1MidLon, (u * 2).coerceAtMost(1.0)).let {
                if (u < 0.5) it else lerp(run1MidLon, baseLon, (u - 0.5) * 2.0)
            }
            val alt = lerp(2850.0, 2300.0, u)
            val carveG = (sin(i * 0.9) * 5.2).toFloat()
            val bumpZ = (cos(i * 1.4) * 2.4).toFloat()
            emit(lat, lon, alt, speedMps = 13.8f, ax = carveG, ay = 1.6f, az = bumpZ, phase = "RUN_1")
        }

        // Brief base stop (65s) so lift transition is crisp
        repeat(65) {
            emit(baseLat, baseLon, 2300.0, speedMps = 0.0f, ax = 0.05f, ay = 0.05f, az = 0.05f, phase = "BASE_STOP")
        }

        // Lift 2: Funitel de Péclet (140s, +550m)
        repeat(140) { i ->
            val u = i / 139.0
            val lat = lerp(baseLat, topLat, u)
            val lon = lerp(baseLon, topLon, u)
            val alt = lerp(2300.0, 2850.0, u)
            emit(lat, lon, alt, speedMps = 4.6f, ax = 0.12f, ay = 0.12f, az = 0.08f, phase = "LIFT_2")
        }

        // Run 2: Col (85s, -550m) faster run
        repeat(85) { i ->
            val u = i / 84.0
            val lat = lerp(topLat, run2MidLat, (u * 2).coerceAtMost(1.0)).let {
                if (u < 0.5) it else lerp(run2MidLat, baseLat, (u - 0.5) * 2.0)
            }
            val lon = lerp(topLon, run2MidLon, (u * 2).coerceAtMost(1.0)).let {
                if (u < 0.5) it else lerp(run2MidLon, baseLon, (u - 0.5) * 2.0)
            }
            val alt = lerp(2850.0, 2300.0, u)
            val carveG = (sin(i * 1.1) * 6.8).toFloat()
            val bumpZ = (cos(i * 1.7) * 2.9).toFloat()
            emit(lat, lon, alt, speedMps = 18.5f, ax = carveG, ay = 2.0f, az = bumpZ, phase = "RUN_2")
        }

        // End chalet stop (65s)
        repeat(65) {
            emit(baseLat, baseLon, 2300.0, speedMps = 0.0f, ax = 0.04f, ay = 0.04f, az = 0.04f, phase = "CHALET")
        }

        return frames
    }

    private fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t

    private fun pressureFromAltitude(altM: Double, seaLevelP: Double): Double =
        seaLevelP * Math.pow(1.0 - altM / 44330.0, 1.0 / 0.19029495718363465)
}
