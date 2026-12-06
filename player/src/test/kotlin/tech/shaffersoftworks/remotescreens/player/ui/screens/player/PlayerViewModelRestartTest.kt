package tech.shaffersoftworks.remotescreens.player.ui.screens.player

import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionRepository
import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionStatus
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerViewModelRestartTest : PlayerViewModelTestBase() {
    @Test
    fun `a restart from Home Assistant asks the screen to restart the app`() {
        connectionState.value = ConnectionRepository.ConnectionState(1L, ConnectionStatus.CONNECTED)
        receive(ServerMessage.Welcome())
        val collected = mutableListOf<PlayerEvent>()
        val job = CoroutineScope(testDispatcher).launch { viewModel.events.collect { collected += it } }

        receive(ServerMessage.Restart)
        runCurrent()
        job.cancel()

        assertTrue(PlayerEvent.RestartApp in collected)
    }
}
