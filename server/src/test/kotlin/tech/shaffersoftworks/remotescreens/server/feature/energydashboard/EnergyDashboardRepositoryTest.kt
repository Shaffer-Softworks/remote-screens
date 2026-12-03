package tech.shaffersoftworks.remotescreens.server.feature.energydashboard

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EnergyGetPrefs
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.FossilEnergyConsumption
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HA_JSON
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HaRequest
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantConfig
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantEvent
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantException
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceData
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceRef
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.StatisticsDuringPeriod
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TileKind
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val GRID_STATISTIC = "sensor.grid_energy"

/** Grid use of 2 + 3 kWh in two buckets. */
private const val GRID_TOTAL_KWH = 5.0

/**
 * A Home Assistant with an energy setup. [hasGrid] adds a grid source; [fossil] answers
 * `energy/fossil_energy_consumption`, or throws to stand for an error reply or a timeout.
 */
private class EnergyHome(
    private val hasGrid: Boolean = true,
    private val fossil: () -> JsonElement,
) : HomeAssistant {
    override val isConnected: StateFlow<Boolean> = MutableStateFlow(true)
    override val states: StateFlow<Map<String, EntityState>> = MutableStateFlow(emptyMap())
    override val events: SharedFlow<HomeAssistantEvent> = MutableSharedFlow()
    override val config: StateFlow<HomeAssistantConfig> = MutableStateFlow(HomeAssistantConfig())
    val requests = mutableListOf<String>()

    override suspend fun callService(
        service: ServiceRef,
        target: List<EntityId>,
        data: ServiceData,
        returnResponse: Boolean,
    ): JsonElement? = null

    override suspend fun <R> send(request: HaRequest<R>): R {
        requests += request.type

        val result = when (request) {
            EnergyGetPrefs -> prefs()
            is StatisticsDuringPeriod -> statistics()
            is FossilEnergyConsumption -> fossil()
            else -> throw HomeAssistantException(code = "unknown_command", message = request.type)
        }

        return HA_JSON.decodeFromJsonElement(request.resultSerializer, result)
    }

    override suspend fun fetch(path: String): ByteArray? = null

    override suspend fun stream(
        path: String,
        onBody: suspend (contentType: String?, body: ByteReadChannel) -> Unit,
    ): Int = 404

    private fun prefs(): JsonElement = buildJsonObject {
        put(
            "energy_sources",
            buildJsonArray {
                if (hasGrid) {
                    add(
                        buildJsonObject {
                            put("type", "grid")
                            put("stat_energy_from", GRID_STATISTIC)
                        },
                    )
                }
            },
        )

        put(
            "device_consumption",
            buildJsonArray {
                add(buildJsonObject { put("stat_consumption", "sensor.heat_pump_energy") })
            },
        )
    }

    private fun statistics(): JsonElement = buildJsonObject {
        put(
            GRID_STATISTIC,
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("start", 0L)
                        put("change", 2.0)
                    },
                )

                add(
                    buildJsonObject {
                        put("start", 1L)
                        put("change", 3.0)
                    },
                )
            },
        )
    }
}

class EnergyDashboardRepositoryTest {
    private suspend fun snapshot(home: EnergyHome): EnergyDashboardSnapshot =
        assertNotNull(EnergyDashboardRepository(home).snapshot(ui = EnergyDashboardUiState(), zone = ZoneOffset.UTC))

    @Test
    fun clearingTheRenderDataFetchesTheEnergySetupAgain() = runTest {
        val home = EnergyHome { buildJsonObject { } }
        val renderData = RenderDataRepository(home)
        val dashboard = Tile(id = "ed1", kind = TileKind.ENERGY_DASHBOARD.wire, full = true)
        val page = Page(id = "p", title = "P", tiles = listOf(dashboard))
        val screen = Screen(id = "s", name = "S", pages = listOf(page))

        renderData.loadForScreen(screen)
        renderData.loadForScreen(screen)
        assertEquals(1, home.requests.count { it == EnergyGetPrefs.type }, "the setup is cached")

        renderData.clear()
        renderData.loadForScreen(screen)
        assertEquals(2, home.requests.count { it == EnergyGetPrefs.type }, "clear drops the dashboard's setup")
    }

    @Test
    fun noGridStatisticGivesNoLowCarbonFigure() = runTest {
        val home = EnergyHome(hasGrid = false) { error("not asked") }

        val snapshot = snapshot(home)

        assertNull(snapshot.lowCarbonPercent)
        assertEquals(0.0, snapshot.distribution.lowCarbonKwh)
        assertEquals(false, "energy/fossil_energy_consumption" in home.requests)
    }

    @Test
    fun failedFossilRequestGivesNoLowCarbonFigure() = runTest {
        val home = EnergyHome { throw HomeAssistantException(code = "home_assistant_error", message = "No CO2 sensor") }

        val snapshot = snapshot(home)

        assertNull(snapshot.lowCarbonPercent)
        assertEquals(0.0, snapshot.distribution.lowCarbonKwh)
    }

    @Test
    fun emptyFossilAnswerIsZeroFossilKwh() = runTest {
        val snapshot = snapshot(EnergyHome { buildJsonObject { } })

        assertEquals(100.0, snapshot.lowCarbonPercent ?: -1.0, 0.001)
        assertEquals(GRID_TOTAL_KWH, snapshot.distribution.lowCarbonKwh, 0.001)
    }

    @Test
    fun fossilKwhGivesLowCarbonKwhAndPercent() = runTest {
        val snapshot = snapshot(
            EnergyHome {
                buildJsonObject {
                    put("2026-12-01T00:00:00Z", 1.0)
                    put("2026-12-01T01:00:00Z", 2.0)
                }
            },
        )

        assertEquals(40.0, snapshot.lowCarbonPercent ?: -1.0, 0.001)
        assertEquals(2.0, snapshot.distribution.lowCarbonKwh, 0.001)
    }

    @Test
    fun parserTellsEmptyAnswerFromNoAnswer() {
        assertNull(EnergyDashboardParser.fossilKwh(null))
        assertEquals(0.0, EnergyDashboardParser.fossilKwh(emptyMap()))
        assertEquals(3.0, EnergyDashboardParser.fossilKwh(mapOf("a" to 1.0, "b" to null, "c" to 2.0)))
    }
}
