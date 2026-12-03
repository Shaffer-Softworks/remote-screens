package tech.shaffersoftworks.remotescreens.server.feature.energydashboard

import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/**
 * Energy dashboard period keyed by tile id: day, week or month, and how far back. Shared by every tablet showing the
 * screen, in memory only (see [TileUiStore]).
 */
class EnergyDashboardUiStore : TileUiStore<EnergyDashboardUiState>(EnergyDashboardUiState()) {
    /** Moves [delta] periods back (negative) or forward, never past the current one. */
    fun shiftPeriod(tileId: String, delta: Int) {
        update(tileId) { it.copy(offset = (it.offset + delta).coerceAtMost(0)) }
    }

    /** Returns to the current period. */
    fun goToNow(tileId: String) {
        update(tileId) { it.copy(offset = 0) }
    }

    /** Day, then week, then month, then day again, starting from the current period. */
    fun cyclePeriod(tileId: String) {
        update(tileId) { current ->
            val next = when (current.period) {
                EnergyDashboardPeriod.DAY -> EnergyDashboardPeriod.WEEK
                EnergyDashboardPeriod.WEEK -> EnergyDashboardPeriod.MONTH
                EnergyDashboardPeriod.MONTH -> EnergyDashboardPeriod.DAY
            }

            current.copy(period = next, offset = 0)
        }
    }
}
