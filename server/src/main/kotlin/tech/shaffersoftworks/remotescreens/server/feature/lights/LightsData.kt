package tech.shaffersoftworks.remotescreens.server.feature.lights

import tech.shaffersoftworks.remotescreens.server.data.rooms.RoomsRepository

/**
 * The lights feature's data: each lights page's [ui] state and the shared [rooms] (Home Assistant's areas, which the
 * blinds page and the vacuum dialog read too). `RenderDataRepository` copies both into `RenderData` for a screen with
 * a lights page; [LightsActions] changes [ui] when a lights key is tapped.
 *
 * One instance serves the whole add-on, so every tablet shares it (see [LightsUiStore]).
 */
class LightsData(
    val rooms: RoomsRepository,
    val ui: LightsUiStore = LightsUiStore(),
)
