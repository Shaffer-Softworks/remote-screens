package tech.shaffersoftworks.remotescreens.server.feature.vacuum

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.VacuumCleanArea
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.VacuumSegmentClean
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.call
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.server.player.action.TapTarget
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * Verbs of a full vacuum page / vacuum card: choosing a vacuum, opening the rooms dialog, toggling rooms, and
 * starting a selective clean (`vacuum.clean_area`, or `vacuum.send_command` / `app_segment_clean`).
 */
class VacuumActions(
    private val homeAssistant: HomeAssistant,
    private val vacuum: VacuumData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(
        Verb.VACUUM_SELECT,
        Verb.VACUUM_ROOMS,
        Verb.VACUUM_ROOMS_DISMISS,
        Verb.VACUUM_ROOMS_TOGGLE,
        Verb.VACUUM_ROOMS_CLEAN,
    )

    /**
     * Applies a vacuum-page [verb] and rebuilds. A room clean calls Home Assistant.
     * Returns [TapOutcome.Ignored] when it does not apply.
     */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val target = tap.target
        val arg = tap.ref.arg
        val store = vacuum.ui
        val tileId = target.tileId

        val isHandled = when (verb) {
            Verb.VACUUM_SELECT -> {
                val isVacuum = Domain.VACUUM.owns(arg)

                if (isVacuum) store.selectVacuum(tileId, arg)

                isVacuum
            }
            Verb.VACUUM_ROOMS -> openRooms(target = target)
            Verb.VACUUM_ROOMS_DISMISS -> {
                store.dismissRooms(tileId)
                true
            }
            Verb.VACUUM_ROOMS_TOGGLE -> {
                val isRoom = arg.isNotBlank()

                if (isRoom) store.toggleRoom(tileId, arg)

                isRoom
            }
            Verb.VACUUM_ROOMS_CLEAN -> cleanRooms(target = target)
            else -> false
        }

        return if (isHandled) TapOutcome.Rebuild else TapOutcome.Ignored
    }

    private suspend fun openRooms(target: TapTarget): Boolean {
        val entityId = roomsEntityId(store = vacuum.ui, target = target)
        val hasRooms = entityId != null && vacuum.rooms.rooms(entityId) != null

        if (hasRooms) vacuum.ui.openRooms(target.tileId)

        return hasRooms
    }

    private suspend fun cleanRooms(target: TapTarget): Boolean {
        val store = vacuum.ui
        val entityId = roomsEntityId(store = store, target = target)
        val rooms = entityId?.let { vacuum.rooms.rooms(it) }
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
