package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnknownVerbTest {
    private val ha = DemoHome()
    private val router = ActionRouter(ha, { I18n("en", I18n.load("en"), emptyMap(), true) }, RenderDataRepository(ha))

    private fun tap(metadata: String): TapOutcome = runBlocking {
        router.dispatch(checkNotNull(ActionRef.decode(metadata)), DemoLayout.screen(), TapMemory(), 0)
    }

    @Test
    fun aVerbNoOneKnowsIsIgnoredWithoutAServiceCall() {
        val before = ha.states.value

        assertEquals(TapOutcome.Ignored, tap("t2|not_a_verb|"))
        assertTrue(ha.calls.isEmpty())
        assertTrue(ha.commands.isEmpty())
        assertEquals(before, ha.states.value)
    }

    @Test
    fun anAlertVerbThatReachesTheRouterIsIgnored() {
        assertEquals(TapOutcome.Ignored, tap("t2|dismiss|"))
        assertEquals(TapOutcome.Ignored, tap("t2|button|0"))
        assertTrue(ha.calls.isEmpty())
    }

    @Test
    fun aCatalogueActionStillCallsItsService() {
        assertEquals(TapOutcome.Done, tap("t2|toggle|"))
        assertEquals("light", ha.calls.single().first)
    }
}
