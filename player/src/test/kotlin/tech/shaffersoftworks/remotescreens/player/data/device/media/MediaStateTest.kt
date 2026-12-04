package tech.shaffersoftworks.remotescreens.player.data.device.media

import androidx.media3.common.Player
import tech.shaffersoftworks.remotescreens.shared.MediaState
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaStateTest {
    @Test
    fun `nothing loaded or played to the end is idle`() {
        assertEquals(MediaState.IDLE, mediaStateOf(playbackState = Player.STATE_IDLE, playWhenReady = true))
        assertEquals(MediaState.IDLE, mediaStateOf(playbackState = Player.STATE_ENDED, playWhenReady = true))
    }

    @Test
    fun `buffering counts as playing until it is paused`() {
        assertEquals(MediaState.PLAYING, mediaStateOf(playbackState = Player.STATE_BUFFERING, playWhenReady = true))
        assertEquals(MediaState.PLAYING, mediaStateOf(playbackState = Player.STATE_READY, playWhenReady = true))
        assertEquals(MediaState.PAUSED, mediaStateOf(playbackState = Player.STATE_READY, playWhenReady = false))
    }
}
