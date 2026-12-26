package tech.shaffersoftworks.remotescreens.server.esp32

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Esp32PanelRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file get() = File(folder.root, "esp32_panels.json")
    private val panel = Esp32Panel(
        deviceId = "esp32-1",
        name = "Porch",
        address = "10.0.0.5",
        screenId = "porch",
        key = "secret-key",
        token = "secret-token",
    )

    @Test
    fun `there is no file without a panel`() {
        Esp32PanelRepository(folder.root)

        assertFalse(file.exists())
    }

    @Test
    fun `a saved panel comes back and only the add-on can read its key`() {
        Esp32PanelRepository(folder.root).add(panel)

        assertEquals(listOf(panel), Esp32PanelRepository(folder.root).panels.value)
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
    }

    @Test
    fun `a removed panel leaves no key behind`() {
        val repository = Esp32PanelRepository(folder.root)
        repository.add(panel)
        repository.remove(panel.deviceId)

        assertNull(repository.panel(panel.deviceId))
        assertFalse("secret" in file.readText())
    }

    @Test
    fun `a file that cannot be read is set aside`() {
        file.writeText("{ not a list")

        assertEquals(emptyList(), Esp32PanelRepository(folder.root).panels.value)
        assertTrue(File(folder.root, "esp32_panels.json.unreadable").exists())
    }

    @Test
    fun `a panel in a log line shows no secrets`() = assertFalse("secret" in panel.toString())
}
