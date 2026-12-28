@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.notifications

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.border
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb
import kotlin.math.ceil

/**
 * Alerts and banners for an ESP32 panel, down to 240 × 320. An alert takes the whole glass; a banner is a card at the
 * top with nothing around it, which the panel puts over its page. Both leave out a camera, which a panel can't draw.
 *
 * A panel shares the length of a row or column equally between the parts that stretch, and measures a text as wide as
 * the whole row it is in. So a text that may wrap is never beside something in a row: a banner's icon is under its
 * words, which start further in.
 */
object PanelNotificationRenderer {
    const val BANNER_TILE = "banner"

    private const val ALERT_TILE = "alert"
    private const val MAX_BUTTONS = 3
    private const val TITLE_LINES = 2
    private const val MOST_MESSAGE_LINES = 12
    private const val FEWEST_MESSAGE_LINES = 2

    /** A line of the panel's font, and a letter wide enough for almost any text, in parts of the text size. */
    private const val LINE_RATIO = 1.18f
    private const val LETTER_RATIO = 0.56f

    private const val KEY_CORNER_RATIO = 0.3f
    private const val KEY_PADDING_DP = 4f
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val GLYPH_RATIO = 0.56f
    private const val CROSS_GLYPH_RATIO = 0.5f
    private const val SMALL_GLASS_DP = 300
    private const val MEDIUM_GLASS_DP = 600
    private const val WIDEST_BANNER_DP = 640f
    private const val BANNER_BORDER_DP = 2f
    private const val BANNER_MESSAGE_LINES = 3

    /** The sizes that fit one kind of glass. A panel has no density: its dp are its pixels. */
    private data class Sizes(
        val margin: Float,
        val gap: Float,
        val badge: Float,
        val title: Float,
        val message: Float,
        val key: Float,
        val keyText: Float,
        val corner: Float,
        /** Narrower than this a button's words are cut off, so the buttons go below each other. */
        val leastButton: Float,
    )

    private val SMALL = Sizes(
        margin = 10f,
        gap = 6f,
        badge = 40f,
        title = 20f,
        message = 15f,
        key = 42f,
        keyText = 15f,
        corner = 10f,
        leastButton = 88f,
    )

    private val MEDIUM = Sizes(
        margin = 18f,
        gap = 10f,
        badge = 60f,
        title = 26f,
        message = 19f,
        key = 54f,
        keyText = 18f,
        corner = 14f,
        leastButton = 110f,
    )

    private val LARGE = Sizes(
        margin = 28f,
        gap = 14f,
        badge = 84f,
        title = 36f,
        message = 26f,
        key = 76f,
        keyText = 24f,
        corner = 18f,
        leastButton = 150f,
    )

    /**
     * [alert] over the whole glass. Its buttons act and close it, and so does the cross. Without buttons a tap anywhere
     * closes it.
     */
    fun alert(alert: Alert, device: Device, input: RenderInput): RenderedDoc = draw(alert, device, input) { doc ->
        val sizes = device.sizes()
        val buttons = alert.buttons.take(MAX_BUTTONS).map { it.title }
        val dismiss = ActionRef(ALERT_TILE, Verb.ALERT_DISMISS)
        val page = Modifier.fillMaxSize().background(doc.role(Role.CARD))

        doc.rcScope.Box(doc.withTapAction(page, dismiss.takeIf { buttons.isEmpty() })) {
            Column(Modifier.fillMaxSize().padding(doc.units.px(sizes.margin))) {
                Box(
                    modifier = Modifier.fillMaxWidth().verticalWeight(1f),
                    horizontal = RcHorizontalPositioning.Center,
                    vertical = RcVerticalPositioning.Center,
                ) { doc.alertWords(alert, device, sizes, buttons.size) }

                doc.buttons(
                    tile = ALERT_TILE,
                    titles = buttons,
                    sizes = sizes,
                    widthDp = device.widthDp - 2 * sizes.margin,
                )
            }

            Box(
                modifier = Modifier.fillMaxSize(),
                horizontal = RcHorizontalPositioning.End,
                vertical = RcVerticalPositioning.Top,
            ) { doc.cross(dismiss, sizes) }
        }
    }

    /** [alert] as a card at the top. A tap on it closes it; everything around it stays the page's. */
    fun banner(alert: Alert, device: Device, input: RenderInput): RenderedDoc = draw(alert, device, input) { doc ->
        val sizes = device.sizes()
        val widthDp = minOf(device.widthDp - 2 * sizes.gap, WIDEST_BANNER_DP)
        val corner = doc.units.px(sizes.corner)

        doc.rcScope.Box(
            modifier = Modifier.fillMaxSize().padding(doc.units.px(sizes.gap)),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Top,
        ) {
            val card = Modifier.width(doc.units.px(widthDp))
                .clip(doc.rounded(sizes.corner))
                .background(doc.role(Role.CARD))
                .border(
                    width = doc.units.px(BANNER_BORDER_DP),
                    roundedCorner = corner,
                    color = doc.role(alert.tone()),
                    shape = RcBorderShape.RoundedRectangle,
                )

            Column(
                doc.withTapAction(card, ActionRef(BANNER_TILE, Verb.ALERT_DISMISS)).padding(doc.units.px(sizes.margin)),
            ) {
                doc.bannerWords(alert, sizes)

                doc.buttons(
                    tile = BANNER_TILE,
                    titles = alert.buttons.take(MAX_BUTTONS).map { it.title },
                    sizes = sizes,
                    widthDp = widthDp - 2 * sizes.margin,
                )
            }
        }
    }

    private fun draw(alert: Alert, device: Device, input: RenderInput, content: (DocContext) -> Unit): RenderedDoc {
        val [bytes, docContext] = DocContext.build(
            widthPx = device.widthPx,
            heightPx = device.heightPx,
            description = alert.title,
            newContext = { input.context(device) },
        ) { docContext -> content(docContext) }

        return RenderedDoc(bytes, docContext)
    }

    private fun DocContext.alertWords(alert: Alert, device: Device, sizes: Sizes, buttonCount: Int) {
        val widthDp = device.widthDp - 2 * sizes.margin
        val titleLines = linesOf(alert.title, sizes.title, widthDp).coerceAtMost(TITLE_LINES)
        val keysDp = buttonsHeight(buttonCount, sizes, widthDp)
        val wordsDp = device.heightDp - 2 * sizes.margin - keysDp - titleLines * sizes.title * LINE_RATIO - sizes.gap
        val lineDp = sizes.message * LINE_RATIO
        val badgeDp = sizes.badge + sizes.gap
        val hasBadge = wordsDp - badgeDp >= FEWEST_MESSAGE_LINES * lineDp
        val messageLines = ((wordsDp - if (hasBadge) badgeDp else 0f) / lineDp).toInt()
        // Without the badge the words begin beside the cross.
        val besideCross = if (hasBadge) 0f else sizes.key - sizes.margin

        rcScope.Column(Modifier.fillMaxWidth(), horizontal = RcHorizontalPositioning.Center) {
            val doc = this@alertWords

            if (hasBadge) {
                doc.badge(alert, sizes.badge)
                doc.spacer(sizes.gap)
            }

            doc.label(
                text = alert.title,
                sp = sizes.title,
                color = doc.role(Role.INK),
                weight = Weight.SEMI_BOLD,
                lines = TITLE_LINES,
                align = RcTextAlign.Center,
                modifier = Modifier.padding(
                    start = doc.units.px(besideCross),
                    top = 0f,
                    end = doc.units.px(besideCross),
                    bottom = 0f,
                ),
            )

            if (alert.message.isNotBlank()) {
                doc.spacer(sizes.gap)

                doc.label(
                    text = alert.message,
                    sp = sizes.message,
                    color = doc.role(Role.INK_SOFT),
                    lines = messageLines.coerceIn(1, MOST_MESSAGE_LINES),
                    align = RcTextAlign.Center,
                )
            }
        }
    }

    private fun DocContext.bannerWords(alert: Alert, sizes: Sizes) {
        rcScope.Box(
            modifier = Modifier.fillMaxWidth(),
            horizontal = RcHorizontalPositioning.Start,
            vertical = RcVerticalPositioning.Center,
        ) {
            val doc = this@bannerWords
            doc.badge(alert, sizes.badge)

            val besideBadge = Modifier.fillMaxWidth().padding(
                start = doc.units.px(sizes.badge + sizes.margin),
                top = 0f,
                end = 0f,
                bottom = 0f,
            )

            Column(besideBadge) {
                doc.label(
                    text = alert.title,
                    sp = sizes.message,
                    color = doc.role(Role.INK),
                    weight = Weight.SEMI_BOLD,
                    lines = TITLE_LINES,
                )

                if (alert.message.isNotBlank()) {
                    doc.label(
                        text = alert.message,
                        sp = sizes.keyText,
                        color = doc.role(Role.INK_SOFT),
                        lines = BANNER_MESSAGE_LINES,
                    )
                }
            }
        }
    }

    private fun DocContext.badge(alert: Alert, sizeDp: Float) {
        rcScope.Box(
            modifier = Modifier.size(units.px(sizeDp), units.px(sizeDp))
                .clip(rounded(sizeDp / 2f))
                .background(role(alert.tone())),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            val doc = this@badge
            // The ink of a lit key is dark in most themes, which is hard to see on red.
            val ink = if (alert.tone() == Role.DANGER) doc.constantColor(WHITE) else doc.role(Role.KEY_ON_INK)

            doc.icon(name = alert.iconName(), sizeDp = sizeDp * GLYPH_RATIO, color = ink)
        }
    }

    private fun DocContext.cross(ref: ActionRef, sizes: Sizes) {
        rcScope.Box(
            modifier = withTapAction(Modifier.size(units.px(sizes.key), units.px(sizes.key)), ref),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            this@cross.icon(name = "close", sizeDp = sizes.key * CROSS_GLYPH_RATIO, color = role(Role.INK_DIM))
        }
    }

    /** The buttons beside each other, or below each other where they would get too narrow. The first is the main. */
    private fun DocContext.buttons(tile: String, titles: List<String>, sizes: Sizes, widthDp: Float) {
        if (titles.isEmpty()) return

        val isRow = fitsInRow(titles.size, sizes, widthDp)

        spacer(sizes.gap)

        if (isRow) {
            rcScope.Row(Modifier.fillMaxWidth()) {
                titles.forEachIndexed { index, title ->
                    if (index > 0) this@buttons.spacer(sizes.gap)

                    this@buttons.button(tile, index, title, sizes, Modifier.horizontalWeight(1f))
                }
            }
        } else {
            titles.forEachIndexed { index, title ->
                if (index > 0) spacer(sizes.gap)

                button(tile, index, title, sizes, Modifier.fillMaxWidth())
            }
        }
    }

    private fun DocContext.button(
        tile: String,
        index: Int,
        title: String,
        sizes: Sizes,
        modifier: Modifier,
    ) {
        val isMain = index == 0

        val key = modifier.height(units.px(sizes.key))
            .clip(rounded(sizes.key * KEY_CORNER_RATIO))
            .background(role(if (isMain) Role.KEY_ON else Role.KEY))

        rcScope.Box(
            modifier = withTapAction(key, ActionRef(tile = tile, verb = Verb.ALERT_BUTTON, arg = index.toString()))
                .padding(start = units.px(KEY_PADDING_DP), top = 0f, end = units.px(KEY_PADDING_DP), bottom = 0f),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            val ink: RcColor = this@button.role(if (isMain) Role.KEY_ON_INK else Role.INK)
            this@button.label(text = title, sp = sizes.keyText, color = ink, weight = Weight.MEDIUM)
        }
    }

    private fun fitsInRow(count: Int, sizes: Sizes, widthDp: Float): Boolean =
        (widthDp - (count - 1) * sizes.gap) / count >= sizes.leastButton

    /** What [count] buttons take of the height, with the gaps around them. */
    private fun buttonsHeight(count: Int, sizes: Sizes, widthDp: Float): Float {
        val rows = when {
            count == 0 -> 0
            fitsInRow(count, sizes, widthDp) -> 1
            else -> count
        }

        return rows * (sizes.key + sizes.gap)
    }

    private fun linesOf(text: String, textDp: Float, widthDp: Float): Int =
        ceil(text.length * textDp * LETTER_RATIO / widthDp).toInt().coerceAtLeast(1)

    private fun Device.sizes(): Sizes = when {
        minOf(widthDp, heightDp) < SMALL_GLASS_DP -> SMALL
        minOf(widthDp, heightDp) < MEDIUM_GLASS_DP -> MEDIUM
        else -> LARGE
    }

    private fun Alert.tone(): Role = when (level) {
        "danger" -> Role.DANGER
        "warning" -> Role.WARN
        else -> Role.ACCENT
    }

    private fun Alert.iconName(): String = icon ?: if (level == "info") "bell-ring" else "alert"
}
