package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.shared.Verb

/** Page-chrome verbs that only change session UI: blinds room, vacuum and camera selection. */
class PanelUiActions(
    homeAssistant: HomeAssistant,
    renderData: RenderDataRepository?,
) {
    private val blindsActions = BlindsActions(renderData)
    private val vacuumActions = VacuumActions(homeAssistant, renderData)
    private val camerasActions = CamerasActions(renderData)
    private val securityActions = SecurityActions(renderData)

    /** Applies a page-chrome [verb] that only changes session UI. Returns [TapOutcome.Ignored] for anything else. */
    suspend fun dispatch(verb: Verb, arg: String, target: TapTarget): TapOutcome = when (verb) {
        Verb.BLINDS_ROOM -> blindsActions.dispatch(verb = verb, arg = arg, target = target)
        Verb.VACUUM_SELECT,
        Verb.VACUUM_ROOMS,
        Verb.VACUUM_ROOMS_DISMISS,
        Verb.VACUUM_ROOMS_TOGGLE,
        Verb.VACUUM_ROOMS_CLEAN,
        -> vacuumActions.dispatch(verb = verb, arg = arg, target = target)
        Verb.CAMERAS_SELECT -> camerasActions.dispatch(arg, target)
        Verb.SECURITY_SECTION -> securityActions.dispatch(arg, target)
        else -> TapOutcome.Ignored
    }
}
