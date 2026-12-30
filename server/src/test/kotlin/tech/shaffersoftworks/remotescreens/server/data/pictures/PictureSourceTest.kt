package tech.shaffersoftworks.remotescreens.server.data.pictures

import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class PictureSourceTest {
    @Test
    fun everyKindReadsBackToTheSameStringAndSource() {
        val sources = listOf(
            "attr:person.anna:entity_picture" to PictureSource.Attribute.entityPicture("person.anna"),
            "attr:media_player.den:media_image:large" to
                PictureSource.Attribute(entityId = "media_player.den", attribute = "media_image:large"),
            "map:dark:person.anna,person.ben" to PictureSource.Map("dark", listOf("person.anna", "person.ben")),
            "map:light:person.anna" to PictureSource.Map("light", listOf("person.anna")),
            "qr:WIFI:S:home;;" to PictureSource.Qr("WIFI:S:home;;"),
            "qr:@sensor.guest_wifi" to PictureSource.Qr("@sensor.guest_wifi"),
            "file:screen-1/home-1700000000000" to PictureSource.File("screen-1", "home", "1700000000000"),
            "file:s/living-room-42" to PictureSource.File("s", "living-room", "42"),
            "/api/camera_proxy/camera.front_door" to PictureSource.Camera("camera.front_door"),
            "/api/media_player_proxy/media_player.den?token=x" to
                PictureSource.HomeAssistantPath("/api/media_player_proxy/media_player.den?token=x"),
            "/local/art.png" to PictureSource.HomeAssistantPath("/local/art.png"),
            "https://example.com/a.jpg" to PictureSource.Url("https://example.com/a.jpg"),
            "http://192.168.1.2/a.jpg" to PictureSource.Url("http://192.168.1.2/a.jpg"),
        )

        for ((text, source) in sources) {
            assertEquals(text, source.key())
            assertEquals(text, source.toString())
            assertEquals(source, PictureSource.parse(text), text)
            assertEquals(text, PictureSource.parse(text)?.key())
        }
    }

    @Test
    fun aMapWithNoPeopleKeepsItsString() {
        assertEquals("map:dark:", PictureSource.Map("dark", emptyList()).key())
        assertEquals("map:dark:", PictureSource.parse("map:dark:")?.key())
    }

    @Test
    fun aQrOfAnEntityNamesIt() {
        assertEquals("sensor.guest_wifi", PictureSource.Qr("@sensor.guest_wifi").entityId)
        assertNull(PictureSource.Qr("hello").entityId)
    }

    @Test
    fun aPrefixedSourceWithMissingPartsIsIgnored() {
        assertNull(PictureSource.parse("attr:person.anna"))
        assertNull(PictureSource.parse("attr:"))
        assertNull(PictureSource.parse("map:dark"))
        assertNull(PictureSource.parse("file:../secret"))
        assertNull(PictureSource.parse("file:s/home"))
        assertNull(PictureSource.parse("file:s/home-1.jpg"))
    }

    @Test
    fun anUnknownPrefixIsAHomeAssistantPath() {
        assertIs<PictureSource.HomeAssistantPath>(PictureSource.parse("img:thing"))
        assertIs<PictureSource.HomeAssistantPath>(PictureSource.parse("media-source://x"))
        assertIs<PictureSource.HomeAssistantPath>(PictureSource.parse(""))
    }

    @Test
    fun aPictureSlotPrintsItsSourceAsBefore() {
        val slot = PictureSlot("cam", PictureSource.Camera("camera.x"), widthPx = 1, heightPx = 2, refreshSeconds = 0)

        assertEquals(
            "PictureSlot(name=cam, source=/api/camera_proxy/camera.x, widthPx=1, heightPx=2, " +
                "refreshSeconds=0, crop=true, round=false, refreshPage=null)",
            slot.toString(),
        )
    }
}
