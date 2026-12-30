package com.snowline.skitracker

import com.snowline.engine.model.ActivityState
import com.snowline.skitracker.data.UnitSystem
import com.snowline.skitracker.sensors.AdaptivePowerPolicy
import com.snowline.skitracker.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class AppLogicTest {

    @Test
    fun adaptivePowerPolicyThrottlesInColdAndOffScreen() {
        val activeWarm = AdaptivePowerPolicy.resolve(
            state = ActivityState.SKIING,
            batteryTempC = 12f,
            batteryPercent = 80,
            coldEcoEnabled = true,
            screenVisible = true
        )
        assertEquals(1_000L, activeWarm.gnssIntervalMs)
        assertEquals(0, activeWarm.imuBatchLatencyUs)
        assertFalse(activeWarm.isColdWarning)

        val activeColdOffScreen = AdaptivePowerPolicy.resolve(
            state = ActivityState.SKIING,
            batteryTempC = 0.5f,
            batteryPercent = 45,
            coldEcoEnabled = true,
            screenVisible = false
        )
        assertEquals(2_000L, activeColdOffScreen.gnssIntervalMs)
        assertEquals(1_500_000, activeColdOffScreen.imuBatchLatencyUs)
        assertTrue(activeColdOffScreen.isColdWarning)

        val paused = AdaptivePowerPolicy.resolve(
            state = ActivityState.STATIONARY,
            batteryTempC = 10f,
            batteryPercent = 90,
            coldEcoEnabled = true,
            screenVisible = false
        )
        assertEquals(15_000L, paused.gnssIntervalMs)
    }

    @Test
    fun formattersConvertMetricAndImperialAccurately() {
        assertEquals("36.0", Formatters.formatSpeed(10f, UnitSystem.METRIC, 1))
        assertEquals("22.4", Formatters.formatSpeed(10f, UnitSystem.IMPERIAL, 1))
        assertEquals("1,000 m", Formatters.formatVertical(1000f, UnitSystem.METRIC))
        assertEquals("3,281 ft", Formatters.formatVertical(1000f, UnitSystem.IMPERIAL))
        assertEquals("2.50 km", Formatters.formatDistance(2500f, UnitSystem.METRIC))
        assertEquals("1:02:03", Formatters.formatDuration(3723L))
    }

    @Test
    fun formatDateAndForecastDateRespectGermanAndEnglishLocales() {
        val prevLocale = Locale.getDefault()
        val prevTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val dec25 = 1_451_001_600_000L // 2015-12-25T00:00:00Z

            Locale.setDefault(Locale.GERMAN)
            assertEquals("25.12.", Formatters.formatForecastDate("2015-12-25"))
            assertTrue(Formatters.formatDate(dec25).contains("25."))
            assertTrue(Formatters.formatDate(dec25).contains("2015"))

            Locale.setDefault(Locale.US)
            assertEquals("12/25", Formatters.formatForecastDate("2015-12-25"))
            assertTrue(Formatters.formatDate(dec25).contains("Dec 25, 2015"))
        } finally {
            Locale.setDefault(prevLocale)
            TimeZone.setDefault(prevTz)
        }
    }

    @Test
    fun isSameLocalDayDetectsMatchingAndDifferentCalendarDays() {
        val prevTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val morning = 1_766_908_800_000L // 2025-12-28T08:00:00Z
            val evening = morning + 10L * 3600L * 1000L // 2025-12-28T18:00:00Z
            val nextDay = morning + 24L * 3600L * 1000L // 2025-12-29T08:00:00Z
            assertTrue(Formatters.isSameLocalDay(morning, evening))
            assertFalse(Formatters.isSameLocalDay(morning, nextDay))
        } finally {
            TimeZone.setDefault(prevTz)
        }
    }
}
