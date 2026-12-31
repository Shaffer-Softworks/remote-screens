@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.freeform

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxHeight
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.requiredHeightIn
import androidx.compose.remote.creation.dsl.requiredWidthIn
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.keptHorizontalScroll
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.Tile

/**
 * The size in dp that [node] takes in its parent's inner space [avail], laid out along [axis].
 * [share] is the room a `fill` or `weight:N` child gets on the main axis.
 */
internal fun DocContext.resolveNodeSize(
    node: Node,
    avail: Dims,
    axis: Axis,
    share: Dims
): Dims {
    val nat = node.natural()

    /**
     * One side of the node: a `fill` takes [shared] on the [main] axis and [room] across it, a weight takes
     * [shared], a dp size is exact, and a `wrap` takes its [natural] size up to [room].
     */
    fun resolveAxisSize(
        spec: Spec,
        room: Float,
        shared: Float,
        natural: Float,
        main: Boolean
    ) = when (spec) {
        Spec.Fill -> if (main) shared else room
        is Spec.Dp -> spec.value
        is Spec.Weight -> shared
        Spec.Wrap -> if (natural > 0f) minOf(natural, room) else room
    }

    return Dims(
        resolveAxisSize(
            spec = Spec.of(node.size.width),
            room = avail.w,
            shared = if (axis == Axis.ROW) share.w else avail.w,
            natural = nat.w,
            main = axis == Axis.ROW,
        ),
        resolveAxisSize(
            spec = Spec.of(node.size.height),
            room = avail.h,
            shared = if (axis == Axis.COLUMN) share.h else avail.h,
            natural = nat.h,
            main = axis == Axis.COLUMN,
        ),
    )
}

/** [sizeModifier], with a wrapped side set to what the server worked out, for components that draw to a known size. */
internal fun DocContext.measured(
    node: Node,
    axis: Axis,
    self: Dims
): Modifier {
    var modifier = sizeModifier(node, axis)

    if (node.size.width == "wrap") modifier = modifier.width(units.px(self.w))

    if (node.size.height == "wrap") modifier = modifier.height(units.px(self.h))

    return modifier
}

/**
 * [sizeModifier] for a `spacer`. One that wraps both sides is a square of the default spacer size, grown by its
 * padding as the editor's border-box CSS grows it: a padded size would otherwise eat the padding and stay small.
 */
internal fun DocContext.spacerSize(node: Node, axis: Axis): Modifier {
    val modifier = sizeModifier(node, axis)

    return if (node.size.width == "wrap" && node.size.height == "wrap") {
        modifier.size(
            units.px(maxOf(Metrics.SPACER_DEFAULT_DP, node.style.padX)),
            units.px(maxOf(Metrics.SPACER_DEFAULT_DP, node.style.padY)),
        )
    } else {
        modifier
    }
}

/** [sizeModifier] for a `divider`. One that wraps both sides is a thin line across [axis]. */
internal fun DocContext.dividerSize(node: Node, axis: Axis): Modifier {
    var modifier = sizeModifier(node, axis)

    if (node.size.width == "wrap" && node.size.height == "wrap") {
        modifier = if (axis == Axis.ROW) {
            modifier.width(units.px(Metrics.DIVIDER_THICKNESS_DP)).fillMaxHeight()
        } else {
            modifier.fillMaxWidth().height(units.px(Metrics.DIVIDER_THICKNESS_DP))
        }
    }

    return modifier
}

/** Children of a wrapped row, column or box: fills become wraps so they take content size, not leftover room. */
internal fun Node.looseChildren(looseW: Boolean, looseH: Boolean): List<Node> =
    children.filter { child -> !child.hidden }.map { child ->
        var size = child.size

        if (looseW && isFillSpec(size.width)) {
            size = size.copy(width = "wrap")
        }

        if (looseH && isFillSpec(size.height)) {
            size = size.copy(height = "wrap")
        }

        if (size == child.size) {
            child
        } else {
            child.copy(size = size)
        }
    }

private data class Wrap(
    val children: List<Node>,
    val pinH: Boolean,
    val pinW: Boolean
)

/**
 * Draws a `row`, `column`, `box` or `flow` [node] in [given] dp and lays out its children.
 * A wrapped container whose children fill it is pinned to its content size, as the editor's CSS draws it.
 */
internal fun DocContext.container(
    node: Node,
    given: Dims,
    axis: Axis,
    pages: Pages
) {
    val wrap = node.wrap()

    val self = if (wrap.pinH || wrap.pinW) {
        val natural = content(node)

        Dims(
            w = if (wrap.pinW) minOf(natural.w, given.w) else given.w,
            h = if (wrap.pinH) minOf(natural.h, given.h) else given.h,
        )
    } else {
        given
    }

    val inner = Dims(
        (self.w - node.style.padX).coerceAtLeast(0f),
        (self.h - node.style.padY).coerceAtLeast(0f),
    )

    val gap = node.props["gap"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f

    val mine = when (node.type) {
        "row" -> Axis.ROW
        "column" -> Axis.COLUMN
        else -> Axis.BOX
    }

    val sizes = childSizes(
        children = wrap.children,
        inner = inner,
        axis = mine,
        gap = gap
    )

    val children = if (node.props["scroll"] == Tile.OPTION_TRUE) {
        wrap.children.sharedOut(sizes = sizes, axis = mine)
    } else {
        wrap.children
    }

    var base = sizeModifier(node, axis)

    if (wrap.pinH) base = base.height(units.px(self.h))

    if (wrap.pinW) base = base.width(units.px(self.w))

    base = keptToItsSize(base = base, node = node, mine = mine)

    val modifier = scrolled(
        modifier = styled(
            node = node,
            axis = axis,
            pages = pages,
            base = base
        ),
        node = node,
        mine = mine,
        self = self,
    )

    layOut(
        node = node,
        children = children,
        sizes = sizes,
        mine = mine,
        gap = gap,
        modifier = modifier,
        pages = pages
    )
}

/** A wrapped row or box takes its children's width; a wrapped column or box, their height. */
private fun Node.wrap(): Wrap {
    val looseW = (type == "row" || type == "box") && size.width == "wrap"
    val looseH = (type == "column" || type == "box") && size.height == "wrap"
    val children = looseChildren(looseW = looseW, looseH = looseH)
    val pinH = (type == "row" || type == "box") && size.height == "wrap" && children.any { isFillSpec(it.size.height) }
    val pinW = (type == "column" || type == "box") && size.width == "wrap" && children.any { isFillSpec(it.size.width) }

    return Wrap(children = children, pinH = pinH, pinW = pinW)
}

private fun DocContext.scrolled(
    modifier: Modifier,
    node: Node,
    mine: Axis,
    self: Dims
): Modifier {
    if (node.props["scroll"] != Tile.OPTION_TRUE) return modifier

    // Weight and fillMaxHeight are ignored on a scroller, so the list never moves and its children
    // paint through the header. An exact viewport, a max, and a clip are what make the drag take.
    return when (mine) {
        Axis.ROW -> {
            val viewport = units.px(self.w)

            modifier.width(viewport)
                .requiredWidthIn(max = viewport)
                .clip(RcShape.Rectangle)
                .keptHorizontalScroll("freeform.${node.id}")
        }
        Axis.COLUMN -> {
            val viewport = units.px(self.h)

            modifier.height(viewport)
                .requiredHeightIn(max = viewport)
                .clip(RcShape.Rectangle)
                .keptVerticalScroll("freeform.${node.id}")
        }
        Axis.BOX -> modifier
    }
}

private fun DocContext.layOut(
    node: Node,
    children: List<Node>,
    sizes: List<Dims>,
    mine: Axis,
    gap: Float,
    modifier: Modifier,
    pages: Pages,
) {
    val alignment = node.props["alignment"]
    val arrangement = node.props["arrangement"]

    if (node.type == "flow") {
        flowChildren(
            children = children,
            sizes = sizes,
            gap = gap,
            modifier = modifier,
            alignment = alignment,
            pages = pages
        )

        return
    }

    when (mine) {
        Axis.COLUMN -> rcScope.Column(
            modifier = modifier,
            horizontal = horizontal(alignment),
            vertical = columnArrangement(arrangement),
        ) {
            drawChildren(
                children = children,
                sizes = sizes,
                mine = mine,
                gap = gap,
                pages = pages
            )
        }
        Axis.ROW -> rcScope.Row(
            modifier = modifier,
            horizontal = rowArrangement(arrangement),
            vertical = vertical(alignment),
        ) {
            drawChildren(
                children = children,
                sizes = sizes,
                mine = mine,
                gap = gap,
                pages = pages
            )
        }
        Axis.BOX -> boxChildren(
            children = children,
            sizes = sizes,
            modifier = modifier,
            alignment = alignment,
            gap = gap,
            pages = pages
        )
    }
}

private fun DocContext.flowChildren(
    children: List<Node>,
    sizes: List<Dims>,
    gap: Float,
    modifier: Modifier,
    alignment: String?,
    pages: Pages,
) {
    // A flow has no spacing of its own: each child carries the gap after it and below it.
    rcScope.Flow(
        modifier = modifier,
        horizontal = horizontal(alignment),
        vertical = RcVerticalPositioning.Top,
    ) {
        children.forEachIndexed { i, child ->
            Box(
                Modifier.padding(
                    start = 0f,
                    top = 0f,
                    end = units.px(gap),
                    bottom = units.px(gap)
                )
            ) {
                this@flowChildren.node(
                    node = child,
                    self = sizes[i],
                    axis = Axis.BOX,
                    pages = pages
                )
            }
        }
    }
}

private fun DocContext.boxChildren(
    children: List<Node>,
    sizes: List<Dims>,
    modifier: Modifier,
    alignment: String?,
    gap: Float,
    pages: Pages,
) {
    val parts = (alignment ?: "top-start").split('-')

    val (vertAlign, horizonAlign) = if (parts.size == 2) {
        parts[0] to parts[1]
    } else {
        parts[0] to parts[0]
    }

    rcScope.Box(
        modifier = modifier,
        horizontal = horizontal(horizonAlign),
        vertical = vertical(vertAlign),
    ) {
        drawChildren(
            children = children,
            sizes = sizes,
            mine = Axis.BOX,
            gap = gap,
            pages = pages
        )
    }
}

private fun DocContext.drawChildren(
    children: List<Node>,
    sizes: List<Dims>,
    mine: Axis,
    gap: Float,
    pages: Pages,
) {
    children.forEachIndexed { i, child ->
        if (i > 0 && gap > 0f) {
            rcScope.Spacer(
                if (mine == Axis.ROW) {
                    Modifier.width(units.px(gap))
                } else {
                    Modifier.height(units.px(gap))
                },
            )
        }

        val place = child.props["place"]

        if (place == null) {
            node(
                node = child,
                self = sizes[i],
                axis = mine,
                pages = pages
            )
        } else {
            placed(
                child = child,
                place = place,
                self = sizes[i],
                axis = mine,
                pages = pages
            )
        }
    }
}

/**
 * [child] aligned on its own within its parent ([place]): across a column (start, center, end), across a row (top,
 * center, bottom) or anywhere in a box (`top-end`). A box spanning the parent's cross axis, sized like [child] along
 * the main one, holds it where it asks.
 */
internal fun DocContext.placed(
    child: Node,
    place: String,
    self: Dims,
    axis: Axis,
    pages: Pages
) {
    val doc = this

    fun main(
        spec: String,
        weight: (Float) -> Modifier,
        fill: Modifier,
        dp: (Float) -> Modifier
    ): Modifier =
        when (val sizeSpec = Spec.of(spec)) {
            is Spec.Weight -> weight(sizeSpec.value)
            Spec.Fill -> fill
            is Spec.Dp -> dp(sizeSpec.value)
            Spec.Wrap -> Modifier
        }

    val parts = place.split('-')

    val (vertAlign, horizonAlign) = if (parts.size == 2) {
        parts[0] to parts[1]
    } else {
        parts[0] to parts[0]
    }

    when (axis) {
        Axis.COLUMN -> rcScope.Box(
            modifier = main(
                spec = child.size.height,
                weight = { Modifier.verticalWeight(it) },
                fill = Modifier.verticalWeight(1f),
                dp = { Modifier.height(units.px(it)) },
            ).fillMaxWidth(),
            horizontal = horizontal(place),
            vertical = RcVerticalPositioning.Top,
        ) {
            doc.node(
                node = child,
                self = self,
                axis = Axis.BOX,
                pages = pages
            )
        }
        Axis.ROW -> rcScope.Box(
            modifier = main(
                spec = child.size.width,
                weight = { Modifier.horizontalWeight(it) },
                fill = Modifier.horizontalWeight(1f),
                dp = { Modifier.width(units.px(it)) },
            ).fillMaxHeight(),
            horizontal = RcHorizontalPositioning.Start,
            vertical = vertical(place),
        ) {
            doc.node(
                node = child,
                self = self,
                axis = Axis.BOX,
                pages = pages
            )
        }
        Axis.BOX -> rcScope.Box(
            modifier = Modifier.fillMaxSize(),
            horizontal = horizontal(horizonAlign),
            vertical = vertical(vertAlign),
        ) {
            doc.node(
                node = child,
                self = self,
                axis = Axis.BOX,
                pages = pages
            )
        }
    }
}

/** The size of each child: fixed and wrapped ones first, then what is left shared out by weight. */
internal fun DocContext.childSizes(
    children: List<Node>,
    inner: Dims,
    axis: Axis,
    gap: Float
): List<Dims> {
    if (axis == Axis.BOX) {
        return children.map {
            resolveNodeSize(
                node = it,
                avail = inner,
                axis = Axis.BOX,
                share = inner
            )
        }
    }

    val main = { dims: Dims -> if (axis == Axis.ROW) {
        dims.w
    } else {
        dims.h
    } }

    val mainSpec = { node: Node -> Spec.of(
        if (axis == Axis.ROW) {
            node.size.width
        } else {
            node.size.height
        },
    ) }

    val weightOf = { node: Node -> when (val sizeSpec = mainSpec(
        node,
    )) { is Spec.Weight -> sizeSpec.value; Spec.Fill -> 1f; else -> 0f } }

    val fixed = children.filter { weightOf(it) == 0f }.sumOf {
        main(
            resolveNodeSize(
                node = it,
                avail = inner,
                axis = axis,
                share = Dims(0f, 0f)
            )
        ).toDouble()
    }.toFloat()

    val weights = children.sumOf { weightOf(it).toDouble() }.toFloat()

    val left = (main(inner) - fixed - gap * (children.size - 1).coerceAtLeast(0)).coerceAtLeast(0f)

    return children.map { child ->
        val weight = weightOf(child)

        val part = if (weights > 0f) {
            left * weight / weights
        } else {
            0f
        }

        resolveNodeSize(
            node = child,
            avail = inner,
            axis = axis,
            share = if (axis == Axis.ROW) {
                Dims(part, inner.h)
            } else {
                Dims(inner.w, part)
            },
        )
    }
}

/** A box child's horizontal position from an `align` spec: `center`, `end`, or start for anything else. */
internal fun horizontal(spec: String?): RcHorizontalPositioning = when (spec) {
    "center" -> RcHorizontalPositioning.Center
    "end" -> RcHorizontalPositioning.End
    else -> RcHorizontalPositioning.Start
}

/** A box child's vertical position from an `align` spec: `center`, `end` or `bottom`, or top for anything else. */
internal fun vertical(spec: String?): RcVerticalPositioning = when (spec) {
    "center" -> RcVerticalPositioning.Center
    "end", "bottom" -> RcVerticalPositioning.Bottom
    else -> RcVerticalPositioning.Top
}

/**
 * How a row spreads its children along its width: `center`, `end`, `spaceBetween`, `spaceEvenly`,
 * `spaceAround`, or start for anything else.
 */
internal fun rowArrangement(spec: String?): RcRowHorizontalPositioning = when (spec) {
    "center" -> RcRowHorizontalPositioning.Center
    "end" -> RcRowHorizontalPositioning.End
    "spaceBetween" -> RcRowHorizontalPositioning.SpaceBetween
    "spaceEvenly" -> RcRowHorizontalPositioning.SpaceEvenly
    "spaceAround" -> RcRowHorizontalPositioning.SpaceAround
    else -> RcRowHorizontalPositioning.Start
}

/**
 * How a column spreads its children down its height: `center`, `end`, `spaceBetween`, `spaceEvenly`,
 * `spaceAround`, or top for anything else.
 */
internal fun columnArrangement(spec: String?): RcColumnVerticalPositioning = when (spec) {
    "center" -> RcColumnVerticalPositioning.Center
    "end" -> RcColumnVerticalPositioning.Bottom
    "spaceBetween" -> RcColumnVerticalPositioning.SpaceBetween
    "spaceEvenly" -> RcColumnVerticalPositioning.SpaceEvenly
    "spaceAround" -> RcColumnVerticalPositioning.SpaceAround
    else -> RcColumnVerticalPositioning.Top
}

/** Text alignment from an `align` prop: `center`, `end`, or start for anything else. */
internal fun align(spec: String?): RcTextAlign = when (spec) {
    "center" -> RcTextAlign.Center
    "end" -> RcTextAlign.End
    else -> RcTextAlign.Start
}

/** The name of the variable a bound component's words are sent in. */
fun nodeVar(nodeId: String) = "n.$nodeId.text"

