package tech.shaffersoftworks.remotescreens.server.feature.lights

import tech.shaffersoftworks.remotescreens.server.data.rooms.RoomsRepository

/**
 * The lights feature's shared data: the [rooms] (Home Assistant's areas, which the blinds page and the vacuum dialog
 * read too). `RenderDataRepository` copies them into `RenderData` for a screen with a lights page. The chosen room
 * and the open dialog are each tablet's own [LightsUiStore] (its `PanelUi.lights`), which [LightsActions] changes.
 */
class LightsData(
    val rooms: RoomsRepository,
)
