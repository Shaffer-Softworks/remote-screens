package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.runBlocking
import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.LayoutData
import tech.shaffersoftworks.remotescreens.shared.NotificationButton
import tech.shaffersoftworks.remotescreens.shared.NotificationDelivery
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.Screen
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NotificationServiceTest {
    private class FakeTablet(
        override val deviceId: String,
        override val screenId: String?,
        private val status: DeliveryStatus = DeliveryStatus.SENT,
        private val fails: Boolean = false,
        private val failsOn: Set<String> = emptySet(),
    ) : NotificationTarget {
        val received = mutableListOf<NotificationRequest>()

        val logIds = mutableListOf<String?>()

        override suspend fun deliverNotification(request: NotificationRequest, logId: String?): DeliveryStatus {
            check(!fails && request.title !in failsOn) { "socket closed" }
            received += request
            logIds += logId

            return status
        }
    }

    private val layout = LayoutData(
        screens = listOf(Screen(id = "home", name = "Home"), Screen(id = "office", name = "Office")),
        players = listOf(
            PlayerRecord("hall", "Hallway", screenId = "home"),
            PlayerRecord("desk", "Desk", screenId = "office"),
            PlayerRecord("new", "Unpaired"),
        ),
    )

    private val service = NotificationService(layout = { layout })

    @Test
    fun anOfflinePlayerIsQueuedThenGetsItOnConnect() = runBlocking {
        val request = NotificationRequest("Laundry", targets = listOf("hall"))

        val result = service.notify(request) { null }

        assertEquals(listOf(NotificationDelivery("hall", "Hallway", DeliveryStatus.QUEUED)), result.devices)

        val hall = FakeTablet("hall", "home")
        service.deliverQueued(hall)

        assertEquals(listOf(request), hall.received)

        service.deliverQueued(hall)

        assertEquals(1, hall.received.size)
    }

    @Test
    fun aQueuedNotificationThatCannotBeShownIsNotLoggedAsSent() = runBlocking {
        service.notify(banner) { null }
        service.deliverQueued(FakeTablet("hall", "home", status = DeliveryStatus.UNSUPPORTED))

        assertEquals(TabletStatus.UNSUPPORTED, service.log.list().single().deliveries.single().status)
    }

    private val banner = NotificationRequest("Laundry", targets = listOf("hall"))
    private val alert = NotificationRequest("Leak", targets = listOf("hall"), presentation = "alert")

    @Test
    fun aFailedDeliveryOnConnectKeepsEverythingForTheNextConnect() = runBlocking {
        service.notify(banner) { null }
        service.notify(alert) { null }

        service.deliverQueued(FakeTablet("hall", "home", fails = true))
        val next = FakeTablet("hall", "home")
        service.deliverQueued(next)
        service.deliverQueued(next)

        assertEquals(listOf(banner, alert), next.received)
    }

    @Test
    fun aPartlyFailedDeliveryKeepsOnlyWhatWasNotDelivered() = runBlocking {
        service.notify(banner) { null }
        service.notify(alert) { null }

        val first = FakeTablet("hall", "home", failsOn = setOf("Leak"))
        service.deliverQueued(first)
        val next = FakeTablet("hall", "home")
        service.deliverQueued(next)

        assertEquals(listOf(banner), first.received)
        assertEquals(listOf(alert), next.received)
    }

    @Test
    fun anUnpairedSessionKeepsItsQueue() = runBlocking {
        val request = NotificationRequest("Laundry", targets = listOf("hall"))
        service.notify(request) { null }

        val pairing = FakeTablet("hall", screenId = null)
        service.deliverQueued(pairing)
        val paired = FakeTablet("hall", "home")
        service.deliverQueued(paired)

        assertTrue(pairing.received.isEmpty())
        assertEquals(listOf(request), paired.received)
    }

    @Test
    fun aConnectedPlayerGetsItNowWithItsOwnStatus() = runBlocking {
        val hall = FakeTablet("hall", "home")
        val desk = FakeTablet("desk", "office", status = DeliveryStatus.UNSUPPORTED)
        val online = mapOf("hall" to hall, "desk" to desk)

        val result = service.notify(NotificationRequest("Doorbell", all = true), connected = online::get)

        assertEquals(
            listOf(DeliveryStatus.SENT.wire, DeliveryStatus.UNSUPPORTED.wire),
            result.devices.map { it.status },
        )

        assertEquals(1, hall.received.size)
    }

    @Test
    fun aSendThatThrowsIsFailed() = runBlocking {
        val broken = FakeTablet("hall", "home", fails = true)

        val result = service.notify(NotificationRequest("Doorbell", targets = listOf("home"))) { broken }

        assertEquals(DeliveryStatus.FAILED.wire, result.devices.single().status)
    }

    @Test
    fun aSessionOnAnotherScreenThanSavedIsQueued() = runBlocking {
        val stale = FakeTablet("hall", "office")

        val result = service.notify(NotificationRequest("Doorbell", targets = listOf("hall"))) { stale }

        assertEquals(DeliveryStatus.QUEUED.wire, result.devices.single().status)
        assertTrue(stale.received.isEmpty())
    }

    @Test
    fun unknownAndUnpairedTargetsAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            runBlocking { service.notify(NotificationRequest("Hi", targets = listOf("nowhere"))) { null } }
        }

        assertFailsWith<IllegalArgumentException> {
            runBlocking { service.notify(NotificationRequest("Hi", targets = listOf("new"))) { null } }
        }
    }

    @Test
    fun anAlertThatStaysUntilAcknowledgedGetsAnAcknowledgeButton() {
        val alert = NotificationRequest("Leak", presentation = "alert", timeout = 0, all = true).toAlert()

        assertEquals(listOf("Acknowledge"), alert.buttons.map { it.title })
        assertEquals("acknowledge", alert.buttons.single().action)
    }

    @Test
    fun aBannerKeepsItsOwnButtonsAndTimeout() {
        val request = NotificationRequest(
            "Laundry",
            all = true,
            buttons = listOf(NotificationButton(title = "Done", action = "done")),
        )

        val alert = request.toAlert()

        assertEquals(listOf("Done"), alert.buttons.map { it.title })
        assertEquals(10, alert.timeout)
    }

    @Test
    fun aBannerWithNoButtonsHasNone() {
        assertTrue(NotificationRequest("Laundry", all = true).toAlert().buttons.isEmpty())
    }

    @Test
    fun aQueuedCopyANewerOneReplacesIsLoggedAsReplaced() = runBlocking {
        service.notify(NotificationRequest("Fridge door closed", targets = listOf("hall"))) { null }
        service.notify(NotificationRequest("Fridge door closed again", targets = listOf("hall"))) { null }

        val statuses = service.log.list().associate { it.title to it.delivery("hall")?.status }

        assertEquals(TabletStatus.REPLACED, statuses["Fridge door closed"])
        assertEquals(TabletStatus.QUEUED, statuses["Fridge door closed again"])
    }
}
