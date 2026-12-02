package tech.shaffersoftworks.remotescreens.server.data.music

import java.util.concurrent.ConcurrentHashMap
import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/**
 * Music page UI state keyed by tile id: the section, the listen mode, the browse type and offset, and the browse
 * rows loaded so far. Shared by every tablet showing the screen, in memory only (see [TileUiStore]).
 */
class MusicUiStore : TileUiStore<MusicUiState>(MusicUiState()) {
    private val browseItems = ConcurrentHashMap<String, List<MusicListRow>>()
    private val browseHasMore = ConcurrentHashMap<String, Boolean>()

    /** The browse rows loaded for [tileId], empty before the first load. */
    fun browseItems(tileId: String): List<MusicListRow> = browseItems[tileId].orEmpty()

    /** Whether Music Assistant may have more browse rows; true until a load says otherwise. */
    fun browseHasMore(tileId: String): Boolean = browseHasMore[tileId] ?: true

    /** Stores the browse rows loaded for [tileId], and whether more may follow. */
    fun setBrowseItems(tileId: String, items: List<MusicListRow>, hasMore: Boolean) {
        browseItems[tileId] = items
        browseHasMore[tileId] = hasMore
    }

    /** Drops [tileId]'s browse rows so the next render loads them again. */
    fun clearBrowse(tileId: String) {
        browseItems.remove(tileId)
        browseHasMore[tileId] = true
    }

    /** Browses [mediaType] (the default type when unknown) from the start, dropping the rows loaded. */
    fun setBrowseType(tileId: String, mediaType: String): MusicUiState {
        val type = mediaType.takeIf { it in MusicUiState.BROWSE_TYPES }
            ?: MusicUiState.DEFAULT_BROWSE_TYPE

        clearBrowse(tileId)

        return update(tileId) {
            it.copy(browseMediaType = type, browseOffset = 0)
        }
    }

    /** Shows the search results, or the queue for any other [mode]. */
    fun setListenMode(tileId: String, mode: String): MusicUiState {
        val listenMode = when (mode) {
            MusicUiState.LISTEN_SEARCH -> MusicUiState.LISTEN_SEARCH
            else -> MusicUiState.LISTEN_QUEUE
        }

        return update(tileId) { it.copy(listenMode = listenMode) }
    }

    /** Shows the listen section, or browse for any other [section]. */
    fun setPrimarySection(tileId: String, section: String): MusicUiState {
        val primary = when (section) {
            MusicUiState.PRIMARY_LISTEN -> MusicUiState.PRIMARY_LISTEN
            else -> MusicUiState.PRIMARY_BROWSE
        }

        return update(tileId) { it.copy(primarySection = primary) }
    }

    /** Starts browsing at row [offset], at least 0. */
    fun setBrowseOffset(tileId: String, offset: Int): MusicUiState =
        update(tileId) { it.copy(browseOffset = offset.coerceAtLeast(0)) }
}
