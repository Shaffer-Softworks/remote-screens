package tech.shaffersoftworks.remotescreens.server.render.widgets

import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.RenderFixture
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A reading that is too wide for its tile gets smaller on an ESP32 panel, as it would lose its end there. */
class ReadingSizeTest : RenderFixture() {
    private fun sizeOn(isPanel: Boolean, reading: String, roomDp: Float): Float = DocContext(
        units = Units(1f),
        palette = Themes.RPI,
        i18n = i18n,
        states = ha.states.value,
        homeAssistantConfig = ha.config.value,
        data = RenderData(),
        capabilities = PlayerCapabilities(panel = isPanel),
    ).readingSp(sample = reading, sp = Type.HEADLINE, roomDp = roomDp)

    @Test
    fun aReadingShrinksOnlyWhenItHasTo() {
        assertEquals(Type.HEADLINE, sizeOn(isPanel = true, reading = "12.8 °C", roomDp = 200f))
        assertTrue(sizeOn(isPanel = true, reading = "12.8 °C", roomDp = 70f) in Type.BODY..<Type.HEADLINE)
        assertEquals(Type.BODY, sizeOn(isPanel = true, reading = "1013.25 hPa", roomDp = 60f))
    }

    @Test
    fun aTabletKeepsTheSize() {
        assertEquals(Type.HEADLINE, sizeOn(isPanel = false, reading = "1013.25 hPa", roomDp = 60f))
    }
}
