@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.chrome

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.freeform.colorForKey
import tech.shaffersoftworks.remotescreens.server.render.freeform.inkArgb
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.litInk
import tech.shaffersoftworks.remotescreens.server.render.widgets.placeAt
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Screen

private const val NAV_BOTH_ICON_MAX_DP = 40f
/** How wide a capital is for each sp, on average and with a little to spare. */
private const val NAV_CAPITAL_ADVANCE = 0.68f
private const val NAV_BOTH_ICON_SHARE = 0.4f
private const val NAV_GAP_MAX_SCALE = 1.5f
private const val NAV_ICON_LABEL_GAP_DP = 5f
private const val NAV_ICON_ONLY_MAX = 48f
private const val NAV_ICON_ONLY_SHARE = 0.55f
private const val NAV_LABEL_BASE_SP = 10f
private const val NAV_LABEL_MAX_SP = 16f
private const val NAV_LABEL_MIN_SP = 9f
private const val NAV_LINE = 2f
private const val NAV_SHORT_BELOW_DP = 46f
private const val NAV_SHORT_BUTTON_W_DP = 132f
private const val NAV_SHORT_ICON_BUTTON_W_DP = 64f
private const val NAV_SHORT_ICON_MAX_DP = 24f
private const val NAV_SHORT_ICON_SHARE = 0.7f
private const val NAV_SHORT_LABEL_MAX_SP = 14f
private const val NAV_SHORT_LABEL_MIN_SP = 10f
private const val NAV_SHORT_LABEL_SHARE = 0.45f
private const val NAV_SHORT_PAD_DP = 4f
private const val NAV_WORD_ONLY_MAX_SP = 24f
private const val NAV_WORD_ONLY_MIN_SP = NAV_LABEL_BASE_SP
private const val NAV_WORD_ONLY_SP = 14f
private const val STAT_ICON_GAP_DP = 4f

/**
 * The RPI navigation bar: a teal line over a dark row of buttons, as [navItems] gives them, the
 * current page's button filled teal. Square buttons narrow when there are more than the width holds. A short bar has
 * no height for an icon over a name, so its buttons are wider than tall, with the icon beside the name.
 */
internal fun DocContext.navBar(bar: NavBar, spec: GridSpec, items: List<NavItem>) {
    val barH = spec.navBar - NAV_LINE
    val count = items.size

    val isShort = barH < NAV_SHORT_BELOW_DP
    val layoutScale = barH / (Grid.navBar(spec.widthDp) - NAV_LINE)

    val buttonW = navButtonW(bar = bar, spec = spec, titles = items.map { it.title })

    val onArgb = inkArgb(key = bar.active, fallback = palette[Role.NAV_ON])

    val style = NavStyle(
        labels = bar.labels,
        layoutScale = layoutScale,
        on = constantColor(onArgb),
        ink = constantColor(inkArgb(key = bar.activeInk, fallback = litInk(onArgb))),
    )

    val lineColor = bar.line?.let { colorForKey(it) } ?: role(Role.NAV_LINE)
    val background = bar.background?.let { colorForKey(it) } ?: role(Role.NAV)

    placeAt(
        0f,
        spec.heightDp - spec.navBar,
    ) { rcScope.Column(Modifier.size(units.px(spec.widthDp), units.px(spec.navBar))) {
        val doc = this@navBar

        Box(
            Modifier.size(
                doc.units.px(spec.widthDp),
                doc.units.px(NAV_LINE),
            ).background(lineColor),
        )

        Row(
            modifier = Modifier.size(
                doc.units.px(spec.widthDp),
                doc.units.px(barH),
            ).background(background),
            horizontal = navArrangement(bar.layout, count),
            vertical = RcVerticalPositioning.Center,
        ) {
            for (item in items) {
                if (isShort) {
                    doc.shortNavButton(item = item, wDp = buttonW, hDp = barH, style = style)
                } else {
                    doc.navButton(item = item, wDp = buttonW, hDp = barH, style = style)
                }
            }
        }
    } }
}

/**
 * A button per visible page, the current one lit, then Settings. A small panel has no Settings of its own to open, so
 * it only gets the pages.
 */
internal fun DocContext.navItems(screen: Screen, visible: List<Int>, current: Int, home: Int): List<NavItem> {
    val pages = visible.map { pageNumber ->
        val page = screen.pages[pageNumber]

        NavItem(
            title = page.title,
            icon = page.icon ?: if (pageNumber == home) "home" else "view-dashboard",
            ref = ActionRef(tile = "_", verb = "page", arg = pageNumber.toString()),
            isCurrent = pageNumber == current,
        )
    }

    if (capabilities.panel) return pages

    return pages + NavItem(
        title = i18n.t("ui.settings"),
        icon = "cog",
        ref = OPEN_SETTINGS,
        isCurrent = false,
    )
}

/** Spread out spaces the buttons apart, centred packs them in the middle, fill stretches them to the width. */
private fun navArrangement(layout: String, count: Int) = when {
    layout == "center" -> RcRowHorizontalPositioning.Center
    layout == "fill" -> RcRowHorizontalPositioning.Start
    count > 2 -> RcRowHorizontalPositioning.SpaceBetween
    else -> RcRowHorizontalPositioning.SpaceEvenly
}

/**
 * The width of each button, in dp. On an ESP32 panel that is at least what the longest of [titles] needs on one line,
 * as long as there is room: its bar is low, so a square button there cuts most names short.
 */
internal fun DocContext.navButtonW(bar: NavBar, spec: GridSpec, titles: List<String>): Float {
    val barH = spec.navBar - NAV_LINE
    val share = spec.widthDp / titles.size

    val preferredW = when {
        barH >= NAV_SHORT_BELOW_DP -> barH
        bar.labels == "icons" -> NAV_SHORT_ICON_BUTTON_W_DP
        else -> NAV_SHORT_BUTTON_W_DP
    }

    return when {
        bar.layout == "fill" -> share
        capabilities.panel && bar.labels != "icons" -> {
            val letters = titles.maxOfOrNull { it.length } ?: 0

            minOf(maxOf(preferredW, nameW(bar = bar, spec = spec, letters = letters)), share)
        }
        else -> minOf(preferredW, share)
    }
}

/** The width of a button for a name of so many [letters] on one line. */
private fun nameW(bar: NavBar, spec: GridSpec, letters: Int): Float {
    val barH = spec.navBar - NAV_LINE
    val layoutScale = barH / (Grid.navBar(spec.widthDp) - NAV_LINE)
    val isShort = barH < NAV_SHORT_BELOW_DP

    val sp = when {
        isShort -> shortSp(barH)
        bar.labels == "text" -> wordSp(layoutScale)
        else -> stackedSp(layoutScale)
    }

    val besideW = if (isShort) {
        2 * NAV_SHORT_PAD_DP + if (bar.labels == "both") shortIconDp(barH) + STAT_ICON_GAP_DP else 0f
    } else {
        2 * STAT_ICON_GAP_DP
    }

    return letters * sp * NAV_CAPITAL_ADVANCE + besideW
}

private fun shortIconDp(barH: Float) = minOf(NAV_SHORT_ICON_MAX_DP, barH * NAV_SHORT_ICON_SHARE)

private fun shortSp(barH: Float) =
    (barH * NAV_SHORT_LABEL_SHARE).coerceIn(NAV_SHORT_LABEL_MIN_SP, NAV_SHORT_LABEL_MAX_SP)

private fun wordSp(layoutScale: Float) =
    (NAV_WORD_ONLY_SP * layoutScale).coerceIn(NAV_WORD_ONLY_MIN_SP, NAV_WORD_ONLY_MAX_SP)

private fun stackedSp(layoutScale: Float) =
    (NAV_LABEL_BASE_SP * layoutScale).coerceIn(NAV_LABEL_MIN_SP, NAV_LABEL_MAX_SP)

/** How navigation buttons look: icon, word or both, scaled against the default bar; the lit one's fill and ink. */
private class NavStyle(val labels: String, val layoutScale: Float, val on: RcColor, val ink: RcColor)

/**
 * Page ink for [item]'s icon and label, also on the lit button (it does not flip to KEY_ON_INK). The screen can name
 * another ink for the lit button ([NavBar.activeInk]). Without one, only an ESP32 panel takes another ink there when
 * page ink is hard to read on the fill.
 */
private fun DocContext.navInk(item: NavItem, style: NavStyle): RcColor =
    if (item.isCurrent) style.ink else role(Role.INK)

/** A button of a bar too short to stack: the icon beside the name, on one line. */
private fun DocContext.shortNavButton(item: NavItem, wDp: Float, hDp: Float, style: NavStyle) {
    var modifier = Modifier.size(units.px(wDp), units.px(hDp))

    if (item.isCurrent) modifier = modifier.background(style.on)

    val padding = units.px(NAV_SHORT_PAD_DP)

    rcScope.Row(
        modifier = withTapAction(modifier, item.ref).padding(start = padding, top = 0f, end = padding, bottom = 0f),
        horizontal = RcRowHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@shortNavButton
        val ink = doc.navInk(item = item, style = style)

        if (style.labels != "text") {
            doc.icon(
                name = item.icon,
                sizeDp = shortIconDp(hDp),
                color = ink,
            )
        }

        if (style.labels == "both") Spacer(Modifier.width(doc.units.px(STAT_ICON_GAP_DP)))

        if (style.labels != "icons") {
            doc.label(
                text = item.title.uppercase(doc.i18n.locale),
                sp = shortSp(hDp),
                color = ink,
                weight = Weight.MEDIUM,
            )
        }
    }
}

private fun DocContext.navButton(item: NavItem, wDp: Float, hDp: Float, style: NavStyle) {
    val icon = item.icon
    var modifier = Modifier.size(units.px(wDp), units.px(hDp))

    if (item.isCurrent) modifier = modifier.background(style.on)

    rcScope.Column(
        modifier = withTapAction(modifier, item.ref),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@navButton
        val word = item.title.uppercase(doc.i18n.locale)
        val wordW = Modifier.width(doc.units.px(wDp - STAT_ICON_GAP_DP))
        val ink = doc.navInk(item = item, style = style)

        when (style.labels) {
            "icons" -> doc.icon(
                name = icon,
                sizeDp = minOf(NAV_ICON_ONLY_MAX, hDp * NAV_ICON_ONLY_SHARE),
                color = ink
            )
            "text" -> {
                doc.label(
                    text = word,
                    sp = wordSp(style.layoutScale),
                    color = ink,
                    weight = Weight.MEDIUM,
                    lines = 2,
                    align = RcTextAlign.Center,
                    modifier = wordW,
                )
            }
            else -> {
                val iconDp = minOf(NAV_BOTH_ICON_MAX_DP, hDp * NAV_BOTH_ICON_SHARE)
                val gapDp = NAV_ICON_LABEL_GAP_DP * style.layoutScale.coerceAtMost(NAV_GAP_MAX_SCALE)
                val sp = stackedSp(style.layoutScale)
                val hasSecondLine = iconDp + gapDp + 2 * sp * Type.LINE_HEIGHT <= hDp

                doc.icon(name = icon, sizeDp = iconDp, color = ink)
                Spacer(Modifier.height(doc.units.px(gapDp)))

                doc.label(
                    text = word,
                    sp = sp,
                    color = ink,
                    lines = if (doc.capabilities.panel && hasSecondLine) 2 else 1,
                    align = RcTextAlign.Center,
                    modifier = wordW,
                )
            }
        }
    }
}
