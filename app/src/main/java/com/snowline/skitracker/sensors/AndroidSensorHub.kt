package com.snowline.skitracker.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import com.snowline.engine.sensors.BarometricAltitudeFilter
import com.snowline.engine.sensors.ImuKinematicsEngine
import com.snowline.engine.sensors.ImuMetrics
import kotlin.math.sqrt

data class DeviceSensorCapabilities(
    val hasBarometer: Boolean,
    val hasRotationVector: Boolean,
    val hasGyroscope: Boolean,
    val hasMagnetometer: Boolean,
    val hasSignificantMotion: Boolean,
    val hasStepDetector: Boolean
)

/**
 * Unified hardware sensor hub managing barometer, rotation vector, linear acceleration,
 * magnetometer interference monitoring, and low-power significant-motion wake triggers.
 *
 * Uses Sensor Hub FIFO batching (`maxReportLatencyUs`) when the screen is off so the CPU
 * sleeps between bursts for full-day ski battery endurance.
 */
class AndroidSensorHub(
    context: Context,
    val barometerFilter: BarometricAltitudeFilter,
    val imuEngine: ImuKinematicsEngine,
    private val onWakeFromSignificantMotion: () -> Unit = {}
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val barometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val rotationVector: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val linearAccel: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val magnetometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val sigMotion: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    private val stepDetector: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

    val capabilities = DeviceSensorCapabilities(
        hasBarometer = barometer != null,
        hasRotationVector = rotationVector != null,
        hasGyroscope = gyroscope != null,
        hasMagnetometer = magnetometer != null,
        hasSignificantMotion = sigMotion != null,
        hasStepDetector = stepDetector != null
    )

    // Pre-allocated scratch matrix to avoid allocations in onSensorChanged
    private val rotMatrix = FloatArray(9)

    @Volatile
    var isSkiingMode: Boolean = false

    @Volatile
    var fallDetectionEnabled: Boolean = false

    @Volatile
    var latestImuMetrics: ImuMetrics = ImuMetrics(0f, 0f, 0f, 1f, 1f, 1f, 0, 0L, false, false)
        private set

    @Volatile
    var magneticFieldUt: Float = 0f
        private set

    @Volatile
    var magneticInterference: Boolean = false
        private set

    private var registered = false
    private var currentBatchLatencyUs = 0
    private var sigMotionArmed = false

    private val triggerListener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            sigMotionArmed = false
            onWakeFromSignificantMotion()
        }
    }

    fun start(batchLatencyUs: Int = 0) {
        if (registered && batchLatencyUs == currentBatchLatencyUs) return
        if (registered) stop()
        currentBatchLatencyUs = batchLatencyUs

        barometer?.let {
            sensorManager.registerListener(this, it, 1_000_000, batchLatencyUs) // 1 Hz
        }
        rotationVector?.let {
            sensorManager.registerListener(this, it, 100_000, batchLatencyUs) // 10 Hz
        }
        linearAccel?.let {
            sensorManager.registerListener(this, it, 40_000, batchLatencyUs) // 25 Hz
        }
        magnetometer?.let {
            sensorManager.registerListener(this, it, 500_000, batchLatencyUs) // 2 Hz
        }
        registered = true
    }

    fun updateBatchLatency(batchLatencyUs: Int) {
        if (registered && batchLatencyUs != currentBatchLatencyUs) {
            start(batchLatencyUs)
        }
    }

    fun armSignificantMotionWake() {
        val sensor = sigMotion ?: return
        if (!sigMotionArmed) {
            sigMotionArmed = sensorManager.requestTriggerSensor(triggerListener, sensor)
        }
    }

    fun cancelSignificantMotionWake() {
        val sensor = sigMotion ?: return
        if (sigMotionArmed) {
            sensorManager.cancelTriggerSensor(triggerListener, sensor)
            sigMotionArmed = false
        }
    }

    fun stop() {
        if (!registered) return
        sensorManager.unregisterListener(this)
        cancelSignificantMotionWake()
        registered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val tsMs = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_PRESSURE -> {
                barometerFilter.onBarometerReading(event.values[0], tsMs)
            }
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                imuEngine.updateRotationMatrix(rotMatrix)
            }
            Sensor.TYPE_LINEAR_ACCELERATION -> {
                latestImuMetrics = imuEngine.onLinearAcceleration(
                    ax = event.values[0],
                    ay = event.values[1],
                    az = event.values[2],
                    timestampMs = tsMs,
                    isSkiing = isSkiingMode,
                    fallDetectionEnabled = fallDetectionEnabled
                )
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val mx = event.values[0]
                val my = event.values[1]
                val mz = event.values[2]
                val norm = sqrt(mx * mx + my * my + mz * mz)
                magneticFieldUt = norm
                // Typical Earth field is 25-65 uT; ski lifts/poles distort outside this band
                magneticInterference = norm < 18f || norm > 78f
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD &&
            accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
        ) {
            magneticInterference = true
        }
    }
}
