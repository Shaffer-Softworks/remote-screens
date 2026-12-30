package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.render.chrome.clockWidth
import tech.shaffersoftworks.remotescreens.server.render.chrome.navButtonW
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import tech.shaffersoftworks.remotescreens.server.render.tiles.wideFit
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.GridSize
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.TopBar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val PAD = 16f
private const val WIDE = 142f
private const val NARROW = 102f
private const val WORDS_SP = Type.TITLE + Type.BODY

/** What an ESP32 panel does to fit names and states on its small glass. Tablets keep the usual sizes. */
class PanelFitTest : RenderFixture() {
    private val panel = context(isPanel = true)
    private val tabletContext = context(isPanel = false)
    private val small = Grid.spec(size = GridSize(cols = 2, rows = 2), widthDp = 320f, heightDp = 240f)
    private val longNames = listOf("Lights", "Home", "Upstairs hallway")

    private fun context(isPanel: Boolean) = DocContext(
        units = Units(1f),
        palette = Themes.RPI,
        i18n = i18n,
        states = ha.states.value,
        homeAssistantConfig = ha.config.value,
        data = RenderData(),
        capabilities = PlayerCapabilities(panel = isPanel),
    )

    private fun DocContext.buttonW(bar: NavBar, titles: List<String>) =
        navButtonW(bar = bar, spec = small, titles = titles)

    @Test
    fun aLongNameWidensTheButtonsOfAPanel() {
        val square = small.navBar - 2f

        assertEquals(square, tabletContext.buttonW(NavBar(), longNames))
        assertEquals(square, panel.buttonW(NavBar(), listOf("Lights", "Home")))
        assertEquals(square, panel.buttonW(NavBar(labels = "icons"), longNames))
        assertTrue(panel.buttonW(NavBar(), listOf("Lights", "Living room")) > square)
        assertEquals(small.widthDp / 3, panel.buttonW(NavBar(), longNames), "never more than its share")
    }

    @Test
    fun theClockMakesRoomForTheValuesBesideIt() {
        val portrait = Grid.spec(size = GridSize(cols = 2, rows = 2), widthDp = 240f, heightDp = 320f)
        val few = TopBar(people = false, wifi = true)
        val all = TopBar(temperatureEntity = "weather.home", wifi = true)

        fun DocContext.clockW(bar: TopBar, spec: GridSpec = small, scale: Float = 1f) =
            clockWidth(bar = bar, spec = spec, layoutScale = scale)

        val usual = small.widthDp * 0.42f
        assertEquals(usual, panel.clockW(few), "the signal alone fits")
        assertTrue(panel.clockW(all) < usual)
        assertEquals(usual, tabletContext.clockW(all), "tablets keep the usual width")
        assertEquals(small.widthDp / 2, panel.clockW(all.copy(clockWidth = 50)), "a chosen width stays")
        assertEquals(60f, panel.clockW(all, portrait), "the time itself always fits")
    }

    @Test
    fun wordsShrinkOnlyInATileThatIsTooLowForThem() {
        val roomy = panel.wideFit(boxW = WIDE, boxH = 90f, pad = PAD, wordsSp = WORDS_SP)
        assertEquals(PAD, roomy.padV)
        assertEquals(1f, roomy.scale)

        for (boxH in listOf(60f, 50f, 40f, 36f)) {
            val fit = panel.wideFit(boxW = WIDE, boxH = boxH, pad = PAD, wordsSp = WORDS_SP)
            val wordsH = WORDS_SP * fit.scale * Type.LINE_HEIGHT
            assertTrue(wordsH + 2 * fit.padV <= boxH + 0.1f, "both lines fit in $boxH")
        }

        val narrow = panel.wideFit(boxW = NARROW, boxH = 50f, pad = PAD, wordsSp = WORDS_SP)
        assertTrue(narrow.iconDp < roomy.iconDp && narrow.padH < roomy.padH, "more room for the words")

        assertEquals(PAD, tabletContext.wideFit(boxW = WIDE, boxH = 42f, pad = PAD, wordsSp = WORDS_SP).padV)
        assertEquals(1f, tabletContext.wideFit(boxW = WIDE, boxH = 42f, pad = PAD, wordsSp = WORDS_SP).scale)
    }
}
