package com.snowline.skitracker.util

import com.snowline.skitracker.data.UnitSystem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private const val MPS_TO_KMH = 3.6f
    private const val MPS_TO_MPH = 2.2369363f
    private const val M_TO_FT = 3.28084f
    private const val M_TO_MI = 0.000621371f

    fun speedValue(speedMps: Float, unit: UnitSystem): Float =
        if (unit == UnitSystem.METRIC) speedMps * MPS_TO_KMH else speedMps * MPS_TO_MPH

    fun speedUnit(unit: UnitSystem): String =
        if (unit == UnitSystem.METRIC) "km/h" else "mph"

    fun formatSpeed(speedMps: Float, unit: UnitSystem, decimals: Int = 1): String =
        String.format(Locale.US, "%.${decimals}f", speedValue(speedMps, unit))

    fun altitudeValue(altM: Float, unit: UnitSystem): Float =
        if (unit == UnitSystem.METRIC) altM else altM * M_TO_FT

    fun altitudeUnit(unit: UnitSystem): String =
        if (unit == UnitSystem.METRIC) "m" else "ft"

    fun formatAltitude(altM: Float, unit: UnitSystem): String =
        if (altM.isNaN()) "--" else String.format(Locale.US, "%,.0f %s", altitudeValue(altM, unit), altitudeUnit(unit))

    fun formatVertical(vertM: Float, unit: UnitSystem): String =
        String.format(Locale.US, "%,.0f %s", altitudeValue(vertM, unit), altitudeUnit(unit))

    fun formatDistance(distM: Float, unit: UnitSystem): String =
        if (unit == UnitSystem.METRIC) {
            if (distM >= 1000f) String.format(Locale.US, "%.2f km", distM / 1000f)
            else String.format(Locale.US, "%.0f m", distM)
        } else {
            String.format(Locale.US, "%.2f mi", distM * M_TO_MI)
        }

    fun formatDuration(totalSeconds: Long): String {
        val h = totalSeconds / 3600L
        val m = (totalSeconds % 3600L) / 60L
        val s = totalSeconds % 60L
        return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatDate(timestampMs: Long): String {
        val locale = Locale.getDefault()
        val pattern = if (locale.language == "de") "EEE, d. MMM yyyy" else "EEE, MMM d, yyyy"
        return SimpleDateFormat(pattern, locale).format(Date(timestampMs))
    }

    fun formatForecastDate(isoDate: String): String {
        val parsed = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(isoDate)
        }.getOrNull() ?: return isoDate.takeLast(5)
        val locale = Locale.getDefault()
        val pattern = if (locale.language == "de") "dd.MM." else "MM/dd"
        return SimpleDateFormat(pattern, locale).format(parsed)
    }

    fun formatTime(timestampMs: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMs))

    fun isSameLocalDay(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val a = java.util.Calendar.getInstance().apply { timeInMillis = timestampMs }
        val b = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
            a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    }

    fun formatSeasonLabel(timestampMs: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = timestampMs }
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) // 0-indexed
        return if (month >= 8) "$year–${(year + 1) % 100}" else "${year - 1}–${year % 100}"
    }
}
