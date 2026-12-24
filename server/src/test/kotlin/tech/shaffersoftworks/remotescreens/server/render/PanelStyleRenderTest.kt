package tech.shaffersoftworks.remotescreens.server.render

import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.feature.music.MusicUiState
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.PanelStyle
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.NavBar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val ART = "art.media_player.living_room.ma1"

/** The panel style on tiles and the Music page. That themes without one do not change is [GoldenRenderTest]'s job. */
class PanelStyleRenderTest {
    private val ha = DemoHome()
    private val tablet = Device(widthDp = 1280, heightDp = 800, density = 1f)

    private fun render(pageId: String, palette: Palette, mode: String = MusicUiState.LISTEN_QUEUE): RenderedDoc {
        val demo = DemoLayout.screen()

        val screen = demo.copy(
            pages = demo.pages.filter { it.id == pageId },
            homePage = pageId,
            navBar = NavBar(show = false),
        )

        val data = runBlocking { RenderDataRepository(ha).loadForScreen(screen) }

        return ScreenRenderer.render(
            screen = screen,
            device = tablet,
            input = RenderInput(
                states = ha.states.value,
                i18n = I18n("en", I18n.load("en"), emptyMap(), true),
                homeAssistantConfig = ha.config.value,
                data = data.copy(musicUi = mapOf("ma1" to MusicUiState(listenMode = mode))),
                palette = palette,
            ),
        )
    }

    private fun RenderedDoc.paints(argb: Int): Boolean {
        val wanted = listOf(24, 16, 8, 0).map { (argb ushr it).toByte() }

        return bytes.asList().windowed(wanted.size).any { it == wanted }
    }

    private fun RenderedDoc.art(): PictureSlot = docContext.pictures.single { it.name == ART }

    @Test
    fun theMusicPageGetsLargerArtAndAFilledPlayKey() {
        val plain = render(pageId = "music", palette = Themes.RPI)
        val styled = render(pageId = "music", palette = Themes.RPI.styled(PanelStyle()))

        assertEquals(120, plain.art().widthPx)
        assertEquals(160, styled.art().widthPx)
        assertFalse(plain.paints(Themes.RPI[Role.ACCENT_DARK]))
        assertTrue(styled.paints(Themes.RPI[Role.ACCENT_DARK]), "the play key and the chosen tab")
    }

    @Test
    fun bothMusicTabsRenderInEveryPanelTheme() {
        for ((id, named) in Themes.BUILTIN.filterValues { it.second.panels != null }) {
            for (mode in listOf(MusicUiState.LISTEN_SEARCH, MusicUiState.LISTEN_QUEUE)) {
                val doc = render(pageId = "music", palette = named.second, mode = mode)
                val style = checkNotNull(named.second.panels)
                assertTrue(doc.paints(named.second[style.fill]), "$id $mode: the fill")
                assertTrue(doc.paints(named.second[Role.CARD_EDGE]), "$id $mode: the panel's line")
            }
        }
    }

    @Test
    fun tilesTakeTheStyle() {
        val pageId = DemoLayout.screen().pages.first { page -> page.tiles.any { !it.full } }.id
        val plain = render(pageId = pageId, palette = Themes.RPI)
        val styled = render(pageId = pageId, palette = Themes.RPI.styled(PanelStyle()))
        assertFalse(plain.bytes.contentEquals(styled.bytes))
    }
}
