package tech.shaffersoftworks.remotescreens.server.player.action

import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUiRegistry
import tech.shaffersoftworks.remotescreens.server.di.ServerFeatures
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A tile's own "ask to tap again first" setting, on its tap or its long press. */
class TileConfirmTest {
    private val ha = DemoHome()
    private val renderData = RenderDataRepository(ha)
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val router = ActionRouter(
        homeAssistant = ha,
        i18n = { i18n },
        renderData = renderData,
        features = ServerFeatures.actions(homeAssistant = ha, renderData = renderData, i18n = { i18n }),
    )
    private val screen = DemoLayout.screen()
    private val tablet = PanelUiRegistry()

    private fun newMemory() = TapMemory(
        panelsFor = { screenId -> tablet.forTablet(deviceId = "tablet", screenId = screenId) },
    )

    /** [screen] with tile [tileId]'s tap (or long press) set to ask for a second tap. */
    private fun screenConfirming(tileId: String, isHold: Boolean = false) = screen.copy(
        pages = screen.pages.map { page ->
            page.copy(
                tiles = page.tiles.map { tile ->
                    when {
                        tile.id != tileId -> tile
                        isHold -> tile.copy(hold = tile.hold.copy(confirm = true))
                        else -> tile.copy(tap = tile.tap.copy(confirm = true))
                    }
                },
            )
        },
    )

    private fun tapOn(confirming: Screen, meta: String, memory: TapMemory, now: Long) = runBlocking {
        router.dispatch(checkNotNull(ActionRef.decode(meta)), confirming, memory, now)
    }

    @Test
    fun aTileSetToConfirmAsksForASecondTap() {
        val confirming = screenConfirming("t2")
        val memory = newMemory()

        val prompt = tapOn(confirming = confirming, meta = "t2|toggle|", memory = memory, now = 1000)
        assertEquals(TapOutcome.Confirm("t.t2.confirm", "Tap again to confirm"), prompt)
        assertTrue(ha.calls.isEmpty())

        assertEquals(TapOutcome.Done, tapOn(confirming = confirming, meta = "t2|toggle|", memory = memory, now = 2000))
        assertEquals("on", ha.states.value["light.table_lamp"]?.state)
    }

    @Test
    fun aLockSetToConfirmStillAsksOnlyOnce() {
        val confirming = screenConfirming("t7")
        val memory = newMemory()

        assertIs<TapOutcome.Confirm>(tapOn(confirming = confirming, meta = "t7|toggle|", memory = memory, now = 1000))
        assertEquals(TapOutcome.Done, tapOn(confirming = confirming, meta = "t7|toggle|", memory = memory, now = 2000))
        assertEquals("unlock", ha.calls.last().second)
    }

    @Test
    fun aTileWithoutTheSettingRunsAtOnce() {
        assertEquals(TapOutcome.Done, tapOn(confirming = screen, meta = "t2|toggle|", memory = newMemory(), now = 0))
    }

    @Test
    fun openingACardIsNeverHeldBack() {
        val confirming = screenConfirming("t2", isHold = true)

        assertIs<TapOutcome.Card>(tapOn(confirming = confirming, meta = "t2|card|", memory = newMemory(), now = 0))
    }
}
