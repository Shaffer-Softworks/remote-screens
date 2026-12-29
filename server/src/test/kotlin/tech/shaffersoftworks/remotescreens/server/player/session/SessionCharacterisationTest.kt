package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.player.PlayerHub
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.DEVICE_ID
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.LIGHT
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.PAIRING_CODE
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.SENSOR
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a session sends, pinned while its state and helpers were split out of `PlayerSession`. Each test drives a real
 * [tech.shaffersoftworks.remotescreens.server.player.PlayerSession] through [SessionHarness].
 */
class SessionCharacterisationTest {
    private var harness = SessionHarness()

    @After
    fun tearDown() = harness.close()

    private fun mainDocument(): ServerMessage.Document =
        harness.sent<ServerMessage.Document>().last { it.slot == Slot.MAIN }

    @Test
    fun aPairedHelloIsWelcomedWithItsScreenThenGetsItsDocument() = runBlocking {
        harness.session.greetPlayer()
        val sent = harness.socket.sent()

        val welcome = sent.filterIsInstance<ServerMessage.Welcome>().single()
        assertEquals("home", welcome.screenId)
        assertEquals(SessionHarness.SERVER_ID, welcome.serverId)
        assertNull(welcome.pairingCode)

        val document = sent.filterIsInstance<ServerMessage.Document>().single()
        assertEquals(Slot.MAIN, document.slot)
        assertTrue(sent.indexOf(welcome) < sent.indexOf(document))
        assertEquals("home", harness.session.screenId)
        assertNull(harness.session.pairingCode)
    }

    @Test
    fun anUnpairedHelloGetsAPairingCodeAndNoDocument() = runBlocking {
        harness.close()
        harness = SessionHarness(isPaired = false)

        harness.session.greetPlayer()

        val welcome = harness.sent<ServerMessage.Welcome>().single()
        assertEquals(PAIRING_CODE, welcome.pairingCode)
        assertEquals(SessionHarness.SERVER_ID, welcome.serverId)
        assertTrue(harness.sent<ServerMessage.Document>().isEmpty())
        assertNull(harness.session.screenId)
        assertEquals(PAIRING_CODE, harness.session.pairingCode)
    }

    /** The tablet shows what comes last, and a tap on an older one is ignored. A large one takes longer to pack. */
    @Test
    fun aSmallDocumentDoesNotOvertakeALargeOne() = runBlocking {
        val small = harness.screen
        val large = small.copy(pages = List(LARGE_PAGES) { small.pages.single().copy(id = "page-$it") })
        harness.session.greetPlayer()

        repeat(ROUNDS) {
            val first = launch(Dispatchers.Default) { harness.session.showPreview(large) }
            val second = launch(Dispatchers.Default) { harness.session.showPreview(small) }

            joinAll(first, second)
        }

        val revisions = harness.sent<ServerMessage.Document>().map { it.rev }
        assertTrue(revisions.size > ROUNDS)
        assertEquals(revisions.sorted(), revisions)
    }

    @Test
    fun aStateChangeSendsVarsAndNoNewDocument() = runBlocking {
        harness.session.greetPlayer()
        harness.socket.clearSent()

        harness.homeAssistant.set(SENSOR, "31.5")
        harness.session.applyStateChange(harness.homeAssistant.states.value)
        val sent = harness.socket.sent()

        assertTrue(sent.none { it is ServerMessage.Document }, "a value change must not rebuild: $sent")
        val vars = sent.filterIsInstance<ServerMessage.Vars>().flatMap { it.vars }
        assertTrue(vars.any { "31.5" in it.value }, "the new reading goes out as a var: $vars")
    }

    @Test
    fun aTapOnALightCallsHomeAssistant() = runBlocking {
        harness.session.greetPlayer()
        val document = mainDocument()

        harness.session.handlePlayerMessage(
            PlayerMessage.Action(
                slot = Slot.MAIN,
                rev = document.rev,
                metadata = ActionRef("lamp", "toggle").encode(),
            ),
        )

        val call = harness.homeAssistant.calls.single()
        assertEquals("light", call.first)
        assertEquals("toggle", call.second)
        assertTrue(LIGHT in call.third.toString())
    }

    @Test
    fun textForAFieldTheDocumentDoesNotHaveIsIgnored() = runBlocking {
        harness.session.greetPlayer()
        val document = mainDocument()

        harness.session.handlePlayerMessage(
            PlayerMessage.TextInput(
                slot = Slot.MAIN,
                rev = document.rev,
                metadata = ActionRef("lamp", "toggle").encode(),
                text = "on",
            ),
        )

        assertTrue(harness.homeAssistant.calls.isEmpty())
    }

    @Test
    fun aTapOnAnOldRevisionIsIgnored() = runBlocking {
        harness.session.greetPlayer()
        val document = mainDocument()

        harness.session.handlePlayerMessage(
            PlayerMessage.Action(
                slot = Slot.MAIN,
                rev = document.rev - 1,
                metadata = ActionRef("lamp", "toggle").encode(),
            ),
        )

        assertTrue(harness.homeAssistant.calls.isEmpty())
    }

    @Test
    fun aBannerNotificationIsSentAsABanner() = runBlocking {
        harness.session.greetPlayer()
        harness.socket.clearSent()

        val status = harness.session.deliverNotification(NotificationRequest("Laundry", all = true))

        assertEquals(DeliveryStatus.SENT, status)
        assertEquals("Laundry", harness.sent<ServerMessage.NotificationBanner>().single().title)
        assertTrue(harness.sent<ServerMessage.Document>().isEmpty())
    }

    @Test
    fun anAlertNotificationOpensTheAlertSlotAndCloses() = runBlocking {
        harness.session.greetPlayer()
        harness.socket.clearSent()

        harness.session.deliverNotification(NotificationRequest("Leak", all = true, presentation = "alert"))

        val alert = harness.sent<ServerMessage.Document>().single()
        assertEquals(Slot.ALERT, alert.slot)

        harness.socket.clearSent()
        harness.session.closeOverlaysAndBanner()
        val closes = harness.socket.sent()

        assertTrue(closes.any { it is ServerMessage.NotificationClear })
        assertTrue(closes.any { it is ServerMessage.Close && it.slot == Slot.ALERT }, "closes the alert: $closes")
    }

    @Test
    fun anOlderTabletGetsOnlyAWakingAlert() = runBlocking {
        harness.close()
        harness = SessionHarness(capabilities = emptyList())
        harness.session.greetPlayer()

        assertEquals(
            DeliveryStatus.UNSUPPORTED,
            harness.session.deliverNotification(NotificationRequest("Laundry", all = true)),
        )

        assertEquals(
            DeliveryStatus.SENT,
            harness.session.deliverNotification(
                NotificationRequest("Leak", all = true, presentation = "alert", wake = true),
            ),
        )
    }

    @Test
    fun aDisconnectThroughTheHubMarksThePlayerOfflineAndSeen() = runBlocking {
        val hub = PlayerHub(harness.context)
        harness.socket.receive(harness.hello)
        harness.socket.hangUp()

        hub.serve(harness.socket, remoteAddress = "test")

        val status = hub.playerStatuses().single { it.deviceId == DEVICE_ID }
        assertFalse(status.isOnline)
        assertTrue(status.lastSeen > 0)
        assertNotNull(harness.sent<ServerMessage.Welcome>().singleOrNull())
        assertEquals(Slot.MAIN, harness.sent<ServerMessage.Document>().single().slot)
    }

    private companion object {
        const val ROUNDS = 40
        const val LARGE_PAGES = 40
    }
}
