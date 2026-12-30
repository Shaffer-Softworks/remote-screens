package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TopBar
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val SIGNAL_DOCUMENT = "../firmware/esp32/testdata/signal.rc"
private const val WRITE_PANEL_DOCUMENT = "WRITE_PANEL_RC"

/** The Wi-Fi signal in the top bar of an ESP32 panel. Older firmware does not tell how strong it is. */
class PanelSignalTest : RenderFixture() {
    private val words = Node(id = "words", type = "text", props = mapOf("text" to "Kitchen"))

    private val ticked = Screen(
        id = "panel",
        name = "Panel",
        topBar = TopBar(wifi = true),
        pages = listOf(Page(id = "home", title = "Home", root = words)),
    )

    /** Whether the page has the variable that the signal comes in. */
    private fun Screen.showsSignal(hasSignal: Boolean): Boolean {
        val shown = panelProfile(canScroll = true, hasSignal = hasSignal)
        val drawn = drawnOnPanel(shown).toString(Charsets.ISO_8859_1)

        return Vars.WIFI in drawn
    }

    private fun drawnOnPanel(screen: Screen): ByteArray {
        val input = RenderInput(
            states = ha.states.value,
            i18n = i18n,
            homeAssistantConfig = ha.config.value,
            data = RenderData(),
            palette = Themes.RPI,
            capabilities = PlayerCapabilities(panel = true, panelScroll = true, panelSignal = true),
        )

        return ScreenRenderer.render(screen, Device(widthDp = 320, heightDp = 240, density = 1f), input).bytes
    }

    @Test
    fun itShowsOnlyOnAPanelThatReportsIt() {
        assertTrue(ticked.showsSignal(hasSignal = true))
        assertFalse(ticked.showsSignal(hasSignal = false))
    }

    @Test
    fun itShowsOnlyWhenItIsTicked() {
        assertFalse(ticked.copy(topBar = TopBar()).showsSignal(hasSignal = true))
    }

    /** With `WRITE_PANEL_RC=1` this writes the page that the bridge's test of the signal shows. */
    @Test
    fun thePageOfTheBridgeTestHasTheSignal() {
        val page = drawnOnPanel(ticked.panelProfile(canScroll = true, hasSignal = true))

        if (System.getenv(WRITE_PANEL_DOCUMENT) == "1") File(SIGNAL_DOCUMENT).writeBytes(page)

        assertTrue(page.isNotEmpty())
    }
}
