package tech.shaffersoftworks.remotescreens.server.feature.music

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.shared.Tile
import java.util.concurrent.ConcurrentHashMap

private const val CONFIG_ENTRY_TTL_MS = 10 * 60_000L
private const val QUEUE_TTL_MS = 30_000L

/** What the music tiles of one screen draw, keyed by tile id. Copied into `RenderData` for one render. */
data class MusicPayload(
    val browse: Map<String, List<MusicListRow>> = emptyMap(),
    val queue: Map<String, MusicQueueSnapshot> = emptyMap(),
    val configEntries: Map<String, String> = emptyMap(),
    val ui: Map<String, MusicUiState> = emptyMap(),
    val hasMore: Map<String, Boolean> = emptyMap(),
)

/**
 * The music feature's data: the [client] for Music Assistant, the tiles' [ui] state, and what is fetched for them.
 * `RenderDataRepository` asks it for a screen's [payload]; [MusicActions] changes it when a music key is tapped.
 *
 * One instance serves the whole add-on, so every tablet shares it (see [MusicUiStore]). Kept in memory:
 * - each player's Music Assistant config entry, 10 minutes
 * - each player's queue, 30 seconds or until [invalidate]
 * - each tile's browse rows, until the browse type changes or [invalidate] names the tile
 */
class MusicData(
    homeAssistant: HomeAssistant,
    val client: MusicAssistantClient = MusicAssistantClient(homeAssistant),
    val ui: MusicUiStore = MusicUiStore(),
) {
    private data class Cached<T>(val value: T, val fetchedAtMs: Long) {
        fun isFresh(ttlMs: Long): Boolean = System.currentTimeMillis() - fetchedAtMs < ttlMs
    }

    private val queues = ConcurrentHashMap<String, Cached<MusicQueueSnapshot>>()
    private val configEntries = ConcurrentHashMap<String, Cached<String>>()

    /**
     * Browse rows, queue, config entry and UI state for each of [musicTiles] that has a player. A tile whose player
     * has no Music Assistant config entry gets only its UI state. Fetches the first browse page when a tile has none.
     */
    suspend fun payload(musicTiles: List<Tile>): MusicPayload {
        val browse = linkedMapOf<String, List<MusicListRow>>()
        val queue = linkedMapOf<String, MusicQueueSnapshot>()
        val entries = linkedMapOf<String, String>()
        val states = linkedMapOf<String, MusicUiState>()
        val hasMore = linkedMapOf<String, Boolean>()

        for (tile in musicTiles) {
            val playerEntityId = tile.entityId ?: continue
            val state = ui.state(tile.id)
            states[tile.id] = state
            val configEntryId = configEntry(tile, playerEntityId)

            if (configEntryId != null) {
                entries[tile.id] = configEntryId
                ensureBrowseLoaded(tileId = tile.id, configEntryId = configEntryId, state = state)
                browse[tile.id] = ui.browseItems(tile.id)
                hasMore[tile.id] = ui.browseHasMore(tile.id)
                queue[tile.id] = queue(playerEntityId)
            }
        }

        return MusicPayload(browse = browse, queue = queue, configEntries = entries, ui = states, hasMore = hasMore)
    }

    /** The tile's `config_entry_id` option, else the player's Music Assistant entry (looked up, then cached). */
    private suspend fun configEntry(tile: Tile, playerEntityId: String): String? {
        val fromOptions = tile.options["config_entry_id"]?.takeIf { it.isNotBlank() }
        val cached = configEntries[playerEntityId]?.takeIf { it.isFresh(CONFIG_ENTRY_TTL_MS) }?.value

        return when {
            fromOptions != null -> fromOptions
            cached != null -> cached
            else -> client.configEntryIdForEntity(playerEntityId)?.also { fetched ->
                configEntries[playerEntityId] = Cached(fetched, System.currentTimeMillis())
            }
        }
    }

    /** Fetches the next browse page for [tileId] and adds it to the store; false when there was nothing more. */
    suspend fun loadMoreBrowse(tileId: String, configEntryId: String): Boolean {
        val state = ui.state(tileId)

        if (!ui.browseHasMore(tileId)) return false

        val offset = ui.browseItems(tileId).size
        ui.setBrowseOffset(tileId, offset)

        val page = client.getLibrary(
            configEntryId = configEntryId,
            mediaType = state.browseMediaType,
            offset = offset,
            limit = MusicAssistantClient.LIBRARY_PAGE_SIZE,
        )

        ui.setBrowseItems(
            tileId = tileId,
            items = ui.browseItems(tileId) + page,
            hasMore = page.size >= MusicAssistantClient.LIBRARY_PAGE_SIZE,
        )

        return page.isNotEmpty()
    }

    /** Drops [tileId]'s browse rows, and the queue of [playerEntityId] (every queue when it is null). */
    fun invalidate(tileId: String? = null, playerEntityId: String? = null) {
        if (tileId != null) ui.clearBrowse(tileId)

        if (playerEntityId != null) {
            queues.remove(playerEntityId)
        } else {
            queues.clear()
        }
    }

    /** Drops the cached queues and config entries. Browse rows and UI state stay. */
    fun clear() {
        queues.clear()
        configEntries.clear()
    }

    /** Loads the first library page into [ui] when the tile has no rows yet. */
    private suspend fun ensureBrowseLoaded(tileId: String, configEntryId: String, state: MusicUiState) {
        if (ui.browseItems(tileId).isNotEmpty()) return

        val page = client.getLibrary(
            configEntryId = configEntryId,
            mediaType = state.browseMediaType,
            offset = 0,
            limit = MusicAssistantClient.LIBRARY_PAGE_SIZE,
        )

        ui.setBrowseItems(
            tileId = tileId,
            items = page,
            hasMore = page.size >= MusicAssistantClient.LIBRARY_PAGE_SIZE,
        )

        ui.setBrowseOffset(tileId, 0)
    }

    private suspend fun queue(playerEntityId: String): MusicQueueSnapshot {
        queues[playerEntityId]?.takeIf { it.isFresh(QUEUE_TTL_MS) }?.let { return it.value }
        val snapshot = client.getQueue(playerEntityId)
        queues[playerEntityId] = Cached(snapshot, System.currentTimeMillis())

        return snapshot
    }
}
