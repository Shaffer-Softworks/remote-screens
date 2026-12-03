package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.render.overlaysOf
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveEnergyDashboard
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveAssist
import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** A missing capability still falls back to its update prompt; a present one leaves only the native view's box. */
class CapabilitiesRenderTest : RenderFixture() {
    private val assistScreen = DemoLayout.screen().let { it.copy(pages = it.pages + DemoLayout.assistPage()) }

    private fun renderText(screen: Screen, capabilities: PlayerCapabilities): Pair<RenderedDoc, String> {
        val data = runBlocking { RenderDataRepository(ha).loadForScreen(screen) }
        val input = RenderInput(ha.states.value, i18n, ha.config.value, data, capabilities = capabilities)
        val doc = ScreenRenderer.render(screen, tablet, input)

        return doc to String(doc.bytes, Charsets.ISO_8859_1)
    }

    @Test
    fun assistWithoutTheCapabilityShowsTheUpdatePrompt() {
        val (_, text) = renderText(assistScreen, PlayerCapabilities.NONE)

        assertContains(text, "Update the tablet app for Assist")
    }

    @Test
    fun assistWithTheCapabilityHasNoUpdatePrompt() {
        val (doc, text) = renderText(assistScreen, PlayerCapabilities(assist = true))

        assertFalse("Update the tablet app for Assist" in text)
        assertEquals("as1", doc.docContext.overlaysOf<LiveAssist>().single().tileId)
    }

    @Test
    fun energyDashboardWithoutTheCapabilityShowsTheUpdatePrompt() {
        val (_, text) = renderText(energyDashboardScreen, PlayerCapabilities.NONE)

        assertContains(text, "Update the tablet app for the Energy dashboard")
    }

    @Test
    fun energyDashboardWithTheCapabilityHasNoUpdatePrompt() {
        val (doc, text) = renderText(energyDashboardScreen, PlayerCapabilities(energyDashboard = true))

        assertFalse("Update the tablet app for the Energy dashboard" in text)
        assertEquals("ed1", doc.docContext.overlaysOf<LiveEnergyDashboard>().single().tileId)
    }

    @Test
    fun oneCapabilityDoesNotTurnOnAnother() {
        val (_, text) = renderText(energyDashboardScreen, PlayerCapabilities(assist = true))

        assertContains(text, "Update the tablet app for the Energy dashboard")
    }
}
