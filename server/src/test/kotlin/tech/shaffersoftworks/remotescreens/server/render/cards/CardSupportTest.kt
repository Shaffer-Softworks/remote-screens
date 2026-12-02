package tech.shaffersoftworks.remotescreens.server.render.cards

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.render.HaRenderFlags
import tech.shaffersoftworks.remotescreens.server.render.RenderFixture
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.camera.cameraRefreshSeconds
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileChrome
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CardSupportTest : RenderFixture() {
    @Test
    fun aLockCardOffersOpenOnlyWhenTheLockCanOpen() {
        ha.set(
            entityId = "lock.front_door",
            state = "locked",
            attrs = mapOf("supported_features" to JsonPrimitive(HaRenderFlags.LOCK_OPEN_FLAG)),
        )

        assertContains(lockCardText(), "e:lock.front_door|open|")

        ha.set(entityId = "lock.front_door", state = "locked", attrs = mapOf("supported_features" to JsonPrimitive(0)))

        assertFalse("e:lock.front_door|open|" in lockCardText())
    }

    @Test
    fun theLivePictureOptionSetsHowOftenACameraTileReloads() {
        assertEquals(TileChrome.CAMERA_LIVE_MIN_S, cameraRefreshSeconds("true"), "the editor's ticked checkbox")
        assertEquals(TileChrome.CAMERA_STILL_REFRESH_S, cameraRefreshSeconds("false"))
        assertEquals(TileChrome.CAMERA_STILL_REFRESH_S, cameraRefreshSeconds(null))
        assertEquals(12, cameraRefreshSeconds("12"), "a hand-written number of seconds")
        assertEquals(TileChrome.CAMERA_LIVE_MIN_S, cameraRefreshSeconds("2"))
        assertEquals(TileChrome.CAMERA_LIVE_MAX_S, cameraRefreshSeconds("99"))
    }

    @Test
    fun aCameraTileWithoutALiveOptionReloadsItsStillPicture() {
        val screen = DemoLayout.screen()
        val tile = screen.pages.flatMap { it.tiles }.first { it.entityId == "camera.front_door" }

        assertTrue("live" !in tile.options, "the demo camera tile sets no live option")

        val doc = ScreenRenderer.render(screen, tablet, input())
        val slot = doc.docContext.pictures.first { it.name == "cam.camera.front_door.${tile.id}" }

        assertEquals(TileChrome.CAMERA_STILL_REFRESH_S, slot.refreshSeconds)
    }

    private fun lockCardText(): String {
        val doc = CardRenderer.render("lock.front_door", null, tablet, input())

        return String(doc.bytes, Charsets.ISO_8859_1)
    }
}
