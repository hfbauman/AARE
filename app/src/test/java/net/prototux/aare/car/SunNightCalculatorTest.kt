package net.prototux.aare.car

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Sunrise/sunset night-mode decisions from latitude, longitude and UTC time. */
class SunNightCalculatorTest {
    private fun utc(iso: String): Long = Instant.parse(iso).toEpochMilli()

    @Test
    fun newYorkEquinoxDayAndNight() {
        // New York City (40.7128° N, 74.0060° W) on March 20, 2026:
        // Sunrise ~10:59 UTC (06:59 EDT), Sunset ~23:08 UTC (19:08 EDT).
        val lat = 40.7128
        val lon = -74.0060
        assertTrue(SunNightCalculator.isNight(lat, lon, utc("2026-03-20T05:00:00Z")))
        assertTrue(SunNightCalculator.isNight(lat, lon, utc("2026-03-20T10:30:00Z")))
        assertFalse(SunNightCalculator.isNight(lat, lon, utc("2026-03-20T11:30:00Z")))
        assertFalse(SunNightCalculator.isNight(lat, lon, utc("2026-03-20T17:00:00Z")))
        assertFalse(SunNightCalculator.isNight(lat, lon, utc("2026-03-20T22:45:00Z")))
        assertTrue(SunNightCalculator.isNight(lat, lon, utc("2026-03-20T23:30:00Z")))
    }

    @Test
    fun sydneySouthernHemisphereSummer() {
        // Sydney (-33.8688° S, 151.2093° E) on Dec 21, 2026 (UTC+11):
        // Solar noon ~01:55 UTC, midnight ~13:55 UTC.
        val lat = -33.8688
        val lon = 151.2093
        assertFalse(SunNightCalculator.isNight(lat, lon, utc("2026-12-21T02:00:00Z")))
        assertTrue(SunNightCalculator.isNight(lat, lon, utc("2026-12-21T14:00:00Z")))
    }

    @Test
    fun polarSummerIsAlwaysDay() {
        // Tromsø, Norway (69.6492° N, 18.9553° E) on June 21, 2026 (midnight sun).
        val lat = 69.6492
        val lon = 18.9553
        assertFalse(SunNightCalculator.isNight(lat, lon, utc("2026-06-21T00:00:00Z")))
        assertFalse(SunNightCalculator.isNight(lat, lon, utc("2026-06-21T12:00:00Z")))
    }

    @Test
    fun polarWinterIsAlwaysNight() {
        // Tromsø, Norway (69.6492° N, 18.9553° E) on Dec 21, 2026 (polar night).
        val lat = 69.6492
        val lon = 18.9553
        assertTrue(SunNightCalculator.isNight(lat, lon, utc("2026-12-21T00:00:00Z")))
        assertTrue(SunNightCalculator.isNight(lat, lon, utc("2026-12-21T11:00:00Z")))
    }
}
