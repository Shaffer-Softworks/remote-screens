package tech.shaffersoftworks.remotescreens.player.ui.screens.player

import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionRepository
import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionStatus
import tech.shaffersoftworks.remotescreens.player.data.screen.LastScreen
import tech.shaffersoftworks.remotescreens.player.data.screen.LastScreenRepository
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.VarValue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verifyBlocking

private fun savedDocument() = ServerMessage.Document(
    slot = Slot.MAIN,
    rev = 3,
    data = "AAAA",
    vars = listOf(VarValue.string(name = "light.kitchen", value = "off")),
    pageCount = 3,
)

/** The tablet keeps its last main screen on disk and shows it on start while the add-on is out of reach. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelLastScreenTest : PlayerViewModelTestBase() {
    private val saved = LastScreen(
        document = savedDocument(),
        values = listOf(VarValue.string(name = "light.kitchen", value = "on")),
        page = 2,
        bitmaps = emptyMap(),
    )

    override val lastScreenRepository: LastScreenRepository = mock {
        on { load() } doReturn saved
    }

    @Test
    fun `start shows the saved screen on its saved page without the connecting panel`() {
        runCurrent()

        val state = viewModel.viewState.value
        assertTrue(state.remoteScreen.hasMainDocument)
        assertEquals(2, state.remoteScreen.page)
        assertEquals("on", state.remoteScreen.values.values.single().value)
        assertNull(state.infoPanel)
    }

    @Test
    fun `the saved screen shows the disconnected notice when the add-on cannot be reached`() {
        runCurrent()
        connectionState.value = ConnectionRepository.ConnectionState(1L, ConnectionStatus.DISCONNECTED)
        runCurrent()

        assertEquals(InfoPanelState.Disconnected, viewModel.viewState.value.infoPanel)
        assertTrue(viewModel.viewState.value.remoteScreen.hasMainDocument)
    }

    @Test
    fun `a main document from the add-on is saved`() {
        runCurrent()
        val document = savedDocument().copy(rev = 4)
        receive(document)

        verifyBlocking(lastScreenRepository) { saveDocument(document) }
    }

    @Test
    fun `an alert document is not saved`() {
        runCurrent()
        receive(savedDocument().copy(slot = Slot.ALERT))

        verifyBlocking(lastScreenRepository, never()) { saveDocument(any()) }
    }

    @Test
    fun `its own add-on asking to pair forgets the saved screen`() {
        runCurrent()
        receive(ServerMessage.Welcome(pairingCode = "123456", serverId = PAIRED_SERVER_ID))

        verifyBlocking(lastScreenRepository) { clear() }
    }

    @Test
    fun `another server asking to pair keeps the saved screen`() {
        runCurrent()
        receive(ServerMessage.Welcome(pairingCode = "123456", serverId = "test-addon"))

        verifyBlocking(lastScreenRepository, never()) { clear() }
    }
}
