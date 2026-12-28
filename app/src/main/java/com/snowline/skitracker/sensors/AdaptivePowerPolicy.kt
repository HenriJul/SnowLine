package com.snowline.skitracker.sensors

import com.snowline.engine.model.ActivityState

/** Adaptive duty-cycling configuration for 12-14 hour alpine battery life. */
data class PowerProfile(
    val name: String,
    val gnssIntervalMs: Long,
    val minDistanceM: Float,
    val imuBatchLatencyUs: Int,
    val isColdWarning: Boolean
)

/**
 * Pure policy mapping activity state, battery temperature, charge level, and user eco setting
 * to GNSS polling interval and Sensor Hub FIFO batching latency.
 */
object AdaptivePowerPolicy {
    fun resolve(
        state: ActivityState,
        batteryTempC: Float,
        batteryPercent: Int,
        coldEcoEnabled: Boolean,
        screenVisible: Boolean
    ): PowerProfile {
        val isCold = batteryTempC <= 2.0f
        val criticalBattery = batteryPercent in 1..15
        val ecoActive = coldEcoEnabled && (isCold || criticalBattery)

        val baseBatchUs = if (screenVisible) 0 else 1_500_000 // 1.5s hardware FIFO batching off-screen

        return when (state) {
            ActivityState.SKIING -> when {
                ecoActive -> PowerProfile("Cold Eco", 2_000L, 4f, baseBatchUs, isCold)
                else -> PowerProfile("Active Skiing", 1_000L, 1.5f, baseBatchUs, isCold)
            }
            ActivityState.ON_LIFT -> when {
                ecoActive -> PowerProfile("Lift Eco", 4_000L, 6f, 2_000_000, isCold)
                else -> PowerProfile("Lift Cruise", 2_500L, 4f, baseBatchUs, isCold)
            }
            ActivityState.WALKING -> PowerProfile(
                name = if (ecoActive) "Transit Eco" else "Transit",
                gnssIntervalMs = if (ecoActive) 4_000L else 2_500L,
                minDistanceM = 3f,
                imuBatchLatencyUs = baseBatchUs,
                isColdWarning = isCold
            )
            ActivityState.STATIONARY -> PowerProfile(
                name = "Auto-Pause",
                gnssIntervalMs = 15_000L,
                minDistanceM = 10f,
                imuBatchLatencyUs = 2_000_000,
                isColdWarning = isCold
            )
            ActivityState.IDLE -> PowerProfile(
                name = "Standby",
                gnssIntervalMs = 5_000L,
                minDistanceM = 5f,
                imuBatchLatencyUs = 1_000_000,
                isColdWarning = isCold
            )
        }
    }
}
