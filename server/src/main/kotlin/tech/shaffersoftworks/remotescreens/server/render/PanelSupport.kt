package tech.shaffersoftworks.remotescreens.server.render

import kotlinx.serialization.Serializable
import tech.shaffersoftworks.remotescreens.server.render.cards.PanelCardRenderer
import tech.shaffersoftworks.remotescreens.shared.Tile

/**
 * What a small panel can draw, for the editor. It comes from the lists that [panelProfile] goes by, so the two cannot
 * disagree.
 */
@Serializable
data class PanelSupport(
    /** The types of free-form components. */
    val components: Set<String>,
    /** The tiles that are no entity or show one another way, and the domains of the other tiles. */
    val tileKinds: Set<String>,
    val tileDomains: Set<String>,
    /** With one of these on, a tile is not drawn. */
    val tileOptions: Set<String>,
    /** Properties of a component that are dropped. */
    val droppedProps: Set<String>,
    /** The kinds and domains whose card a panel can't show, so nothing opens it. */
    val kindsWithoutCard: Set<String>,
    /** How many tiles of a grid page are drawn. */
    val maxTiles: Int,
) {
    companion object {
        val CURRENT = PanelSupport(
            components = PANEL_COMPONENTS,
            tileKinds = PANEL_KINDS.map { it.wire }.toSet(),
            tileDomains = PANEL_DOMAINS,
            tileOptions = setOf(Tile.OPTION_STREAM, Tile.OPTION_MAP, Tile.OPTION_GRAPH),
            droppedProps = setOf(MARQUEE),
            kindsWithoutCard = PanelCardRenderer.KINDS_WITHOUT_CARD,
            maxTiles = PANEL_TILE_CAP,
        )
    }
}
