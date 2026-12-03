package tech.shaffersoftworks.remotescreens.server.feature.vacuum

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.rooms.RoomsRepository

/**
 * The vacuum feature's shared data: each vacuum's [rooms] for selective cleaning, named from the shared
 * [RoomsRepository]. `RenderDataRepository` copies them into `RenderData`. The chosen vacuum, the rooms dialog and
 * its selection are each tablet's own [VacuumUiStore] (its `PanelUi.vacuum`); [VacuumActions] changes it and starts
 * a clean.
 */
class VacuumData(
    homeAssistant: HomeAssistant,
    areas: RoomsRepository,
    val rooms: VacuumRoomsRepository = VacuumRoomsRepository(homeAssistant = homeAssistant, areas = areas),
)
