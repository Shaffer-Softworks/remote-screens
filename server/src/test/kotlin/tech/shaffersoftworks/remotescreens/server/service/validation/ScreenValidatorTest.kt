package tech.shaffersoftworks.remotescreens.server.service.validation

import kotlinx.serialization.json.Json
import tech.shaffersoftworks.remotescreens.shared.DeviceSize
import tech.shaffersoftworks.remotescreens.shared.Drawer
import tech.shaffersoftworks.remotescreens.shared.LayoutData
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TopBar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenValidatorTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun screensCanHaveMoreThanNinePages() {
        val pages = List(32) { index -> Page("page-$index", "Page ${index + 1}") }
        val screen = ScreenValidator.validate(Screen("s", "Wall", pages = pages))
        assertEquals(pages, screen.pages)
    }

    @Test
    fun aCustomSizeIsKeptWithinTheLimits() {
        val s = ScreenValidator.validate(Screen("s", "Wall", designSize = DeviceSize(50, 99999)))
        assertEquals(DeviceSize(DeviceSize.MIN, DeviceSize.MAX), s.designSize)

        val validated = ScreenValidator.validate(
            Screen("s", "Wall", designSize = DeviceSize(1100, 700)),
        )

        assertEquals(DeviceSize(1100, 700), validated.designSize)
    }

    @Test
    fun barSettingsAreKeptInRange() {
        val s = ScreenValidator.validate(
            Screen(
                "s",
                "Wall",
                topBar = TopBar(height = 999, clockWidth = 1, background = "x".repeat(99)),
                navBar = NavBar(height = 2, labels = "huge", layout = "diagonal", active = "pink", position = "top"),
            ),
        )

        assertEquals(TopBar.MAX_HEIGHT, s.topBar.height)
        assertEquals(TopBar.MIN_CLOCK_WIDTH, s.topBar.clockWidth)
        assertNull(s.topBar.background)
        assertEquals(NavBar.MIN_HEIGHT, s.navBar.height)
        assertEquals("both", s.navBar.labels)
        assertEquals("spread", s.navBar.layout)
        assertEquals("pink", s.navBar.active)
        val inked = NavBar(activeInk = "ink_dark")
        assertEquals("ink_dark", ScreenValidator.validate(Screen("s", "Wall", navBar = inked)).navBar.activeInk)
        val tooLong = NavBar(activeInk = "x".repeat(99))
        assertNull(ScreenValidator.validate(Screen("s", "Wall", navBar = tooLong)).navBar.activeInk)
        assertEquals("bottom", s.navBar.position)
        val low = Screen("s", "Wall", topBar = TopBar(height = 24), navBar = NavBar(height = 24))
        assertEquals(24, ScreenValidator.validate(low).topBar.height)
        assertEquals(24, ScreenValidator.validate(low).navBar.height)
        val left = Screen("s", "Wall", navBar = NavBar(position = "left"))
        assertEquals("left", ScreenValidator.validate(left).navBar.position)
        assertEquals(NavBar(), ScreenValidator.validate(Screen("s", "Wall")).navBar)
        val defaults = ScreenValidator.validate(Screen("s", "Wall")).topBar
        assertEquals(false, defaults.wifi)
        assertEquals(false, defaults.battery)
    }

    @Test
    fun drawerSettingsAreKeptInRange() {
        val screen = ScreenValidator.validate(
            Screen(
                "s",
                "Wall",
                navBar = NavBar(show = false),
                drawer = Drawer(style = "modal", side = "middle", width = 999),
            ),
        )

        assertEquals("modal", screen.drawer.style)
        assertEquals("start", screen.drawer.side)
        assertEquals(Drawer.MAX_MODAL_WIDTH, screen.drawer.width)
        assertFalse(screen.navBar.show)
        val modal = ScreenValidator.validate(Screen("s", "Wall", drawer = Drawer(style = "modal", width = 10)))
        assertEquals(Drawer.MIN_MODAL_WIDTH, modal.drawer.width)
        assertEquals(Drawer(), ScreenValidator.validate(Screen("s", "Wall")).drawer)
    }

    @Test
    fun theBottomBarStaysWithoutADrawer() {
        for (style in listOf("sideways", "rail")) {
            val screen = ScreenValidator.validate(
                Screen("s", "Wall", navBar = NavBar(show = false), drawer = Drawer(style = style)),
            )

            assertEquals("off", screen.drawer.style)
            assertTrue(screen.navBar.show)
        }
    }

    @Test
    fun aScreenCanHaveNoNavigation() {
        val screen = ScreenValidator.validate(
            Screen("s", "Wall", navBar = NavBar(show = false), drawer = Drawer(style = "off")),
        )

        assertFalse(screen.navBar.show)
        assertFalse(screen.hasNavigation)
    }

    @Test
    fun aNewScreenKeepsTheOrientationItWasDesignedFor() {
        assertEquals(1, ScreenValidator.orientationOf(DeviceSize(375, 667)))
        assertEquals(2, ScreenValidator.orientationOf(DeviceSize(1280, 800)))
        assertEquals(0, ScreenValidator.orientationOf(DeviceSize(480, 480)))
        assertEquals(0, ScreenValidator.orientationOf(null))
    }

    @Test
    fun aBackgroundTokenMustBeDigits() {
        val kept = ScreenValidator.validate(
            Screen("s", "Wall", pages = listOf(Page("home", "Home", backgroundImage = "1700000000000"))),
        )

        assertEquals("1700000000000", kept.pages.single().backgroundImage)

        val dropped = ScreenValidator.validate(
            Screen("s", "Wall", pages = listOf(Page("home", "Home", backgroundImage = "../secret"))),
        )

        assertNull(dropped.pages.single().backgroundImage)
    }

    @Test
    fun aScreenSavedBeforeCustomSizesHasNone() {
        val payload = """{"schemaVersion":2,"screens":[{"id":"s","name":"Old"}]}"""
        val data = json.decodeFromString(LayoutData.serializer(), payload)
        assertNull(data.screens.single().designSize)
    }
}
