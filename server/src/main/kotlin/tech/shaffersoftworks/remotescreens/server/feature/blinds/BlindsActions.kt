package tech.shaffersoftworks.remotescreens.server.feature.blinds

import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.shared.Verb

/** The verb of a full blinds page: the chosen room. Cover changes go through the catalogue. */
class BlindsActions(
    private val blinds: BlindsData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(Verb.BLINDS_ROOM)

    /** Selects the blinds room named by the tap's arg and rebuilds. Returns [TapOutcome.Ignored] with no tile. */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val tileId = tap.target.tile?.id

        return if (tileId == null || verb != Verb.BLINDS_ROOM) {
            TapOutcome.Ignored
        } else {
            blinds.ui.selectRoom(tileId, tap.ref.arg)
            TapOutcome.Rebuild
        }
    }
}
