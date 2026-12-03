package tech.shaffersoftworks.remotescreens.server.feature.energydashboard

import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.shared.Verb

/** Period bar verbs for a full Energy dashboard page: back, forward, now, and day / week / month. */
class EnergyDashboardActions(
    private val energyDashboard: EnergyDashboardData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(
        Verb.ENERGY_DASH_PREV,
        Verb.ENERGY_DASH_NEXT,
        Verb.ENERGY_DASH_NOW,
        Verb.ENERGY_DASH_PERIOD,
    )

    /** Moves the energy dashboard period and rebuilds. Returns [TapOutcome.Ignored] for a tap with no tile. */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val tileId = tap.target.tile?.id ?: return TapOutcome.Ignored
        val store = energyDashboard.ui

        when (verb) {
            Verb.ENERGY_DASH_PREV -> store.shiftPeriod(tileId, delta = -1)
            Verb.ENERGY_DASH_NEXT -> store.shiftPeriod(tileId, delta = 1)
            Verb.ENERGY_DASH_NOW -> store.goToNow(tileId)
            Verb.ENERGY_DASH_PERIOD -> store.cyclePeriod(tileId)
            else -> Unit
        }

        return if (verb in verbs) TapOutcome.Rebuild else TapOutcome.Ignored
    }
}
