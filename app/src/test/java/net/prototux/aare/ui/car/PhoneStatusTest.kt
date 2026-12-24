package net.prototux.aare.ui.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneStatusTest {
    @Test
    fun batteryPercentAlwaysIncludesPercentSignAndClamps() {
        assertEquals("0%", formatBatteryPercent(-5))
        assertEquals("0%", formatBatteryPercent(0))
        assertEquals("42%", formatBatteryPercent(42))
        assertEquals("100%", formatBatteryPercent(100))
        assertEquals("100%", formatBatteryPercent(120))
    }

    @Test
    fun batteryTonePrioritizesChargingThenPowerSaveThenLow() {
        // Charging wins over both Battery Saver and low battery.
        assertEquals(BatteryTone.CHARGING, batteryToneOf(percent = 5, charging = true, powerSave = true))
        assertEquals(BatteryTone.CHARGING, batteryToneOf(percent = 80, charging = true, powerSave = false))
        // Battery Saver wins over low/normal when unplugged.
        assertEquals(BatteryTone.POWER_SAVE, batteryToneOf(percent = 10, charging = false, powerSave = true))
        assertEquals(BatteryTone.POWER_SAVE, batteryToneOf(percent = 60, charging = false, powerSave = true))
        // Low threshold at <= 15%.
        assertEquals(BatteryTone.LOW, batteryToneOf(percent = 15, charging = false, powerSave = false))
        assertEquals(BatteryTone.NORMAL, batteryToneOf(percent = 16, charging = false, powerSave = false))
    }

    @Test
    fun signalLevelNormalizesToZeroThroughFourOrNull() {
        assertNull(normalizeSignalLevel(null))
        assertEquals(0, normalizeSignalLevel(-1))
        assertEquals(0, normalizeSignalLevel(0))
        assertEquals(3, normalizeSignalLevel(3))
        assertEquals(4, normalizeSignalLevel(4))
        assertEquals(4, normalizeSignalLevel(5))
    }

    @Test
    fun dualSimDefaultsAreBackwardsCompatible() {
        val single = PhoneStatusInfo(signal = 3, wifi = false, battery = 75, charging = true)
        assertEquals(false, single.dualSim)
        assertNull(single.secondarySignal)
        assertEquals(false, single.powerSave)

        val dual = PhoneStatusInfo(
            signal = 4,
            secondarySignal = 2,
            dualSim = true,
            wifi = true,
            battery = 88,
            charging = false,
            powerSave = true,
        )
        assertEquals(true, dual.dualSim)
        assertEquals(4, dual.signal)
        assertEquals(2, dual.secondarySignal)
        assertEquals(true, dual.powerSave)
    }
}
