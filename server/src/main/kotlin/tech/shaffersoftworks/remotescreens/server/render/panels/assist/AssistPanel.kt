@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.assist

import tech.shaffersoftworks.remotescreens.server.render.overlaysOf
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveAssist
import androidx.compose.remote.creation.dsl.RcComponentId
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.componentId
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.padding
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.surfaceColor
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.shared.Tile

private const val STUB_PAD_DP = 24

/**
 * Remote Compose hole for the Assist page. Capable players paint the conversation over [componentId].
 * Older players see the update prompt.
 */
@Suppress("UnusedParameter")
fun DocContext.assistPanel(tile: Tile, box: TileBox) {
    val componentId = outputs.addOverlay(
        LiveAssist(
            tileId = tile.id,
            page = renderingPage,
            componentId = LiveAssist.FIRST_COMPONENT_ID + overlaysOf<LiveAssist>().size,
        ),
    )

    rcScope.Box(
        modifier = Modifier
            .fillMaxSize()
            .componentId(RcComponentId.of(componentId))
            .background(surfaceColor(Role.PAGE))
            .padding(units.px(STUB_PAD_DP)),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        if (!capabilities.assist) {
            label(
                text = "Update the tablet app for Assist",
                sp = Type.BODY,
                color = role(Role.INK_DIM),
            )
        }
    }
}
