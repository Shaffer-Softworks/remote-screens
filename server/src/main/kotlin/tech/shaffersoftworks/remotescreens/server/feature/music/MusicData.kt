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
 * The music feature's shared data: the [client] for Music Assistant and what is fetched from it.
 * `RenderDataRepository` asks it for a screen's [payload]; [MusicActions] calls it when a music key is tapped.
 *
 * One instance serves the whole add-on. Kept in memory and shared by every tablet:
 * - each player's Music Assistant config entry, 10 minutes
 * - each player's queue, 30 seconds or until [invalidate]
 *
 * The browse type, listen mode and the browse rows loaded for it are one tablet's: they are in the [MusicUiStore]
 * each call is given (the tablet's `PanelUi.music`), so paging on one tablet does not page the others.
 */
class MusicData(
    homeAssistant: HomeAssistant,
    val client: MusicAssistantClient = MusicAssistantClient(homeAssistant),
) {
    private data class Cached<T>(val value: T, val fetchedAtMs: Long) {
        fun isFresh(ttlMs: Long): Boolean = System.currentTimeMillis() - fetchedAtMs < ttlMs
    }

    private val queues = ConcurrentHashMap<String, Cached<MusicQueueSnapshot>>()
    private val configEntries = ConcurrentHashMap<String, Cached<String>>()

    /**
     * Browse rows, queue, config entry and UI state for each of [musicTiles] that has a player, as [ui] (one tablet's)
     * has them. A tile whose player has no Music Assistant config entry gets only its UI state. Fetches the first
     * browse page into [ui] when a tile has none.
     */
    suspend fun payload(musicTiles: List<Tile>, ui: MusicUiStore): MusicPayload {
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
                ensureBrowseLoaded(ui = ui, tileId = tile.id, configEntryId = configEntryId, state = state)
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

    /** Fetches the next browse page for [tileId] and adds it to [ui]; false when there was nothing more. */
    suspend fun loadMoreBrowse(ui: MusicUiStore, tileId: String, configEntryId: String): Boolean {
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

    /** Drops the queue of [playerEntityId], or every queue when it is null. */
    fun invalidate(playerEntityId: String? = null) {
        if (playerEntityId != null) {
            queues.remove(playerEntityId)
        } else {
            queues.clear()
        }
    }

    /** Drops the cached queues and config entries. Each tablet's browse rows and UI state stay. */
    fun clear() {
        queues.clear()
        configEntries.clear()
    }

    /** Loads the first library page into [ui] when the tile has no rows yet. */
    private suspend fun ensureBrowseLoaded(
        ui: MusicUiStore,
        tileId: String,
        configEntryId: String,
        state: MusicUiState,
    ) {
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
