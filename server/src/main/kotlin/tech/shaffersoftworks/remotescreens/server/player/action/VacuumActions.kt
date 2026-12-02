package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.VacuumCleanArea
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.VacuumSegmentClean
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.call
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.data.vacuum.VacuumCleanMethod
import tech.shaffersoftworks.remotescreens.server.data.vacuum.VacuumUiStore
import tech.shaffersoftworks.remotescreens.server.data.vacuum.selectedVacuumId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * Verbs of a full vacuum page / vacuum card: choosing a vacuum, opening the rooms dialog, toggling rooms, and
 * starting a selective clean (`vacuum.clean_area`, or `vacuum.send_command` / `app_segment_clean`).
 */
class VacuumActions(
    private val homeAssistant: HomeAssistant,
    private val renderData: RenderDataRepository?,
) {
    /**
     * Applies a vacuum-page [verb]. A room clean calls Home Assistant.
     * Returns [TapOutcome.Ignored] when it does not apply.
     */
    suspend fun dispatch(verb: Verb, arg: String, target: TapTarget): TapOutcome {
        val repository = renderData ?: return TapOutcome.Ignored
        val store = repository.vacuumUi
        val tileId = target.tileId

        val isHandled = when (verb) {
            Verb.VACUUM_SELECT -> {
                val isVacuum = Domain.VACUUM.owns(arg)

                if (isVacuum) store.selectVacuum(tileId, arg)

                isVacuum
            }
            Verb.VACUUM_ROOMS -> openRooms(repository = repository, target = target)
            Verb.VACUUM_ROOMS_DISMISS -> {
                store.dismissRooms(tileId)
                true
            }
            Verb.VACUUM_ROOMS_TOGGLE -> {
                val isRoom = arg.isNotBlank()

                if (isRoom) store.toggleRoom(tileId, arg)

                isRoom
            }
            Verb.VACUUM_ROOMS_CLEAN -> cleanRooms(repository = repository, target = target)
            else -> false
        }

        return if (isHandled) TapOutcome.Rebuild else TapOutcome.Ignored
    }

    private suspend fun openRooms(repository: RenderDataRepository, target: TapTarget): Boolean {
        val entityId = roomsEntityId(store = repository.vacuumUi, target = target)
        val hasRooms = entityId != null && repository.vacuumRooms(entityId) != null

        if (hasRooms) repository.vacuumUi.openRooms(target.tileId)

        return hasRooms
    }

    private suspend fun cleanRooms(repository: RenderDataRepository, target: TapTarget): Boolean {
        val store = repository.vacuumUi
        val entityId = roomsEntityId(store = store, target = target)
        val rooms = entityId?.let { repository.vacuumRooms(it) }
        val roomIds = rooms?.selectedIds(store.state(target.tileId).selectedRooms).orEmpty()

        if (entityId == null || rooms == null || roomIds.isEmpty()) return false

        when (rooms.method) {
            VacuumCleanMethod.AREA -> homeAssistant.call(VacuumCleanArea(EntityId(entityId), areaIds = roomIds))
            VacuumCleanMethod.SEGMENT -> homeAssistant.call(
                VacuumSegmentClean.of(EntityId(entityId), segmentIds = roomIds),
            )
        }

        store.afterClean(target.tileId)

        return true
    }

    /** The vacuum whose rooms dialog is open, chosen the same way the page chooses what to show. */
    private fun roomsEntityId(store: VacuumUiStore, target: TapTarget): String? = selectedVacuumId(
        chosen = store.state(target.tileId).selectedVacuum,
        tileEntityId = target.entityId,
        vacuumIds = homeAssistant.states.value.keys.filter(Domain.VACUUM::owns),
    )
}
