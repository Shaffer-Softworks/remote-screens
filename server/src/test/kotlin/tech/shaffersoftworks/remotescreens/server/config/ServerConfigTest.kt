package tech.shaffersoftworks.remotescreens.server.config

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerConfigTest {
    @Test
    fun mapTilesNeedEveryPlaceholder() {
        val default = ServerConfig.OPENSTREETMAP_TILE_URL
        assertEquals(default, ServerConfig.mapTileUrlOrDefault(null))
        assertEquals(default, ServerConfig.mapTileUrlOrDefault(""))
        assertEquals(default, ServerConfig.mapTileUrlOrDefault("https://tiles.example/{z}/{x}.png"))
        assertEquals(default, ServerConfig.mapTileUrlOrDefault("file:///{z}/{x}/{y}"))

        assertEquals(
            "https://t.example/{z}/{x}/{y}.png?key=k",
            ServerConfig.mapTileUrlOrDefault(" https://t.example/{z}/{x}/{y}.png?key=k "),
        )
    }

    @Test
    fun mapTilesComeFromTheAddonOptions() {
        val dir = Files.createTempDirectory("config").toFile()

        File(
            dir,
            "options.json",
        ).writeText("""{"map_tiles": "https://t.example/{z}/{x}/{y}.png"}""")

        val env = mapOf("REMOTE_SCREENS_DEMO" to "1", "REMOTE_SCREENS_DATA" to dir.path)
        val override = env + ("REMOTE_SCREENS_MAP_TILES" to "https://e.example/{z}/{x}/{y}")

        assertEquals(
            "https://t.example/{z}/{x}/{y}.png",
            ServerConfig.fromEnvironment(env).mapTileUrl,
        )

        assertEquals(
            "https://e.example/{z}/{x}/{y}",
            ServerConfig.fromEnvironment(override).mapTileUrl,
        )
    }

    @Test
    fun aDevAddonCanMoveItsPortsNameAndDiscovery() {
        val dir = Files.createTempDirectory("config").toFile()
        val env = mapOf("REMOTE_SCREENS_DEMO" to "1", "REMOTE_SCREENS_DATA" to dir.path)
        val defaults = ServerConfig.fromEnvironment(env)

        assertEquals("Remote Screens", defaults.instanceName)
        assertTrue(defaults.isDiscoveryEnabled)
        assertTrue(defaults.isAdvertised)

        val dev = ServerConfig.fromEnvironment(
            env + mapOf(
                "REMOTE_SCREENS_PLAYER_PORT" to "8200",
                "REMOTE_SCREENS_INTERCOM_PORT" to "8866",
                "REMOTE_SCREENS_INSTANCE_NAME" to "Remote Screens dev",
                "REMOTE_SCREENS_DISCOVERY" to "0",
                "REMOTE_SCREENS_MDNS" to "0",
            ),
        )

        assertEquals(8200, dev.playerPort)
        assertEquals(8866, dev.intercomPort)
        assertEquals("Remote Screens dev", dev.instanceName)
        assertFalse(dev.isDiscoveryEnabled)
        assertFalse(dev.isAdvertised)

        val blankName = ServerConfig.fromEnvironment(env + ("REMOTE_SCREENS_INSTANCE_NAME" to " "))

        assertEquals("Remote Screens", blankName.instanceName)
    }

    @Test
    fun ingressComesFromTheSupervisorNetwork() {
        listOf("172.30.32.2", "172.30.32.1", "172.30.33.5", "::ffff:172.30.32.2")
            .forEach { address -> assertTrue(ServerConfig.isIngressPeer(address), address) }

        listOf("10.11.0.5", "172.30.34.1", "172.17.0.1", "127.0.0.1", "", "localhost")
            .forEach { address -> assertFalse(ServerConfig.isIngressPeer(address), address) }
    }
}
