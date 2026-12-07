@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.alarm

import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmNotice
import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmUiState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.surfaceColor
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Rpi
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox

import androidx.compose.remote.creation.dsl.abs
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.graphicsLayer
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.visibility
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.statusIcon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.AlarmMetrics as M
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Availability
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AlarmState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AlarmVerb
import tech.shaffersoftworks.remotescreens.shared.Verb
import tech.shaffersoftworks.remotescreens.server.feature.alarm.selectedZone
import tech.shaffersoftworks.remotescreens.server.feature.alarm.alarmZones
import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmZone
import tech.shaffersoftworks.remotescreens.server.feature.alarm.ALARM_PIN_LENGTH

/** An arm or disarm button under the zones: the catalogue verb it sends, its word, and its icon. */
private data class AlarmAction(val verb: String, val labelKey: String, val icon: String, val isDanger: Boolean = false)

private val ALARM_ACTIONS = listOf(
    AlarmAction(verb = AlarmVerb.ARM_HOME, labelKey = "ui.alarm_arm_home", icon = "shield-home"),
    AlarmAction(verb = AlarmVerb.ARM_AWAY, labelKey = "ui.alarm_arm_away", icon = "shield-lock"),
    AlarmAction(verb = AlarmVerb.ARM_NIGHT, labelKey = "ui.alarm_night_mode", icon = "shield-moon"),
    AlarmAction(verb = AlarmVerb.DISARM, labelKey = "ui.alarm_disarm", icon = "shield-lock-open", isDanger = true),
)

private const val KEY_CLEAR = "clear"
private const val KEY_BACK = "back"
private const val BACKSPACE_GLYPH = "\u232B"
private val KEYPAD_ROWS = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf(KEY_CLEAR, "0", KEY_BACK),
)

/** The page's scale and the size of its two cards, in dp. */
private class AlarmLayout(val scale: Float, val alarmW: Float, val keypadW: Float, val cardH: Float) {
    fun dp(value: Float): Float = value * scale
    fun sp(value: Float): Float = maxOf(value * scale, M.SMALL_LABEL_MIN_SP)
}

/**
 * RPI's alarm page (`AlarmScreenV2`): the selected zone's status, its zones and the arm and disarm buttons on the
 * left, the code keypad on the right, and RPI's dialog over both when a pin or an open sensor stops an arm.
 */
fun DocContext.alarmPanel(tile: Tile, box: TileBox) {
    val entityId = tile.entityId ?: return
    val ui = data.alarmUi[tile.id] ?: AlarmUiState()
    val zones = tile.alarmZones()
    val zone = zones.selectedZone(ui.selectedZone) ?: return

    rebuildWhenChanged(zone.entityId) { zoneState ->
        listOf(zoneState?.state.orEmpty(), zoneState?.alarm?.armModeText.orEmpty()).joinToString("|")
    }

    bindValues(entityId) {
        (0 until ALARM_PIN_LENGTH).map { index -> VarValue.int(alarmDotVar(entityId, index), Vars.GONE) }
    }

    val scale = minOf(box.w / M.BASE_W, box.h / M.BASE_H).coerceIn(M.LAYOUT_SCALE_MIN, M.LAYOUT_SCALE_MAX)
    val panelsW = box.w - 2 * M.PAGE_PAD_H_DP * scale - M.PANEL_GAP_DP * scale
    val weights = M.ALARM_PANEL_WEIGHT + M.KEYPAD_PANEL_WEIGHT

    val layout = AlarmLayout(
        scale = scale,
        alarmW = panelsW * M.ALARM_PANEL_WEIGHT / weights,
        keypadW = panelsW * M.KEYPAD_PANEL_WEIGHT / weights,
        cardH = box.h - 2 * M.PAGE_PAD_V_DP * scale,
    )

    rcScope.Box(Modifier.fillMaxSize().background(surfaceColor(Role.PAGE))) {
        val doc = this@alarmPanel
        val padH = doc.units.px(layout.dp(M.PAGE_PAD_H_DP))
        val padV = doc.units.px(layout.dp(M.PAGE_PAD_V_DP))

        Row(Modifier.fillMaxSize().padding(start = padH, top = padV, end = padH, bottom = padV)) {
            doc.alarmCard(tileId = tile.id, zones = zones, zone = zone, layout = layout)
            Spacer(Modifier.width(doc.units.px(layout.dp(M.PANEL_GAP_DP))))
            doc.keypadCard(tileId = tile.id, entityId = entityId, layout = layout)
        }

        ui.notice?.let { notice -> doc.alarmDialog(tileId = tile.id, notice = notice, layout = layout) }
    }
}

private fun DocContext.alarmCard(tileId: String, zones: List<AlarmZone>, zone: AlarmZone, layout: AlarmLayout) {
    val pad = layout.dp(M.ALARM_PAD_DP)
    val rowW = layout.alarmW - 2 * pad

    rcScope.Column(
        Modifier.size(units.px(layout.alarmW), units.px(layout.cardH))
            .clip(rounded(layout.dp(M.CARD_CORNER_DP)))
            .background(role(Role.HEADER_DARK))
            .padding(units.px(pad)),
    ) {
        val doc = this@alarmCard
        doc.alarmStatus(states[zone.entityId], layout)
        Spacer(Modifier.height(doc.units.px(layout.dp(M.DIVIDER_TOP_GAP_DP))))

        Box(
            Modifier.fillMaxWidth()
                .height(doc.units.px(maxOf(layout.dp(M.DIVIDER_DP), M.DIVIDER_DP)))
                .background(doc.role(Role.DIVIDER)),
        )

        Spacer(Modifier.height(doc.units.px(layout.dp(M.DIVIDER_BOTTOM_GAP_DP))))

        doc.label(
            text = doc.i18n.t("ui.alarm_select_zone"),
            sp = layout.sp(M.SELECT_ZONE_SP),
            color = doc.role(Role.INK),
            weight = Weight.SEMI_BOLD,
        )

        Spacer(Modifier.height(doc.units.px(layout.dp(M.SELECT_ZONE_GAP_DP))))
        doc.zoneChips(tileId = tileId, zones = zones, selected = zone, rowW = rowW, layout = layout)
        Spacer(Modifier.verticalWeight(1f))
        doc.alarmActions(tileId = tileId, rowW = rowW, layout = layout)
    }
}

/** The lock in its ringed circle, the status and whether the system is secure, and the teal bar. */
private fun DocContext.alarmStatus(zoneState: EntityState?, layout: AlarmLayout) {
    val state = zoneState?.state

    rcScope.Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
        val doc = this@alarmStatus
        doc.statusCircle(zoneState, layout)
        Spacer(Modifier.width(doc.units.px(layout.dp(M.STATUS_TEXT_GAP_DP))))

        Column(Modifier.horizontalWeight(1f)) {
            doc.statusWord(state, layout)
            Spacer(Modifier.height(doc.units.px(layout.dp(M.SECURE_GAP_DP))))

            doc.label(
                text = doc.secureText(zoneState?.alarm?.armModeText ?: state),
                sp = layout.sp(M.SECURE_SP),
                color = doc.role(Role.INK_SOFT),
            )
        }

        Box(
            Modifier.size(
                doc.units.px(layout.dp(M.ACCENT_BAR_W_DP)),
                doc.units.px(layout.dp(M.ACCENT_BAR_H_DP)),
            ).clip(doc.rounded(layout.dp(M.ACCENT_BAR_CORNER_DP))).background(doc.surfaceColor(Role.ACCENT)),
        )
    }
}

/** Accent ring, then RPI's dark fill clipped to the inner radius so both edges stay round. */
private fun DocContext.statusCircle(entity: EntityState?, layout: AlarmLayout) {
    val icon = if (entity?.alarmState == AlarmState.DISARMED) "lock-open-variant-outline" else "lock"
    val sizeDp = layout.dp(M.STATUS_CIRCLE_DP)
    val ringDp = maxOf(layout.dp(M.STATUS_RING_DP), 1f)

    rcScope.Box(
        Modifier.size(units.px(sizeDp), units.px(sizeDp))
            .clip(rounded(sizeDp / 2f))
            .background(surfaceColor(Role.ACCENT))
            .padding(units.px(ringDp)),
    ) {
        val doc = this@statusCircle

        Box(
            modifier = Modifier.fillMaxSize().clip(
                doc.rounded(sizeDp / 2f - ringDp)
            ).background(doc.constantColor(Rpi.AlarmCircle)),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            if (entity != null) {
                doc.statusIcon(
                    entityId = entity.entityId,
                    name = icon,
                    sizeDp = layout.dp(M.STATUS_ICON_DP),
                    color = doc.constantColor(Rpi.White)
                )
            } else {
                doc.icon(name = icon, sizeDp = layout.dp(M.STATUS_ICON_DP), color = doc.constantColor(Rpi.White))
            }
        }
    }
}

/** "Arming" fades out and back in orange, as RPI's `BlinkingText`; every other status is bold ink. */
private fun DocContext.statusWord(state: String?, layout: AlarmLayout) {
    val alarmState = AlarmState.of(state)

    val word = when {
        alarmState == AlarmState.DISARMED -> i18n.t("ui.alarm_disarmed")
        alarmState == AlarmState.ARMED_HOME -> i18n.t("ui.alarm_armed_home")
        alarmState == AlarmState.ARMED_AWAY -> i18n.t("ui.alarm_armed_away")
        alarmState == AlarmState.ARMED_NIGHT -> i18n.t("ui.alarm_armed_night")
        alarmState == AlarmState.ARMING -> i18n.t("ui.alarm_arming")
        state == null || Availability.of(state) != Availability.AVAILABLE -> i18n.t("ui.alarm_disarmed")
        else -> i18n.state(Domain.ALARM_PANEL.value, state)
    }

    val sizeSp = layout.sp(M.STATUS_SP)

    if (alarmState == AlarmState.ARMING) {
        armingLabel(word, sizeSp)
    } else {
        label(text = word, sp = sizeSp, color = role(Role.INK), weight = Weight.BOLD)
    }
}

/**
 * Orange warn text whose alpha falls to 0 and returns, on the same clock as RPI's blink.
 * The fade has to be the expression's id as a float. `alpha(RcFloat)` is counted in the modifier and then
 * skipped on write, and the reader throws "invalid attribute index".
 */
private fun DocContext.armingLabel(word: String, sizeSp: Float) {
    val orange = (M.ARMING_ALPHA shl M.ALPHA_SHIFT) or (Role.WARN.argb and M.RGB_MASK)
    val fade = armingFade().toFloat()

    label(
        text = word,
        sp = sizeSp,
        color = constantColor(orange),
        modifier = Modifier.graphicsLayer { alpha = fade },
    )
}

/** A triangle on the continuous clock: 1 at the ends of [AlarmMetrics.ARMING_CYCLE_SEC], 0 in the middle. */
private fun DocContext.armingFade(): RcFloat {
    val phase = rcScope.continuousSeconds() % M.ARMING_CYCLE_SEC / M.ARMING_CYCLE_SEC

    return abs(phase * M.ARMING_WAVE_SPAN - 1f)
}

/** RPI reads Alarmo's `arm_mode`: secure in any armed mode, blank while arming, otherwise not secure. */
private fun DocContext.secureText(armMode: String?): String = when (AlarmState.of(armMode)) {
    AlarmState.ARMING -> ""
    AlarmState.ARMED_HOME, AlarmState.ARMED_AWAY, AlarmState.ARMED_NIGHT -> i18n.t("ui.alarm_secure")
    else -> i18n.t("ui.alarm_not_secure")
}

private fun DocContext.zoneChips(
    tileId: String,
    zones: List<AlarmZone>,
    selected: AlarmZone,
    rowW: Float,
    layout: AlarmLayout,
) {
    val gap = layout.dp(M.CHIP_GAP_DP)
    val chipW = minOf(layout.dp(M.CHIP_W_DP), (rowW - gap * (zones.size - 1)) / zones.size)

    rcScope.Row(Modifier.fillMaxWidth()) {
        val doc = this@zoneChips

        zones.forEachIndexed { index, zone ->
            if (index > 0) Spacer(Modifier.width(doc.units.px(gap)))

            doc.zoneChip(
                tileId = tileId,
                zone = zone,
                index = index,
                isSelected = zone == selected,
                chipW = chipW,
                layout = layout,
            )
        }
    }
}

/** A Material 3 filter chip as RPI styles it: outlined grey when off, teal on a dark teal plate when chosen. */
@Suppress("LongParameterList")
private fun DocContext.zoneChip(
    tileId: String,
    zone: AlarmZone,
    index: Int,
    isSelected: Boolean,
    chipW: Float,
    layout: AlarmLayout,
) {
    val ink = role(if (isSelected) Role.ACCENT else Role.INK)
    val fill = if (isSelected) constantColor(Rpi.AlarmChipOn) else role(Role.KEY)
    val corner = layout.dp(M.CHIP_CORNER_DP)
    val border = if (isSelected) 0f else M.CHIP_BORDER_DP

    val label = zone.label.ifEmpty {
        if (index == 0) i18n.t("ui.alarm_all_zones") else states[zone.entityId]?.name ?: zone.entityId
    }

    val icon = when {
        index == 0 -> "apps"
        "garage" in label.lowercase() || "garage" in zone.entityId -> "garage"
        else -> "home-outline"
    }

    rcScope.Box(
        Modifier.size(units.px(chipW), units.px(layout.dp(M.CHIP_H_DP)))
            .clip(rounded(corner))
            .background(if (isSelected) fill else role(Role.DIVIDER))
            .padding(units.px(border)),
    ) {
        val doc = this@zoneChip

        Row(
            doc.withTapAction(
                Modifier.fillMaxSize()
                    .clip(doc.rounded(corner - border))
                    .background(fill)
                    .padding(
                        start = doc.units.px(layout.dp(M.CHIP_PAD_START_DP)),
                        top = 0f,
                        end = doc.units.px(layout.dp(M.CHIP_PAD_END_DP)),
                        bottom = 0f,
                    ),
                ActionRef(tile = tileId, verb = Verb.ALARM_ZONE, arg = zone.entityId),
            ),
            vertical = RcVerticalPositioning.Center,
        ) {
            doc.icon(name = icon, sizeDp = layout.dp(M.CHIP_ICON_DP), color = ink)
            Spacer(Modifier.width(doc.units.px(layout.dp(M.CHIP_ICON_GAP_DP))))
            doc.label(text = label, sp = layout.sp(M.CHIP_LABEL_SP), color = ink)
        }
    }
}

/** Arm Home, Arm Away, Night Mode and the red Disarm, sharing the row. */
private fun DocContext.alarmActions(tileId: String, rowW: Float, layout: AlarmLayout) {
    val gap = layout.dp(M.ACTION_GAP_DP)
    val buttonW = (rowW - gap * (ALARM_ACTIONS.size - 1)) / ALARM_ACTIONS.size
    val padH = units.px(layout.dp(M.ACTION_PAD_H_DP))

    rcScope.Row(Modifier.fillMaxWidth()) {
        val doc = this@alarmActions

        ALARM_ACTIONS.forEachIndexed { index, action ->
            if (index > 0) Spacer(Modifier.width(doc.units.px(gap)))

            val ink = if (action.isDanger) doc.constantColor(Rpi.White) else doc.role(Role.INK)

            Row(
                modifier = doc.withTapAction(
                    Modifier.size(doc.units.px(buttonW), doc.units.px(layout.dp(M.ACTION_H_DP)))
                        .clip(doc.rounded(layout.dp(M.ACTION_CORNER_DP)))
                        .background(doc.role(if (action.isDanger) Role.DANGER else Role.KEY))
                        .padding(start = padH, top = 0f, end = padH, bottom = 0f),
                    ActionRef(tile = tileId, verb = Verb.ALARM_ARM, arg = action.verb),
                ),
                horizontal = RcRowHorizontalPositioning.Center,
                vertical = RcVerticalPositioning.Center,
            ) {
                doc.icon(name = action.icon, sizeDp = layout.dp(M.ACTION_ICON_DP), color = ink)
                Spacer(Modifier.width(doc.units.px(layout.dp(M.ACTION_ICON_GAP_DP))))
                doc.label(text = doc.i18n.t(action.labelKey), sp = layout.sp(M.ACTION_SP), color = ink)
            }
        }
    }
}

/** RPI's `KeypadPanel`: "Enter code", a dot per pin digit, and 1–9, Clear, 0 and backspace. */
private fun DocContext.keypadCard(tileId: String, entityId: String, layout: AlarmLayout) {
    val pad = layout.dp(M.KEYPAD_PAD_DP)
    val colGap = layout.dp(M.KEY_COL_GAP_DP)
    val rowGap = layout.dp(M.KEY_ROW_GAP_DP)

    val headerH = layout.sp(M.ENTER_CODE_SP) * M.LINE_HEIGHT_RATIO +
        layout.dp(M.ENTER_CODE_GAP_DP + M.DOT_DP + M.DOTS_GAP_DP)

    val keyW = (layout.keypadW - 2 * pad - colGap * (M.KEYPAD_COLS - 1)) / M.KEYPAD_COLS

    val keyH = minOf(
        keyW / M.KEY_ASPECT,
        (layout.cardH - 2 * pad - headerH - rowGap * (M.KEYPAD_ROWS - 1)) / M.KEYPAD_ROWS,
    ).coerceAtLeast(0f)

    rcScope.Column(
        Modifier.size(units.px(layout.keypadW), units.px(layout.cardH))
            .clip(rounded(layout.dp(M.CARD_CORNER_DP)))
            .background(role(Role.HEADER_DARK))
            .padding(units.px(pad)),
        horizontal = RcHorizontalPositioning.Center,
    ) {
        val doc = this@keypadCard

        doc.label(
            text = doc.i18n.t("ui.alarm_enter_code"),
            sp = layout.sp(M.ENTER_CODE_SP),
            color = doc.role(Role.INK),
            weight = Weight.MEDIUM,
        )

        Spacer(Modifier.height(doc.units.px(layout.dp(M.ENTER_CODE_GAP_DP))))
        doc.pinDots(entityId, layout)
        Spacer(Modifier.height(doc.units.px(layout.dp(M.DOTS_GAP_DP))))

        KEYPAD_ROWS.forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) Spacer(Modifier.height(doc.units.px(rowGap)))

            Row {
                row.forEachIndexed { index, key ->
                    if (index > 0) Spacer(Modifier.width(doc.units.px(colGap)))

                    doc.keypadKey(tileId = tileId, key = key, keyW = keyW, keyH = keyH, layout = layout)
                }
            }
        }
    }
}

/** Grey dots that light in the nav teal as digits are typed; the add-on flips each one's visibility. */
private fun DocContext.pinDots(entityId: String, layout: AlarmLayout) {
    val dotDp = layout.dp(M.DOT_DP)

    rcScope.Row {
        val doc = this@pinDots

        repeat(ALARM_PIN_LENGTH) { index ->
            if (index > 0) Spacer(Modifier.width(doc.units.px(layout.dp(M.DOT_GAP_DP))))

            Box(
                Modifier.size(doc.units.px(dotDp), doc.units.px(dotDp))
                    .clip(doc.rounded(dotDp / 2f))
                    .background(doc.role(Role.INK_DIM)),
            ) {
                Box(
                    Modifier.fillMaxSize()
                        .visibility(doc.int(alarmDotVar(entityId, index), Vars.GONE))
                        .clip(doc.rounded(dotDp / 2f))
                        .background(doc.role(Role.NAV_ON)),
                )
            }
        }
    }
}

private fun DocContext.keypadKey(tileId: String, key: String, keyW: Float, keyH: Float, layout: AlarmLayout) {
    val (ref, text) = when (key) {
        KEY_CLEAR -> ActionRef(tileId, Verb.CODE_CLEAR) to i18n.t("ui.clear")
        KEY_BACK -> ActionRef(tileId, Verb.CODE_BACK) to BACKSPACE_GLYPH
        else -> ActionRef(tile = tileId, verb = Verb.CODE_DIGIT, arg = key) to key
    }

    rcScope.Box(
        modifier = withTapAction(
            Modifier.size(units.px(keyW), units.px(keyH))
                .clip(rounded(layout.dp(M.KEY_CORNER_DP)))
                .background(role(Role.KEY)),
            ref,
        ),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        this@keypadKey.label(
            text = text,
            sp = layout.sp(M.KEY_SP),
            color = this@keypadKey.role(Role.INK),
            weight = Weight.MEDIUM,
        )
    }
}

/** RPI's Material 3 `AlertDialog`: icon, title, text, and Dismiss / Confirm, which both close it. */
private fun DocContext.alarmDialog(tileId: String, notice: AlarmNotice, layout: AlarmLayout) {
    val dismiss = ActionRef(tileId, Verb.ALARM_DISMISS)

    rcScope.Box(
        modifier = withTapAction(Modifier.fillMaxSize().background(role(Role.SCRIM)), dismiss),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@alarmDialog

        Column(
            doc.withTapAction(
                Modifier.width(doc.units.px(layout.dp(M.DIALOG_W_DP)))
                    .clip(doc.rounded(layout.dp(M.DIALOG_CORNER_DP)))
                    .background(doc.role(Role.CARD)),
                ActionRef("_", "noop"),
            ).padding(doc.units.px(layout.dp(M.DIALOG_PAD_DP))),
            horizontal = RcHorizontalPositioning.Center,
        ) {
            val gap = doc.units.px(layout.dp(M.DIALOG_GAP_DP))
            doc.icon(name = "alert-plus", sizeDp = layout.dp(M.DIALOG_ICON_DP), color = doc.role(Role.INK))
            Spacer(Modifier.height(gap))

            doc.label(
                text = notice.title,
                sp = layout.sp(M.DIALOG_TITLE_SP),
                color = doc.role(Role.INK),
                align = RcTextAlign.Center,
            )

            Spacer(Modifier.height(gap))

            doc.label(
                text = notice.message,
                sp = layout.sp(M.DIALOG_TEXT_SP),
                color = doc.role(Role.INK_SOFT),
                lines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(gap))

            Row(Modifier.fillMaxWidth(), horizontal = RcRowHorizontalPositioning.End) {
                doc.dialogButton(text = doc.i18n.t("ui.alarm_dismiss"), ref = dismiss, layout = layout)
                Spacer(Modifier.width(doc.units.px(layout.dp(M.DIALOG_BUTTON_GAP_DP))))
                doc.dialogButton(text = doc.i18n.t("ui.alarm_confirm"), ref = dismiss, layout = layout)
            }
        }
    }
}

private fun DocContext.dialogButton(text: String, ref: ActionRef, layout: AlarmLayout) {
    val padH = units.px(layout.dp(M.DIALOG_GAP_DP))

    rcScope.Box(
        withTapAction(
            Modifier.height(units.px(layout.dp(M.DIALOG_BUTTON_H_DP)))
                .padding(start = padH, top = 0f, end = padH, bottom = 0f),
            ref,
        ),
        vertical = RcVerticalPositioning.Center,
    ) {
        val ink: RcColor = this@dialogButton.role(Role.ACCENT)

        this@dialogButton.label(
            text = text,
            sp = layout.sp(M.DIALOG_BUTTON_SP),
            color = ink,
            weight = Weight.MEDIUM,
        )
    }
}
