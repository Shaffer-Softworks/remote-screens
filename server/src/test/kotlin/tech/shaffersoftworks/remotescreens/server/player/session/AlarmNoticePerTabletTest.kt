package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.player.PlayerSession
import tech.shaffersoftworks.remotescreens.server.player.PlayerTokens
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.PAIRING_CODE
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.SCREEN
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.TOKEN
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** RPI's alarm dialog belongs to the tablet that tapped: two tablets on one screen, a wrong pin on one of them. */
class AlarmNoticePerTabletTest {
    private val harness = SessionHarness(screen = SCREEN.copy(pages = SCREEN.pages + DemoLayout.alarmPage()))
    private val tabletA = harness.session
    private val socketB = FakePlayerSocket()

    private val tabletB: PlayerSession by lazy {
        harness.layoutRepository.update { layout ->
            layout.copy(
                players = layout.players + PlayerRecord(
                    deviceId = OTHER_DEVICE_ID,
                    name = "Kitchen",
                    screenId = SCREEN.id,
                    tokenHash = PlayerTokens.hash(TOKEN),
                ),
            )
        }

        PlayerSession(
            socket = socketB,
            hello = harness.hello.copy(deviceId = OTHER_DEVICE_ID, deviceName = "Kitchen"),
            context = harness.context,
            newPairingCode = { PAIRING_CODE },
        )
    }

    @After
    fun tearDown() {
        tabletB.stop()
        harness.close()
    }

    private fun mainDocuments(socket: FakePlayerSocket): List<ServerMessage.Document> =
        socket.sent().filterIsInstance<ServerMessage.Document>().filter { it.slot == Slot.MAIN }

    private fun ServerMessage.Document.showsDialog(): Boolean =
        DISMISS_KEY in String(Base64.getDecoder().decode(data), Charsets.ISO_8859_1)

    private suspend fun tap(session: PlayerSession, socket: FakePlayerSocket, ref: String) {
        session.handlePlayerMessage(
            PlayerMessage.Action(slot = Slot.MAIN, rev = mainDocuments(socket).last().rev, metadata = ref),
        )
    }

    /** Waits for the main document after [count] of them, as a rebuild may finish after the tap returns. */
    private suspend fun awaitDocument(socket: FakePlayerSocket, count: Int): ServerMessage.Document =
        withTimeout(TIMEOUT_MS) {
            while (mainDocuments(socket).size <= count) delay(POLL_MS)

            mainDocuments(socket).last()
        }

    @Test
    fun aWrongPinOpensTheDialogOnlyOnTheTabletThatTyped() = runBlocking {
        tabletA.greetPlayer()
        tabletB.greetPlayer()
        val documentsOnB = mainDocuments(socketB).size
        assertFalse(mainDocuments(socketB).last().showsDialog())

        for (digit in "123") tap(tabletA, harness.socket, ActionRef("a1", "code_digit", digit.toString()).encode())

        val documentsOnA = mainDocuments(harness.socket).size
        tap(tabletA, harness.socket, ActionRef("a1", "alarm_arm", "arm_home").encode())

        assertTrue(awaitDocument(harness.socket, documentsOnA).showsDialog(), "tablet A shows Invalid Pin")
        assertEquals(documentsOnB, mainDocuments(socketB).size, "tablet B is not rebuilt for A's dialog")

        tap(tabletB, socketB, ActionRef("a1", "alarm_zone", "alarm_control_panel.basement").encode())
        assertFalse(awaitDocument(socketB, documentsOnB).showsDialog(), "tablet B's own rebuild has no dialog")

        val beforeDismiss = mainDocuments(harness.socket).size
        tap(tabletA, harness.socket, ActionRef("a1", "alarm_dismiss").encode())
        assertFalse(awaitDocument(harness.socket, beforeDismiss).showsDialog(), "dismissing closes it on A")
    }

    private companion object {
        const val OTHER_DEVICE_ID = "kitchen"
        const val DISMISS_KEY = "a1|alarm_dismiss|"
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L
    }
}
