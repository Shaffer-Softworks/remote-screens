package tech.shaffersoftworks.remotescreens.player.data.device.intercom

import org.junit.Assert.assertEquals
import org.junit.Test

class IntercomAddressTest {
    @Test
    fun signalingUsesTheDefaultPortUnlessTheAddonMovesIt() {
        assertEquals("ws://10.11.0.17:8766/webrtc", intercomSignalingUrl("10.11.0.17:8100"))

        assertEquals(
            "ws://10.11.0.17:8866/webrtc",
            intercomSignalingUrl(playerServer = "10.11.0.17:8200", port = 8866),
        )
    }
}
