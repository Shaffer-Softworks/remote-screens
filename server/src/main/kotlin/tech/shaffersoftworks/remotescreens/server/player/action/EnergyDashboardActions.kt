package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.shared.Verb

private val PERIOD_VERBS = setOf(
    Verb.ENERGY_DASH_PREV,
    Verb.ENERGY_DASH_NEXT,
    Verb.ENERGY_DASH_NOW,
    Verb.ENERGY_DASH_PERIOD,
)

/** Period bar verbs for a full Energy dashboard page. */
class EnergyDashboardActions(
    private val renderData: RenderDataRepository?,
) {
    /** Moves the energy dashboard period. Returns [TapOutcome.Ignored] when [verb] is not a period-bar verb. */
    fun dispatch(verb: Verb, target: TapTarget): TapOutcome {
        val tile = target.tile
        val store = renderData?.energyDashboardUi

        if (tile == null || store == null || verb !in PERIOD_VERBS) return TapOutcome.Ignored

        when (verb) {
            Verb.ENERGY_DASH_PREV -> store.shiftPeriod(tile.id, delta = -1)
            Verb.ENERGY_DASH_NEXT -> store.shiftPeriod(tile.id, delta = 1)
            Verb.ENERGY_DASH_NOW -> store.goToNow(tile.id)
            Verb.ENERGY_DASH_PERIOD -> store.cyclePeriod(tile.id)
            else -> Unit
        }

        return TapOutcome.Rebuild
    }
}
