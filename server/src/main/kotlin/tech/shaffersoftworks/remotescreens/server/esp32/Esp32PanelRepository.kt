package tech.shaffersoftworks.remotescreens.server.esp32

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

private const val FILE_NAME = "esp32_panels.json"

/**
 * The saved boards with their keys, in a file of their own that only the add-on can read. It is not part of the layout,
 * which the editor gets. Without a board there is no file.
 */
class Esp32PanelRepository(dataDir: File) {
    private val logger = LoggerFactory.getLogger(Esp32PanelRepository::class.java)
    private val file = File(dataDir, FILE_NAME)
    private val _panels = MutableStateFlow(load())
    val panels: StateFlow<List<Esp32Panel>> = _panels.asStateFlow()

    /** The saved board [deviceId], or null. */
    fun panel(deviceId: String): Esp32Panel? = panels.value.firstOrNull { it.deviceId == deviceId }

    /** Adds [panel]. */
    @Synchronized
    fun add(panel: Esp32Panel) = save(panels.value + panel)

    /** Saves what [change] makes of the board [deviceId]. Does nothing when it was removed. */
    @Synchronized
    fun update(deviceId: String, change: (Esp32Panel) -> Esp32Panel) =
        save(panels.value.map { panel -> if (panel.deviceId == deviceId) change(panel) else panel })

    /** Forgets the board [deviceId] and its key. */
    @Synchronized
    fun remove(deviceId: String) = save(panels.value.filterNot { it.deviceId == deviceId })

    @Synchronized
    private fun save(next: List<Esp32Panel>) {
        if (next == panels.value) return

        val temporary = File(file.parentFile, "$FILE_NAME.tmp").toPath()
        Files.deleteIfExists(temporary)
        // Made for the owner only from the start, so there is no moment in which others can read the keys.
        Files.createFile(temporary, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        Files.writeString(temporary, JSON.encodeToString(next), StandardOpenOption.WRITE)
        Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        _panels.value = next
    }

    /** A file that cannot be read must not keep the add-on, and so the tablets, from starting. It is set aside. */
    private fun load(): List<Esp32Panel> {
        if (!file.exists()) return emptyList()

        return runCatching { JSON.decodeFromString<List<Esp32Panel>>(file.readText()) }.getOrElse {
            // The reason may quote the file, and with it a key.
            logger.error("Cannot read {}, so it is set aside. Pair the ESP32 panels again", FILE_NAME)
            file.renameTo(File(file.parentFile, "$FILE_NAME.unreadable"))
            emptyList()
        }
    }

    private companion object {
        val JSON = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }
    }
}
