package tech.shaffersoftworks.remotescreens.server.feature.music

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerVolumeStep
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.call
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * Taps on a music tile: browse type, listen mode, loading more rows, clearing the queue, playing or queueing a
 * row, and volume. A tap on a tile with no player is ignored. Transport keys (play, pause, next) are the media
 * player catalogue's actions, which [tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter] calls.
 */
class MusicActions(
    private val homeAssistant: HomeAssistant,
    private val music: MusicData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(
        Verb.BROWSE_TYPE,
        Verb.LISTEN_MODE,
        Verb.LOAD_MORE,
        Verb.CLEAR_QUEUE,
        Verb.PLAY_URI,
        Verb.ENQUEUE_URI,
        Verb.VOLUME_UP,
        Verb.VOLUME_DOWN,
    )

    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val tileId = tap.target.tileId
        val entityId = tap.target.entityId ?: return TapOutcome.Ignored
        val arg = tap.ref.arg

        return when (verb) {
            Verb.BROWSE_TYPE -> {
                tap.panels.music.setBrowseType(tileId, arg)
                TapOutcome.Rebuild
            }
            Verb.LISTEN_MODE -> {
                tap.panels.music.setListenMode(tileId, arg)
                TapOutcome.Rebuild
            }
            Verb.LOAD_MORE -> loadMore(tap = tap, entityId = entityId)
            Verb.CLEAR_QUEUE -> {
                music.client.clearPlaylist(entityId)
                music.invalidate(playerEntityId = entityId)
                TapOutcome.Rebuild
            }
            Verb.PLAY_URI -> playUri(entityId = entityId, uri = arg, enqueue = ENQUEUE_PLAY)
            Verb.ENQUEUE_URI -> playUri(entityId = entityId, uri = arg, enqueue = ENQUEUE_ADD)
            Verb.VOLUME_UP -> volume(entityId, isUp = true)
            Verb.VOLUME_DOWN -> volume(entityId, isUp = false)
            else -> TapOutcome.Ignored
        }
    }

    private suspend fun loadMore(tap: FeatureTap, entityId: String): TapOutcome {
        val configEntryId = tap.target.tile?.options?.get("config_entry_id")
            ?: music.client.configEntryIdForEntity(entityId)
            ?: return TapOutcome.Failed("No Music Assistant config entry")

        music.loadMoreBrowse(ui = tap.panels.music, tileId = tap.target.tileId, configEntryId = configEntryId)

        return TapOutcome.Rebuild
    }

    private suspend fun playUri(entityId: String, uri: String, enqueue: String): TapOutcome {
        val ok = music.client.playMediaUri(playerEntityId = entityId, uri = uri, enqueue = enqueue)

        if (!ok) {
            val message = if (enqueue == ENQUEUE_ADD) "Could not add to queue" else "Could not start playback"

            return TapOutcome.Failed(message)
        }

        music.invalidate(playerEntityId = entityId)

        return TapOutcome.Rebuild
    }

    private suspend fun volume(entityId: String, isUp: Boolean): TapOutcome {
        homeAssistant.call(MediaPlayerVolumeStep(EntityId(entityId), isUp = isUp))

        return TapOutcome.Done
    }

    private companion object {
        const val ENQUEUE_PLAY = "play"
        const val ENQUEUE_ADD = "add"
    }
}
