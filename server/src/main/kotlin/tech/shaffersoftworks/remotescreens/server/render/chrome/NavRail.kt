@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.chrome

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.requiredHeightIn
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.freeform.colorForKey
import tech.shaffersoftworks.remotescreens.server.render.freeform.inkArgb
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.WORDS_CONTRAST
import tech.shaffersoftworks.remotescreens.server.render.theme.lifted
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.placeAt
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.NavBar

private const val RAIL_BUTTON_DP = 88f
private const val RAIL_BUTTON_MIN_DP = 64f
private const val RAIL_LINE_DP = 1f
private const val RAIL_ICON_DP = 28f
private const val RAIL_ICON_ONLY_DP = 34f
private const val RAIL_GAP_DP = 6f
private const val RAIL_LABEL_SP = 13f
private const val RAIL_WORD_ONLY_SP = 15f
private const val RAIL_LABEL_INSET_DP = 8f

/**
 * How the left bar shares its height: [pages] buttons above, Settings below when it [hasSettings], and whether the
 * pages must scroll. Where nothing [canScroll], the buttons get as small as it takes.
 */
internal class RailLayout(heightDp: Float, pages: Int, hasSettings: Boolean = true, canScroll: Boolean = true) {
    private val buttons = (if (hasSettings) pages + 1 else pages).coerceAtLeast(1)
    val scrolls: Boolean = canScroll && buttons * RAIL_BUTTON_MIN_DP > heightDp

    /** Buttons shrink to keep every page in sight, down to a size a finger still hits. */
    val buttonH: Float = (heightDp / buttons).coerceIn(if (canScroll) RAIL_BUTTON_MIN_DP else 0f, RAIL_BUTTON_DP)
    val listH: Float = (if (hasSettings) heightDp - buttonH else heightDp).coerceAtLeast(0f)
}

/**
 * The navigation bar down the left side, under the top bar: a button per visible page from the top, Settings at the
 * bottom. The current page's icon and name take the accent, with no fill behind them. Pages that do not fit scroll;
 * Settings stays put. A small panel has no Settings, and cannot scroll.
 */
internal fun DocContext.navRail(bar: NavBar, spec: GridSpec, items: List<NavItem>, pageNumber: Int) {
    val heightDp = spec.heightDp - spec.topBar
    val settings = items.lastOrNull()?.takeIf { it.ref == OPEN_SETTINGS }
    val pages = if (settings == null) items else items.dropLast(1)

    val layout = RailLayout(
        heightDp = heightDp,
        pages = pages.size,
        hasSettings = settings != null,
        canScroll = !capabilities.panel,
    )

    val buttonsW = spec.navRail - RAIL_LINE_DP
    val background = bar.background?.let { colorForKey(it) } ?: role(Role.NAV)
    val lineColor = bar.line?.let { colorForKey(it) } ?: role(Role.NAV_LINE)

    placeAt(0f, spec.topBar) {
        rcScope.Row(Modifier.size(units.px(spec.navRail), units.px(heightDp)).background(background)) {
            val doc = this@navRail

            Column(Modifier.size(doc.units.px(buttonsW), doc.units.px(heightDp))) {
                val list = Modifier.size(doc.units.px(buttonsW), doc.units.px(layout.listH))

                Column(
                    if (layout.scrolls) {
                        // A scroller ignores a plain height, so its viewport is also capped and clipped.
                        list.requiredHeightIn(max = doc.units.px(layout.listH))
                            .clip(RcShape.Rectangle)
                            .keptVerticalScroll("nav.$pageNumber")
                    } else {
                        list
                    },
                ) {
                    for (item in pages) {
                        doc.railButton(item = item, bar = bar, wDp = buttonsW, hDp = layout.buttonH)
                    }
                }

                settings?.let { doc.railButton(item = it, bar = bar, wDp = buttonsW, hDp = layout.buttonH) }
            }

            Box(Modifier.size(doc.units.px(RAIL_LINE_DP), doc.units.px(heightDp)).background(lineColor))
        }
    }
}

/** The theme's accent for the current page. On an ESP32 panel it is lifted until it reads well on the bar. */
private fun DocContext.railAccent(bar: NavBar): RcColor {
    val accent = palette[Role.ACCENT]

    if (!capabilities.panel) return constantColor(accent)

    val background = inkArgb(key = bar.background, fallback = palette[Role.NAV])

    return constantColor(palette.lifted(ink = accent, fills = listOf(background), least = WORDS_CONTRAST))
}

private fun DocContext.railButton(item: NavItem, bar: NavBar, wDp: Float, hDp: Float) {
    val ink = when {
        !item.isCurrent -> role(Role.INK_SOFT)
        else -> bar.active?.let { colorForKey(it) } ?: railAccent(bar)
    }

    rcScope.Column(
        modifier = withTapAction(Modifier.size(units.px(wDp), units.px(hDp)), item.ref),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@railButton
        val isWordOnly = bar.labels == "text"

        if (!isWordOnly) {
            doc.icon(
                name = item.icon,
                sizeDp = if (bar.labels == "icons") RAIL_ICON_ONLY_DP else RAIL_ICON_DP,
                color = ink,
            )
        }

        if (bar.labels == "both") Spacer(Modifier.height(doc.units.px(RAIL_GAP_DP)))

        if (bar.labels != "icons") {
            doc.label(
                text = item.title,
                sp = if (isWordOnly) RAIL_WORD_ONLY_SP else RAIL_LABEL_SP,
                color = ink,
                weight = Weight.MEDIUM,
                lines = if (isWordOnly) 2 else 1,
                align = RcTextAlign.Center,
                modifier = Modifier.width(doc.units.px(wDp - RAIL_LABEL_INSET_DP)),
            )
        }
    }
}
