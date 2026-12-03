@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.music

import tech.shaffersoftworks.remotescreens.server.render.overlaysOf
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveSearch

/** The component id for a native Music Assistant search overlay, placed at [boundsPx] in the document. */
internal fun DocContext.liveSearch(tileId: String, playerEntityId: String, boundsPx: SearchBoundsPx): Int {
    return outputs.addOverlay(
        LiveSearch(
            tileId = tileId,
            playerEntityId = playerEntityId,
            componentId = LiveSearch.FIRST_COMPONENT_ID + overlaysOf<LiveSearch>().size,
            xPx = boundsPx.x,
            yPx = boundsPx.y,
            widthPx = boundsPx.width,
            heightPx = boundsPx.height,
            page = renderingPage,
        ),
    )
}

/** Document-pixel rectangle for the native search field. */
data class SearchBoundsPx(val x: Int, val y: Int, val width: Int, val height: Int)
