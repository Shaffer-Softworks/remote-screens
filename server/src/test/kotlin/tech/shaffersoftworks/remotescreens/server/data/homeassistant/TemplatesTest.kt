package tech.shaffersoftworks.remotescreens.server.data.homeassistant

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonPrimitive
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val OUTSIDE = "{{ states('sensor.outside_temperature') }} °C"

class TemplatesTest {
    @Test
    fun aTemplateAlwaysGetsTheSameMadeUpEntity() {
        val entityId = templateEntityId(OUTSIDE)

        assertEquals(entityId, templateEntityId(OUTSIDE))
        assertNotEquals(entityId, templateEntityId("$OUTSIDE!"))
        assertTrue(isTemplateEntityId(entityId))
        assertTrue(!isTemplateEntityId("sensor.outside_temperature"))
    }

    @Test
    fun aRenderingIsShownAsText() {
        assertEquals("21.5 °C", templateText(JsonPrimitive("21.5 °C")))
        assertEquals("3", templateText(JsonPrimitive(3)))
        assertEquals("""["a","b"]""", templateText(buildJsonArray { add(JsonPrimitive("a")); add(JsonPrimitive("b")) }))
        assertEquals("", templateText(null))
    }

    @Test
    fun aRenderTemplateEventHasNoTypeButCarriesItsResult() {
        val text = """{"id": 7, "type": "event", "event": {"result": "21.5 °C", "listeners": {"all": false}}}"""
        val event = assertIs<HaInbound.Event>(HA_JSON.decodeFromString(HaInbound.serializer(), text))

        assertEquals(7, event.id)
        assertEquals("", event.event.eventType)
        assertEquals("21.5 °C", event.event.result?.jsonPrimitive?.content)
    }

    @Test
    fun theSubscriptionAsksForErrors() {
        val payload = RenderTemplate(template = OUTSIDE, reportErrors = true).payload()

        assertEquals(OUTSIDE, payload["template"]?.jsonPrimitive?.content)
        assertEquals("true", payload["report_errors"]?.jsonPrimitive?.content)
        assertEquals("render_template", RenderTemplate(template = OUTSIDE, reportErrors = true).type)
    }

    @Test
    fun theDemoShowsEachFollowedTemplateAsItsOwnText() {
        val home = DemoHome()

        home.followTemplates(setOf(OUTSIDE))
        assertEquals(OUTSIDE, home.states.value[templateEntityId(OUTSIDE)]?.state)

        home.followTemplates(emptySet())
        assertTrue(home.states.value.keys.none(::isTemplateEntityId))
    }
}
