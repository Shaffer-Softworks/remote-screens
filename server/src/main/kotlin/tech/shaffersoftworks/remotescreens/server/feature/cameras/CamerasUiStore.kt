package tech.shaffersoftworks.remotescreens.server.feature.cameras

import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/** What a full cameras page shows besides Home Assistant's states: the camera chosen in its list, if any. */
data class CamerasUiState(
    val selectedCamera: String? = null,
)

/**
 * Cameras page UI state keyed by tile id: the camera chosen in the list. Shared by every tablet showing the screen, in
 * memory only (see [TileUiStore]).
 */
class CamerasUiStore : TileUiStore<CamerasUiState>(CamerasUiState()) {
    /** Plays [entityId] in the page's video pane. */
    fun selectCamera(tileId: String, entityId: String) {
        update(tileId) { it.copy(selectedCamera = entityId) }
    }
}
