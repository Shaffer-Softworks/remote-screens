package tech.shaffersoftworks.remotescreens.server.render.freeform

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.templateState
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.shared.LayoutData
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import kotlin.test.Test
import kotlin.test.assertEquals

private const val OUTSIDE = "{{ states('sensor.outside_temperature') }} °C"
private const val GREETING = "Good {{ 'morning' if now().hour < 12 else 'day' }}"

/** Free-form text from a Home Assistant template: followed while it is on a screen, and live without a rebuild. */
class TemplateTextTest {
    private val ha = DemoHome()
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val tablet = Device(1280, 800, 1.5f)

    private fun screen(vararg texts: Node) = Screen(
        id = "s",
        name = "Templates",
        pages = listOf(
            Page(
                id = "home",
                title = "Home",
                root = Node("root", "column", size = NodeSize("fill", "fill"), children = texts.toList()),
            ),
        ),
    )

    private fun outsideText() = Node("out", "text", props = mapOf(TEMPLATE_PROP to OUTSIDE))

    @Test
    fun everyUnboundTextTemplateOnEveryScreenIsFollowed() {
        val layout = LayoutData(
            screens = listOf(
                screen(
                    Node("a", "text", props = mapOf(TEMPLATE_PROP to OUTSIDE)),
                    Node("b", "text", props = mapOf(TEMPLATE_PROP to "  ")),
                    Node("c", "text", bind = NodeBinding("sensor.kitchen"), props = mapOf(TEMPLATE_PROP to "ignored")),
                ),
                screen(Node("d", "text", props = mapOf(TEMPLATE_PROP to GREETING))),
            ),
        )

        assertEquals(setOf(OUTSIDE, GREETING), layout.liveTemplates())
    }

    @Test
    fun aTemplateTextShowsTheRenderingAndUpdatesAsAVar() {
        val states = ha.states.value + (templateState(OUTSIDE, "12.5 °C").let { it.entityId to it })
        val input = RenderInput(states, i18n, ha.config.value, RenderData())
        val doc = ScreenRenderer.render(screen(outsideText()), tablet, input)

        assertEquals("12.5 °C", doc.vars(states)[nodeVar("out")]?.value)

        val warmer = states + (templateState(OUTSIDE, "14 °C").let { it.entityId to it })
        assertEquals("14 °C", doc.vars(warmer)[nodeVar("out")]?.value)
    }

    @Test
    fun aTemplateNotRenderedYetShowsNothing() {
        val input = RenderInput(ha.states.value, i18n, ha.config.value, RenderData())
        val doc = ScreenRenderer.render(screen(outsideText()), tablet, input)

        assertEquals("", doc.vars(ha.states.value)[nodeVar("out")]?.value)
    }
}
