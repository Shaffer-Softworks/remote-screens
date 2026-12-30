@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.chrome

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.fillMaxHeight
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.visibility
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.PresenceState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.freeform.colorForKey
import tech.shaffersoftworks.remotescreens.server.render.notifications.NotificationShadeRenderer
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.weatherStateIcon
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.AssistLayout
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TopBar
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.Verb

private const val BACK_KEY_BASE_DP = 34f
private const val BACK_KEY_INSET_DP = 6f
private const val CLOCK_LEAST_DP = 60f
private const val CLOCK_MAX_WIDTH_DP = 350f
private const val CLOCK_PAD_EXTRA_DP = 8f
private const val CLOCK_WIDTH_SHARE = 0.42f
private const val COUNT_LETTERS = 1
private const val DIGIT_EM = 0.57f
private const val HEADER_SP = 20f
private const val LAYOUT_SCALE_MAX = 2f
private const val MENU_KEY_GAP_DP = 8f
private const val NAV_ICON_LABEL_GAP_DP = 5f
private const val NAV_LABEL_BASE_SP = 10f
private const val PERCENT = 100f
private const val STAT_GAP_DP = 15f
private const val STAT_ICON_DP = 26f
private const val STAT_ICON_GAP_DP = 4f
private const val TEMPERATURE_LETTERS = 4
private const val TOP_BAR_MIN_SCALE = 0.7f

/**
 * The RPI header: the time and date on a dark block at the left, the outdoor temperature and who is home at the
 * right. A hidden page puts a Back key and its title in between. Text and icons grow and shrink with the bar.
 */
internal fun DocContext.topBar(
    screen: Screen,
    page: Page,
    spec: GridSpec,
    back: Boolean,
    home: Int,
) {
    val bar = screen.topBar
    val ink = role(Role.INK)
    val layoutScale = (spec.topBar / Grid.TOP_BAR).coerceIn(TOP_BAR_MIN_SCALE, LAYOUT_SCALE_MAX)
    val headerSp = HEADER_SP * layoutScale

    val clockW = clockWidth(bar = bar, spec = spec, layoutScale = layoutScale)

    val background = bar.background?.let { colorForKey(it) } ?: role(Role.HEADER)
    val clockBackground = bar.clockBackground?.let { colorForKey(it) } ?: role(Role.HEADER_DARK)
    val keyDp = minOf(BACK_KEY_BASE_DP * layoutScale, spec.topBar - BACK_KEY_INSET_DP)
    val drawer = screen.drawer

    // A long press on the bar opens Settings, as the docs say; on a screen with no navigation it is the only way.
    rcScope.Row(
        holdForSettings(Modifier.size(units.px(spec.widthDp), units.px(spec.topBar)).background(background)),
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@topBar
        doc.menuKey(drawer = drawer, end = false, sizeDp = keyDp, gapDp = MENU_KEY_GAP_DP)

        if (bar.clock) {
            Row(
                modifier = Modifier.width(
                    doc.units.px(clockW),
                ).fillMaxHeight().background(clockBackground),
                horizontal = RcRowHorizontalPositioning.SpaceEvenly,
                vertical = RcVerticalPositioning.Center,
            ) {
                doc.label(text = doc.text(Vars.TIME), sp = headerSp, color = ink, weight = Weight.BOLD)

                if (bar.date && spec.widthDp >= Grid.NARROW) {
                    doc.label(
                        text = doc.text(Vars.DAY),
                        sp = headerSp,
                        color = ink,
                    )
                }
            }
        }

        Spacer(Modifier.width(doc.units.px(spec.padding + CLOCK_PAD_EXTRA_DP)))

        Row(Modifier.horizontalWeight(1f), vertical = RcVerticalPositioning.Center) {
            if (back) {
                val backRef = ActionRef(tile = "_", verb = "back", arg = home.toString())

                doc.key(
                    ref = backRef,
                    icon = "arrow-left",
                    heightDp = keyDp,
                    widthDp = keyDp,
                    round = true,
                )

                Spacer(Modifier.width(doc.units.px(NAV_LABEL_BASE_SP * layoutScale)))
                doc.label(text = page.title, sp = Type.TITLE * layoutScale, color = ink, weight = Weight.MEDIUM)
            }
        }

        doc.topBarTrailing(screen = screen, headerSp = headerSp, layoutScale = layoutScale, ink = ink)

        if (!doc.menuKey(drawer = drawer, end = true, sizeDp = keyDp, gapDp = MENU_KEY_GAP_DP)) {
            Spacer(Modifier.width(doc.units.px(NAV_ICON_LABEL_GAP_DP)))
        }
    }
}

/**
 * How wide the clock's block is. On an ESP32 panel it gives way when the values at the right would not fit beside it:
 * down to the time itself, and not when the screen sets a width. Tablets have the room.
 */
internal fun DocContext.clockWidth(bar: TopBar, spec: GridSpec, layoutScale: Float): Float {
    val chosen = bar.clockWidth?.let { spec.widthDp * it / PERCENT }
    val usual = minOf(CLOCK_MAX_WIDTH_DP, spec.widthDp * CLOCK_WIDTH_SHARE)

    if (chosen != null || !capabilities.panel) return chosen ?: usual

    val lettersOfEach = listOfNotNull(
        TEMPERATURE_LETTERS.takeIf { bar.temperatureEntity != null },
        COUNT_LETTERS.takeIf { bar.people },
        COUNT_LETTERS.takeIf { bar.wifi },
    )

    val valuesW = lettersOfEach.sumOf { letters ->
        (STAT_ICON_DP + STAT_ICON_GAP_DP + letters * HEADER_SP * DIGIT_EM + STAT_GAP_DP).toDouble()
    }.toFloat() * layoutScale

    val left = spec.widthDp - spec.padding - CLOCK_PAD_EXTRA_DP - valuesW - NAV_ICON_LABEL_GAP_DP

    return left.coerceIn(minOf(CLOCK_LEAST_DP * layoutScale, usual), usual)
}

/** Outdoor temperature, people at home, Wi‑Fi and battery on the right of the header. */
private fun DocContext.topBarTrailing(screen: Screen, headerSp: Float, layoutScale: Float, ink: RcColor) {
    val bar = screen.topBar

    if (screen.settings.assist) topBarAssistMic(layoutScale)

    if (capabilities.notificationBar && bar.notifications) {
        topBarNotifications(
            headerSp = headerSp,
            layoutScale = layoutScale,
            ink = ink
        )
    }

    val temperatureEntity = bar.temperatureEntity

    if (temperatureEntity != null) {
        val entityState = states[temperatureEntity]

        if (entityState?.domain == Domain.WEATHER) {
            weatherStateIcon(
                condition = entityState.state,
                sizeDp = STAT_ICON_DP * layoutScale,
                fallbackColor = ink,
            )

            rcScope.Spacer(Modifier.width(units.px(STAT_ICON_GAP_DP * layoutScale)))
            label(text = text(Vars.TEMP), sp = headerSp, color = ink)
            rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
        } else {
            topBarStat(
                icon = "thermometer",
                value = Vars.TEMP,
                headerSp = headerSp,
                layoutScale = layoutScale,
                ink = ink,
                iconColor = role(Role.BLUE),
            )
        }
    }

    if (bar.people) {
        topBarStat(
            icon = "home-account",
            value = Vars.PEOPLE,
            headerSp = headerSp,
            layoutScale = layoutScale,
            ink = ink,
        )
    }

    if (bar.wifi) {
        topBarStat(
            icon = "wifi",
            value = Vars.WIFI,
            headerSp = headerSp,
            layoutScale = layoutScale,
            ink = ink,
        )
    }

    if (bar.battery) topBarBattery(headerSp = headerSp, layoutScale = layoutScale, ink = ink)
}

/** Assist microphone, same size as the other header icons. A tap mutes. */
private fun DocContext.topBarAssistMic(layoutScale: Float) {
    val sizeDp = STAT_ICON_DP * layoutScale
    val tint = role(Role.ACCENT_SOFT)

    rcScope.Box(
        withTapAction(
            modifier = Modifier.size(units.px(sizeDp), units.px(sizeDp)),
            ref = ActionRef(tile = "_", verb = "assist"),
        ),
    ) {
        icon(
            name = "microphone",
            sizeDp = sizeDp,
            color = tint,
            visible = int(name = AssistLayout.MIC_VARIABLE, initial = AssistLayout.VISIBLE),
        )

        icon(
            name = "microphone-off",
            sizeDp = sizeDp,
            color = tint,
            visible = int(name = AssistLayout.MUTED_VARIABLE, initial = AssistLayout.GONE),
        )
    }

    rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
}

private fun DocContext.topBarNotifications(headerSp: Float, layoutScale: Float, ink: RcColor) {
    val sizeDp = STAT_ICON_DP * layoutScale
    val ref = ActionRef(tile = NotificationShadeRenderer.TILE, verb = Verb.SHADE_OPEN)

    rcScope.Row(
        withTapAction(
            modifier = Modifier.visibility(int(name = Vars.NOTIFICATION_BELL, initial = Vars.GONE)),
            ref = ref,
        ),
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@topBarNotifications

        Box(Modifier.size(doc.units.px(sizeDp), doc.units.px(sizeDp))) {
            doc.icon(
                name = "bell-outline",
                sizeDp = sizeDp,
                color = doc.role(Role.ACCENT_SOFT),
                visible = doc.int(name = Vars.NOTIFICATION_QUIET, initial = Vars.VISIBLE)
            )

            doc.icon(
                name = "bell-alert",
                sizeDp = sizeDp,
                color = doc.role(Role.DANGER),
                visible = doc.int(name = Vars.NOTIFICATION_NEEDS_YOU, initial = Vars.GONE)
            )
        }

        Spacer(Modifier.width(doc.units.px(STAT_ICON_GAP_DP * layoutScale)))
        doc.label(text = doc.text(Vars.NOTIFICATION_UNREAD), sp = headerSp, color = ink)
        Spacer(Modifier.width(doc.units.px(STAT_GAP_DP * layoutScale)))
    }
}

/** An icon and a value on the right of the header, with the usual gap after it. */
private fun DocContext.topBarStat(
    icon: String,
    value: String,
    headerSp: Float,
    layoutScale: Float,
    ink: RcColor,
    iconColor: RcColor = role(Role.ACCENT_SOFT),
) {
    this.icon(name = icon, sizeDp = STAT_ICON_DP * layoutScale, color = iconColor)
    rcScope.Spacer(Modifier.width(units.px(STAT_ICON_GAP_DP * layoutScale)))
    label(text = text(value), sp = headerSp, color = ink)
    rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
}

/** Battery level with the idle / charging icons swapped by visibility. */
private fun DocContext.topBarBattery(headerSp: Float, layoutScale: Float, ink: RcColor) {
    val tint = role(Role.ACCENT_SOFT)

    rcScope.Box(
        Modifier.size(
            units.px(STAT_ICON_DP * layoutScale),
            units.px(STAT_ICON_DP * layoutScale),
        ),
    ) {
        icon(
            name = "battery",
            sizeDp = STAT_ICON_DP * layoutScale,
            color = tint,
            visible = int(Vars.BATTERY_IDLE),
        )

        icon(
            name = "battery-charging",
            sizeDp = STAT_ICON_DP * layoutScale,
            color = tint,
            visible = int(Vars.BATTERY_CHARGING),
        )
    }

    rcScope.Spacer(Modifier.width(units.px(STAT_ICON_GAP_DP * layoutScale)))
    label(text = text(Vars.BATTERY), sp = headerSp, color = ink)
    rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
}

/** The clock, the outdoor temperature and who is home: values every page shows. */
internal fun DocContext.bindSystem(screen: Screen) {
    val tempEntity = screen.topBar.temperatureEntity

    if (tempEntity != null && states[tempEntity]?.domain == Domain.WEATHER) {
        rebuildWhenChanged(tempEntity) { it?.state.orEmpty() }
    }

    bindValues(tempEntity) { states ->
        val entityState = tempEntity?.let { states[it] }

        val text = when {
            entityState == null -> ""
            entityState.domain == Domain.WEATHER ->
                entityState.weather.temperature?.let { i18n.number(it, 0) + "°" }.orEmpty()
            else -> entityState.numericState()?.let { i18n.number(
                it,
                0,
            ) + "°" } ?: entityState.state
        }

        listOf(VarValue.string(Vars.TEMP, text))
    }

    for (personId in states.keys.filter(Domain.PERSON::owns)) {
        bindValues(personId) { emptyList() }
    }

    bindValues(null) { states ->
        val home = states.values.count { it.domain == Domain.PERSON && it.presenceState == PresenceState.HOME }
        listOf(VarValue.string(Vars.PEOPLE, home.toString()))
    }
}
