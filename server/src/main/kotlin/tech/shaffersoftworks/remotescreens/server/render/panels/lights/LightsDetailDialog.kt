@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.lights

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightDetailMode
import tech.shaffersoftworks.remotescreens.server.feature.lights.LIGHT_SWATCHES
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightsUiState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Rpi
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.VarValue

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.requiredHeightIn
import androidx.compose.remote.creation.dsl.size
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import androidx.compose.remote.creation.dsl.width
import androidx.compose.remote.creation.dsl.RcShape
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.LightsDialogMetrics as D
import tech.shaffersoftworks.remotescreens.shared.Verb

private const val KEY_HEADLINE = "lightsHeadline"

/**
 * RPI's `LightDeviceDetailDialog` with its `LightControlDetailCard`: the room and light, the brightness or "Off",
 * when it last changed, the control of the chosen mode, the mode bar, the palette and the effects. The card scrolls
 * where the page is shorter than RPI's dialog.
 */
internal fun DocContext.lightDetailDialog(
    tileId: String,
    entityId: String,
    roomName: String,
    ui: LightsUiState,
    layout: LightsLayout,
) {
    val entityState = states[entityId] ?: return
    val mode = ui.detailMode ?: entityState.startMode()
    bindDetail(tileId, entityId)
    val dismiss = ActionRef(tileId, Verb.LIGHTS_DISMISS)
    val cardW = minOf(layout.dp(D.CARD_W_DP), layout.pageW - 2 * layout.dp(D.DIALOG_PAD_H_DP))
    val cardH = layout.pageH - 2 * layout.dp(D.DIALOG_PAD_V_DP)

    rcScope.Box(
        modifier = withTapAction(Modifier.fillMaxSize().background(role(Role.SCRIM)), dismiss),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@lightDetailDialog
        val padH = doc.units.px(layout.dp(D.CARD_PAD_H_DP))
        val padV = doc.units.px(layout.dp(D.CARD_PAD_V_DP))

        Column(
            doc.withTapAction(
                Modifier.size(doc.units.px(cardW), doc.units.px(cardH))
                    .clip(doc.rounded(layout.dp(D.CARD_CORNER_DP)))
                    .background(doc.constantColor(Rpi.LightDetailCard)),
                ActionRef("_", "noop"),
            ).padding(start = padH, top = padV, end = padH, bottom = padV),
        ) {
            // Weight on a scroller is ignored and the content paints past the card, as in MusicPanel: an exact
            // viewport height, capped and rect-clipped, keeps it inside.
            val viewportH = doc.units.px(cardH) - 2 * padV

            Column(
                Modifier.fillMaxWidth()
                    .height(viewportH)
                    .requiredHeightIn(max = viewportH)
                    .clip(RcShape.Rectangle)
                    .keptVerticalScroll("lights.$tileId.detail"),
                horizontal = RcHorizontalPositioning.Center,
            ) {
                doc.detailHeader(
                    roomName = roomName,
                    deviceName = entityState.name,
                    dismiss = dismiss,
                    layout = layout,
                )

                doc.detailHeadline(tileId = tileId, entityState = entityState, layout = layout)
                Spacer(Modifier.height(doc.units.px(layout.dp(D.CONTROL_GAP_DP))))

                when (mode) {
                    LightDetailMode.BRIGHTNESS -> doc.verticalBrightnessSlider(
                        tileId = tileId,
                        entityState = entityState,
                        layout = layout
                    )
                    LightDetailMode.COLOR_WHEEL -> doc.colorWheel(entityState, layout)
                    LightDetailMode.COLOR_TEMPERATURE -> doc.verticalTemperatureSlider(entityState, layout)
                    LightDetailMode.POWER -> Spacer(Modifier.height(doc.units.px(layout.dp(D.CONTROL_H_DP))))
                }

                Spacer(Modifier.height(doc.units.px(layout.dp(D.MODE_BAR_GAP_DP))))
                doc.modeBar(tileId = tileId, entityId = entityId, mode = mode, layout = layout)
                Spacer(Modifier.height(doc.units.px(layout.dp(D.PALETTE_GAP_DP))))
                doc.palette(tileId = tileId, selectedIndex = ui.paletteIndex, layout = layout)
                doc.effectSection(tileId = tileId, ui = ui, entityState = entityState, layout = layout)
            }
        }
    }
}

/**
 * What changes the dialog's look rebuilds it; brightness only moves the fill and the headline through variables.
 */
private fun DocContext.bindDetail(tileId: String, entityId: String) {
    rebuildWhenChanged(entityId) { current ->
        listOf(
            current?.state,
            current?.light?.colorMode,
            current?.light?.supportedColorModes?.joinToString(),
            current?.light?.effectList?.joinToString(),
            current?.light?.effect,
            current?.light?.rgbColor?.joinToString(),
            current?.light?.colorTempKelvin,
        ).joinToString("|")
    }

    bindDetailLevel(tileId, entityId)

    bindValues(entityId) { current ->
        listOf(VarValue.string(Vars.tile(tileId, KEY_HEADLINE), "${current[entityId].brightnessPercent()}%"))
    }
}

/** The close button, then the room in grey over the light's name. */
private fun DocContext.detailHeader(roomName: String, deviceName: String, dismiss: ActionRef, layout: LightsLayout) {
    rcScope.Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
        val doc = this@detailHeader
        val closePx = doc.units.px(layout.dp(D.CLOSE_DP))

        Box(
            modifier = doc.withTapAction(Modifier.size(closePx, closePx), dismiss),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            doc.icon(name = "close", sizeDp = layout.dp(D.CLOSE_ICON_DP), color = doc.constantColor(Rpi.White))
        }

        val textPad = doc.units.px(layout.dp(D.HEADER_TEXT_PAD_DP))

        Column(Modifier.horizontalWeight(1f).padding(start = textPad, top = 0f, end = textPad, bottom = 0f)) {
            doc.label(text = roomName, sp = layout.sp(D.ROOM_SP), color = doc.constantColor(Rpi.LightDetailSecondary))

            doc.label(
                text = deviceName,
                sp = layout.sp(D.DEVICE_SP),
                color = doc.constantColor(Rpi.White),
                weight = Weight.SEMI_BOLD,
            )
        }
    }
}

/** "NN%" while on, "Off" while off, and how long ago the light changed. */
private fun DocContext.detailHeadline(tileId: String, entityState: EntityState, layout: LightsLayout) {
    rcScope.Spacer(Modifier.height(units.px(layout.dp(D.HEADLINE_GAP_DP))))
    val ink = constantColor(Rpi.White)

    if (entityState.isOn) {
        label(
            text = text(Vars.tile(tileId, KEY_HEADLINE)),
            sp = layout.sp(D.HEADLINE_SP),
            color = ink,
            weight = Weight.MEDIUM,
        )
    } else {
        label(
            text = i18n.t("ui.lights_off"),
            sp = layout.sp(D.HEADLINE_SP),
            color = ink,
            weight = Weight.MEDIUM,
        )
    }

    label(
        text = entityState.updatedLabel(i18n),
        sp = layout.sp(D.UPDATED_SP),
        color = constantColor(Rpi.LightDetailSecondary),
        modifier = Modifier.padding(
            start = 0f,
            top = units.px(layout.dp(D.UPDATED_TOP_DP)),
            end = 0f,
            bottom = 0f,
        ),
    )
}

/** Power, brightness, colour wheel and colour temperature, the chosen one ringed in white. */
private fun DocContext.modeBar(tileId: String, entityId: String, mode: LightDetailMode, layout: LightsLayout) {
    val pad = units.px(layout.dp(D.MODE_BAR_PAD_DP))

    rcScope.Row(
        modifier = Modifier.fillMaxWidth().clip(rounded(layout.dp(D.MODE_BAR_CORNER_DP)))
            .background(constantColor(Rpi.LightDetailModeBar)).padding(start = pad, top = pad, end = pad, bottom = pad),
        horizontal = RcRowHorizontalPositioning.SpaceEvenly,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@modeBar

        doc.modeButton(
            ref = ActionRef("e:$entityId", "toggle"),
            isSelected = mode == LightDetailMode.POWER,
            layout = layout
        ) {
            doc.icon(name = "power", sizeDp = layout.dp(D.MODE_ICON_DP), color = doc.constantColor(Rpi.White))
        }

        doc.modeButton(
            ref = modeRef(tileId, LightDetailMode.BRIGHTNESS),
            isSelected = mode == LightDetailMode.BRIGHTNESS,
            layout = layout
        ) {
            val platePx = doc.units.px(layout.dp(D.MODE_SUN_PLATE_DP))

            Box(
                modifier = Modifier.size(platePx, platePx).clip(doc.rounded(layout.dp(D.MODE_SUN_PLATE_DP) / 2f))
                    .background(doc.constantColor(Rpi.White)),
                horizontal = RcHorizontalPositioning.Center,
                vertical = RcVerticalPositioning.Center,
            ) {
                doc.icon(
                    name = "white-balance-sunny",
                    sizeDp = layout.dp(D.MODE_SUN_DP),
                    color = doc.constantColor(Rpi.Black),
                )
            }
        }

        doc.modeButton(
            ref = modeRef(tileId, LightDetailMode.COLOR_WHEEL),
            isSelected = mode == LightDetailMode.COLOR_WHEEL,
            layout = layout
        ) {
            doc.gradientChip(isRadial = true, layout)
        }

        doc.modeButton(
            ref = modeRef(tileId, LightDetailMode.COLOR_TEMPERATURE),
            isSelected = mode == LightDetailMode.COLOR_TEMPERATURE,
            layout = layout,
        ) {
            doc.gradientChip(isRadial = false, layout)
        }
    }
}

private fun modeRef(tileId: String, mode: LightDetailMode) = ActionRef(
    tile = tileId,
    verb = Verb.LIGHTS_MODE,
    arg = mode.key
)

/** RPI's `ModeCircleButton`: a 48dp round button, with a 3dp white ring when it is the chosen mode. */
private fun DocContext.modeButton(ref: ActionRef, isSelected: Boolean, layout: LightsLayout, content: () -> Unit) {
    val sizeDp = layout.dp(D.MODE_BUTTON_DP)
    val border = if (isSelected) layout.dp(D.MODE_BORDER_DP) else 0f

    rcScope.Box(
        withTapAction(
            Modifier.size(units.px(sizeDp), units.px(sizeDp)).clip(rounded(sizeDp / 2f))
                .background(constantColor(if (isSelected) Rpi.White else Rpi.LightDetailModeBar))
                .padding(units.px(border)),
            ref,
        ),
    ) {
        val doc = this@modeButton

        Box(
            modifier = Modifier.fillMaxSize().clip(doc.rounded(sizeDp / 2f - border))
                .background(doc.constantColor(Rpi.LightDetailModeBar)),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            content()
        }
    }
}

/** The colour wheel chip (radial, white to cyan) or the colour temperature chip (cool to warm, left to right). */
private fun DocContext.gradientChip(isRadial: Boolean, layout: LightsLayout) {
    val px = units.px(layout.dp(D.MODE_CHIP_DP))

    rcScope.Canvas(Modifier.size(px, px)) {
        paint {
            style(RcPaintStyle.Fill)

            if (isRadial) {
                radialGradient(
                    centerX = px / 2f,
                    centerY = px / 2f,
                    radius = px / 2f,
                    colors = Rpi.LightDetailWheelChip,
                )
            } else {
                linearGradient(
                    startX = 0f,
                    startY = 0f,
                    endX = px,
                    endY = 0f,
                    colors = Rpi.LightDetailTemperatureChip,
                )
            }
        }

        drawCircle(centerX = px / 2f, centerY = px / 2f, radius = px / 2f)
        paint { clearShader() }
    }
}

/** RPI's default palette, four to a row; the chosen swatch has an orange ring. */
private fun DocContext.palette(tileId: String, selectedIndex: Int?, layout: LightsLayout) {
    val swatchDp = layout.dp(D.SWATCH_DP)
    val swatchPx = units.px(swatchDp)

    rcScope.Column(Modifier.fillMaxWidth()) {
        val doc = this@palette

        LIGHT_SWATCHES.chunked(D.PALETTE_COLUMNS).forEachIndexed { rowIndex, colours ->
            if (rowIndex > 0) Spacer(Modifier.height(doc.units.px(layout.dp(D.PALETTE_ROW_GAP_DP))))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontal = RcRowHorizontalPositioning.SpaceEvenly,
                vertical = RcVerticalPositioning.Center,
            ) {
                colours.forEachIndexed { columnIndex, colour ->
                    val index = rowIndex * D.PALETTE_COLUMNS + columnIndex
                    val border = if (index == selectedIndex) doc.units.px(layout.dp(D.SWATCH_BORDER_DP)) else 0f

                    Box(
                        doc.withTapAction(
                            Modifier.size(swatchPx, swatchPx).clip(doc.rounded(swatchDp / 2f))
                                .background(doc.constantColor(if (border > 0f) Rpi.LightDetailAccent else colour))
                                .padding(border),
                            ActionRef(tile = tileId, verb = Verb.LIGHTS_PALETTE, arg = "$index"),
                        ),
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(doc.rounded(swatchDp / 2f))
                                .background(doc.constantColor(colour)),
                        )
                    }
                }
            }
        }
    }
}

/** The effect button, and the effect menu when it is open; nothing when the light has no effects. */
private fun DocContext.effectSection(
    tileId: String,
    ui: LightsUiState,
    entityState: EntityState,
    layout: LightsLayout,
) {
    val effects = entityState.light.effectList.filter { it.isNotBlank() }

    if (effects.isNotEmpty()) {
        rcScope.Spacer(Modifier.height(units.px(layout.dp(D.EFFECT_GAP_DP))))
        effectButton(tileId, layout)

        if (ui.isEffectMenuOpen) {
            effectMenu(tileId = tileId, effects = effects, current = entityState.light.effect, layout = layout)
        }
    }
}

/** The grey "Effect" button with RPI's sparkles; it opens the list of the light's effects. */
private fun DocContext.effectButton(tileId: String, layout: LightsLayout) {
    rcScope.Row(
        modifier = withTapAction(
            Modifier.fillMaxWidth().height(units.px(layout.dp(D.EFFECT_H_DP)))
                .clip(rounded(layout.dp(D.EFFECT_CORNER_DP))).background(constantColor(Rpi.LightDetailEffect)),
            ActionRef(tileId, Verb.LIGHTS_EFFECTS),
        ),
        horizontal = RcRowHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@effectButton
        doc.icon(name = "creation", sizeDp = layout.dp(D.EFFECT_ICON_DP), color = doc.constantColor(Rpi.White))
        Spacer(Modifier.width(doc.units.px(layout.dp(D.EFFECT_ICON_GAP_DP))))

        doc.label(
            text = doc.i18n.t("ui.lights_effect"),
            sp = layout.sp(D.EFFECT_SP),
            color = doc.constantColor(Rpi.White),
        )
    }
}

/** RPI's effect `DropdownMenu`: up to 272dp of effects, a white dot by the running one. */
private fun DocContext.effectMenu(tileId: String, effects: List<String>, current: String?, layout: LightsLayout) {
    val itemH = layout.dp(D.MENU_ITEM_H_DP)
    val menuH = minOf(layout.dp(D.MENU_MAX_H_DP), itemH * effects.size)
    val padH = units.px(layout.dp(D.MENU_ITEM_PAD_H_DP))

    rcScope.Column(
        Modifier.fillMaxWidth().height(units.px(menuH)).requiredHeightIn(max = units.px(menuH))
            .clip(rounded(layout.dp(D.MENU_CORNER_DP)))
            .background(constantColor(Rpi.LightDetailModeBar))
            .keptVerticalScroll("lights.$tileId.effects"),
    ) {
        val doc = this@effectMenu

        for (effect in effects) {
            val isCurrent = current != null && effect.equals(current, ignoreCase = true)

            Row(
                doc.withTapAction(
                    Modifier.fillMaxWidth().height(doc.units.px(itemH))
                        .padding(start = padH, top = 0f, end = padH, bottom = 0f),
                    ActionRef(tile = tileId, verb = Verb.LIGHTS_EFFECT, arg = effect),
                ),
                vertical = RcVerticalPositioning.Center,
            ) {
                val dotDp = layout.dp(D.MENU_DOT_DP)

                Box(
                    Modifier.size(doc.units.px(dotDp), doc.units.px(dotDp)).clip(doc.rounded(dotDp / 2f))
                        .background(doc.constantColor(if (isCurrent) Rpi.White else Rpi.LightDetailSecondary)),
                )

                Spacer(Modifier.width(doc.units.px(layout.dp(D.MENU_DOT_GAP_DP))))
                doc.label(text = effect, sp = layout.sp(D.MENU_SP), color = doc.constantColor(Rpi.White))
            }
        }
    }
}
