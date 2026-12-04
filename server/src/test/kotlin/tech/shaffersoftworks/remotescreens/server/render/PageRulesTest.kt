package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.service.validation.ScreenValidator
import tech.shaffersoftworks.remotescreens.shared.HomeAt
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PageRules
import tech.shaffersoftworks.remotescreens.shared.ScheduledHome
import tech.shaffersoftworks.remotescreens.shared.Screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** The page on wake and the home page by time of day reach the tablet as page numbers. */
class PageRulesTest {
    private val ha = DemoHome()
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val tablet = Device(1280, 800, 1.5f)

    private fun input() = RenderInput(ha.states.value, i18n, ha.config.value, RenderData())

    private fun screen(rules: PageRules) = Screen(
        id = "s",
        name = "Rules",
        pages = listOf(Page("home", "Home"), Page("kitchen", "Kitchen"), Page("bed", "Bedside", hidden = true)),
        pageRules = rules,
    )

    @Test
    fun theRulesBecomePageNumbers() {
        val rules = PageRules(
            wakePage = "kitchen",
            homeSchedule = listOf(HomeAt(at = "21:30", page = "bed"), HomeAt(at = "06:00", page = "kitchen")),
        )

        val doc = ScreenRenderer.render(screen(rules), tablet, input())

        assertEquals(1, doc.wakePage)

        assertEquals(
            listOf(ScheduledHome(minute = 360, page = 1), ScheduledHome(minute = 1290, page = 2)),
            doc.homeSchedule,
        )
    }

    @Test
    fun aScreenWithoutRulesSendsNone() {
        val doc = ScreenRenderer.render(screen(PageRules()), tablet, input())

        assertNull(doc.wakePage)
        assertEquals(emptyList(), doc.homeSchedule)
    }

    @Test
    fun changedRulesAreNotTheSameDocument() {
        val before = ScreenRenderer.render(screen(PageRules()), tablet, input())
        val after = ScreenRenderer.render(screen(PageRules(wakePage = "kitchen")), tablet, input())

        assertFalse(before.hasSameContent(after))
    }

    @Test
    fun savingDropsMissingPagesAndBadTimes() {
        val rules = PageRules(
            wakePage = "gone",
            homeSchedule = listOf(
                HomeAt(at = "07:00", page = "kitchen"),
                HomeAt(at = "7pm", page = "home"),
                HomeAt(at = "20:00", page = "gone"),
            ),
        )

        val saved = ScreenValidator.validate(screen(rules)).pageRules

        assertEquals(PageRules(homeSchedule = listOf(HomeAt(at = "07:00", page = "kitchen"))), saved)
    }
}
