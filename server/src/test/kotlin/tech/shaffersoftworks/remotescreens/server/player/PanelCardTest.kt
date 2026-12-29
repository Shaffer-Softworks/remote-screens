package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A tile's card on an ESP32 panel, through the hub. */
class PanelCardTest {
    private val harnesses = mutableListOf<SessionHarness>()

    @After
    fun tearDown() = harnesses.forEach { it.close() }

    @Test
    fun aTapOpensTheCardWithAKeyBack() = withPlayer(PANEL) { harness ->
        val card = harness.openCard()

        assertTrue("_|close" in card.drawing())
        assertTrue("e:$SENSOR" in card.drawing() || SENSOR in card.drawing())
    }

    /** The panel has closed it already, so it is not told to, and may open it again. */
    @Test
    fun whatThePanelClosedOpensAgain() = withPlayer(PANEL) { harness ->
        val card = harness.openCard()
        harness.socket.receive(PlayerMessage.Action(Slot.OVERLAY, card.rev, "_|close"))
        harness.socket.clearSent()
        harness.openCard()

        assertEquals(emptyList(), harness.sent<ServerMessage.Close>())
    }

    @Test
    fun aPanelWithoutCardsHasNoTapForOne() {
        withPlayer(OLD_PANEL) { harness -> assertFalse("temp|card" in harness.main().drawing()) }
        withPlayer(PANEL) { harness -> assertTrue("temp|card" in harness.main().drawing()) }
    }

    private suspend fun SessionHarness.openCard(): ServerMessage.Document {
        socket.receive(PlayerMessage.Action(Slot.MAIN, main().rev, "temp|card"))
        waitUntil { sent<ServerMessage.Document>().any { it.slot == Slot.OVERLAY } }

        return sent<ServerMessage.Document>().last { it.slot == Slot.OVERLAY }
    }

    private fun withPlayer(capabilities: List<String>, test: suspend (SessionHarness) -> Unit) = runBlocking {
        val harness = SessionHarness(capabilities = capabilities).also(harnesses::add)
        val hub = PlayerHub(harness.context)
        harness.socket.receive(harness.hello)
        val serving = launch { hub.serve(harness.socket, remoteAddress = "test") }

        waitUntil { harness.sent<ServerMessage.Document>().isNotEmpty() }
        mains[harness] = harness.sent<ServerMessage.Document>().last { it.slot == Slot.MAIN }
        test(harness)
        harness.socket.hangUp()
        serving.join()
    }

    private val mains = mutableMapOf<SessionHarness, ServerMessage.Document>()

    private fun SessionHarness.main(): ServerMessage.Document = mains.getValue(this)

    private fun ServerMessage.Document.drawing(): String =
        Base64.getDecoder().decode(data).toString(Charsets.ISO_8859_1)

    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10.seconds) {
        while (!condition()) delay(10.milliseconds)
    }

    private companion object {
        const val SENSOR = SessionHarness.SENSOR
        val OLD_PANEL = listOf(Protocol.CAPABILITY_PANEL, Protocol.CAPABILITY_PANEL_SCROLL)
        val PANEL = OLD_PANEL + Protocol.CAPABILITY_PANEL_CARDS
    }
}
