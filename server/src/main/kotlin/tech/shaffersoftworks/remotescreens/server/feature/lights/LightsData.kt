package tech.shaffersoftworks.remotescreens.server.feature.lights

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant

/**
 * The lights feature's data: each lights page's [ui] state and the [rooms] read from Home Assistant's registries.
 * `RenderDataRepository` copies both into `RenderData` for a screen with a lights page; [LightsActions] changes
 * [ui] when a lights key is tapped. The blinds page reads its rooms from [rooms] too, with `BLINDS_DOMAINS`.
 *
 * One instance serves the whole add-on, so every tablet shares it (see [LightsUiStore]).
 */
class LightsData(
    homeAssistant: HomeAssistant,
    val ui: LightsUiStore = LightsUiStore(),
    val rooms: LightsRoomsRepository = LightsRoomsRepository(homeAssistant),
)
