package tech.shaffersoftworks.remotescreens.server.player

import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.Screen
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerRegistryTest {
    private val layoutRepository = LayoutRepository(Files.createTempDirectory("registry").toFile())
    private val registry = PlayerRegistry(layoutRepository)

    private fun hello(token: String? = null) = PlayerMessage.Hello(
        deviceId = "tablet",
        deviceName = "Hallway",
        token = token,
        widthDp = 800,
        heightDp = 480,
        density = 1f,
        appVersion = 7,
    )

    private fun pairedWith(token: String) {
        layoutRepository.update {
            it.copy(
                screens = listOf(Screen(id = "home", name = "Home")),
                players = listOf(
                    PlayerRecord(
                        deviceId = "tablet",
                        name = "Kitchen",
                        screenId = "home",
                        tokenHash = PlayerTokens.hash(token),
                    ),
                ),
            )
        }
    }

    @Test
    fun aNewPlayerIsAddedUnpaired() {
        val record = registry.recordHello(hello(), nowMs = 5L)

        val expected = PlayerRecord(
            deviceId = "tablet",
            name = "Hallway",
            widthDp = 800,
            heightDp = 480,
            appVersion = 7,
            lastSeen = 5L,
        )

        assertEquals(expected, record)
        assertEquals(listOf(record), registry.players())
    }

    @Test
    fun aSmallPanelIsRememberedAsOne() {
        assertEquals(false, registry.recordHello(hello())?.isPanel)
        registry.recordHello(hello().copy(capabilities = listOf("panel")))

        assertEquals(true, registry.player("tablet")?.isPanel)
        assertEquals(false, registry.player("tablet")?.canPanelScroll)

        registry.recordHello(hello().copy(capabilities = listOf("panel", "panelScroll")))

        assertEquals(true, registry.player("tablet")?.canPanelScroll)
        assertEquals(false, registry.player("tablet")?.hasPanelSignal)

        registry.recordHello(hello().copy(capabilities = listOf("panel", "panelScroll", "panelSignal")))

        assertEquals(true, registry.player("tablet")?.hasPanelSignal)
    }

    @Test
    fun aPairedPlayerWithItsTokenKeepsItsScreenAndName() {
        pairedWith("secret")

        val record = registry.recordHello(hello(token = "secret"), nowMs = 9L)

        assertEquals("home", record?.screenId)
        assertEquals("Kitchen", record?.name)
        assertEquals(9L, registry.player("tablet")?.lastSeen)
    }

    @Test
    fun aWrongTokenWritesNothing() {
        pairedWith("secret")
        val before = registry.players()

        assertNull(registry.recordHello(hello(token = "guess")))
        assertEquals(before, registry.players())
        assertFalse(registry.mayConnect(hello(token = "guess")))
        assertTrue(registry.mayConnect(hello(token = "secret")))
    }

    @Test
    fun assignPairsAPlayerAndStoresItsNewToken() {
        layoutRepository.update { it.copy(screens = listOf(Screen(id = "home", name = "Home"))) }
        registry.recordHello(hello())

        assertTrue(registry.assignScreen("tablet", "home", name = "Kitchen", tokenHash = PlayerTokens.hash("new")))

        val record = assertNotNull(registry.player("tablet"))
        assertEquals("home", record.screenId)
        assertEquals("Kitchen", record.name)
        assertTrue(registry.isTrustedToken("new"))
        assertFalse(registry.isTrustedToken("old"))
        assertFalse(registry.isTrustedToken(null))
    }

    @Test
    fun assignToAMissingScreenChangesNothing() {
        registry.recordHello(hello())

        assertFalse(registry.assignScreen("tablet", "nowhere"))
        assertNull(registry.player("tablet")?.screenId)
    }

    @Test
    fun anUnpairedTokenIsNotTrusted() {
        layoutRepository.update {
            it.copy(players = listOf(PlayerRecord("tablet", "Hallway", tokenHash = PlayerTokens.hash("secret"))))
        }

        assertFalse(registry.isTrustedToken("secret"))
    }

    @Test
    fun renameMarkSeenAndRemove() {
        registry.recordHello(hello())

        registry.rename("tablet", "Landing")
        registry.markSeen("tablet", nowMs = 42L)

        assertEquals("Landing", registry.player("tablet")?.name)
        assertEquals(42L, registry.player("tablet")?.lastSeen)

        registry.remove("tablet")

        assertTrue(registry.players().isEmpty())
    }
}
