@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.widgets

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.clip
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import java.util.Locale

/** The free-form prop, and the person tile option, that names a [PhotoShape]. */
const val SHAPE_PROP = "shape"

/** Rounded corners as a share of the shorter side. */
private const val ROUNDED_SHARE = 0.16f

/** What a squircle or hexagon falls back to on a player without path clips: softer rounded corners. */
private const val FALLBACK_SHARE = 0.28f

/** How far a squircle's curve handles reach from each corner, as a share of the side. Smaller is squarer. */
private const val SQUIRCLE_HANDLE = 0.08f

/** A hexagon's slanted sides meet the vertical ones a quarter of the way down. */
private const val HEXAGON_SHOULDER = 0.25f

/**
 * The outline a photo or picture is clipped to. Circle and rounded are rounded corners, which every player draws.
 * Squircle and hexagon are path clips (`MODIFIER_CLIP_PATH`), which need `textInputClipPath`; older players get
 * rounded corners instead.
 */
enum class PhotoShape(val wire: String) {
    CIRCLE("circle"),
    ROUNDED("rounded"),
    SQUIRCLE("squircle"),
    HEXAGON("hexagon"),
    ;

    /** Whether this shape is drawn with a path clip on a player that has them. */
    val isPath: Boolean get() = this == SQUIRCLE || this == HEXAGON

    companion object {
        /** The shape whose wire name is [wire], or null for none or an unknown name. */
        fun fromWire(wire: String?): PhotoShape? = entries.firstOrNull { it.wire == wire }
    }
}

/** [modifier] clipped to [shape] for a box [widthDp] by [heightDp]. */
fun DocContext.clipTo(modifier: Modifier, shape: PhotoShape, widthDp: Float, heightDp: Float): Modifier {
    val shorter = minOf(widthDp, heightDp)

    return when {
        shape == PhotoShape.CIRCLE -> modifier.clip(rounded(shorter / 2f))
        shape == PhotoShape.ROUNDED -> modifier.clip(rounded(shorter * ROUNDED_SHARE))
        !capabilities.textInputClipPath -> modifier.clip(rounded(shorter * FALLBACK_SHARE))
        else -> modifier.clip(
            RcShape.path(path(rawSvg = shapeOutline(shape, units.px(widthDp), units.px(heightDp)))),
        )
    }
}

/**
 * The outline of [shape] in a box [width] by [height] pixels, as the absolute `M`, `L`, `C`, `Z` commands
 * [tech.shaffersoftworks.remotescreens.server.render.Rc.path] reads. Circle and rounded have none: they are
 * rounded corners.
 */
internal fun shapeOutline(shape: PhotoShape, width: Float, height: Float): String {
    val commands = when (shape) {
        PhotoShape.SQUIRCLE -> squircle(width, height)
        PhotoShape.HEXAGON -> hexagon(width, height)
        PhotoShape.CIRCLE, PhotoShape.ROUNDED -> error("$shape is drawn with rounded corners")
    }

    return commands.joinToString(" ") { part ->
        when (part) {
            is Float -> String.format(Locale.ROOT, "%.1f", part)
            else -> part.toString()
        }
    }
}

private fun squircle(width: Float, height: Float): List<Any> {
    val nearX = width * SQUIRCLE_HANDLE
    val nearY = height * SQUIRCLE_HANDLE
    val farX = width - nearX
    val farY = height - nearY
    val midX = width / 2f
    val midY = height / 2f

    return listOf(
        "M", midX, 0f,
        "C", farX, 0f, width, nearY, width, midY,
        "C", width, farY, farX, height, midX, height,
        "C", nearX, height, 0f, farY, 0f, midY,
        "C", 0f, nearY, nearX, 0f, midX, 0f,
        "Z",
    )
}

private fun hexagon(width: Float, height: Float): List<Any> {
    val shoulder = height * HEXAGON_SHOULDER
    val midX = width / 2f

    return listOf(
        "M", midX, 0f,
        "L", width, shoulder,
        "L", width, height - shoulder,
        "L", midX, height,
        "L", 0f, height - shoulder,
        "L", 0f, shoulder,
        "Z",
    )
}
