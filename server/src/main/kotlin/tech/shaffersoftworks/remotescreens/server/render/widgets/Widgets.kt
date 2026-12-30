@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.widgets

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFontStyle
import androidx.compose.remote.creation.dsl.RcFontWeight
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcInteger
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.RcStrokeCap
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcTextOverflow
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.onClick
import androidx.compose.remote.creation.dsl.onLongClick
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.rsp
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.visibility
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.EntityPresenter
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.shared.ActionRef

/** The host action id every tap uses; what it means is in its metadata ([ActionRef]). */
const val TAP = 1

object Type {
    /** The height of a line of text for each sp, a little more than Roboto's own. */
    const val LINE_HEIGHT = 1.2f
    const val CAPTION = 12f
    const val BODY = 14f
    const val TITLE = 16f
    const val HEADLINE = 22f
    const val VALUE = 28f
    const val DISPLAY = 44f
}

/** Font weights, as CSS numbers them. */
object Weight {
    const val LIGHT = 300f
    const val NORMAL = 400f
    const val MEDIUM = 500f
    const val SEMI_BOLD = 600f
    const val BOLD = 700f
}

/** Icon paths are drawn on the Material 24 × 24 grid. */
private const val ICON_VIEWPORT = 24f
internal const val KEY_CORNER_DIVISOR = 2.6f
internal const val KEY_PADDING_DP = 12f
internal const val KEY_ICON_DP = 20f
private const val KEY_ICON_ONLY_RATIO = 0.5f
internal const val KEY_ICON_GAP_DP = 8f
private const val INITIALS_TEXT_RATIO = 0.38f
private const val SPINNER_STROKE_RATIO = 0.1f
private const val SPINNER_INSET_RATIO = 0.1f
private const val SPINNER_SWEEP_DEG = 270f
/** One turn per second: continuousSeconds runs 0–60 over a minute. */
private const val SPINNER_DEG_PER_SEC = 360f

fun DocContext.rounded(dp: Float): RcShape = RcShape.roundedCorner(units.px(dp))

/**
 * Places [content] at ([xDp], [yDp]) of the parent. `Modifier.offset` only moves the drawing; the player finds what
 * was tapped from the layout, so a placed tap target must be moved by padding instead.
 */
fun DocContext.placeAt(xDp: Float, yDp: Float, content: () -> Unit) {
    rcScope.Box(
        Modifier.fillMaxSize().padding(start = units.px(xDp), top = units.px(yDp), end = 0f, bottom = 0f),
    ) { content() }
}

/**
 * Returns [modifier] that sends [ref] to the add-on on a tap and [hold] on a long press. A null action adds
 * nothing. The add-on turns the action into a Home Assistant call in `ActionRouter`.
 */
fun DocContext.withTapAction(modifier: Modifier, ref: ActionRef?, hold: ActionRef? = null): Modifier {
    var out = modifier

    if (ref != null) {
        val meta = actionMetadata(ref)
        out = out.onClick { hostAction(TAP, meta) }
    }

    if (hold != null) {
        val meta = actionMetadata(hold)
        out = out.onLongClick { hostAction(TAP, meta) }
    }

    return out
}

fun DocContext.icon(
    name: String?,
    sizeDp: Float,
    color: RcColor,
    visible: RcInteger? = null,
    motion: IconMotion? = null,
) {
    val px = units.px(sizeDp)
    // Pixel coordinates, not a canvas scale of the 24-grid. On Android 8 the scale is a bitmap stretch.
    val iconPath = path(name, scale = px / ICON_VIEWPORT)
    var modifier = Modifier.size(px, px)

    if (visible != null) modifier = modifier.visibility(visible)

    rcScope.Canvas(modifier) {
        save {
            motion?.angle?.let { rotate(angle = it, centerX = (px / 2f).rf, centerY = (px / 2f).rf) }

            // Paint is shared for the whole document. The dial's gradient stays installed
            // until cleared, so icons drawn later (nav, modes) fill with it and look grey.
            paint {
                clearShader()
                color(color)
                motion?.opacity?.let { alpha(it) } ?: alpha(1f)
                antiAlias(true)
                style(RcPaintStyle.Fill)
            }

            drawPath(iconPath)
        }
    }
}

/**
 * Home Assistant's coloured weather state SVG for [condition] (17×17 viewBox).
 * Falls back to the monochrome MDI glyph when HA has no layered SVG (e.g. `exceptional`).
 */
fun DocContext.weatherStateIcon(
    condition: String,
    sizeDp: Float,
    nightTime: Boolean = false,
    fallbackColor: RcColor = role(Role.INK),
) {
    val pieces = HaWeatherIcons.pieces(condition, nightTime)

    if (pieces == null) {
        icon(name = EntityPresenter.weatherIcon(condition), sizeDp = sizeDp, color = fallbackColor)

        return
    }

    val px = units.px(sizeDp)
    val pathScale = px / HaWeatherIcons.VIEWPORT

    val layers = pieces.map { piece ->
        path(rawSvg = piece.path, scale = pathScale) to constantColor(HaWeatherIcons.color(piece.layer))
    }

    rcScope.Canvas(Modifier.size(px, px)) {
        save {
            for ((iconPath, color) in layers) {
                paint {
                    clearShader()
                    color(color)
                    alpha(1f)
                    antiAlias(true)
                    style(RcPaintStyle.Fill)
                }

                drawPath(iconPath)
            }
        }
    }
}

/** An icon that shows [on] when the entity is on and [off] otherwise, both drawn and one hidden. */
fun DocContext.toggleIcon(entityId: String, off: String, on: String?, sizeDp: Float, color: RcColor) {
    if (on == null || on == off) {
        icon(name = off, sizeDp = sizeDp, color = color)

        return
    }

    rcScope.Box(Modifier.size(units.px(sizeDp), units.px(sizeDp))) {
        this@toggleIcon.icon(
            name = off,
            sizeDp = sizeDp,
            color = color,
            visible = int(Vars.entity(entityId, Vars.KEY_OFF)),
        )

        this@toggleIcon.icon(
            name = on,
            sizeDp = sizeDp,
            color = color,
            visible = int(Vars.entity(entityId, Vars.KEY_ON)),
        )
    }
}

/**
 * An indeterminate ring the player turns with its clock (same continuousSeconds as an analog second hand), for
 * waiting on live video and the like.
 */
fun DocContext.spinner(sizeDp: Float, color: RcColor, visible: RcInteger? = null) {
    val px = units.px(sizeDp)
    val mid = px / 2f
    val inset = px * SPINNER_INSET_RATIO
    val stroke = px * SPINNER_STROKE_RATIO
    var modifier = Modifier.size(px, px)

    if (visible != null) modifier = modifier.visibility(visible)

    rcScope.Canvas(modifier) {
        save {
            rotate(angle = continuousSeconds() * SPINNER_DEG_PER_SEC, centerX = mid.rf, centerY = mid.rf)

            paint {
                color(color)
                style(RcPaintStyle.Stroke)
                strokeWidth(stroke)
                strokeCap(RcStrokeCap.Round)
            }

            drawArc(
                left = inset,
                top = inset,
                right = px - inset,
                bottom = px - inset,
                startAngle = 0f,
                sweepAngle = SPINNER_SWEEP_DEG,
            )
        }
    }
}

fun DocContext.label(
    text: RcText,
    sp: Float,
    color: RcColor,
    weight: Float = Weight.NORMAL,
    lines: Int = 1,
    align: RcTextAlign = RcTextAlign.Start,
    modifier: Modifier = Modifier,
    isItalic: Boolean = false,
    isStruckThrough: Boolean = false,
) {
    rcScope.Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = units.sp(sp).rsp,
        fontStyle = if (isItalic) RcFontStyle.Italic else RcFontStyle.Normal,
        fontWeight = RcFontWeight(weight),
        textAlign = align,
        overflow = RcTextOverflow.Ellipsis,
        maxLines = lines,
        strikethrough = isStruckThrough,
    )
}

fun DocContext.label(
    text: String,
    sp: Float,
    color: RcColor,
    weight: Float = Weight.NORMAL,
    lines: Int = 1,
    align: RcTextAlign = RcTextAlign.Start,
    modifier: Modifier = Modifier,
    isItalic: Boolean = false,
    isStruckThrough: Boolean = false,
) {
    rcScope.Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = units.sp(sp).rsp,
        fontStyle = if (isItalic) RcFontStyle.Italic else RcFontStyle.Normal,
        fontWeight = RcFontWeight(weight),
        textAlign = align,
        overflow = RcTextOverflow.Ellipsis,
        maxLines = lines,
        strikethrough = isStruckThrough,
    )
}

/** A key: a rounded button with an icon, a word, or both. */
fun DocContext.key(
    ref: ActionRef,
    text: String? = null,
    icon: String? = null,
    bg: RcColor = role(Role.KEY),
    ink: RcColor = role(Role.INK),
    heightDp: Float = 48f,
    widthDp: Float? = null,
    modifier: Modifier = Modifier,
    round: Boolean = false,
) {
    var box = modifier.height(units.px(heightDp))
    box = if (widthDp != null) box.width(units.px(widthDp)) else box

    box = box.clip(
        rounded(if (round) heightDp / 2f else heightDp / KEY_CORNER_DIVISOR),
    ).background(bg)

    box = withTapAction(box, ref)
    // Fixed padding can leave less room than the icon in small, square keys.
    val horizontalPadding = if (text == null) 0f else units.px(KEY_PADDING_DP)
    val padded = box.padding(start = horizontalPadding, top = 0f, end = horizontalPadding, bottom = 0f)

    rcScope.Row(
        modifier = padded,
        horizontal = RcRowHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        if (icon != null) {
            this@key.icon(
                name = icon,
                sizeDp = if (text == null) heightDp * KEY_ICON_ONLY_RATIO else KEY_ICON_DP,
                color = ink,
            )
        }

        if (icon != null && text != null) Spacer(Modifier.width(this@key.units.px(KEY_ICON_GAP_DP)))

        if (text != null) this@key.label(text = text, sp = Type.BODY, color = ink, weight = Weight.MEDIUM)
    }
}

/** A circle with a word in it, standing in for a person's photo. */
fun DocContext.initials(name: String, sizeDp: Float, bg: RcColor, ink: RcColor) {
    val letters = name.split(
        ' ',
    ).filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

    val circle = Modifier.size(
        units.px(sizeDp),
        units.px(sizeDp),
    ).clip(rounded(sizeDp / 2f)).background(constantColor(0xFF000000.toInt())).padding(1f)

    rcScope.Box(circle) {
        Box(
            modifier = Modifier.fillMaxSize()
                .clip(this@initials.rounded((sizeDp / 2f - 1f / units.density).coerceAtLeast(0f)))
                .background(bg),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            this@initials.label(
                text = letters,
                sp = sizeDp * INITIALS_TEXT_RATIO,
                color = ink,
                weight = Weight.SEMI_BOLD,
            )
        }
    }
}
