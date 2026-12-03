package tech.shaffersoftworks.remotescreens.server.feature.vacuum

import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUiRegistry
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.di.ServerFeatures
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.player.action.TapMemory
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** A room the vacuum no longer lists cannot be chosen, and leaves the selection on the next toggle. */
class VacuumStaleRoomTest {
    private val ha = DemoHome()
    private val renderData = RenderDataRepository(ha)
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val router = ActionRouter(
        homeAssistant = ha,
        i18n = { i18n },
        renderData = renderData,
        features = ServerFeatures.actions(homeAssistant = ha, renderData = renderData, i18n = { i18n }),
    )
    private val screen = DemoLayout.screen().let { it.copy(pages = it.pages + DemoLayout.vacuumPage()) }

    private val tablet = PanelUiRegistry()
    private val panels get() = tablet.forTablet(deviceId = "tablet", screenId = screen.id)

    /** A fresh tap memory for the same tablet: codes and confirms start empty, page choices carry on. */
    private fun newMemory() = TapMemory(
        panelsFor = { screenId -> tablet.forTablet(deviceId = "tablet", screenId = screenId) },
    )

    private fun tap(meta: String) = runBlocking {
        router.dispatch(checkNotNull(ActionRef.decode(meta)), screen, newMemory(), 0)
    }

    @Test
    fun aVacuumRoomThatIsGoneIsDroppedFromTheSelection() {
        val store = panels.vacuum
        store.toggleRoom("va1", "99", roomIds = setOf("99"))
        assertEquals(setOf("99"), store.state("va1").selectedRooms, "room 99 was chosen while the vacuum had it")

        assertEquals(TapOutcome.Rebuild, tap("va1|vacuum_rooms_toggle|16"))
        assertEquals(setOf("16"), store.state("va1").selectedRooms, "99 is no longer one of the robot's rooms")
        assertEquals(TapOutcome.Ignored, tap("va1|vacuum_rooms_toggle|99"), "an id that is not a room")
        assertEquals(setOf("16"), store.state("va1").selectedRooms)
    }
}
