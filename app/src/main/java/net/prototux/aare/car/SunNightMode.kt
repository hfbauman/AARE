package net.prototux.aare.car

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure NOAA solar elevation calculation for sunrise/sunset night mode, independent of Android APIs
 * so it can be unit tested directly.
 *
 * Computes the sun's apparent elevation angle for a given latitude, longitude, and UTC epoch
 * timestamp. Official sunrise/sunset occurs at -0.833° (accounting for atmospheric refraction and
 * the solar disc radius). Evaluating elevation directly avoids NaN edge cases in polar day/night
 * where sunrise/sunset equations have no solution.
 */
object SunNightCalculator {
    /** Official sunrise/sunset elevation threshold in degrees (refraction + solar radius). */
    const val SUNSET_ELEVATION_DEG = -0.833

    /**
     * Returns true when the sun is below the horizon ([SUNSET_ELEVATION_DEG]) at [latDeg],
     * [lonDeg] (east positive) at UTC timestamp [epochMs].
     */
    fun isNight(latDeg: Double, lonDeg: Double, epochMs: Long): Boolean =
        solarElevationDegrees(latDeg, lonDeg, epochMs) < SUNSET_ELEVATION_DEG

    /**
     * Solar elevation angle in degrees above the horizon (positive = daytime, negative = below
     * horizon) using the NOAA solar position equations.
     */
    fun solarElevationDegrees(latDeg: Double, lonDeg: Double, epochMs: Long): Double {
        // Julian Day from Unix epoch (1970-01-01T00:00:00Z = JD 2440587.5).
        val jd = epochMs / 86_400_000.0 + 2_440_587.5
        val jc = (jd - 2_451_545.0) / 36_525.0

        val geomMeanLongSunDeg = (280.46646 + jc * (36_000.76983 + jc * 0.0003032)).mod(360.0)
        val geomMeanAnomSunDeg = 357.52911 + jc * (35_999.05029 - 0.0001537 * jc)
        val eccentEarthOrbit = 0.016708634 - jc * (0.000042037 + 0.0000001267 * jc)

        val anomRad = Math.toRadians(geomMeanAnomSunDeg)
        val sunEqOfCtr =
            sin(anomRad) * (1.914602 - jc * (0.004817 + 0.000014 * jc)) +
                sin(2.0 * anomRad) * (0.019993 - 0.000101 * jc) +
                sin(3.0 * anomRad) * 0.000289

        val sunTrueLongDeg = geomMeanLongSunDeg + sunEqOfCtr
        val omegaRad = Math.toRadians(125.04 - 1934.136 * jc)
        val sunAppLongDeg = sunTrueLongDeg - 0.00569 - 0.00478 * sin(omegaRad)

        val meanObliqEclipticDeg =
            23.0 + (26.0 + (21.448 - jc * (46.815 + jc * (0.00059 - jc * 0.001813))) / 60.0) / 60.0
        val obliqCorrDeg = meanObliqEclipticDeg + 0.00256 * cos(omegaRad)

        val obliqCorrRad = Math.toRadians(obliqCorrDeg)
        val sunAppLongRad = Math.toRadians(sunAppLongDeg)
        val sunDeclinRad = asin(sin(obliqCorrRad) * sin(sunAppLongRad))

        val y = tan(obliqCorrRad / 2.0).let { it * it }
        val geomMeanLongRad = Math.toRadians(geomMeanLongSunDeg)
        val eqOfTimeMin = 4.0 * Math.toDegrees(
            y * sin(2.0 * geomMeanLongRad) -
                2.0 * eccentEarthOrbit * sin(anomRad) +
                4.0 * eccentEarthOrbit * y * sin(anomRad) * cos(2.0 * geomMeanLongRad) -
                0.5 * y * y * sin(4.0 * geomMeanLongRad) -
                1.25 * eccentEarthOrbit * eccentEarthOrbit * sin(2.0 * anomRad),
        )

        // Minutes past UTC midnight for epochMs.
        val utcMinutes = (epochMs.mod(86_400_000L)) / 60_000.0
        val trueSolarTimeMin = (utcMinutes + eqOfTimeMin + 4.0 * lonDeg).mod(1440.0)
        val hourAngleDeg = if (trueSolarTimeMin / 4.0 < 0.0) trueSolarTimeMin / 4.0 + 180.0 else trueSolarTimeMin / 4.0 - 180.0

        val latRad = Math.toRadians(latDeg)
        val haRad = Math.toRadians(hourAngleDeg)
        val sinElev = (sin(latRad) * sin(sunDeclinRad) + cos(latRad) * cos(sunDeclinRad) * cos(haRad))
            .coerceIn(-1.0, 1.0)
        return Math.toDegrees(asin(sinElev))
    }
}

/**
 * Periodically evaluates [SunNightCalculator] using the phone's last known location and system
 * clock when [net.prototux.aare.Settings.nightSource] is [net.prototux.aare.Settings.NIGHT_SOURCE_SUN].
 *
 * Useful for motorcycle or aftermarket head units whose clock/light sensor is unreliable and where
 * the phone stays in a pocket or tank bag (so the phone's ambient light sensor always reads dark).
 * Callbacks run on the main thread, and nothing is delivered after [stop].
 */
class SunNightFeed(
    private val context: Context,
    private val onNightChanged: (Boolean) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var released = false
    private var started = false
    private var lastReported: Boolean? = null

    private val tick = object : Runnable {
        override fun run() {
            if (released) return
            evaluate()
            main.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun start() {
        if (started || released) return
        started = true
        evaluate()
        main.postDelayed(tick, POLL_INTERVAL_MS)
    }

    private fun evaluate() {
        val loc = bestPhoneLocation() ?: return
        val night = SunNightCalculator.isNight(loc.latitude, loc.longitude, System.currentTimeMillis())
        if (night != lastReported) {
            lastReported = night
            onNightChanged(night)
        }
    }

    @SuppressLint("MissingPermission")
    private fun bestPhoneLocation(): Location? {
        val hasFine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    fun stop() {
        released = true
        main.removeCallbacks(tick)
    }

    companion object {
        private const val POLL_INTERVAL_MS = 60_000L
    }
}
