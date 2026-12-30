@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.vacuum

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.verticalWeight
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumRooms
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb

/** The rooms to choose from on the card of [entityId], or null while its list of rooms is closed. */
internal fun DocContext.openVacuumRooms(entityId: String): VacuumRooms? =
    data.vacuumRooms[entityId].takeIf { data.vacuumUi["e:$entityId"]?.roomsDialogOpen == true }

/** Goes back from the rooms to the vacuum's card. */
internal fun leaveVacuumRooms(entityId: String): ActionRef = ActionRef("e:$entityId", Verb.VACUUM_ROOMS_DISMISS)

/**
 * The rooms dialog of an ESP32 panel, which has no room for a card over a card: the list takes the place of the
 * vacuum's controls and scrolls, and the Clean key stays under it.
 */
internal fun DocContext.panelVacuumRooms(entityId: String, vacuumRooms: VacuumRooms) {
    val tileId = "e:$entityId"
    val selected = data.vacuumUi[tileId]?.selectedRooms.orEmpty()

    rebuildWhenRoomsChange(entityId)

    rcScope.Column(Modifier.fillMaxWidth().verticalWeight(1f).keptVerticalScroll("vacuum.$tileId.rooms")) {
        for (room in vacuumRooms.rooms) {
            roomRow(tileId = tileId, room = room, selected = room.id in selected)
        }
    }

    spacer(VacuumDialogMetrics.CAPTION_GAP_DP)

    cleanRoomsKey(
        tileId = tileId,
        selectedCount = vacuumRooms.selectedIds(selected).size,
        modifier = Modifier.fillMaxWidth(),
    )
}
