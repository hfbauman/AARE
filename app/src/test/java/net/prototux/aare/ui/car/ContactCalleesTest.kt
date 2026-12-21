package net.prototux.aare.ui.car

import net.prototux.aare.car.VoipApp
import net.prototux.aare.car.VoipCalls
import net.prototux.aare.car.VoipTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactCalleesTest {
    private val phone = "vnd.android.cursor.item/phone_v2"
    private val whatsAppCall = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
    private val whatsApp = VoipApp("com.whatsapp", "WhatsApp", null)
    private val apps = mapOf("com.whatsapp" to whatsApp)

    private val rows = listOf(
        ContactRow("Alice", phone, dataId = 1, rawContactId = 10, data1 = "06 12 34 56 78", typeLabel = "Mobile"),
        // the calling app's own copy of Alice: its phone number and its call row
        ContactRow("Alice", phone, dataId = 2, rawContactId = 20, data1 = "+33 6 12 34 56 78", typeLabel = "Mobile"),
        ContactRow("Alice", whatsAppCall, dataId = 3, rawContactId = 20, data1 = "33612345678@s.whatsapp.net"),
        ContactRow("Bob", phone, dataId = 4, rawContactId = 30, data1 = "0700000000", typeLabel = "Home"),
    )

    @Test
    fun phoneNumbersAsBefore() {
        val list = contactCallees(rows, emptyMap())
        assertEquals(listOf("Mobile · 06 12 34 56 78", "Mobile · +33 6 12 34 56 78", "Home · 0700000000"), list.map { it.detail })
        assertNull(list.firstNotNullOfOrNull { it.voip })
    }

    @Test
    fun aCallThroughTheAppShowsTheNumberOfItsCopyOfTheContact() {
        val voip = contactCallees(rows, apps).single { it.voip != null }
        assertEquals("Alice", voip.name)
        assertEquals("WhatsApp · +33 6 12 34 56 78", voip.detail)
        assertEquals(VoipTarget(3, whatsAppCall, whatsApp), voip.voip)
    }

    @Test
    fun withoutAPhoneRowTheAppsIdBeforeTheAt() {
        val alone = listOf(ContactRow("Carol", whatsAppCall, dataId = 5, rawContactId = 40, data1 = "447700900000@s.whatsapp.net"))
        assertEquals("WhatsApp · 447700900000", contactCallees(alone, apps).single().detail)
    }

    @Test
    fun appsThatCantTakeCallsAreLeftOut() {
        val other = rows + ContactRow("Dan", "vnd.android.cursor.item/vnd.example.call", dataId = 6, rawContactId = 50, data1 = "dan")
        assertEquals(3, contactCallees(other, emptyMap()).size)
        assertEquals(4, contactCallees(other, apps).size)
    }

    @Test
    fun duplicatesGoAndTheListStops() {
        val twice = rows + rows
        assertEquals(4, contactCallees(twice, apps).size)
        assertEquals(2, contactCallees(rows, apps, limit = 2).size)
    }

    @Test
    fun onlyListedAppsWithAPhoneAccount() {
        assertEquals(setOf("com.whatsapp"), VoipCalls.callingApps(listOf("com.whatsapp", "com.example.voip")))
        assertEquals(emptySet<String>(), VoipCalls.callingApps(listOf("com.example.voip")))
        assertEquals(setOf("com.whatsapp", "com.whatsapp.w4b"), VoipCalls.callingApps(listOf("com.whatsapp", "com.whatsapp.w4b")))
    }

    @Test
    fun aCallIsntReportedPlacedWhenAndroidWouldBlockItsScreen() {
        // Locked: never, whatever else holds.
        assertTrue(VoipCalls.startBlocked(sdk = 34, locked = true, activityVisible = true, canDrawOverlays = true))
        // From the background on Android 10+: blocked unless AARE is in front or may draw over apps.
        assertTrue(VoipCalls.startBlocked(sdk = 34, locked = false, activityVisible = false, canDrawOverlays = false))
        assertFalse(VoipCalls.startBlocked(sdk = 34, locked = false, activityVisible = true, canDrawOverlays = false))
        assertFalse(VoipCalls.startBlocked(sdk = 34, locked = false, activityVisible = false, canDrawOverlays = true))
        // Before Android 10 there was no such limit.
        assertFalse(VoipCalls.startBlocked(sdk = 28, locked = false, activityVisible = false, canDrawOverlays = false))
    }

    @Test
    fun favouritesAppearFirstFollowedByAllOtherContacts() {
        val mixed = listOf(
            ContactRow("Alice", phone, dataId = 1, rawContactId = 10, data1 = "111", typeLabel = "Mobile", starred = false),
            ContactRow("Zoe", phone, dataId = 2, rawContactId = 20, data1 = "222", typeLabel = "Mobile", starred = true),
            ContactRow("Bob", phone, dataId = 3, rawContactId = 30, data1 = "333", typeLabel = "Mobile", starred = false),
            ContactRow("Ada", phone, dataId = 4, rawContactId = 40, data1 = "444", typeLabel = "Mobile", starred = true),
        )
        val list = contactCallees(mixed, emptyMap())
        assertEquals(listOf("Zoe", "Ada", "Alice", "Bob"), list.map { it.name })
        assertEquals(listOf(true, true, false, false), list.map { it.starred })
    }

    @Test
    fun contactIndexBucketsFavouritesLettersAccentsAndSymbols() {
        assertEquals(FAVORITES_INDEX_KEY, contactIndexKey(Callee("Zoe", "1", "", starred = true)))
        assertEquals("A", contactIndexKey(Callee("alice", "1", "")))
        assertEquals("E", contactIndexKey(Callee("Émile", "1", "")))
        assertEquals("#", contactIndexKey(Callee("123 Taxi", "1", "")))
        assertEquals("#", contactIndexKey(Callee("", "555", "")))
    }

    @Test
    fun buildContactIndexPlacesHeadersAndTracksJumpPositions() {
        val callees = listOf(
            Callee("Zoe", "1", "", starred = true),
            Callee("Alice", "2", ""),
            Callee("Aaron", "3", ""),
            Callee("Émile", "4", ""),
            Callee("911", "911", ""),
        )
        val index = buildContactIndex(callees)
        assertEquals(mapOf(FAVORITES_INDEX_KEY to 0, "A" to 2, "E" to 5, "#" to 7), index.keyPositions)
        assertEquals(ContactListItem.Header(FAVORITES_INDEX_KEY), index.items[0])
        assertEquals(ContactListItem.Entry(callees[0]), index.items[1])
        assertEquals(ContactListItem.Header("A"), index.items[2])
        assertEquals(ContactListItem.Header("E"), index.items[5])
        assertEquals(ContactListItem.Header("#"), index.items[7])
    }
}
