package tech.shaffersoftworks.remotescreens.server.feature.energydashboard

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EnergyPreferences
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EnergySource
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.StatisticRow

/** Reads Energy dashboard prefs and recorder statistics into the dashboard's models. */
object EnergyDashboardParser {
    private const val DEFAULT_HOME_NAME = "Home"
    private const val DEFAULT_GRID_NAME = "Grid"

    /**
     * The dashboard setup: the first grid source's import statistic and price, and each tracked device with the area
     * its statistic is in. A device with no name takes its statistic's object id.
     */
    fun config(
        preferences: EnergyPreferences,
        entityAreas: Map<String, Pair<String, String>>,
        homeName: String = DEFAULT_HOME_NAME,
    ): EnergyDashboardConfig {
        val grid = preferences.energySources.firstOrNull { it.type == EnergySource.GRID }

        val devices = preferences.deviceConsumption.map { device ->
            val stat = device.statConsumption
            val area = entityAreas[stat]

            EnergyDashboardDevice(
                name = device.name ?: stat.substringAfterLast('.'),
                statConsumption = stat,
                includedInStat = device.includedInStat,
                areaId = area?.first,
                areaName = area?.second,
            )
        }

        return EnergyDashboardConfig(
            gridEnergyFrom = grid?.statEnergyFrom,
            gridPrice = grid?.numberEnergyPrice,
            gridName = DEFAULT_GRID_NAME,
            homeName = homeName,
            devices = devices,
        )
    }

    /** The rows of [statisticId] in a `recorder/statistics_during_period` answer, as chart points. */
    fun statistics(response: Map<String, List<StatisticRow>>?, statisticId: String): List<EnergyStatPoint> =
        response?.get(statisticId).orEmpty().map { row -> EnergyStatPoint(startMs = row.start, change = row.change) }

    /** The sum of a `energy/fossil_energy_consumption` answer, in kWh; 0 when empty, null when there is no answer. */
    fun fossilKwh(response: Map<String, Double?>?): Double? = response?.values?.filterNotNull()?.sum()
}
