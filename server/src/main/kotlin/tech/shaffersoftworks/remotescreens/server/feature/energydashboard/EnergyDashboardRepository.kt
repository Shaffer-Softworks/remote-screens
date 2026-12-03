package tech.shaffersoftworks.remotescreens.server.feature.energydashboard

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AreaRegistryList
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.DeviceRegistryList
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EnergyGetPrefs
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityRegistryListForDisplay
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.FossilEnergyConsumption
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.StatisticsDuringPeriod
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.ZoneId

private const val CONFIG_TTL_MS = 30 * 60_000L
private const val AREAS_TTL_MS = 60_000L
private const val STATISTIC_CHANGE = "change"
private const val ENERGY_UNIT = "energy"
private const val KILOWATT_HOURS = "kWh"
private const val FOSSIL_SHARE_SENSOR = "sensor.electricity_maps_grid_fossil_fuel_percentage"

/**
 * Loads Energy dashboard prefs, recorder statistics, and fossil share for a period.
 *
 * Shared by all tablets. The dashboard setup (from the energy preferences) is kept in memory for 30 minutes and the
 * entity-to-area map for a minute; a failed fetch is cached as empty for the same time. Statistics and the fossil
 * share are fetched on every [snapshot] and never cached, so a failed fossil fetch (no figure) lasts one snapshot.
 */
class EnergyDashboardRepository(private val homeAssistant: HomeAssistant) {
    private val logger = LoggerFactory.getLogger(EnergyDashboardRepository::class.java)

    @Volatile
    private var cachedConfig: Pair<EnergyDashboardConfig?, Long>? = null

    @Volatile
    private var cachedAreas: Pair<Map<String, Pair<String, String>>, Long>? = null

    /**
     * The dashboard for the period [ui] selects: grid use and each device's use from the recorder, and the grid's
     * fossil-fuel energy, all in kWh. Null when Home Assistant has no energy setup or it cannot be loaded.
     */
    suspend fun snapshot(
        ui: EnergyDashboardUiState,
        zone: ZoneId,
        homeName: String = "Home",
    ): EnergyDashboardSnapshot? {
        val config = config(homeName) ?: return null
        val (startMs, endMs) = EnergyDashboardBuilder.window(ui = ui, zone = zone)

        val statisticIds = buildList {
            config.gridEnergyFrom?.let(::add)
            config.devices.forEach { add(it.statConsumption) }
        }.distinct()

        val statsResponse = if (statisticIds.isEmpty()) {
            null
        } else {
            runCatching {
                homeAssistant.send(
                    StatisticsDuringPeriod(
                        startTime = Instant.ofEpochMilli(startMs).toString(),
                        endTime = Instant.ofEpochMilli(endMs).toString(),
                        period = EnergyDashboardBuilder.recorderPeriod(ui),
                        statisticIds = statisticIds,
                        types = listOf(STATISTIC_CHANGE),
                        units = mapOf(ENERGY_UNIT to KILOWATT_HOURS),
                    ),
                )
            }.onFailure { logger.debug("Energy statistics failed: {}", it.message) }.getOrNull()
        }

        val gridPoints = config.gridEnergyFrom
            ?.let { EnergyDashboardParser.statistics(statsResponse, it) }
            .orEmpty()

        val devicePoints = config.devices.associate { device ->
            device.statConsumption to EnergyDashboardParser.statistics(statsResponse, device.statConsumption)
        }

        val fossilKwh = fossilKwh(
            statisticIds = listOfNotNull(config.gridEnergyFrom),
            startMs = startMs,
            endMs = endMs,
            period = EnergyDashboardBuilder.recorderPeriod(ui),
        )

        return EnergyDashboardBuilder.build(
            config = config,
            ui = ui,
            zone = zone,
            gridPoints = gridPoints,
            devicePoints = devicePoints,
            fossilKwh = fossilKwh,
        )
    }

    /** The dashboard setup from Home Assistant's energy preferences, cached 30 minutes; null when there is none. */
    suspend fun config(homeName: String = "Home"): EnergyDashboardConfig? {
        cachedConfig?.takeIf { System.currentTimeMillis() - it.second < CONFIG_TTL_MS }?.let { return it.first }

        val prefs = runCatching {
            homeAssistant.send(EnergyGetPrefs)
        }.onFailure { logger.debug("Energy dashboard prefs failed: {}", it.message) }.getOrNull()

        val value = prefs?.let { EnergyDashboardParser.config(
            preferences = it,
            entityAreas = entityAreas(),
            homeName = homeName
        ) }

        cachedConfig = value to System.currentTimeMillis()

        return value
    }

    /** Drops the cached setup and area map. */
    fun clear() {
        cachedConfig = null
        cachedAreas = null
    }

    /**
     * The grid energy from fossil fuels over the period, in kWh. Null when there is no grid statistic or Home Assistant
     * did not answer, so the dashboard shows no low-carbon figure.
     */
    private suspend fun fossilKwh(
        statisticIds: List<String>,
        startMs: Long,
        endMs: Long,
        period: String,
    ): Double? {
        if (statisticIds.isEmpty()) return null

        val response = runCatching {
            homeAssistant.send(
                FossilEnergyConsumption(
                    startTime = Instant.ofEpochMilli(startMs).toString(),
                    endTime = Instant.ofEpochMilli(endMs).toString(),
                    energyStatisticIds = statisticIds,
                    period = period,
                    co2StatisticId = FOSSIL_SHARE_SENSOR,
                ),
            )
        }.onFailure { logger.debug("Fossil energy failed: {}", it.message) }.getOrNull()

        return EnergyDashboardParser.fossilKwh(response)
    }

    /** statistic_id → (areaId, areaName). */
    private suspend fun entityAreas(): Map<String, Pair<String, String>> {
        cachedAreas?.takeIf {
            System.currentTimeMillis() - it.second < AREAS_TTL_MS
        }?.let { return it.first }

        val value = runCatching { fetchEntityAreas() }
            .onFailure { logger.debug("Energy area map failed: {}", it.message) }
            .getOrElse { emptyMap() }

        cachedAreas = value to System.currentTimeMillis()

        return value
    }

    private suspend fun fetchEntityAreas(): Map<String, Pair<String, String>> {
        val areaNames = homeAssistant.send(AreaRegistryList).associate { area -> area.areaId to area.displayName }
        val devices = homeAssistant.send(DeviceRegistryList)

        return homeAssistant.send(EntityRegistryListForDisplay).entityAreaIds(devices)
            .mapNotNull { (entityId, areaId) -> areaNames[areaId]?.let { entityId to (areaId to it) } }
            .toMap()
    }
}
