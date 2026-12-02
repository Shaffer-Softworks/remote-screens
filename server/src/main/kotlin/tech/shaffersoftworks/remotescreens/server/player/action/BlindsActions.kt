package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.blinds.BlindsUiStore
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.shared.Verb

/** The verbs of a full blinds page: the chosen room. Cover changes go through the catalogue. */
class BlindsActions(
    private val renderData: RenderDataRepository?,
) {
    /** Selects the blinds room named by [arg]. Returns [TapOutcome.Ignored] when the tile is missing. */
    fun dispatch(
        verb: Verb,
        arg: String,
        target: TapTarget,
    ): TapOutcome {
        val tileId = target.tile?.id
        val store = renderData?.blindsUi

        val isHandled = tileId != null && store != null && changePage(
            store = store,
            tileId = tileId,
            verb = verb,
            arg = arg,
        )

        return if (isHandled) {
            TapOutcome.Rebuild
        } else {
            TapOutcome.Ignored
        }
    }

    private fun changePage(
        store: BlindsUiStore,
        tileId: String,
        verb: Verb,
        arg: String,
    ): Boolean = when (verb) {
        Verb.BLINDS_ROOM -> {
            store.selectRoom(tileId, arg)
            true
        }
        else -> false
    }
}
