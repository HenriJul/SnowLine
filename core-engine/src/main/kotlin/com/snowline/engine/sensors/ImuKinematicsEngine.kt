package com.snowline.engine.sensors

import com.snowline.engine.util.FloatRingBuffer
import kotlin.math.sqrt

/** Snapshot of pocket-invariant IMU metrics computed from world-frame acceleration. */
data class ImuMetrics(
    val vibrationRmsMps2: Float,
    val horizontalEnergyMps2: Float,
    val verticalAccelMps2: Float,
    val totalGForce: Float,
    val lateralGForce: Float,
    val peakTurnG: Float,
    val jumpCount: Int,
    val lastJumpAirtimeMs: Long,
    val fallDetected: Boolean,
    val isMoving: Boolean
)

/**
 * Pocket-invariant IMU kinematics engine.
 *
 * Uses a pre-allocated 3x3 rotation matrix and scratch vectors to achieve zero heap allocations
 * during 25-50 Hz sensor callbacks. Transforms phone-frame linear acceleration into world frame
 * so readings are independent of jacket/pants pocket orientation.
 */
class ImuKinematicsEngine(
    windowSamples: Int = 50 // ~2s at 25 Hz
) {
    // Pre-allocated scratch buffers (zero GC pressure)
    private val rotMatrix = FloatArray(9) { if (it == 0 || it == 4 || it == 8) 1f else 0f }
    private val worldAccel = FloatArray(3)
    private val normMagWindow = FloatRingBuffer(windowSamples)
    private val horizWindow = FloatRingBuffer(windowSamples)

    private var hasRotationMatrix = false
    private var smoothedLateralG = 1f
    private var peakTurnG = 1f

    // Jump detection state
    private var inFreefall = false
    private var freefallStartMs = 0L
    private var awaitingLanding = false
    private var freefallDurationMs = 0L
    private var jumpCount = 0
    private var lastJumpAirtimeMs = 0L

    // Fall + stillness detection state (opt-in in UI)
    private var impactTimestampMs = 0L
    private var fallDetected = false

    fun reset() {
        rotMatrix[0] = 1f; rotMatrix[1] = 0f; rotMatrix[2] = 0f
        rotMatrix[3] = 0f; rotMatrix[4] = 1f; rotMatrix[5] = 0f
        rotMatrix[6] = 0f; rotMatrix[7] = 0f; rotMatrix[8] = 1f
        hasRotationMatrix = false
        normMagWindow.clear()
        horizWindow.clear()
        smoothedLateralG = 1f
        peakTurnG = 1f
        inFreefall = false
        awaitingLanding = false
        freefallStartMs = 0L
        freefallDurationMs = 0L
        jumpCount = 0
        lastJumpAirtimeMs = 0L
        impactTimestampMs = 0L
        fallDetected = false
    }

    fun acknowledgeFallAlert() {
        fallDetected = false
        impactTimestampMs = 0L
    }

    /** Updates the phone-to-world 3x3 row-major rotation matrix (copied into scratch buffer). */
    fun updateRotationMatrix(matrix3x3: FloatArray) {
        if (matrix3x3.size < 9) return
        System.arraycopy(matrix3x3, 0, rotMatrix, 0, 9)
        hasRotationMatrix = true
    }

    /**
     * Feeds a phone-frame linear acceleration sample (gravity removed, m/s^2).
     * When [isSkiing] is true, jump airtime and peak turn G-force accumulate.
     */
    fun onLinearAcceleration(
        ax: Float,
        ay: Float,
        az: Float,
        timestampMs: Long,
        isSkiing: Boolean,
        fallDetectionEnabled: Boolean = false
    ): ImuMetrics {
        if (hasRotationMatrix) {
            worldAccel[0] = rotMatrix[0] * ax + rotMatrix[1] * ay + rotMatrix[2] * az
            worldAccel[1] = rotMatrix[3] * ax + rotMatrix[4] * ay + rotMatrix[5] * az
            worldAccel[2] = rotMatrix[6] * ax + rotMatrix[7] * ay + rotMatrix[8] * az
        } else {
            worldAccel[0] = ax
            worldAccel[1] = ay
            worldAccel[2] = az
        }

        val wx = worldAccel[0]
        val wy = worldAccel[1]
        val wz = worldAccel[2]
        val horizMag = sqrt(wx * wx + wy * wy)
        val linMag = sqrt(wx * wx + wy * wy + wz * wz)
        // Total G including static 1g gravity along world +Z
        val totalAccelWithGravity = sqrt(wx * wx + wy * wy + (wz + GRAVITY) * (wz + GRAVITY))
        val totalG = totalAccelWithGravity / GRAVITY
        val lateralG = sqrt(1f + (horizMag / GRAVITY) * (horizMag / GRAVITY))

        normMagWindow.add(linMag)
        horizWindow.add(horizMag)

        smoothedLateralG = smoothedLateralG * 0.85f + lateralG * 0.15f
        if (isSkiing && smoothedLateralG > peakTurnG) {
            peakTurnG = smoothedLateralG.coerceAtMost(4.5f)
        }

        // Jump airtime detection while actively skiing: freefall (<0.28g) >= 250ms then landing (>2.1g)
        if (isSkiing) {
            if (!inFreefall && !awaitingLanding && totalG < FREEFALL_THRESHOLD_G) {
                inFreefall = true
                freefallStartMs = timestampMs
            } else if (inFreefall) {
                if (totalG < FREEFALL_THRESHOLD_G) {
                    val dur = timestampMs - freefallStartMs
                    if (dur > MAX_AIRTIME_MS) {
                        inFreefall = false
                    }
                } else {
                    val dur = timestampMs - freefallStartMs
                    inFreefall = false
                    if (dur >= MIN_AIRTIME_MS) {
                        freefallDurationMs = dur
                        if (totalG >= LANDING_IMPACT_G) {
                            jumpCount++
                            lastJumpAirtimeMs = freefallDurationMs
                            awaitingLanding = false
                        } else {
                            awaitingLanding = true
                        }
                    }
                }
            } else if (awaitingLanding) {
                if (totalG >= LANDING_IMPACT_G) {
                    jumpCount++
                    lastJumpAirtimeMs = freefallDurationMs
                    awaitingLanding = false
                } else if (timestampMs - (freefallStartMs + freefallDurationMs) > LANDING_WINDOW_MS) {
                    awaitingLanding = false
                }
            }
        } else {
            inFreefall = false
            awaitingLanding = false
        }

        // Optional fall + stillness detection (>5g impact followed by 30s very low motion)
        if (fallDetectionEnabled) {
            if (totalG >= HARD_IMPACT_G) {
                impactTimestampMs = timestampMs
            } else if (impactTimestampMs > 0L) {
                val elapsed = timestampMs - impactTimestampMs
                if (elapsed > FALL_STILLNESS_WINDOW_MS) {
                    if (normMagWindow.rms() < STILLNESS_RMS_THRESHOLD) {
                        fallDetected = true
                    } else {
                        impactTimestampMs = 0L
                    }
                }
            }
        }

        val vibRms = normMagWindow.rms()
        val horizEnergy = horizWindow.rms()

        return ImuMetrics(
            vibrationRmsMps2 = vibRms,
            horizontalEnergyMps2 = horizEnergy,
            verticalAccelMps2 = wz,
            totalGForce = totalG,
            lateralGForce = smoothedLateralG,
            peakTurnG = peakTurnG,
            jumpCount = jumpCount,
            lastJumpAirtimeMs = lastJumpAirtimeMs,
            fallDetected = fallDetected,
            isMoving = vibRms > MOVING_RMS_THRESHOLD
        )
    }

    /** Convenience helper: converts raw world-frame linear magnitude (orientation invariant). */
    fun currentVibrationRms(): Float = normMagWindow.rms()

    fun currentPeakTurnG(): Float = peakTurnG

    fun currentJumpCount(): Int = jumpCount

    fun currentLateralG(): Float = smoothedLateralG

    companion object {
        const val GRAVITY = 9.80665f
        private const val FREEFALL_THRESHOLD_G = 0.28f
        private const val LANDING_IMPACT_G = 2.1f
        private const val MIN_AIRTIME_MS = 250L
        private const val MAX_AIRTIME_MS = 4000L
        private const val LANDING_WINDOW_MS = 600L
        private const val HARD_IMPACT_G = 5.0f
        private const val FALL_STILLNESS_WINDOW_MS = 30_000L
        private const val STILLNESS_RMS_THRESHOLD = 0.45f
        private const val MOVING_RMS_THRESHOLD = 0.55f
    }
}
