package tech.shaffersoftworks.remotescreens.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationShadeProtocolTest {
    @Test
    fun theTabRoundTrips() {
        val tab = ServerMessage.NotificationTab(visible = true, unread = 4, needsYou = true)

        assertEquals(tab, Protocol.decodeServer(Protocol.encode(tab)))
    }

    @Test
    fun theTabOnTheWireUsesItsOwnType() {
        val text = Protocol.encode(ServerMessage.NotificationTab(visible = false))

        assertEquals("""{"type":"notification_tab","visible":false}""", text)
    }

    @Test
    fun theShadeRequestRoundTrips() {
        assertEquals(
            PlayerMessage.NotificationShade,
            Protocol.decodePlayer(Protocol.encode(PlayerMessage.NotificationShade)),
        )
    }

    @Test
    fun shadeVerbsAreRoutedVerbs() {
        val ref = ActionRef(tile = "shade", verb = Verb.SHADE_BUTTON, arg = "abc:1")

        assertEquals(Verb.SHADE_BUTTON, ActionRef.decode(ref.encode())?.routedVerb)
        assertNull(Verb.fromWire("shade_unknown"))
    }
}
