package tech.shaffersoftworks.remotescreens.server.feature.blinds

/**
 * The blinds feature's data: each blinds page's [ui] state (the chosen room). The rooms themselves are the shared
 * `data.rooms.RoomsRepository`, read with `BLINDS_DOMAINS`. `RenderDataRepository` copies both into `RenderData`;
 * [BlindsActions] changes [ui].
 *
 * One instance serves the whole add-on, so every tablet shares it (see [BlindsUiStore]).
 */
class BlindsData(
    val ui: BlindsUiStore = BlindsUiStore(),
)
