package tech.shaffersoftworks.remotescreens.player.data.security

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.shaffersoftworks.remotescreens.player.data.device.intercom.intercomSignalingUrl
import tech.shaffersoftworks.remotescreens.player.data.preferences.PinnedAddOn

class AddOnUrlsTest {
    private val pinned = PinnedAddOn(publicKeyPin = "pin", port = 8101, intercomPort = 8767)

    @Test
    fun withoutAPinTheAddOnIsReachedAsBefore() {
        assertEquals("ws://10.0.0.5:8100/player", addOnUrl("10.0.0.5:8100", null, "/player", isWebSocket = true))
        assertEquals("http://10.0.0.5:8100/x", addOnUrl("10.0.0.5:8100", null, "/x", isWebSocket = false))
        assertEquals("ws://10.0.0.5:8766/webrtc", intercomSignalingUrl("10.0.0.5:8100"))
    }

    @Test
    fun withAPinEveryLinkMovesToTheTlsPorts() {
        assertEquals("wss://10.0.0.5:8101/player", addOnUrl("10.0.0.5:8100", pinned, "/player", isWebSocket = true))
        assertEquals("https://ha.local:8101/x", addOnUrl("ha.local:8100", pinned, "/x", isWebSocket = false))
        assertEquals("wss://10.0.0.5:8767/webrtc", intercomSignalingUrl("10.0.0.5:8100", pinned = pinned))
        assertEquals("wss://[fe80::1]:8101/player", addOnUrl("[fe80::1]:8100", pinned, "/player", isWebSocket = true))
    }
}
