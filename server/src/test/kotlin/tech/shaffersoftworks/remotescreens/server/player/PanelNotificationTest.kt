package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertButton
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.NotificationButton
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Banners and alerts on an ESP32 panel, through the hub: what it is sent, and what the log says became of it. */
class PanelNotificationTest {
    private val harnesses = mutableListOf<SessionHarness>()
    private val banner = NotificationRequest(title = "Laundry", message = "The washer is done", all = true)
    private val alert = NotificationRequest(
        title = "Leak",
        all = true,
        presentation = "alert",
        timeout = 0,
        wake = true,
    )

    @After
    fun tearDown() = harnesses.forEach { it.close() }

    @Test
    fun aBannerComesDrawnAndItsButtonIsLogged() = withPlayer(PANEL) { hub, harness ->
        val withButton = banner.copy(buttons = listOf(NotificationButton(title = "Snooze")))

        assertEquals(DeliveryStatus.SENT.wire, hub.notify(withButton).devices.single().status)

        val shown = harness.sent<ServerMessage.NotificationBanner>().single()
        val drawing = Base64.getDecoder().decode(assertNotNull(shown.document)).toString(Charsets.ISO_8859_1)
        assertTrue("The washer is done" in drawing)

        harness.socket.receive(PlayerMessage.NotificationAction(id = shown.id, button = 0))
        waitUntil { hub.lastStatus() == TabletStatus.PRESSED }
    }

    @Test
    fun aTabletStillDrawsItsOwnBanner() = withPlayer(listOf(Protocol.CAPABILITY_NOTIFICATIONS)) { hub, harness ->
        hub.notify(banner)

        assertNull(harness.sent<ServerMessage.NotificationBanner>().single().document)
    }

    @Test
    fun anAlertFillsThePanelAndClosesWithItsButton() = withPlayer(PANEL) { hub, harness ->
        assertEquals(DeliveryStatus.SENT.wire, hub.notify(alert).devices.single().status)

        val shown = harness.sent<ServerMessage.Document>().single { it.slot == Slot.ALERT }
        assertTrue(harness.sent<ServerMessage.Wake>().single().awake)

        harness.socket.receive(PlayerMessage.Action(Slot.ALERT, shown.rev, "alert|button|0"))
        waitUntil { hub.lastStatus() == TabletStatus.ACKNOWLEDGED }
        assertEquals(Slot.ALERT, harness.sent<ServerMessage.Close>().single().slot)
    }

    @Test
    fun aPanelWithAnOlderProgramIsNeverLoggedAsReached() = withPlayer(OLD_PANEL) { hub, harness ->
        harness.socket.clearSent()

        assertEquals(DeliveryStatus.UNSUPPORTED.wire, hub.notify(banner).devices.single().status)
        assertEquals(DeliveryStatus.UNSUPPORTED.wire, hub.notify(alert).devices.single().status)

        hub.showAlert(Alert(title = "Doorbell", buttons = listOf(AlertButton("Open"))))
        assertEquals(TabletStatus.UNSUPPORTED, hub.lastStatus())
        assertEquals(emptyList(), harness.socket.sent())
    }

    @Test
    fun whatComesWhileTheBoardIsAwayWaitsForIt() = withPlayer(PANEL) { hub, harness ->
        hub.notifications.setBoardAway(SessionHarness.DEVICE_ID, isAway = true)
        harness.socket.clearSent()

        assertEquals(DeliveryStatus.QUEUED.wire, hub.notify(alert).devices.single().status)
        hub.showAlert(Alert(title = "Doorbell"))
        assertEquals(TabletStatus.OFFLINE, hub.lastStatus())
        assertEquals(emptyList(), harness.socket.sent())

        hub.notifications.setBoardAway(SessionHarness.DEVICE_ID, isAway = false)
        assertEquals(1, harness.sent<ServerMessage.Document>().count { it.slot == Slot.ALERT })

        // Told again that it is there, it gets nothing twice.
        hub.notifications.setBoardAway(SessionHarness.DEVICE_ID, isAway = false)
        assertEquals(1, harness.sent<ServerMessage.Document>().count { it.slot == Slot.ALERT })
    }

    private fun withPlayer(
        capabilities: List<String>,
        test: suspend (PlayerHub, SessionHarness) -> Unit,
    ) = runBlocking {
        val harness = SessionHarness(capabilities = capabilities).also(harnesses::add)
        val hub = PlayerHub(harness.context)
        harness.socket.receive(harness.hello)
        val serving = launch { hub.serve(harness.socket, remoteAddress = "test") }

        waitUntil { harness.sent<ServerMessage.Document>().isNotEmpty() }
        test(hub, harness)
        harness.socket.hangUp()
        serving.join()
    }

    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10.seconds) {
        while (!condition()) delay(10.milliseconds)
    }

    private fun PlayerHub.lastStatus(): TabletStatus = notifications.log.list().first().deliveries.single().status

    private companion object {
        val OLD_PANEL = listOf(Protocol.CAPABILITY_PANEL, Protocol.CAPABILITY_PANEL_SCROLL)
        val PANEL = OLD_PANEL + Protocol.CAPABILITY_NOTIFICATIONS
    }
}
