package net.prototux.aare.ui.car

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class SideRailFitTest {
    @Test
    fun tallRailShowsEverythingAndARecentApp() {
        assertEquals(SideRailFit(recentSlots = 1, status = true, settings = true, phone = true, phoneStatus = true), sideRailFit(768.dp))
    }

    @Test
    fun mediumRailKeepsEverythingButTheRecentApp() {
        assertEquals(SideRailFit(recentSlots = 0, status = true, settings = true, phone = true, phoneStatus = true), sideRailFit(700.dp))
    }

    /** 1280x720 at 213 dpi: about 540 dp tall, 508 inside the padding (issue #68's size class). */
    @Test
    fun shortRailDropsWeatherThenSettingsWhileKeepingPhoneStatus() {
        assertEquals(SideRailFit(recentSlots = 0, status = false, settings = true, phone = true, phoneStatus = true), sideRailFit(600.dp))
        assertEquals(SideRailFit(recentSlots = 0, status = false, settings = false, phone = true, phoneStatus = true), sideRailFit(508.dp))
        assertEquals(SideRailFit(recentSlots = 0, status = false, settings = false, phone = false, phoneStatus = false), sideRailFit(300.dp))
    }

    /** #269: an 800x480 unit leaves 448 dp; Phone goes, while battery percentage and cell signal still fit. */
    @Test
    fun phoneLeavesOnA480dpScreenButPhoneStatusStays() {
        assertEquals(SideRailFit(recentSlots = 0, status = false, settings = false, phone = false, phoneStatus = true), sideRailFit(448.dp))
        assertEquals(true, sideRailFit(476.dp).phone)
        assertEquals(false, sideRailFit(419.dp).phoneStatus)
    }
}
