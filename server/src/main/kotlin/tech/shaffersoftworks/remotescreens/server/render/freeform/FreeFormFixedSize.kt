@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.freeform

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.requiredHeightIn
import androidx.compose.remote.creation.dsl.requiredWidthIn
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.Tile

/**
 * A row with a dp width, or a column with a dp height, grows to all the room its parent has once a child takes a
 * weight in it, and pushes its siblings off the page. A maximum keeps it at its size. A scroller has its own (see
 * [scrolled]). A panel keeps to the size as it is, and does not know the operation.
 */
internal fun DocContext.keptToItsSize(base: Modifier, node: Node, mine: Axis): Modifier {
    if (capabilities.panel || node.props["scroll"] == Tile.OPTION_TRUE) return base

    val width = Spec.of(node.size.width) as? Spec.Dp
    val height = Spec.of(node.size.height) as? Spec.Dp

    return when (mine) {
        Axis.ROW if width != null && node.children.any { isFillSpec(it.size.width) } ->
            base.requiredWidthIn(max = units.px(width.value))
        Axis.COLUMN if height != null && node.children.any { isFillSpec(it.size.height) } ->
            base.requiredHeightIn(max = units.px(height.value))
        else -> base
    }
}
