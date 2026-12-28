package tech.shaffersoftworks.remotescreens.server.esp32

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val NAME = "remote-screens-78d5f8"
private const val ADDRESS = "10.0.0.5"

class Esp32PanelFinderTest {
    @Test
    fun `a board with the ready-made firmware is a panel`() {
        val found = foundPanel(name = NAME, project = "Remote Screens.ESP32-3248S035C", address = ADDRESS)

        assertEquals(FoundEsp32Panel(name = NAME, address = ADDRESS, board = "ESP32-3248S035C"), found)
    }

    @Test
    fun `another ESPHome device is not a panel`() {
        assertNull(foundPanel(name = "lamp", project = null, address = ADDRESS))
        assertNull(foundPanel(name = "lamp", project = "Somebody.Remote Screens.Lamp", address = ADDRESS))
    }

    @Test
    fun `a panel whose address did not arrive is left out`() {
        assertNull(foundPanel(name = NAME, project = "Remote Screens.E32R32P", address = null))
    }

    @Test
    fun `a long name is cut`() {
        val found = foundPanel(name = NAME, project = "Remote Screens." + "x".repeat(200), address = ADDRESS)

        assertEquals(60, found?.board?.length)
    }
}
