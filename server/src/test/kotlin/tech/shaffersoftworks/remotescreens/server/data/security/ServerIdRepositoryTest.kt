package tech.shaffersoftworks.remotescreens.server.data.security

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ServerIdRepositoryTest {
    @Test
    fun theIdIsMadeOnceAndKeptAcrossRestarts() {
        val dataDir = Files.createTempDirectory("server-id").toFile()

        val first = ServerIdRepository(dataDir).serverId
        val afterRestart = ServerIdRepository(dataDir).serverId

        assertTrue(first.isNotBlank())
        assertEquals(first, afterRestart)
        assertEquals(first, dataDir.resolve("server_id").readText())
    }

    @Test
    fun anotherAddOnHasItsOwnId() {
        val production = ServerIdRepository(Files.createTempDirectory("production").toFile()).serverId
        val testAddOn = ServerIdRepository(Files.createTempDirectory("test-addon").toFile()).serverId

        assertNotEquals(production, testAddOn)
    }
}
