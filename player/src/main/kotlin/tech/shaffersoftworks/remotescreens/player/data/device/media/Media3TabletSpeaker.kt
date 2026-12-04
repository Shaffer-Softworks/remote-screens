package tech.shaffersoftworks.remotescreens.player.data.device.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tech.shaffersoftworks.remotescreens.player.data.device.assist.PlaybackEnd
import tech.shaffersoftworks.remotescreens.player.di.IoScope
import tech.shaffersoftworks.remotescreens.player.di.MainDispatcher
import tech.shaffersoftworks.remotescreens.shared.MediaAction
import tech.shaffersoftworks.remotescreens.shared.MediaState
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.TabletMedia
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.minutes

/**
 * Plays what Home Assistant sends on the media stream. Media takes audio focus like any music app, so Assist
 * and calls pause it. An announcement plays over it with transient focus that ducks it, then lets it carry on.
 * Volume and mute are the tablet's own media volume, so the side keys and Home Assistant agree.
 */
@Singleton
class Media3TabletSpeaker @Inject constructor(
    @ApplicationContext private val context: Context,
    @MainDispatcher private val main: CoroutineDispatcher,
    @IoScope private val scope: CoroutineScope,
) : TabletSpeaker {
    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)
    private val _status = MutableStateFlow(TabletMedia())
    override val status: StateFlow<TabletMedia> = _status.asStateFlow()

    private var media: ExoPlayer? = null
    private var title: String? = null
    private var announcement: Job? = null
    private var isAnnouncing = false

    init {
        scope.launch(main) {
            publish()
            volumeChanges().collect { publish() }
        }
    }

    override suspend fun handle(command: ServerMessage.Media) {
        withContext(main) {
            when (command.action) {
                MediaAction.PLAY -> command.url?.let { url -> play(url = url, title = command.title) }
                MediaAction.ANNOUNCE -> command.url?.let(::announce)
                MediaAction.PAUSE -> media?.pause()
                MediaAction.RESUME -> media?.play()
                MediaAction.STOP -> stop()
                MediaAction.VOLUME -> setVolume(level = command.volume, isMuted = command.isMuted)
            }

            publish()
        }
    }

    private fun play(url: String, title: String?) {
        val player = media ?: newMediaPlayer().also { media = it }
        this.title = title
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.play()
    }

    private fun newMediaPlayer(): ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(mediaAttributes(), true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
        .also { player -> player.addListener(MediaListener()) }

    private fun stop() {
        announcement?.cancel()
        media?.release()
        media = null
        title = null
    }

    private fun announce(url: String) {
        announcement?.cancel()
        announcement = scope.launch(main) { playAnnouncement(url) }
    }

    private suspend fun playAnnouncement(url: String) {
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(announcementPlatformAttributes())
            .build()

        audioManager.requestAudioFocus(focus)
        val player = ExoPlayer.Builder(context).setWakeMode(C.WAKE_MODE_NETWORK).build()
        player.setAudioAttributes(announcementAttributes(), false)
        isAnnouncing = true
        publish()

        try {
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.play()
            awaitEnd(player)
        } finally {
            player.release()
            audioManager.abandonAudioFocusRequest(focus)
            isAnnouncing = false
            publish()
        }
    }

    /** Returns once the announcement has been heard, or after [ANNOUNCEMENT_LIMIT]. */
    private suspend fun awaitEnd(player: ExoPlayer) = coroutineScope {
        val done = CompletableDeferred<Unit>()
        val listener = PlaybackEnd(done = done, scope = this)
        player.addListener(listener)

        try {
            withTimeoutOrNull(ANNOUNCEMENT_LIMIT) { done.await() }
        } finally {
            player.removeListener(listener)
            coroutineContext.cancelChildren()
        }
    }

    private fun setVolume(level: Float?, isMuted: Boolean?) {
        runCatching {
            level?.let {
                val steps = audioManager.getStreamMaxVolume(STREAM)
                audioManager.setStreamVolume(STREAM, (it.coerceIn(0f, 1f) * steps).roundToInt(), 0)
            }

            isMuted?.let {
                val direction = if (it) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
                audioManager.adjustStreamVolume(STREAM, direction, 0)
            }
        }.onFailure { error -> Timber.w(error, "The tablet refused a volume change") }
    }

    private fun publish() {
        val player = media
        val steps = audioManager.getStreamMaxVolume(STREAM).coerceAtLeast(1)

        _status.value = TabletMedia(
            state = player?.let { mediaStateOf(it.playbackState, it.playWhenReady) } ?: MediaState.IDLE,
            title = title.takeIf { player != null },
            isAnnouncing = isAnnouncing,
            volume = audioManager.getStreamVolume(STREAM).toFloat() / steps,
            isMuted = audioManager.isStreamMute(STREAM),
        )
    }

    /** The media volume changed, from the side keys or anything else. */
    private fun volumeChanges() = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }

        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(VOLUME_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        awaitClose { context.unregisterReceiver(receiver) }
    }

    private inner class MediaListener : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()

        override fun onPlayerError(error: PlaybackException) {
            Timber.w(error, "Home Assistant media failed to play")
            stop()
            publish()
        }
    }

    private companion object {
        const val STREAM = AudioManager.STREAM_MUSIC

        /** Not in the SDK, but sent by every Android version for a stream volume change. */
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        val ANNOUNCEMENT_LIMIT = 5.minutes
    }
}

private fun mediaAttributes(): AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_MEDIA)
    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
    .build()

private fun announcementAttributes(): AudioAttributes = AudioAttributes.Builder()
    .setUsage(C.USAGE_ASSISTANT)
    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
    .build()

private fun announcementPlatformAttributes(): android.media.AudioAttributes = android.media.AudioAttributes.Builder()
    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()
