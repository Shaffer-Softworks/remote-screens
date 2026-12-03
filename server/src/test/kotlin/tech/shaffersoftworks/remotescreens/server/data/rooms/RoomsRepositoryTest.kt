package tech.shaffersoftworks.remotescreens.server.data.rooms

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AreaRegistryList
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HaRequest
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VACUUM_CLEAN_AREA_FEATURE
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumCleanMethod
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumRoomsRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomsRepositoryTest {
    /** The demo home, counting how often the area registry is asked for. */
    private class CountingHome(private val home: DemoHome) : HomeAssistant by home {
        var areaRequests = 0

        override suspend fun <R> send(request: HaRequest<R>): R {
            if (request == AreaRegistryList) areaRequests++

            return home.send(request)
        }
    }

    private val demo = DemoHome().apply {
        val robot = states.value.getValue("vacuum.robot")
        val features = checkNotNull(robot.common.supportedFeatureBits).toInt() or VACUUM_CLEAN_AREA_FEATURE
        set("vacuum.robot", robot.state, mapOf("supported_features" to JsonPrimitive(features)))
    }

    private val home = CountingHome(demo)
    private val rooms = RoomsRepository(home)
    private val vacuumRooms = VacuumRoomsRepository(homeAssistant = home, areas = rooms)

    @Test
    fun aVacuumsAreaNamesAreTheAreaRegistrysNames() = runBlocking {
        val registry = demo.send(AreaRegistryList).associate { it.areaId to it.displayName }
        val areas = checkNotNull(vacuumRooms.rooms("vacuum.robot"))

        assertEquals(VacuumCleanMethod.AREA, areas.method)
        assertTrue(areas.rooms.isNotEmpty())

        for (room in areas.rooms) {
            assertEquals(registry[room.id], room.name, room.id)
        }
    }

    @Test
    fun theVacuumDialogSharesTheLightsPagesAreaList() = runBlocking {
        rooms.rooms(LIGHTS_DOMAINS)
        vacuumRooms.rooms("vacuum.robot")

        assertEquals(1, home.areaRequests)
    }

    @Test
    fun areaNamesKeepEveryArea() = runBlocking {
        val registry = demo.send(AreaRegistryList).associate { it.areaId to it.displayName }

        assertEquals(registry, rooms.areaNames())
    }
}
