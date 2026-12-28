package com.snowline.engine.storage

import com.snowline.engine.model.ActivityState
import com.snowline.engine.model.TrackPoint
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Compact fixed-width binary codec for SQLite BLOB trackpoint chunks.
 *
 * Layout per point: **44 bytes** big-endian:
 * - timestampMs   : Long  (8)
 * - latE7         : Int   (4) (~1.1 cm resolution)
 * - lonE7         : Int   (4) (~1.1 cm resolution)
 * - altitudeMslM  : Float (4)
 * - rawGpsAltM    : Float (4)
 * - baroPressHpa  : Float (4)
 * - speedMps      : Short (2) scaled x100 (0.01 m/s)
 * - vertSpeedMps  : Short (2) scaled x100
 * - bearingDeg    : Short (2) scaled x10  (0.1 deg)
 * - accuracyM     : Short (2) scaled x10  (0.1 m)
 * - slopeDeg      : Short (2) scaled x10  (0.1 deg)
 * - turnGForce    : Short (2) scaled x100 (0.01 G)
 * - stateOrdinal  : Byte  (1)
 * - reserved      : 3 bytes padding (aligned to 44 bytes)
 *
 * Full 7-hour 1 Hz ski day (~25,200 points) fits in ~1.1 MB!
 */
object TrackPointCodec {
    const val BYTES_PER_POINT = 44
    private val STATES = ActivityState.entries.toTypedArray()

    fun encode(points: List<TrackPoint>): ByteArray {
        val buf = ByteBuffer.allocate(points.size * BYTES_PER_POINT).order(ByteOrder.BIG_ENDIAN)
        for (p in points) {
            buf.putLong(p.timestampMs)
            buf.putInt((p.latitude * 1e7).toInt())
            buf.putInt((p.longitude * 1e7).toInt())
            buf.putFloat(p.altitudeMslM)
            buf.putFloat(p.rawGpsAltitudeM)
            buf.putFloat(p.baroPressureHpa)
            buf.putShort(packScaledShort(p.speedMps, 100f))
            buf.putShort(packScaledShort(p.verticalSpeedMps, 100f))
            buf.putShort(packScaledShort(p.bearingDeg, 10f))
            buf.putShort(packScaledShort(p.accuracyM, 10f))
            buf.putShort(packScaledShort(p.slopeDeg, 10f))
            buf.putShort(packScaledShort(p.turnGForce, 100f))
            buf.put(p.state.ordinal.toByte())
            buf.put(0)
            buf.put(0)
            buf.put(0)
        }
        return buf.array()
    }

    fun decode(bytes: ByteArray): List<TrackPoint> {
        if (bytes.isEmpty()) return emptyList()
        require(bytes.size % BYTES_PER_POINT == 0) {
            "Corrupt track chunk size: ${bytes.size} (expected multiple of $BYTES_PER_POINT)"
        }
        val count = bytes.size / BYTES_PER_POINT
        val out = ArrayList<TrackPoint>(count)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        repeat(count) {
            val ts = buf.long
            val lat = buf.int / 1e7
            val lon = buf.int / 1e7
            val altMsl = buf.float
            val rawAlt = buf.float
            val baro = buf.float
            val speed = buf.short / 100f
            val vz = buf.short / 100f
            val bearing = buf.short / 10f
            val accuracy = buf.short / 10f
            val slope = buf.short / 10f
            val turnG = buf.short / 100f
            val ord = buf.get().toInt().coerceIn(0, STATES.lastIndex)
            buf.get()
            buf.get()
            buf.get()
            out.add(
                TrackPoint(
                    timestampMs = ts,
                    latitude = lat,
                    longitude = lon,
                    altitudeMslM = altMsl,
                    rawGpsAltitudeM = rawAlt,
                    baroPressureHpa = baro,
                    speedMps = speed,
                    verticalSpeedMps = vz,
                    bearingDeg = bearing,
                    accuracyM = accuracy,
                    slopeDeg = slope,
                    turnGForce = turnG,
                    state = STATES[ord]
                )
            )
        }
        return out
    }

    private fun packScaledShort(value: Float, scale: Float): Short {
        if (value.isNaN() || value.isInfinite()) return 0
        return (value * scale).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
}
