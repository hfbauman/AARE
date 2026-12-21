package net.prototux.aare.host.templates

import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Header
import org.junit.Assert.assertEquals
import org.junit.Test

class HeaderSpecTest {
    private val settings = Action.Builder().setTitle("Settings").setOnClickListener { }.build()
    private val refresh = Action.Builder().setTitle("Refresh").setOnClickListener { }.build()

    @Test fun prefersHeaderEndActionsOverDeprecatedActionStrip() {
        val header = Header.Builder().setTitle("FOBO").addEndHeaderAction(settings).build()
        val strip = ActionStrip.Builder().addAction(settings).build()
        val spec = headerSpec(header, strip = strip)
        assertEquals(listOf(settings), spec.end)
    }

    @Test fun fallsBackToActionStripWhenHeaderHasNoEndActions() {
        val header = Header.Builder().setTitle("Home").build()
        val strip = ActionStrip.Builder().addAction(refresh).build()
        assertEquals(listOf(refresh), headerSpec(header, strip = strip).end)
        assertEquals(listOf(refresh), headerSpec(null, strip = strip).end)
    }
}
