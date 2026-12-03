package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.shared.Verb

/** Page-chrome verbs that only change session UI: blinds room, camera selection and security section. */
class PanelUiActions(renderData: RenderDataRepository?) {
    private val blindsActions = BlindsActions(renderData)
    private val camerasActions = CamerasActions(renderData)
    private val securityActions = SecurityActions(renderData)

    /** Applies a page-chrome [verb] that only changes session UI. Returns [TapOutcome.Ignored] for anything else. */
    fun dispatch(verb: Verb, arg: String, target: TapTarget): TapOutcome = when (verb) {
        Verb.BLINDS_ROOM -> blindsActions.dispatch(verb = verb, arg = arg, target = target)
        Verb.CAMERAS_SELECT -> camerasActions.dispatch(arg, target)
        Verb.SECURITY_SECTION -> securityActions.dispatch(arg, target)
        else -> TapOutcome.Ignored
    }
}
