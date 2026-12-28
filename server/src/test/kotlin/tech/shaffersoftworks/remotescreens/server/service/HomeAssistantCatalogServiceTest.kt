package tech.shaffersoftworks.remotescreens.server.service

import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.routes.model.ReadingsRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HomeAssistantCatalogServiceTest {
    @Test
    fun anEntityWithoutItsOwnAreaTakesTheDevicesArea() = runBlocking {
        val catalog = HomeAssistantCatalogService(DemoHome())

        val entities = catalog.entities()
        val hallwaySwitch = assertNotNull(entities.find { it.entityId == "switch.hallway_light" })
        assertEquals("hallway", hallwaySwitch.area)

        val livingRoomLight = assertNotNull(entities.find { it.entityId == "light.living_room" })
        assertEquals("living_room", livingRoomLight.area)
    }

    @Test
    fun areasComeFromTheAreaRegistry() = runBlocking {
        val catalog = HomeAssistantCatalogService(DemoHome())

        val areas = catalog.areas()

        assertEquals(
            listOf("Bedroom", "Garden", "Hallway", "Kitchen", "Living room"),
            areas.map { it.name },
        )

        assertNull(areas.find { it.id == "missing" })
    }

    @Test
    fun readingsLeaveOutWhatHomeAssistantDoesNotHave() = runBlocking {
        val template = "{{ 1 + 1 }}"
        val home = DemoHome()
        home.followTemplates(setOf(template))

        val readings = HomeAssistantCatalogService(home).readings(
            ReadingsRequest(
                templates = setOf(template, "{{ 'not saved yet' }}"),
                entityIds = setOf("light.living_room", "light.missing"),
                attributes = mapOf(
                    "light.living_room" to setOf("friendly_name", "missing"),
                    "light.missing" to setOf("friendly_name"),
                ),
            ),
        )

        assertEquals(setOf(template), readings.templates.keys)
        assertEquals(setOf("light.living_room"), readings.states.keys)
        assertEquals(setOf("light.living_room"), readings.attributes.keys)
        assertEquals(setOf("friendly_name"), readings.attributes.getValue("light.living_room").keys)
    }
}
