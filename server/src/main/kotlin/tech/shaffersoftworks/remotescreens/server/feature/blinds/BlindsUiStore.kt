package tech.shaffersoftworks.remotescreens.server.feature.blinds

import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/** What a full blinds page shows besides Home Assistant's states: the chosen room. */
data class BlindsUiState(
    val selectedAreaId: String? = null,
)

/**
 * Blinds page UI state keyed by tile id: the chosen room. Shared by every tablet showing the screen, in memory only
 * (see [TileUiStore]).
 */
class BlindsUiStore : TileUiStore<BlindsUiState>(BlindsUiState()) {
    /** Shows the covers of area [areaId]. */
    fun selectRoom(tileId: String, areaId: String) {
        update(tileId) { it.copy(selectedAreaId = areaId) }
    }
}
