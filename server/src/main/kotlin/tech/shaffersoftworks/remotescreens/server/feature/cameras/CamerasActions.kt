package tech.shaffersoftworks.remotescreens.server.feature.cameras

import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.server.render.panels.cameras.cameraEntries
import tech.shaffersoftworks.remotescreens.shared.Verb

/** The verb of a full cameras page: choosing a camera from its list, as RPI's `CamerasViewModel.selectCamera`. */
class CamerasActions(
    private val cameras: CamerasData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(Verb.CAMERAS_SELECT)

    /** Selects the camera the tap's arg names when the tile lists it. Returns [TapOutcome.Ignored] otherwise. */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val tile = tap.target.tile
        val arg = tap.ref.arg
        val isListed = tile != null && tile.cameraEntries().any { it.entityId == arg }

        return if (tile == null || !isListed) {
            TapOutcome.Ignored
        } else {
            cameras.ui.selectCamera(tile.id, arg)
            TapOutcome.Rebuild
        }
    }
}
