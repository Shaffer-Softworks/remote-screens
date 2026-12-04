package tech.shaffersoftworks.remotescreens.player.data.device.media

import androidx.media3.common.Player
import kotlinx.coroutines.flow.StateFlow
import tech.shaffersoftworks.remotescreens.shared.MediaState
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.TabletMedia

/** The tablet's speaker as a Home Assistant media player: what it is sent to play, and what it is doing. */
interface TabletSpeaker {
    /** What the speaker is doing, for Home Assistant; a new value on every change. */
    val status: StateFlow<TabletMedia>

    /** Carries out [command] from Home Assistant. */
    suspend fun handle(command: ServerMessage.Media)
}

/** Home Assistant's state for a player in [playbackState] that does or does not [playWhenReady]. */
internal fun mediaStateOf(playbackState: Int, playWhenReady: Boolean): MediaState = when {
    playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED -> MediaState.IDLE
    playWhenReady -> MediaState.PLAYING
    else -> MediaState.PAUSED
}
