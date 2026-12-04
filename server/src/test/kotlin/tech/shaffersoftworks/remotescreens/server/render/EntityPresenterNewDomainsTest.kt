package tech.shaffersoftworks.remotescreens.server.render

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The domains that used to fall back to the generic toggle tile: update, event, remote, sun, text and dates. */
class EntityPresenterNewDomainsTest {
    private val i18n = I18n(
        language = "en",
        ownWords = I18n.load("en"),
        homeAssistantWords = emptyMap(),
        is24Hour = true,
    )

    private fun view(entityId: String, state: String, attributes: String = "{}"): EntityView =
        EntityPresenter.entityView(
            entityState = EntityState(entityId, state, Json.parseToJsonElement(attributes).jsonObject),
            i18n = i18n,
        )

    @Test
    fun everyNewDomainHasItsOwnTile() {
        for (domain in listOf("update", "event", "remote", "sun", "text", "date", "datetime", "time")) {
            assertNotNull(Catalogue.of(domain), domain)
        }
    }

    @Test
    fun aWaitingUpdateShowsTheVersionItOffers() {
        val waiting = view(entityId = "update.core", state = "on", attributes = """{"latest_version": "2026.12.1"}""")

        assertTrue(waiting.on)
        assertEquals("On · 2026.12.1", waiting.stateText)
        assertEquals("package-up", waiting.icon)

        val current = view(entityId = "update.core", state = "off", attributes = """{"latest_version": "2026.12.1"}""")

        assertFalse(current.on)
        assertEquals("Off", current.stateText)
        assertEquals("package-variant-closed-check", current.icon)
    }

    @Test
    fun anUpdateTapInstallsAfterASecondTap() {
        val update = assertNotNull(Catalogue.of("update"))

        assertEquals("action", update.tap)
        assertEquals("install", update.defaultVerb)
        assertTrue(update.actions.getValue("install").confirm)
    }

    @Test
    fun anEventShowsItsLastEventTypeNotTheTimeItFired() {
        val pressed = view(
            entityId = "event.doorbell",
            state = "2026-12-04T05:00:00.000+00:00",
            attributes = """{"event_type": "double_press"}""",
        )

        assertEquals("Double press", pressed.stateText)
    }

    @Test
    fun theSunIsOnAboveTheHorizon() {
        val day = view(entityId = "sun.sun", state = "above_horizon")
        val night = view(entityId = "sun.sun", state = "below_horizon")

        assertTrue(day.on)
        assertEquals("weather-sunny", day.icon)
        assertFalse(night.on)
        assertEquals("weather-night", night.icon)
    }

    @Test
    fun textAndDateEntitiesShowTheirStateAsItIs() {
        assertEquals("hello world", view(entityId = "text.note", state = "hello world").stateText)
        assertEquals("2026-12-04", view(entityId = "date.bin_day", state = "2026-12-04").stateText)
        assertEquals("07:30:00", view(entityId = "time.alarm", state = "07:30:00").stateText)
    }

    @Test
    fun aRemoteTogglesLikeASwitch() {
        val remote = assertNotNull(Catalogue.of("remote"))

        assertTrue(remote.toggle)
        assertEquals("remote.toggle", remote.actions.getValue("toggle").service)
        assertTrue(view(entityId = "remote.living_room_tv", state = "on").on)
    }
}
