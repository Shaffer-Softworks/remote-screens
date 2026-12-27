@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.chrome

import tech.shaffersoftworks.remotescreens.server.render.freeform.colorForKey
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.placeAt
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.server.render.DocContext

private const val NAV_BOTH_ICON_MAX_DP = 40f
private const val NAV_BOTH_ICON_SHARE = 0.4f
private const val NAV_GAP_MAX_SCALE = 1.5f
private const val NAV_ICON_LABEL_GAP_DP = 5f
private const val NAV_ICON_ONLY_MAX = 48f
private const val NAV_ICON_ONLY_SHARE = 0.55f
private const val NAV_LABEL_BASE_SP = 10f
private const val NAV_LABEL_MAX_SP = 16f
private const val NAV_LABEL_MIN_SP = 9f
private const val NAV_LINE = 2f
private const val NAV_WORD_ONLY_MAX_SP = 24f
private const val NAV_WORD_ONLY_MIN_SP = NAV_LABEL_BASE_SP
private const val NAV_WORD_ONLY_SP = 14f
private const val STAT_ICON_GAP_DP = 4f

/**
 * The RPI navigation bar: a teal line over a dark row of buttons, as [navItems] gives them, the
 * current page's button filled teal. Square buttons narrow when there are more than the width holds.
 */
internal fun DocContext.navBar(bar: NavBar, spec: GridSpec, items: List<NavItem>) {
    val barH = spec.navBar - NAV_LINE
    val count = items.size

    val buttonW = if (bar.layout == "fill") {
        spec.widthDp / count
    } else {
        minOf(
            barH,
            spec.widthDp / count,
        )
    }

    val layoutScale = barH / (Grid.navBar(spec.widthDp) - NAV_LINE)

    val style = NavStyle(
        labels = bar.labels,
        layoutScale = layoutScale,
        on = bar.active?.let { colorForKey(it) } ?: role(Role.NAV_ON),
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
            for (item in items) doc.navButton(item = item, wDp = buttonW, hDp = barH, style = style)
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

/** How navigation buttons look: icon, word or both, scaled against the default bar. */
private class NavStyle(val labels: String, val layoutScale: Float, val on: RcColor)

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
        // Icon and label stay page ink on the teal pill (selected does not flip to KEY_ON_INK).
        val ink = doc.role(Role.INK)

        when (style.labels) {
            "icons" -> doc.icon(
                name = icon,
                sizeDp = minOf(NAV_ICON_ONLY_MAX, hDp * NAV_ICON_ONLY_SHARE),
                color = ink
            )
            "text" -> {
                val sp = (NAV_WORD_ONLY_SP * style.layoutScale).coerceIn(
                    NAV_WORD_ONLY_MIN_SP,
                    NAV_WORD_ONLY_MAX_SP,
                )

                doc.label(
                    text = word,
                    sp = sp,
                    color = ink,
                    weight = Weight.MEDIUM,
                    lines = 2,
                    align = RcTextAlign.Center,
                    modifier = wordW,
                )
            }
            else -> {
                doc.icon(name = icon, sizeDp = minOf(NAV_BOTH_ICON_MAX_DP, hDp * NAV_BOTH_ICON_SHARE), color = ink)

                Spacer(
                    Modifier.height(
                        doc.units.px(
                            NAV_ICON_LABEL_GAP_DP * style.layoutScale.coerceAtMost(
                                NAV_GAP_MAX_SCALE,
                            ),
                        ),
                    ),
                )

                val sp = (NAV_LABEL_BASE_SP * style.layoutScale).coerceIn(
                    NAV_LABEL_MIN_SP,
                    NAV_LABEL_MAX_SP,
                )

                doc.label(text = word, sp = sp, color = ink, align = RcTextAlign.Center, modifier = wordW)
            }
        }
    }
}
