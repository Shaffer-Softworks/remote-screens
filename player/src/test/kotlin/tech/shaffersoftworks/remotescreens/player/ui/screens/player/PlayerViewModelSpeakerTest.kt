package tech.shaffersoftworks.remotescreens.player.ui.screens.player

import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionRepository
import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionStatus
import tech.shaffersoftworks.remotescreens.shared.MediaAction
import tech.shaffersoftworks.remotescreens.shared.MediaState
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.TabletMedia
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verifyBlocking

class PlayerViewModelSpeakerTest : PlayerViewModelTestBase() {
    @Test
    fun `media from Home Assistant reaches the speaker`() {
        connectionState.value = ConnectionRepository.ConnectionState(1L, ConnectionStatus.CONNECTED)
        receive(ServerMessage.Welcome())
        val announce = ServerMessage.Media(action = MediaAction.ANNOUNCE, url = "http://ha.local:8123/tts.mp3")

        receive(announce)

        verifyBlocking(tabletSpeaker) { handle(announce) }
    }

    @Test
    fun `the speaker is reported once the tablet is paired, then on every change`() {
        connectionState.value = ConnectionRepository.ConnectionState(1L, ConnectionStatus.CONNECTED)
        receive(ServerMessage.Welcome(pairingCode = "123456"))
        verifyBlocking(connectionRepository, never()) { send(any<PlayerMessage.MediaStatus>()) }

        receive(ServerMessage.Welcome())
        verifyBlocking(connectionRepository) { send(PlayerMessage.MediaStatus(TabletMedia())) }

        val playing = TabletMedia(state = MediaState.PLAYING, title = "Radio", volume = 0.4f)
        speakerStatus.value = playing
        runCurrent()

        verifyBlocking(connectionRepository) { send(PlayerMessage.MediaStatus(playing)) }
    }
}
