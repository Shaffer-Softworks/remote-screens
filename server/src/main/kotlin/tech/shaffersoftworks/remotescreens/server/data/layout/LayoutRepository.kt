package tech.shaffersoftworks.remotescreens.server.data.layout

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.shared.Drawer
import tech.shaffersoftworks.remotescreens.shared.LayoutData
import tech.shaffersoftworks.remotescreens.shared.SCHEMA_VERSION
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private const val LAYOUT_FILE_NAME = "layouts.json"

/**
 * The screens, their pages and the adopted players, in one JSON file. Every write goes to a temporary file first
 * and replaces the old one in one move, so a power cut never leaves half a layout.
 */
class LayoutRepository(dataDir: File) {
    private val logger = LoggerFactory.getLogger(LayoutRepository::class.java)
    private val file = File(dataDir, LAYOUT_FILE_NAME)
    private val _layout = MutableStateFlow(load())
    val layout: StateFlow<LayoutData> = _layout.asStateFlow()

    /** Applies [change] to the layout and saves it when it differs. One update at a time. Returns the new layout. */
    @Synchronized
    fun update(change: (LayoutData) -> LayoutData): LayoutData {
        val next = change(_layout.value)

        if (next != _layout.value) {
            save(next)
            _layout.value = next
        }

        return next
    }

    private fun load(): LayoutData {
        if (!file.exists()) return LayoutData()

        val raw = JSON.parseToJsonElement(file.readText()).jsonObject

        val version = runCatching { JSON.decodeFromJsonElement(SchemaHeader.serializer(), raw) }
            .getOrNull()?.schemaVersion ?: 1

        return if (version > SCHEMA_VERSION) setAsideNewerLayout(version) else migrate(raw, version)
    }

    /** Written by a newer add-on. Keep it untouched and run on an empty layout rather than lose it. */
    private fun setAsideNewerLayout(version: Int): LayoutData {
        val keep = File(file.parentFile, "layouts.v$version.json")
        file.copyTo(keep, overwrite = true)

        logger.error(
            "{} is schema {} but this add-on knows {}; kept a copy at {}",
            LAYOUT_FILE_NAME,
            version,
            SCHEMA_VERSION,
            keep,
        )

        return LayoutData()
    }

    /** The one field read before [migrate], to tell which schema the rest of the file is. */
    @Serializable
    private data class SchemaHeader(val schemaVersion: Int = 1)

    private fun migrate(raw: JsonObject, version: Int): LayoutData {
        val migrated = LayoutMigrations.migrate(raw)

        if (version < SCHEMA_VERSION) {
            file.copyTo(File(file.parentFile, "layouts.v$version.bak.json"), overwrite = true)
        }

        val layout = JSON.decodeFromJsonElement(LayoutData.serializer(), migrated)

        return layout.copy(screens = layout.screens.map { screen ->
            // As in ScreenValidator: only a retired drawer style brings a hidden bottom bar back.
            val isRetiredStyle = screen.drawer.style !in Drawer.STYLES

            screen.copy(
                drawer = screen.drawer.validated(),
                navBar = if (isRetiredStyle) screen.navBar.copy(show = true) else screen.navBar,
            )
        })
    }

    private fun save(layout: LayoutData) {
        val temporaryFile = File(file.parentFile, "$LAYOUT_FILE_NAME.tmp")
        temporaryFile.writeText(JSON.encodeToString(LayoutData.serializer(), layout))

        Files.move(
            temporaryFile.toPath(),
            file.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
    }

    companion object {
        val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }
    }
}
