package tech.shaffersoftworks.remotescreens.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What Home Assistant asks of a tablet's speaker, in [ServerMessage.Media]. */
@Serializable
enum class MediaAction {
    /** Plays the URL in place of whatever was playing. */
    @SerialName("play") PLAY,

    /** Plays the URL over the top, such as text to speech: other sound ducks, and paused media goes on after. */
    @SerialName("announce") ANNOUNCE,
    @SerialName("pause") PAUSE,
    @SerialName("resume") RESUME,
    @SerialName("stop") STOP,

    /** Sets the media volume, mute, or both. */
    @SerialName("volume") VOLUME,
}

/** The state of the tablet's speaker, as Home Assistant shows it. */
@Serializable
enum class MediaState {
    @SerialName("idle") IDLE,
    @SerialName("playing") PLAYING,
    @SerialName("paused") PAUSED,
}

/**
 * The tablet's speaker for Home Assistant: [state] of the media played with [MediaAction.PLAY], whether an
 * announcement is playing now, and the tablet's media [volume] (0 to 1) and [isMuted].
 */
@Serializable
data class TabletMedia(
    val state: MediaState = MediaState.IDLE,
    val title: String? = null,
    @SerialName("announcing") val isAnnouncing: Boolean = false,
    val volume: Float = 0f,
    @SerialName("muted") val isMuted: Boolean = false,
)
