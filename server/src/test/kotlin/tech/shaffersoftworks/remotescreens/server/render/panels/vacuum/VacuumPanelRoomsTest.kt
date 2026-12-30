package tech.shaffersoftworks.remotescreens.server.render.panels.vacuum

import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUi
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.RenderFixture
import tech.shaffersoftworks.remotescreens.server.render.cards.PanelCardRenderer
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/** On an ESP32 panel the rooms take the place of the vacuum's controls, as there is no room for a dialog over them. */
class VacuumPanelRoomsTest : RenderFixture() {
    private val panels = PanelUi()

    @Test
    fun theCardHasARoomsKeyAndNoRooms() {
        val text = cardText()

        assertContains(text, "$TILE|vacuum_rooms|")
        assertContains(text, "_|close")
        assertFalse("vacuum_rooms_toggle" in text)
    }

    @Test
    fun theOpenRoomsTakeTheWholeCard() {
        panels.vacuum.openRooms(TILE)
        panels.vacuum.toggleRoom(TILE, "17", roomIds = setOf("17"))

        val text = cardText()

        for (id in 16..21) assertContains(text, "$TILE|vacuum_rooms_toggle|$id")

        assertContains(text, "Clean 1 room")
        assertContains(text, "$TILE|vacuum_rooms_clean|")
        assertContains(text, "$TILE|vacuum_rooms_dismiss|")
        assertFalse("$TILE|start" in text, "the controls are away while the rooms are open")
        assertFalse("_|close" in text, "the arrow goes back to the vacuum, not to the page")
    }

    @Test
    fun aVacuumWithoutRoomsShowsItsControls() {
        ha.set("vacuum.robot", "docked", emptyMap())
        panels.vacuum.openRooms(TILE)
        val withoutRooms = cardText(hasRooms = false)

        assertFalse("vacuum_rooms" in withoutRooms)
        assertContains(withoutRooms, "$TILE|start")
    }

    private fun cardText(hasRooms: Boolean = true): String {
        val data = runBlocking { RenderDataRepository(ha).loadForCard("vacuum.robot", null, panels) }

        val doc = PanelCardRenderer.render(
            entityId = "vacuum.robot",
            kind = null,
            device = Device(widthDp = 240, heightDp = 320, density = 1f),
            input = input(if (hasRooms) data else data.copy(vacuumRooms = emptyMap())),
        )

        return doc.bytes.toString(Charsets.ISO_8859_1)
    }

    private companion object {
        const val TILE = "e:vacuum.robot"
    }
}
