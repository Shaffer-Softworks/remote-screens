package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantConfig
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities

/**
 * What one document is drawn from: the tablet's density, the theme, the language, Home Assistant's states and
 * config, the data fetched for the screen or card, what the tablet's app can draw, and its intercom view. Nothing
 * here changes while the document is written. [DocContext] reads it; renderers read it through [DocContext].
 */
class DocInputs(
    val units: Units,
    val palette: Palette,
    val i18n: I18n,
    val states: Map<String, EntityState>,
    val homeAssistantConfig: HomeAssistantConfig,
    val data: RenderData,
    /**
     * What the tablet's app can draw. Without `calendarDialogs` the calendar page hides the add key and the
     * hold-to-delete hint; with `energyDashboard` or `assist` that page's hole stays blank for the player to paint.
     */
    val capabilities: PlayerCapabilities = PlayerCapabilities.NONE,
    /** The intercom page for this tablet. Null on a document that has no intercom tile. */
    val intercom: IntercomView? = null,
)
