package tech.shaffersoftworks.remotescreens.server.render.panels.music

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ControlVerb
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.EntityPresenter
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.bindEntity
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.time.Instant
import java.time.OffsetDateTime
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain

/** Now-playing vars and transport predictions for a Music Assistant tile. */
internal fun DocContext.bindMusicNowPlaying(tileId: String, entityId: String) {
    bindEntity(entityId)

    bindValues(entityId) { states ->
        val entityState = states[entityId]
        val artist = entityState?.mediaPlayer?.mediaArtist.orEmpty()
        val album = entityState?.mediaPlayer?.mediaAlbumName.orEmpty()

        val artistLine = artist.ifEmpty {
            i18n.state(Domain.MEDIA_PLAYER.value, entityState?.state ?: MediaPlayerState.OFF.wire)
        }

        val playing = entityState?.mediaPlayerState == MediaPlayerState.PLAYING
        val duration = entityState?.mediaPlayer?.mediaDuration
        val position = entityState.mediaPosition()
        val progress = mediaProgress(position, duration)

        listOf(
            VarValue.string(
                Vars.entity(entityId, "title"),
                entityState?.mediaPlayer?.mediaTitle ?: entityState?.name ?: "Nothing playing",
            ),
            VarValue.string(Vars.entity(entityId, "artist"), artistLine),
            VarValue.string(Vars.entity(entityId, "album"), album),
            VarValue.int(
                Vars.entity(entityId, "album_vis"),
                if (album.isNotBlank()) Vars.VISIBLE else Vars.GONE,
            ),
            VarValue.int(Vars.entity(entityId, "playing"), if (playing) Vars.VISIBLE else Vars.GONE),
            VarValue.int(
                Vars.entity(entityId, "notplaying"),
                if (playing) Vars.GONE else Vars.VISIBLE,
            ),
            VarValue.string(
                Vars.entity(entityId, "pos"),
                position?.let(::formatMusicTime) ?: "--:--",
            ),
            VarValue.string(
                Vars.entity(entityId, "dur"),
                duration?.let(::formatMusicTime) ?: "--:--",
            ),
            VarValue.float(Vars.entity(entityId, "progress"), progress),
            VarValue.float(
                Vars.entity(entityId, Vars.KEY_LEVEL),
                EntityPresenter.entityView(entityState, i18n).level ?: 0f,
            ),
        )
    }

    registerPrediction(ActionRef(tileId, "play_pause"), entityId)
    registerPrediction(ActionRef(tileId, ControlVerb.VOLUME), entityId)
    registerPrediction(ActionRef(tileId, "seek"), entityId)
}

/**
 * RPI's `NowPlayingTrackTime` re-anchors on the last `media_position` snapshot and adds
 * elapsed time while the player is playing. Home Assistant does not publish that attribute
 * on a timer; it sends `media_position` plus `media_position_updated_at` on start, pause,
 * seek, or track change. A later live `state_changed` also refreshes the timestamp, so
 * elapsed since that stamp is ~0 and this does not double-count.
 */
internal fun EntityState?.mediaPosition(now: Instant = Instant.now()): Double? {
    val reported = this?.mediaPlayer?.mediaPosition
    val updatedAt = this?.mediaPositionUpdatedAt()
    val isPlaying = this?.mediaPlayerState == MediaPlayerState.PLAYING

    val elapsedSeconds = if (isPlaying && reported != null && updatedAt != null) {
        (now.toEpochMilli() - updatedAt.toEpochMilli()).coerceAtLeast(0L) / Playhead.MS_PER_SECOND
    } else {
        0.0
    }

    val raw = reported?.plus(elapsedSeconds)
    val duration = this?.mediaPlayer?.mediaDuration

    return if (raw != null && duration != null && duration > 0.0) {
        minOf(raw, duration)
    } else {
        raw
    }
}

private fun EntityState.mediaPositionUpdatedAt(): Instant? {
    val stamp = mediaPlayer.mediaPositionUpdatedAt ?: return null

    return runCatching { OffsetDateTime.parse(stamp).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(stamp) }.getOrNull()
}

internal fun mediaProgress(position: Double?, duration: Double?): Float {
    if (position == null || duration == null || duration <= 0.0) return 0f

    return (position / duration).toFloat().coerceIn(0f, 1f)
}

internal fun formatMusicTime(seconds: Double): String {
    // Show completed seconds; rounding advances the counter halfway through each second.
    val total = seconds.toInt().coerceAtLeast(0)
    val minutes = total / MusicMetrics.SECONDS_PER_MINUTE
    val secs = total % MusicMetrics.SECONDS_PER_MINUTE

    return "$minutes:${secs.toString().padStart(2, '0')}"
}

private object Playhead {
    const val MS_PER_SECOND = 1000.0
}
