package tech.shaffersoftworks.remotescreens.server.feature.vacuum

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.rooms.RoomsRepository

/**
 * The vacuum feature's data: the [ui] state of each vacuum page and card, and each vacuum's [rooms] for selective
 * cleaning, named from the shared [RoomsRepository]. `RenderDataRepository` copies both into `RenderData`;
 * [VacuumActions] changes [ui] and starts a clean.
 *
 * One instance serves the whole add-on, so every tablet shares it (see [VacuumUiStore]).
 */
class VacuumData(
    homeAssistant: HomeAssistant,
    areas: RoomsRepository,
    val ui: VacuumUiStore = VacuumUiStore(),
    val rooms: VacuumRoomsRepository = VacuumRoomsRepository(homeAssistant = homeAssistant, areas = areas),
)
