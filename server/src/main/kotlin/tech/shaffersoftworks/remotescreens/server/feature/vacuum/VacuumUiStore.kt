package tech.shaffersoftworks.remotescreens.server.feature.vacuum

import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/**
 * What a full vacuum page (or vacuum card) shows besides Home Assistant's states: the vacuum chosen in its
 * list, whether the rooms dialog is open, and which rooms are selected for a selective clean.
 */
data class VacuumUiState(
    val selectedVacuum: String? = null,
    val roomsDialogOpen: Boolean = false,
    val selectedRooms: Set<String> = emptySet(),
)

/**
 * Vacuum UI state keyed by tile id (`va1`) or card entity tile (`e:vacuum.robot`): the chosen vacuum and the
 * rooms dialog. One tablet's, in its `PanelUi`, in memory only (see [TileUiStore]).
 */
class VacuumUiStore : TileUiStore<VacuumUiState>(VacuumUiState()) {
    /** Shows [entityId]; choosing another vacuum closes the rooms dialog and clears its rooms. */
    fun selectVacuum(tileId: String, entityId: String) {
        update(tileId) { current ->
            if (current.selectedVacuum == entityId) {
                current
            } else {
                current.copy(
                    selectedVacuum = entityId,
                    roomsDialogOpen = false,
                    selectedRooms = emptySet(),
                )
            }
        }
    }

    /** Opens the rooms dialog. */
    fun openRooms(tileId: String) {
        update(tileId) { it.copy(roomsDialogOpen = true) }
    }

    /** Closes the rooms dialog and keeps the rooms chosen in it. */
    fun dismissRooms(tileId: String) {
        update(tileId) { it.copy(roomsDialogOpen = false) }
    }

    /**
     * Adds [roomId] to the rooms to clean, or removes it. Only [roomIds], the vacuum's rooms now, are kept, so a room
     * that has gone from the vacuum since it was chosen is dropped rather than coming back if the id returns.
     */
    fun toggleRoom(tileId: String, roomId: String, roomIds: Set<String>) {
        update(tileId) { current ->
            val rooms = current.selectedRooms intersect roomIds
            current.copy(selectedRooms = if (roomId in rooms) rooms - roomId else rooms + roomId)
        }
    }

    /** Closes the dialog and clears the selection after a selective clean starts. */
    fun afterClean(tileId: String) {
        update(tileId) { it.copy(roomsDialogOpen = false, selectedRooms = emptySet()) }
    }
}
