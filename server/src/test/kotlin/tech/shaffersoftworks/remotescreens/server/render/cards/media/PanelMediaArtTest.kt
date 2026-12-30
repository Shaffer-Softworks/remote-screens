package tech.shaffersoftworks.remotescreens.server.render.cards.media

import io.ktor.client.HttpClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureRepository
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.RenderFixture
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.server.render.cards.PanelCardRenderer
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Album art on the media card of an ESP32 panel. */
class PanelMediaArtTest : RenderFixture() {
    /** Small on the small panels, and never more than a few hundred kilobytes in the add-on. */
    @Test
    fun theArtFitsEachPanel() {
        val sizes = PANELS.associate { "${it.widthDp}x${it.heightDp}" to art(card(it)).single().widthPx }

        assertEquals(
            mapOf(
                "320x240" to 64,
                "240x320" to 112,
                "480x320" to 76,
                "320x480" to 231,
                "800x480" to 212,
                "480x800" to 239,
                "1024x600" to 240,
                "720x720" to 240,
            ),
            sizes,
        )
    }

    @Test
    fun onlyAPanelThatDrawsPicturesGetsArt() {
        val card = card(PANELS.first(), capabilities = PANEL.copy(panelPictures = false))

        assertEquals(emptyList(), art(card))
    }

    /** While nothing plays there is no empty frame, and the card is built again once there is art. */
    @Test
    fun withoutArtTheCardLeavesItOut() {
        val withArt = ha.states.value

        val bare = withArt.mapValues { [entityId, entityState] ->
            if (entityId == PLAYER) entityState.copy(attributes = entityState.withoutPicture()) else entityState
        }

        val card = card(PANELS.first(), states = bare)

        assertEquals(emptyList(), art(card))
        assertFalse(card.drawnContentChanged(bare))
        assertTrue(card.drawnContentChanged(withArt))
    }

    /** What the firmware's tests show: the card, and its art as the session sends it. */
    @Test
    fun theArtOfTheFirmwareTestsFillsItsRoom() {
        val card = card(PANELS.first())
        val slot = art(card).single()

        val art = HttpClient().use { client ->
            runBlocking { PictureRepository(ha, client).load(slot, ha.states.value) }
        } ?: error("the demo home has art")

        if (System.getenv("WRITE_PANEL_RC") == "1") {
            File("$FIRMWARE_TEST_DATA/media.rc").writeBytes(card.bytes)
            File("$FIRMWARE_TEST_DATA/art.jpg").writeBytes(art)
        }

        assertEquals(slot.widthPx, ImageIO.read(ByteArrayInputStream(art)).width)
        assertTrue(slot.name in card.bytes.toString(Charsets.ISO_8859_1))
    }

    private fun EntityState.withoutPicture() = JsonObject(attributes - "entity_picture")

    private fun art(card: RenderedDoc): List<PictureSlot> = card.docContext.pictures

    private fun card(
        device: Device,
        capabilities: PlayerCapabilities = PANEL,
        states: Map<String, EntityState> = ha.states.value,
    ): RenderedDoc = PanelCardRenderer.render(
        entityId = PLAYER,
        kind = null,
        device = device,
        input = RenderInput(
            states = states,
            i18n = i18n,
            homeAssistantConfig = ha.config.value,
            data = RenderData(),
            palette = Themes.RPI,
            capabilities = capabilities,
        ),
    )

    private companion object {
        const val FIRMWARE_TEST_DATA = "../firmware/esp32/testdata"
        const val PLAYER = "media_player.living_room"
        val PANEL = PlayerCapabilities(panel = true, panelScroll = true, panelCards = true, panelPictures = true)

        val PANELS = listOf(
            320 to 240,
            240 to 320,
            480 to 320,
            320 to 480,
            800 to 480,
            480 to 800,
            1024 to 600,
            720 to 720,
        ).map { [width, height] -> Device(widthDp = width, heightDp = height, density = 1f) }
    }
}
