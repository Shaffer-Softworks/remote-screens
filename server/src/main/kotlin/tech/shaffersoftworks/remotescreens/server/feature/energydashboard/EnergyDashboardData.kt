package tech.shaffersoftworks.remotescreens.server.feature.energydashboard

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.shared.EnergyBarSeries
import tech.shaffersoftworks.remotescreens.shared.EnergyDistribution
import tech.shaffersoftworks.remotescreens.shared.EnergySankey
import tech.shaffersoftworks.remotescreens.shared.Tile
import java.time.ZoneId

/**
 * The Energy dashboard feature's shared data: what Home Assistant's energy setup gives ([repository]), cached for
 * every tablet. `RenderDataRepository` asks it for a screen's [snapshots] for one tablet's periods; each tablet's
 * period is its own [EnergyDashboardUiStore] (its `PanelUi.energyDashboard`), which [EnergyDashboardActions] moves.
 */
class EnergyDashboardData(
    homeAssistant: HomeAssistant,
    private val repository: EnergyDashboardRepository = EnergyDashboardRepository(homeAssistant),
) {
    /**
     * Each of [dashboardTiles]' charts for the period chosen in [ui], by tile id. A tile whose home has no energy
     * setup, or whose fetch failed, gets an empty dashboard with the period's label.
     */
    suspend fun snapshots(
        dashboardTiles: List<Tile>,
        ui: EnergyDashboardUiStore,
        zone: ZoneId,
        homeName: String,
    ): Map<String, EnergyDashboardSnapshot> = dashboardTiles.associate { tile ->
        val state = ui.state(tile.id)

        tile.id to (repository.snapshot(ui = state, zone = zone, homeName = homeName) ?: emptySnapshot(state))
    }

    /** Drops the cached energy setup and area map, so the next [snapshots] fetches them again. Periods stay. */
    fun clear() {
        repository.clear()
    }

    private fun emptySnapshot(state: EnergyDashboardUiState): EnergyDashboardSnapshot =
        EnergyDashboardSnapshot(
            periodLabel = when (state.period) {
                EnergyDashboardPeriod.DAY -> "Today"
                EnergyDashboardPeriod.WEEK -> "This week"
                EnergyDashboardPeriod.MONTH -> "This month"
            },
            isNow = state.offset == 0,
            electricity = EnergyBarSeries(title = "Electricity"),
            totals = emptyList(),
            devicesDetail = emptyList(),
            devicesRank = emptyList(),
            distribution = EnergyDistribution(),
            lowCarbonPercent = null,
            sankey = EnergySankey(),
        )
}
