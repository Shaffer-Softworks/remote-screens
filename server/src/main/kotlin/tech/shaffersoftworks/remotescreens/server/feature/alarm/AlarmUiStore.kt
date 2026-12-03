package tech.shaffersoftworks.remotescreens.server.feature.alarm

import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/** The dialog an alarm page shows over itself until OK is tapped, as RPI's `AlertDialog`. */
data class AlarmNotice(val title: String, val message: String)

/** What a full alarm page shows besides Home Assistant's states: the chosen zone and an open dialog. */
data class AlarmUiState(
    /** The zone entity the page shows and arms, or null for the tile's own entity (All Zones). Shared by tablets. */
    val selectedZone: String? = null,
    /** The dialog open on the tablet being drawn for. Never stored in [AlarmUiStore]: the session adds its own. */
    val notice: AlarmNotice? = null,
)

/**
 * Alarm page UI state keyed by tile id: the chosen zone. Shared by every tablet showing the screen, in memory only
 * (see [TileUiStore]). The dialog is not here: each tablet keeps its own in its session's `TapMemory.alarmNotices`.
 */
class AlarmUiStore : TileUiStore<AlarmUiState>(AlarmUiState()) {
    /** Shows and arms [zoneEntityId] on the page. */
    fun selectZone(tileId: String, zoneEntityId: String) {
        update(tileId) { it.copy(selectedZone = zoneEntityId) }
    }
}
