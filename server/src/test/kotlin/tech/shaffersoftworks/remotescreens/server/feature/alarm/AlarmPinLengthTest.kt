package tech.shaffersoftworks.remotescreens.server.feature.alarm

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
import kotlin.test.assertIs

/** RPI's alarm page shows four dots, so its keypad takes four digits; a card keypad takes longer codes. */
class AlarmPinLengthTest {
    private val ha = DemoHome()
    private val renderData = RenderDataRepository(ha)
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val router = ActionRouter(
        homeAssistant = ha,
        i18n = { i18n },
        renderData = renderData,
        features = ServerFeatures.actions(homeAssistant = ha, renderData = renderData, i18n = { i18n }),
    )
    private val screen = DemoLayout.screen().let { it.copy(pages = it.pages + DemoLayout.alarmPage()) }

    private fun tap(meta: String, memory: TapMemory) = runBlocking {
        router.dispatch(checkNotNull(ActionRef.decode(meta)), screen, memory, 0)
    }

    @Test
    fun anAlarmPageTakesNoMoreDigitsThanItsDots() {
        val memory = TapMemory()

        for (digit in "12345") tap("a1|code_digit|$digit", memory)

        assertEquals("1234", memory.codes[HOUSE], "a fifth digit has no dot, so it is not typed")

        val shown = assertIs<TapOutcome.Code>(tap("a1|code_digit|6", memory))
        assertEquals("••••", shown.shown)
        assertEquals(TapOutcome.Done, tap("a1|alarm_arm|arm_home", memory), "the four shown digits arm")
    }

    @Test
    fun aCardKeypadStillTakesLongerCodes() {
        val card = TapMemory()
        repeat(times = 6) { tap("e:$HOUSE|code_digit|1", card) }

        assertEquals("111111", card.codes[HOUSE])
    }

    private companion object {
        const val HOUSE = "alarm_control_panel.house"
    }
}
