package tech.shaffersoftworks.remotescreens.server.render

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.chrome.RailLayout
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveSearch
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val DENSITY = 1.5f

class NavRailRenderTest {
    private val ha = DemoHome()
    private val tablet = Device(widthDp = 1280, heightDp = 800, density = DENSITY)
    private val phone = Device(widthDp = 480, heightDp = 800, density = DENSITY)
    private val left = NavBar(position = NavBar.LEFT)

    private fun render(
        screen: Screen,
        device: Device = tablet,
        data: RenderData = RenderData(),
        capabilities: PlayerCapabilities = PlayerCapabilities.NONE,
    ) = ScreenRenderer.render(
        screen = screen,
        device = device,
        input = RenderInput(
            states = ha.states.value,
            i18n = I18n("en", I18n.load("en"), emptyMap(), true),
            homeAssistantConfig = ha.config.value,
            data = data,
            palette = Themes.RPI,
            capabilities = capabilities,
        ),
    )

    private fun RenderedDoc.holds(wanted: ByteArray) =
        bytes.asList().windowed(wanted.size).any { it == wanted.asList() }

    private fun parsed(doc: RenderedDoc) = CoreDocument().also {
        it.initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(doc.bytes)))
    }

    @Test
    fun theLeftBarTakesItsWidthFromThePageAndGivesBackTheHeight() {
        val demo = DemoLayout.screen()
        val data = runBlocking { RenderDataRepository(ha).loadForScreen(demo) }

        fun search(screen: Screen) = render(screen = screen, data = data).docContext.overlaysOf<LiveSearch>().single()

        val bottom = search(demo)
        val beside = search(demo.copy(navBar = left))

        // The right column starts after the bar and half of what the bar left.
        assertEquals(bottom.xPx + (Grid.NAV_RAIL / 2 * DENSITY).toInt(), beside.xPx)
        assertEquals(bottom.widthPx - (Grid.NAV_RAIL / 2 * DENSITY).toInt(), beside.widthPx)
        assertEquals(bottom.yPx, beside.yPx)
        assertEquals(bottom.heightPx + (Grid.NAV_BAR * DENSITY).toInt(), beside.heightPx)
    }

    @Test
    fun everyLabelChoiceReachesEveryPageAndSettings() {
        val demo = DemoLayout.screen()
        val visible = demo.pages.withIndex().filter { !it.value.hidden }.map { it.index }

        for (labels in NavBar.LABELS) {
            val doc = render(demo.copy(navBar = left.copy(labels = labels)))
            parsed(doc)

            for (page in visible) {
                val ref = ActionRef(tile = "_", verb = "page", arg = page.toString())
                assertTrue(doc.holds(ref.encode().toByteArray()), "$labels: page $page")
            }

            assertTrue(doc.holds(ActionRef(tile = "_", verb = "settings").encode().toByteArray()), labels)
        }
    }

    @Test
    fun aSmallPanelHasNoSettingsButtonInEitherBar() {
        val demo = DemoLayout.screen()
        val settings = ActionRef(tile = "_", verb = "settings").encode().toByteArray()
        val page = ActionRef(tile = "_", verb = "page", arg = "1").encode().toByteArray()
        val panel = PlayerCapabilities.NONE.copy(panel = true)

        for (bar in listOf(NavBar(), left, NavBar(layout = "fill"))) {
            val screen = demo.copy(navBar = bar)
            assertTrue(render(screen).holds(settings), "a tablet keeps it")

            val doc = render(screen = screen, capabilities = panel)
            assertFalse(doc.holds(settings), "$bar")
            assertTrue(doc.holds(page), "$bar")
        }

        // Without a visible page there is nothing to share the width.
        val hidden = demo.copy(pages = demo.pages.map { it.copy(hidden = true) }, navBar = NavBar(layout = "fill"))
        parsed(render(screen = hidden, capabilities = panel))
    }

    @Test
    fun aSmallPanelFitsEveryPageInTheLeftBar() {
        val fitted = RailLayout(heightDp = 400f, pages = 9, hasSettings = false, canScroll = false)
        assertFalse(fitted.scrolls)
        assertEquals(400f, fitted.listH)
        assertTrue(fitted.buttonH * 9 <= fitted.listH)
    }

    @Test
    fun theCurrentPageTakesTheChosenColour() {
        val pink = listOf(24, 16, 8, 0).map { (Themes.RPI[Pastel.PINK] ushr it).toByte() }.toByteArray()
        val demo = DemoLayout.screen()

        assertFalse(render(demo.copy(navBar = left)).holds(pink), "the demo screen has no pink")
        assertTrue(render(demo.copy(navBar = left.copy(active = "pink"))).holds(pink))
        assertTrue(render(demo.copy(navBar = left.copy(line = "pink"))).holds(pink))
        assertTrue(render(demo.copy(navBar = left.copy(background = "pink"))).holds(pink))
    }

    @Test
    fun aNarrowDeviceKeepsTheBottomBar() {
        val demo = DemoLayout.screen()

        assertContentEquals(
            render(screen = demo, device = phone).bytes,
            render(screen = demo.copy(navBar = left), device = phone).bytes,
        )
    }

    @Test
    fun pagesShrinkToFitThenScrollWithSettingsInSight() {
        val height = tablet.heightDp - Grid.TOP_BAR

        val few = RailLayout(heightDp = height, pages = 5)
        assertEquals(88f, few.buttonH)
        assertFalse(few.scrolls)

        val fitted = RailLayout(heightDp = height, pages = 10)
        assertFalse(fitted.scrolls)
        assertTrue(fitted.buttonH < 88f)

        val many = RailLayout(heightDp = height, pages = 14)
        assertEquals(64f, many.buttonH)
        assertTrue(many.scrolls)
        assertEquals(height, many.listH + many.buttonH)

        val pages = (1..14).map { Page(id = "p$it", title = "Page $it") }
        val doc = render(Screen(id = "s", name = "Wall", pages = pages, homePage = "p1", navBar = left))
        assertNotNull(parsed(doc).getComponent(scrollComponentId("nav.0")))

        val short = render(Screen(id = "s", name = "Wall", pages = pages.take(3), homePage = "p1", navBar = left))
        assertEquals(null, parsed(short).getComponent(scrollComponentId("nav.0")))
    }
}
