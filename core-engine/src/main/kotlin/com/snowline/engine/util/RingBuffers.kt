package com.snowline.engine.util

/**
 * Primitive fixed-capacity circular buffer for zero-allocation sensor sliding windows.
 * Not thread-safe; confine to the sensor processing loop.
 */
class FloatRingBuffer(val capacity: Int) {
    init {
        require(capacity > 0) { "Capacity must be > 0" }
    }

    private val data = FloatArray(capacity)
    private var head = 0
    private var count = 0
    private var runningSum = 0.0

    val size: Int get() = count
    val isFull: Boolean get() = count == capacity
    val isEmpty: Boolean get() = count == 0

    fun add(value: Float) {
        if (count == capacity) {
            runningSum -= data[head]
        } else {
            count++
        }
        data[head] = value
        runningSum += value
        head = (head + 1) % capacity
    }

    fun clear() {
        head = 0
        count = 0
        runningSum = 0.0
    }

    fun mean(): Float {
        if (count == 0) return 0f
        return (runningSum / count).toFloat()
    }

    fun variance(): Float {
        if (count < 2) return 0f
        val avg = runningSum / count
        var sumSq = 0.0
        for (i in 0 until count) {
            val d = data[i] - avg
            sumSq += d * d
        }
        return (sumSq / count).toFloat()
    }

    fun rms(): Float {
        if (count == 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val v = data[i].toDouble()
            sumSq += v * v
        }
        return kotlin.math.sqrt(sumSq / count).toFloat()
    }

    fun max(): Float {
        if (count == 0) return 0f
        var m = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            if (data[i] > m) m = data[i]
        }
        return m
    }

    fun latest(): Float {
        if (count == 0) return Float.NaN
        val idx = if (head == 0) capacity - 1 else head - 1
        return data[idx]
    }

    fun oldest(): Float {
        if (count == 0) return Float.NaN
        val idx = if (count < capacity) 0 else head
        return data[idx]
    }

    fun copyToArray(): FloatArray {
        val out = FloatArray(count)
        if (count == 0) return out
        val start = if (count < capacity) 0 else head
        for (i in 0 until count) {
            out[i] = data[(start + i) % capacity]
        }
        return out
    }
}

/**
 * Primitive circular buffer of (timestampMs, floatValue) pairs supporting time-windowed queries.
 */
class TimedFloatWindow(private val capacity: Int) {
    private val times = LongArray(capacity)
    private val values = FloatArray(capacity)
    private var head = 0
    private var count = 0

    val size: Int get() = count

    fun add(timestampMs: Long, value: Float) {
        times[head] = timestampMs
        values[head] = value
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    fun clear() {
        head = 0
        count = 0
    }

    /** Returns mean of samples within [windowMs] ending at [nowMs]. */
    fun meanSince(nowMs: Long, windowMs: Long): Float {
        if (count == 0) return 0f
        val cutoff = nowMs - windowMs
        var sum = 0.0
        var n = 0
        for (i in 0 until count) {
            val idx = (head - 1 - i + capacity) % capacity
            if (times[idx] < cutoff) break
            sum += values[idx]
            n++
        }
        return if (n == 0) 0f else (sum / n).toFloat()
    }

    /** Returns sample count within [windowMs] ending at [nowMs]. */
    fun countSince(nowMs: Long, windowMs: Long): Int {
        if (count == 0) return 0
        val cutoff = nowMs - windowMs
        var n = 0
        for (i in 0 until count) {
            val idx = (head - 1 - i + capacity) % capacity
            if (times[idx] < cutoff) break
            n++
        }
        return n
    }

    /** Returns delta (latest - oldest in window), or 0f if fewer than 2 samples exist. */
    fun deltaSince(nowMs: Long, windowMs: Long): Float {
        if (count < 2) return 0f
        val cutoff = nowMs - windowMs
        val latestIdx = (head - 1 + capacity) % capacity
        var oldestIdx = latestIdx
        for (i in 1 until count) {
            val idx = (head - 1 - i + capacity) % capacity
            if (times[idx] < cutoff) break
            oldestIdx = idx
        }
        return values[latestIdx] - values[oldestIdx]
    }
}
