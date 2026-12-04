package tech.shaffersoftworks.remotescreens.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TabletMediaProtocolTest {
    @Test
    fun anAnnouncementGoesOutWithItsWireNames() {
        val announce = ServerMessage.Media(action = MediaAction.ANNOUNCE, url = "http://ha.local:8123/tts.mp3")
        val json = Protocol.encode(announce)

        assertTrue(json, json.contains("\"type\":\"media\""))
        assertTrue(json, json.contains("\"action\":\"announce\""))
        assertEquals(announce, Protocol.decodeServer(json))
    }

    @Test
    fun theSpeakerStatusReadsBack() {
        val json = """
            {"type": "media_status", "status": {"state": "paused", "title": "Radio", "announcing": true,
             "volume": 0.5, "muted": true}}
        """.trimIndent()

        val expected = TabletMedia(
            state = MediaState.PAUSED,
            title = "Radio",
            isAnnouncing = true,
            volume = 0.5f,
            isMuted = true,
        )

        assertEquals(PlayerMessage.MediaStatus(expected), Protocol.decodePlayer(json))
    }

    @Test
    fun aMediaMessageWithAnUnknownActionIsDropped() {
        assertEquals(null, Protocol.decodeServer("""{"type": "media", "action": "shuffle"}"""))
    }
}
