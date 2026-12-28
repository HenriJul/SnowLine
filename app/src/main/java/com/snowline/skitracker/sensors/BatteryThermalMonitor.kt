package com.snowline.skitracker.sensors

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BatteryThermalState(
    val percent: Int = 100,
    val temperatureC: Float = 20f,
    val isCharging: Boolean = false
)

/**
 * Monitors battery percentage and internal battery temperature (°C).
 * Warns skiers when Li-ion approaches 0°C where cold voltage sag risks sudden shutdown.
 */
class BatteryThermalMonitor(private val context: Context) {
    private val _state = MutableStateFlow(BatteryThermalState())
    val state: StateFlow<BatteryThermalState> = _state.asStateFlow()
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            intent ?: return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) (level * 100 / scale) else 100
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 200)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            _state.value = BatteryThermalState(
                percent = pct,
                temperatureC = tempTenths / 10f,
                isCharging = charging
            )
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = context.registerReceiver(receiver, filter)
        sticky?.let { receiver.onReceive(context, it) }
        registered = true
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }
}
