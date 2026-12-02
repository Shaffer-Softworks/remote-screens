package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.player.PlayerSession
import tech.shaffersoftworks.remotescreens.server.player.PlayerTokens
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An open alert and an editor preview, across rebuilds, many previews, and a return to pairing. */
class SessionAlertPreviewTest {
    private val harness = SessionHarness()
    private val session get() = harness.session
    private val silentAlert = Alert(title = "Garage open", wake = false, timeout = 0)

    @After
    fun tearDown() = harness.close()

    @Test
    fun aSilentAlertKeepsItsRebuildSilentButNotTheOtherSlots() = runBlocking {
        session.greetPlayer()
        session.showAlert(silentAlert)
        harness.socket.clearSent()

        // Dark mode changes the theme, which rebuilds every slot.
        harness.layoutRepository.update { layout ->
            val settings = layout.screens.single().settings.copy(darkMode = true, darkTheme = "oled")
            layout.copy(screens = layout.screens.map { it.copy(settings = settings) })
        }

        session.applyNightTheme()
        val documents = harness.sent<ServerMessage.Document>()

        assertFalse(documents.single { it.slot == Slot.ALERT }.wakeOnShow, "the silent alert stays silent")
        assertTrue(documents.single { it.slot == Slot.MAIN }.wakeOnShow, "the page keeps its own wake")
    }

    @Test
    fun manyPreviewsKeepAtMostOnePreviewJob() = runBlocking {
        session.greetPlayer()
        val jobsBefore = sessionJobs().size

        repeat(5) { session.showPreview(harness.screen.copy(name = "Preview $it")) }

        assertTrue(sessionJobs().size <= jobsBefore + 1, "jobs: ${sessionJobs().size}, before: $jobsBefore")
        assertTrue(sessionJobs().count { it.isActive } <= jobsBefore + 1)
    }

    @Test
    fun goingBackToPairingClosesTheAlertAndDropsThePreview() = runBlocking {
        val preview = Screen(id = "preview", name = "Preview", pages = harness.screen.pages)
        session.greetPlayer()
        session.showPreview(preview)
        session.showAlert(silentAlert)
        harness.socket.clearSent()

        // Removed in the editor: back to pairing.
        harness.context.playerRegistry.remove(SessionHarness.DEVICE_ID)
        session.greetPlayer()
        val unpairing = harness.socket.sent()

        assertTrue(unpairing.any { it is ServerMessage.Close && it.slot == Slot.ALERT }, "closes the alert: $unpairing")
        val firstClose = unpairing.indexOfFirst { it is ServerMessage.Close }
        assertTrue(firstClose < unpairing.indexOfFirst { it is ServerMessage.Welcome }, "closes before the code")

        // Paired again with its own screen.
        harness.context.playerRegistry.assignScreen(
            deviceId = SessionHarness.DEVICE_ID,
            screenId = harness.screen.id,
            tokenHash = PlayerTokens.hash(SessionHarness.TOKEN),
        )

        harness.socket.clearSent()
        session.completePairing(token = null)

        assertEquals(harness.screen.id, harness.sent<ServerMessage.Welcome>().single().screenId)
        val main = harness.sent<ServerMessage.Document>().single { it.slot == Slot.MAIN }

        harness.socket.clearSent()
        session.handlePlayerMessage(PlayerMessage.Action(Slot.MAIN, main.rev, ActionRef("alert", "close").encode()))

        assertTrue(harness.socket.sent().none { it is ServerMessage.Close }, "no stale alert to close")
    }

    @Suppress("UNCHECKED_CAST")
    private fun sessionJobs(): List<Job> {
        val field = PlayerSession::class.java.getDeclaredField("jobs").apply { isAccessible = true }

        return (field.get(session) as List<Job>).toList()
    }
}
