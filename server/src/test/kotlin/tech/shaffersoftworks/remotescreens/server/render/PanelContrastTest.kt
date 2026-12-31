package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.render.theme.FAINT_CONTRAST
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import tech.shaffersoftworks.remotescreens.server.render.theme.WORDS_CONTRAST
import tech.shaffersoftworks.remotescreens.server.render.theme.contrastOf
import tech.shaffersoftworks.remotescreens.server.render.theme.lifted
import tech.shaffersoftworks.remotescreens.server.render.widgets.labelInk
import tech.shaffersoftworks.remotescreens.server.render.widgets.litInk
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()

/** An almost black that no theme has. */
private const val MARKER = 0xFF010203.toInt()

/** Small words read well on an ESP32 panel in every theme, and tablets keep the theme's colours. */
class PanelContrastTest : RenderFixture() {
    private val panel = PlayerCapabilities(panel = true, panelScroll = true)
    private val palettes: Map<String, Palette> = Themes.BUILTIN.mapValues { it.value.second }

    private fun context(palette: Palette, capabilities: PlayerCapabilities) = DocContext(
        units = Units(1f),
        palette = palette,
        i18n = i18n,
        states = ha.states.value,
        homeAssistantConfig = ha.config.value,
        data = RenderData(),
        capabilities = capabilities,
    )

    @Test
    fun contrastIsMeasuredAsWcagDoes() {
        assertEquals(21.0, contrastOf(WHITE, BLACK), 0.001)
        assertEquals(1.0, contrastOf(WHITE, WHITE), 0.001)
        assertEquals(4.54, contrastOf(0xFF767676.toInt(), WHITE), 0.01)
    }

    @Test
    fun dimWordsReadWellOnAPanel() {
        for ((id, palette) in palettes) {
            val doc = context(palette = palette, capabilities = panel)

            for (fill in listOf(Role.CARD, Role.PAGE)) {
                assertTrue(contrastOf(doc.labelInk(Role.INK_DIM), palette[fill]) >= WORDS_CONTRAST, "$id: dim on $fill")

                assertTrue(
                    contrastOf(doc.labelInk(Role.INK_FAINT), palette[fill]) >= FAINT_CONTRAST,
                    "$id: faint on $fill",
                )
            }
        }
    }

    @Test
    fun wordsOnALitKeyReadWellOnAPanel() {
        for ((id, palette) in palettes) {
            val doc = context(palette = palette, capabilities = panel)

            for (fill in listOf(palette[Role.NAV_ON], palette[Role.KEY_ON], WHITE, BLACK)) {
                val contrast = contrastOf(doc.litInk(fill), fill)

                assertTrue(contrast >= WORDS_CONTRAST, "$id: $contrast on ${Themes.hex(fill)}")
            }
        }

        assertEquals(BLACK, context(palette = Themes.RPI, capabilities = panel).litInk(Themes.RPI[Role.NAV_ON]))
    }

    @Test
    fun aSeeThroughFillKeepsPageInk() {
        assertEquals(WHITE, context(palette = Themes.RPI, capabilities = panel).litInk(0x40FFFFFF))
    }

    @Test
    fun aTabletKeepsTheThemesColours() {
        for (palette in palettes.values) {
            val doc = context(palette = palette, capabilities = PlayerCapabilities.NONE)

            assertEquals(palette[Role.INK_DIM], doc.labelInk(Role.INK_DIM))
            assertEquals(palette[Role.INK_FAINT], doc.labelInk(Role.INK_FAINT))
            assertEquals(palette[Role.INK], doc.litInk(palette[Role.NAV_ON]))
        }
    }

    @Test
    fun theChosenOptionReadsWellOnAPanel() {
        fun inkOfChosen(capabilities: PlayerCapabilities): Int {
            val doc = context(palette = Themes.RPI, capabilities = capabilities)
            val mode = "input_select.mode"

            doc.bindChoices(scopeId = "s", group = "g", entityId = mode, choices = listOf("Home", "Away")) { it.state }

            val values = doc.bindings.single().compute(mapOf(mode to EntityState(entityId = mode, state = "Away")))

            return values.single { it.name == Vars.option(scope = "s", group = "g", index = 1, key = Vars.KEY_INK) }
                .asColor()
        }

        assertEquals(BLACK, inkOfChosen(panel))
        assertEquals(WHITE, inkOfChosen(PlayerCapabilities.NONE))
    }

    private fun render(palette: Palette, position: String, capabilities: PlayerCapabilities) =
        render(palette = palette, bar = NavBar(show = true, position = position), capabilities = capabilities)

    private fun render(palette: Palette, bar: NavBar, capabilities: PlayerCapabilities) = ScreenRenderer.render(
        screen = lightsScreen.copy(
            pages = lightsScreen.pages.map { it.copy(tiles = emptyList()) },
            navBar = bar,
        ),
        device = Device(widthDp = 800, heightDp = 480, density = 1f),
        input = RenderInput(
            states = ha.states.value,
            i18n = i18n,
            homeAssistantConfig = ha.config.value,
            data = RenderData(),
            palette = palette,
            capabilities = capabilities,
        ),
    ).docContext

    /** The name under which [DocContext.constantColor] keeps [argb]. */
    private fun baked(argb: Int) = "#" + argb.toUInt().toString(16)

    @Test
    fun theLitButtonOfTheBottomBarTakesDarkWordsOnAPanel() {
        val bottom = NavBar().position
        val palette = Themes.RPI.with(roles = mapOf(Role.INK_DARK to MARKER), pastels = emptyMap())

        assertTrue(render(palette, bottom, panel).declares(baked(MARKER)))
        assertFalse(render(palette, bottom, PlayerCapabilities.NONE).declares(baked(MARKER)))
    }

    @Test
    fun aChosenInkOnTheLitButtonWinsOnTabletsAndPanels() {
        val palette = Themes.RPI.with(roles = mapOf(Role.INK_DARK to MARKER), pastels = emptyMap())
        val chosen = 0xFF123456.toInt()

        for (capabilities in listOf(panel, PlayerCapabilities.NONE)) {
            val hex = render(palette = palette, bar = NavBar(activeInk = "#123456"), capabilities = capabilities)
            val role = render(palette = palette, bar = NavBar(activeInk = "ink_dark"), capabilities = capabilities)

            assertTrue(hex.declares(baked(chosen)))
            assertFalse(hex.declares(baked(MARKER)), "the panel's own choice gives way")
            assertTrue(role.declares(baked(MARKER)))
        }
    }

    @Test
    fun theCurrentPageOfTheLeftBarReadsWellOnAPanel() {
        val palette = Themes.LIGHT
        val fills = listOf(palette[Role.NAV])
        val lifted = palette.lifted(ink = palette[Role.ACCENT], fills = fills, least = WORDS_CONTRAST)

        assertTrue(contrastOf(lifted, palette[Role.NAV]) >= WORDS_CONTRAST)
        assertTrue(render(palette, NavBar.LEFT, panel).declares(baked(lifted)))
        assertFalse(render(palette, NavBar.LEFT, PlayerCapabilities.NONE).declares(baked(lifted)))
    }
}
