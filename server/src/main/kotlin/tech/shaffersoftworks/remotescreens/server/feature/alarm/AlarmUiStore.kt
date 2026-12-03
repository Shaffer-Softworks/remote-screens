package tech.shaffersoftworks.remotescreens.server.feature.alarm

import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/** The dialog an alarm page shows over itself until OK is tapped, as RPI's `AlertDialog`. */
data class AlarmNotice(val title: String, val message: String)

/** What a full alarm page shows besides Home Assistant's states: the chosen zone and an open dialog. */
data class AlarmUiState(
    /** The zone entity the page shows and arms, or null for the tile's own entity (All Zones). */
    val selectedZone: String? = null,
    /** The dialog open on the tablet being drawn for. Never stored in [AlarmUiStore]: the session adds its own. */
    val notice: AlarmNotice? = null,
)

/**
 * Alarm page UI state keyed by tile id: the chosen zone. One tablet's, in its `PanelUi`, in memory only (see
 * [TileUiStore]). The dialog is not here: it goes with the session, in its `TapMemory.alarmNotices`.
 */
class AlarmUiStore : TileUiStore<AlarmUiState>(AlarmUiState()) {
    /** Shows and arms [zoneEntityId] on the page. */
    fun selectZone(tileId: String, zoneEntityId: String) {
        update(tileId) { it.copy(selectedZone = zoneEntityId) }
    }
}
