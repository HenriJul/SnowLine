package com.snowline.engine.sensors

import kotlin.math.abs
import kotlin.math.pow

/**
 * Fuses high-precision barometric pressure readings with geoid-corrected GNSS MSL altitude.
 *
 * - Short-term vertical deltas trust the barometer (~0.2m resolution vs ±15-30m GPS jitter).
 * - Sea-level reference pressure (p0) slowly adapts toward reliable GNSS altitude (and snaps
 *   faster to known lift-terminal elevations) to cancel weather-front pressure drift over 6-10h.
 * - Falls back cleanly to a 1D Kalman-smoothed GNSS altitude when no barometer is present.
 */
class BarometricAltitudeFilter(
    initialSeaLevelPressureHpa: Float = STANDARD_SEA_LEVEL_HPA
) {
    private var seaLevelPressureHpa: Double = initialSeaLevelPressureHpa.toDouble()
    private var initialized = false
    private var hasBaroReading = false

    private var lastBaroPressureHpa: Double = Double.NaN
    private var lastBaroTimestampMs: Long = 0L
    private var lastUpdateTimestampMs: Long = 0L

    // 1D Kalman state for fused MSL altitude (meters) and velocity variance
    private var altitudeM: Double = 0.0
    private var estimateErrorVar: Double = 25.0
    private var verticalSpeedMps: Double = 0.0

    val currentAltitudeM: Float get() = altitudeM.toFloat()
    val currentSeaLevelPressureHpa: Float get() = seaLevelPressureHpa.toFloat()
    val currentBaroPressureHpa: Float get() = lastBaroPressureHpa.toFloat()
    val currentVerticalSpeedMps: Float get() = verticalSpeedMps.toFloat()
    val isInitialized: Boolean get() = initialized

    fun reset(initialSeaLevelPressureHpa: Float = STANDARD_SEA_LEVEL_HPA) {
        seaLevelPressureHpa = initialSeaLevelPressureHpa.toDouble()
        initialized = false
        hasBaroReading = false
        lastBaroPressureHpa = Double.NaN
        lastBaroTimestampMs = 0L
        lastUpdateTimestampMs = 0L
        altitudeM = 0.0
        estimateErrorVar = 25.0
        verticalSpeedMps = 0.0
    }

    /** Feed a hardware barometer reading (hPa). Returns updated fused MSL altitude if initialized. */
    fun onBarometerReading(pressureHpa: Float, timestampMs: Long): Float {
        if (pressureHpa.isNaN() || pressureHpa !in 300f..1100f) {
            return altitudeM.toFloat()
        }
        val p = pressureHpa.toDouble()
        if (!hasBaroReading) {
            lastBaroPressureHpa = p
            lastBaroTimestampMs = timestampMs
            hasBaroReading = true
            if (initialized) {
                // Anchor p0 so initial barometer matches existing GNSS MSL altitude
                seaLevelPressureHpa = computeSeaLevelPressure(p, altitudeM)
            } else {
                altitudeM = pressureToAltitudeM(p, seaLevelPressureHpa)
                lastUpdateTimestampMs = timestampMs
                initialized = true
            }
            return altitudeM.toFloat()
        }

        // Light low-pass smoothing on raw pressure to suppress sensor quantization chatter
        val smoothedP = lastBaroPressureHpa * 0.45 + p * 0.55
        val newBaroAlt = pressureToAltitudeM(smoothedP, seaLevelPressureHpa)
        val prevBaroAlt = pressureToAltitudeM(lastBaroPressureHpa, seaLevelPressureHpa)
        val dAlt = newBaroAlt - prevBaroAlt

        val dtSec = ((timestampMs - lastBaroTimestampMs).coerceAtLeast(1L)) / 1000.0
        lastBaroPressureHpa = smoothedP
        lastBaroTimestampMs = timestampMs

        if (initialized) {
            val prevAlt = altitudeM
            altitudeM += dAlt
            // Very small process noise for barometer deltas
            estimateErrorVar += 0.04 * dtSec
            val instVz = (altitudeM - prevAlt) / dtSec
            verticalSpeedMps = verticalSpeedMps * 0.82 + instVz.coerceIn(-35.0, 20.0) * 0.18
            lastUpdateTimestampMs = timestampMs
        } else {
            altitudeM = newBaroAlt
            lastUpdateTimestampMs = timestampMs
            initialized = true
        }
        return altitudeM.toFloat()
    }

    /**
     * Feed a geoid-corrected GNSS MSL altitude fix.
     * Adapts p0 slowly when barometer is active; otherwise runs 1D Kalman smoothing on GNSS.
     */
    fun onGnssAltitude(
        altitudeMslM: Double,
        verticalAccuracyM: Float,
        timestampMs: Long
    ): Float {
        if (altitudeMslM.isNaN() || altitudeMslM !in -500.0..9500.0) {
            return altitudeM.toFloat()
        }

        val acc = if (verticalAccuracyM.isNaN() || verticalAccuracyM <= 0f) 15.0 else verticalAccuracyM.toDouble()
        if (!initialized) {
            altitudeM = altitudeMslM
            estimateErrorVar = acc * acc
            lastUpdateTimestampMs = timestampMs
            initialized = true
            if (hasBaroReading) {
                seaLevelPressureHpa = computeSeaLevelPressure(lastBaroPressureHpa, altitudeM)
            }
            return altitudeM.toFloat()
        }

        val baroFresh = hasBaroReading && (timestampMs - lastBaroTimestampMs) in 0L..10_000L
        if (baroFresh) {
            // Adapt p0 very gently to cancel barometric weather drift without importing GPS noise
            val impliedP0 = computeSeaLevelPressure(lastBaroPressureHpa, altitudeMslM)
            val errorM = abs(altitudeMslM - altitudeM)
            val alpha = when {
                acc <= 8.0 && errorM < 60.0 -> 0.015
                acc <= 18.0 && errorM < 120.0 -> 0.005
                else -> 0.001
            }
            val prevBaroAlt = pressureToAltitudeM(lastBaroPressureHpa, seaLevelPressureHpa)
            seaLevelPressureHpa = seaLevelPressureHpa * (1.0 - alpha) + impliedP0 * alpha
            val newBaroAlt = pressureToAltitudeM(lastBaroPressureHpa, seaLevelPressureHpa)
            // Pull fused altitude gently to match updated p0
            altitudeM += (newBaroAlt - prevBaroAlt)
            return altitudeM.toFloat()
        }

        // No barometer available (or stale): 1D Kalman update purely from GNSS MSL altitude
        val dtSec = ((timestampMs - lastUpdateTimestampMs).coerceAtLeast(1L)) / 1000.0
        val processVar = (1.8 * 1.8) * dtSec
        val predVar = estimateErrorVar + processVar
        val measVar = (acc * 1.2) * (acc * 1.2)
        val kalmanGain = predVar / (predVar + measVar)

        val prevAlt = altitudeM
        altitudeM = prevAlt + kalmanGain * (altitudeMslM - prevAlt)
        estimateErrorVar = (1.0 - kalmanGain) * predVar

        val instVz = (altitudeM - prevAlt) / dtSec
        verticalSpeedMps = verticalSpeedMps * 0.78 + instVz.coerceIn(-35.0, 20.0) * 0.22
        lastUpdateTimestampMs = timestampMs
        return altitudeM.toFloat()
    }

    /**
     * Strong calibration anchor when the user passes a known ski lift terminal elevation.
     */
    fun calibrateToKnownElevation(knownElevationM: Double) {
        if (knownElevationM.isNaN() || !hasBaroReading) return
        val impliedP0 = computeSeaLevelPressure(lastBaroPressureHpa, knownElevationM)
        if (impliedP0 in 930.0..1085.0) {
            seaLevelPressureHpa = seaLevelPressureHpa * 0.35 + impliedP0 * 0.65
            altitudeM = altitudeM * 0.35 + knownElevationM * 0.65
            estimateErrorVar = 2.0
        }
    }

    companion object {
        const val STANDARD_SEA_LEVEL_HPA = 1013.25f
        private const val BARO_EXPONENT = 0.19029495718363465
        private const val INV_BARO_EXPONENT = 1.0 / BARO_EXPONENT
        private const val BARO_SCALE_M = 44330.0

        fun pressureToAltitudeM(pressureHpa: Double, seaLevelPressureHpa: Double): Double =
            BARO_SCALE_M * (1.0 - (pressureHpa / seaLevelPressureHpa).pow(BARO_EXPONENT))

        fun computeSeaLevelPressure(pressureHpa: Double, altitudeM: Double): Double =
            pressureHpa / (1.0 - altitudeM / BARO_SCALE_M).coerceAtLeast(0.1).pow(INV_BARO_EXPONENT)
    }
}
