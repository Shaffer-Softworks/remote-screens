package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.render.panels.lights.LightsDialogLayer
import tech.shaffersoftworks.remotescreens.server.render.panels.vacuum.VacuumDialogLayer
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TileKind

/**
 * What a full-page panel draws over the whole screen, bars included, as Android draws a dialog window: the lights
 * dialog and the vacuum rooms dialog. [ScreenRenderer] draws each one after the page's nav bar, at the document's
 * origin, so nothing on the page covers it. A panel adds its layer to [OVER_BARS_LAYERS].
 */
fun interface OverBarsLayer {
    /** Draws the layer for [tile], which fills [box]; [spec] is the whole screen. Draws nothing when it is closed. */
    fun draw(doc: DocContext, tile: Tile, box: TileBox, spec: GridSpec)
}

/** Each edge-to-edge panel kind that draws over the bars, in the order the layers are drawn. */
internal val OVER_BARS_LAYERS: List<Pair<TileKind, OverBarsLayer>> = listOf(
    TileKind.LIGHTS to LightsDialogLayer,
    TileKind.VACUUM to VacuumDialogLayer,
)
