@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.freeform

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcInteger
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.labelInk
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Node

/**
 * Draws the chosen tab below the strip on every page. With false, only `tabs` that ask for it with [TABS_BODY_PROP]
 * (the editor's starter pages) do, and the others draw it over their strip as they did until Dec 2026.
 */
private const val IS_BODY_ALWAYS_BELOW = true

/** A `tabs` prop: with [TABS_BODY_BELOW], they draw as with [IS_BODY_ALWAYS_BELOW], whatever that is. */
private const val TABS_BODY_PROP = "body"
private const val TABS_BODY_BELOW = "below"

private fun Node.isBodyBelow() = IS_BODY_ALWAYS_BELOW || props[TABS_BODY_PROP] == TABS_BODY_BELOW

/** Tab strip plus a StateLayout of children; the player keeps the selected index in `n.<id>.tab`. */
internal fun DocContext.tabsNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val children = node.children.filter { !it.hidden }

    val labels = node.props["labels"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?: children.mapIndexed { index, child -> child.props["label"] ?: child.props["text"] ?: "Tab ${index + 1}" }

    val shown = labels.take(minOf(labels.size, children.size).coerceAtLeast(0))
    val tabVar = "n.${node.id}.tab"
    val selected = int(tabVar, 0)
    val gap = node.props["gap"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: Metrics.KEYS_GAP_DP
    val stripH = Metrics.TABS_STRIP_H
    val drawnStripH = if (node.isBodyBelow()) Metrics.TABS_STRIP_DRAWN_H else stripH

    val body = Dims(
        w = (self.w - node.style.padX).coerceAtLeast(1f),
        h = (self.h - node.style.padY - drawnStripH - gap).coerceAtLeast(1f),
    )

    rcScope.Column(
        styled(node = node, axis = axis, pages = pages, base = measured(node = node, axis = axis, self = self))
    ) {
        val doc = this@tabsNode
        doc.tabStrip(shown = shown, tabVar = tabVar, selected = selected, stripH = stripH)
        Spacer(Modifier.height(doc.units.px(gap)))

        val bodySize = Modifier.size(doc.units.px(body.w), doc.units.px(body.h))

        // A StateLayout draws its states at its parent's corner, over whatever stands above it, so the chosen tab
        // covers the strip. A Box of its own puts it below. It has an exact height: a weight stretches the tabs.
        if (node.isBodyBelow()) {
            Box(bodySize) { doc.tabBodies(node = node, selected = selected, dims = body, pages = pages) }
        } else {
            doc.tabBodies(node = node, selected = selected, dims = body, pages = pages)
        }
    }
}

/** The content of each tab of [node], of which the player shows the [selected] one. */
private fun DocContext.tabBodies(node: Node, selected: RcInteger, dims: Dims, pages: Pages) {
    rcScope.StateLayout(selected, Modifier.size(units.px(dims.w), units.px(dims.h))) {
        for (child in node.children.filter { !it.hidden }) {
            Box(Modifier.fillMaxSize()) {
                this@tabBodies.node(node = child, self = dims, axis = Axis.BOX, pages = pages)
            }
        }
    }
}

/** Mockup strip: "Note | Light" with a teal underline on the active label. */
internal fun DocContext.tabStrip(
    shown: List<String>,
    tabVar: String,
    selected: RcInteger,
    stripH: Float,
) {
    rcScope.StateLayout(selected, Modifier.fillMaxWidth().height(units.px(stripH))) {
        for (sel in shown.indices) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontal = RcRowHorizontalPositioning.Start,
                vertical = RcVerticalPositioning.Center,
            ) {
                val doc = this@tabStrip

                shown.forEachIndexed { index, label ->
                    if (index > 0) {
                        Spacer(Modifier.width(doc.units.px(Metrics.TABS_PIPE_GAP_DP)))
                        doc.label(text = "|", sp = Type.BODY, color = doc.role(Role.INK_DIM))
                        Spacer(Modifier.width(doc.units.px(Metrics.TABS_PIPE_GAP_DP)))
                    }

                    doc.tabLabel(
                        label = label,
                        active = index == sel,
                        ref = ActionRef(tile = "_", verb = "set", arg = "$tabVar|$index")
                    )
                }
            }
        }
    }
}

/** One tab of a `tabs` strip: [label] over an accent underline while [active]. A tap sends [ref]. */
internal fun DocContext.tabLabel(label: String, active: Boolean, ref: ActionRef) {
    val underlineW = maxOf(label.length * Metrics.TABS_CHAR_W_DP, Metrics.TABS_UNDERLINE_MIN_W)

    rcScope.Column(withTapAction(Modifier, ref), horizontal = RcHorizontalPositioning.Center) {
        val doc = this@tabLabel

        doc.label(
            text = label,
            sp = Type.BODY,
            color = if (active) doc.role(Role.INK) else doc.constantColor(doc.labelInk(Role.INK_DIM)),
            weight = if (active) Weight.SEMI_BOLD else Weight.NORMAL,
        )

        Spacer(Modifier.height(doc.units.px(Metrics.TABS_UNDERLINE_GAP_DP)))

        Box(
            Modifier.size(doc.units.px(underlineW), doc.units.px(Metrics.TABS_UNDERLINE_H))
                .background(if (active) doc.role(Role.ACCENT) else doc.role(Role.PAGE)),
        )
    }
}
