@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.lights

import tech.shaffersoftworks.remotescreens.server.render.OverBarsLayer
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightsRoom
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightsUiState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.surfaceColor
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Rpi
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.VarValue

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcShape
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxHeight
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.requiredHeightIn
import androidx.compose.remote.creation.dsl.size
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.LightsMetrics as M
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.shared.Verb

private const val KEY_LIGHTS_ON_PREFIX = "lightsOn."
private const val ALPHA_SHIFT = 24
private const val RGB_MASK = 0xFFFFFF

/** The page's scale and the width of its device column, in dp. */
internal class LightsLayout(val scale: Float, val pageW: Float, val pageH: Float) {
    fun dp(value: Float): Float = value * scale
    fun sp(value: Float): Float = maxOf(value * scale, M.SMALL_LABEL_MIN_SP)

    /** The room list's width, and what RPI's padded device column has left of the page. */
    val roomsW: Float get() = dp(M.ROOMS_W_DP)
    val devicesW: Float get() = pageW - roomsW - 2 * dp(M.DEVICES_PAD_DP)

    /** A single line, matching [M.LINE_HEIGHT_RATIO], so a list viewport can leave that line above it. */
    fun line(sp: Float): Float = dp(sp * M.LINE_HEIGHT_RATIO)

    /** Accent, title, and the top inset. The list's first row starts here, so scroll 0 is unchanged. */
    fun roomsHeaderHeight(): Float =
        dp(M.COLUMN_TOP_DP + M.ACCENT_BAR_H_DP + M.TITLE_GAP_DP) + line(M.TITLE_SP)

    /**
     * Empty space above a centered room name. The title plate covers it: the name is drawn in the middle of a
     * 100dp row, and that gap is the same colour as the title, so a scrolled name otherwise sits against it.
     */
    fun roomNameTopInset(): Float {
        val content = dp(M.ROOM_SP + M.ROOM_SUB_GAP_DP + M.ROOM_SUB_SP)

        return ((dp(M.ROOM_H_DP) - content) / 2f).coerceAtLeast(0f)
    }

    /** [roomsHeaderHeight] plus the empty top of a room row, so a scrolled name cannot reach the title. */
    fun roomsPlateHeight(): Float = roomsHeaderHeight() + roomNameTopInset()

    /**
     * Strip above the nav. Remote Compose paints rows past the list clip; without this they land in the nav hit
     * band, so a drag on the last visible room changes page instead of scrolling.
     */
    fun roomsBottomInset(): Float = dp(M.ROOM_H_DP / 2f)

    /** List viewport: full page height minus the bottom bleed strip. */
    fun roomsListHeight(): Float = (pageH - roomsBottomInset()).coerceAtLeast(0f)

    /** The room name and the gap under it. The device list's first row starts here. */
    fun devicesHeaderHeight(): Float = line(M.ROOM_TITLE_SP) + dp(M.TITLE_GAP_DP)

    /** [devicesHeaderHeight] plus the padding above a device name, which the name plate covers. */
    fun devicesPlateHeight(): Float = devicesHeaderHeight() + dp(M.ROW_HEADER_TOP_DP)

    /** The device column inside its padding. The list fills this and the name is drawn over its top. */
    fun devicesBodyHeight(): Float = (pageH - dp(M.COLUMN_TOP_DP + M.DEVICES_PAD_DP)).coerceAtLeast(0f)
}

/**
 * RPI's lights page (`LightsScreen`): every Home Assistant area in a list on the left, and the lights, switches and
 * covers of the chosen one on the right. A light that can do more than switch opens RPI's light dialog over both.
 */
fun DocContext.lightsPanel(tile: Tile, box: TileBox) {
    val ui = data.lightsUi[tile.id] ?: LightsUiState()
    val rooms = data.lightsRooms
    val room = rooms.firstOrNull { it.areaId == ui.selectedAreaId }
    val layout = LightsLayout(scale = pageScale(box), pageW = box.w, pageH = box.h)

    rcScope.Row(Modifier.fillMaxSize().background(surfaceColor(Role.PAGE))) {
        val doc = this@lightsPanel
        doc.roomsColumn(tileId = tile.id, rooms = rooms, selected = room, layout = layout)
        doc.devicesColumn(tileId = tile.id, room = room, layout = layout)
    }
}

/** [lightsDialogLayer] as the page's layer over the bars. */
internal val LightsDialogLayer = OverBarsLayer { doc, tile, box, spec ->
    doc.lightsDialogLayer(tile = tile, box = box, screenW = spec.widthDp, screenH = spec.heightDp)
}

/**
 * RPI's light dialog over the whole screen, bars included, as Android draws a dialog window. The page draws it after
 * its nav bar, so nothing the page draws covers it; [screenW] and [screenH] are the screen in dp.
 */
fun DocContext.lightsDialogLayer(tile: Tile, box: TileBox, screenW: Float, screenH: Float) {
    val ui = data.lightsUi[tile.id] ?: return
    val room = data.lightsRooms.firstOrNull { it.areaId == ui.selectedAreaId }

    val detailEntityId = ui.detailEntityId?.takeIf { entityId ->
        room != null && entityId in room.entityIds && states[entityId]?.supportsLightDetail() == true
    }

    if (room != null && detailEntityId != null) {
        lightDetailDialog(
            tileId = tile.id,
            entityId = detailEntityId,
            roomName = room.name,
            ui = ui,
            layout = LightsLayout(scale = pageScale(box), pageW = screenW, pageH = screenH),
        )
    }
}

private fun pageScale(box: TileBox): Float =
    minOf(box.w / M.BASE_W, box.h / M.BASE_H).coerceIn(M.LAYOUT_SCALE_MIN, M.LAYOUT_SCALE_MAX)

/**
 * The grey list: RPI's teal bar, "LIGHTING CONTROL", and a row per area, or a spinner until there are any.
 * The title is drawn after the list. A scroll translates rows above the list, and that clip does not keep them
 * there, so an opaque title covers whatever slides under it.
 *
 * The bottom inset is a layout sibling under the list (as cameras pads its scroller), not a full-height overlay.
 * A `fillMaxHeight` plate pinned with `Bottom` sat above the scroller for hit-testing and blocked every drag.
 */
private fun DocContext.roomsColumn(
    tileId: String,
    rooms: List<LightsRoom>,
    selected: LightsRoom?,
    layout: LightsLayout,
) {
    val headerH = layout.roomsHeaderHeight()
    val bottomInset = layout.roomsBottomInset()
    val listH = layout.roomsListHeight()

    rcScope.Column(
        Modifier.width(units.px(layout.roomsW)).fillMaxHeight().background(surfaceColor(Role.STRIP)),
    ) {
        val doc = this@roomsColumn

        Box(Modifier.fillMaxWidth().height(doc.units.px(listH))) {
            if (rooms.isEmpty()) {
                doc.roomsSpinner(layout)
            } else {
                Column(doc.scrollingList("lights.$tileId.rooms", listH)) {
                    Spacer(Modifier.height(doc.units.px(headerH)))

                    rooms.forEachIndexed { index, room ->
                        if (index > 0) Spacer(Modifier.height(doc.units.px(layout.dp(M.ROOM_GAP_DP))))

                        doc.roomRow(tileId = tileId, room = room, isSelected = room == selected, layout = layout)
                    }

                    // So the last room can leave the clip edge instead of sitting on the bleed strip.
                    Spacer(Modifier.height(doc.units.px(bottomInset)))
                }
            }

            doc.roomsHeader(layout, layout.roomsPlateHeight())
        }

        Box(
            Modifier.fillMaxWidth().height(doc.units.px(bottomInset)).background(doc.surfaceColor(Role.STRIP)),
        )
    }
}

/** The accent and "LIGHTING CONTROL", opaque, so a scrolled row cannot show through them. */
private fun DocContext.roomsHeader(layout: LightsLayout, headerH: Float) {
    rcScope.Column(
        Modifier.fillMaxWidth().height(units.px(headerH)).background(surfaceColor(Role.STRIP)),
    ) {
        val doc = this@roomsHeader
        Spacer(Modifier.height(doc.units.px(layout.dp(M.COLUMN_TOP_DP))))

        Row {
            Spacer(Modifier.width(doc.units.px(layout.dp(M.ACCENT_BAR_START_DP))))

            Box(
                Modifier.size(
                    doc.units.px(layout.dp(M.ACCENT_BAR_W_DP - M.ACCENT_BAR_START_DP)),
                    doc.units.px(layout.dp(M.ACCENT_BAR_H_DP)),
                ).background(doc.surfaceColor(Role.ACCENT_DARK)),
            )
        }

        Spacer(Modifier.height(doc.units.px(layout.dp(M.TITLE_GAP_DP))))

        doc.label(
            text = doc.i18n.t("ui.lights_title"),
            sp = layout.sp(M.TITLE_SP),
            color = doc.role(Role.INK),
            modifier = Modifier.padding(
                start = doc.units.px(layout.dp(M.TITLE_START_DP)),
                top = 0f,
                end = 0f,
                bottom = 0f,
            )
                .height(doc.units.px(layout.line(M.TITLE_SP))),
        )
    }
}

/** RPI's `LightsRoomItemView`: the name, teal when chosen, over how many of the room's lights are on. */
private fun DocContext.roomRow(tileId: String, room: LightsRoom, isSelected: Boolean, layout: LightsLayout) {
    val countVar = Vars.tile(tileId, "$KEY_LIGHTS_ON_PREFIX${room.areaId}")
    bindLightsOnCount(countVar, room)

    rcScope.Column(
        withTapAction(
            Modifier.fillMaxWidth().height(units.px(layout.dp(M.ROOM_H_DP)))
                .padding(
                    start = units.px(layout.dp(M.ROOM_PAD_START_DP)),
                    top = 0f,
                    end = units.px(layout.dp(M.ROOM_PAD_END_DP)),
                    bottom = 0f,
                ),
            ActionRef(tile = tileId, verb = Verb.LIGHTS_ROOM, arg = room.areaId),
        ),
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@roomRow

        doc.label(
            text = room.name,
            sp = layout.sp(M.ROOM_SP),
            color = doc.role(if (isSelected) Role.ACCENT else Role.INK)
        )

        Spacer(Modifier.height(doc.units.px(layout.dp(M.ROOM_SUB_GAP_DP))))
        doc.label(text = doc.text(countVar), sp = layout.sp(M.ROOM_SUB_SP), color = doc.role(Role.INK_DIM))
    }
}

/**
 * The count RPI's `getNumberOfLightsOnByRoom` template gives (the area's `light.*` entities that are on), worded as
 * its `LightsScreen`. The room's lights are watched so the line follows them without a rebuild.
 */
private fun DocContext.bindLightsOnCount(countVar: String, room: LightsRoom) {
    val lightIds = room.entityIds.filter(Domain.LIGHT::owns)

    for (entityId in lightIds) bindValues(entityId) { emptyList() }

    bindValues(null) { current ->
        val count = lightIds.count { current[it]?.isOn == true }

        val words = when (count) {
            0 -> i18n.t("ui.lights_all_off")
            1 -> i18n.t("ui.lights_one_on")
            else -> i18n.t("ui.lights_many_on", "count" to count)
        }

        listOf(VarValue.string(countVar, words))
    }
}

/** RPI's half-black cover with Material's progress ring while the areas load. */
private fun DocContext.roomsSpinner(layout: LightsLayout) {
    val scrim = (M.SPINNER_SCRIM_ALPHA shl ALPHA_SHIFT) or (Rpi.Black and RGB_MASK)

    rcScope.Column(
        modifier = Modifier.fillMaxWidth().fillMaxHeight().background(constantColor(scrim)),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@roomsSpinner
        val sizePx = doc.units.px(layout.dp(M.SPINNER_DP))
        val stroke = doc.units.px(layout.dp(M.SPINNER_STROKE_DP))

        Canvas(Modifier.size(sizePx, sizePx)) {
            val inset = stroke / 2f

            paint {
                clearShader()
                color(doc.constantColor(Rpi.LightsSpinnerTrack))
                alpha(1f)
                strokeWidth(stroke)
                style(RcPaintStyle.Stroke)
            }

            drawCircle(centerX = sizePx / 2f, centerY = sizePx / 2f, radius = sizePx / 2f - inset)
            paint { color(doc.constantColor(Rpi.LightsSpinner)) }

            drawArc(
                left = inset,
                top = inset,
                right = sizePx - inset,
                bottom = sizePx - inset,
                startAngle = M.SPINNER_START_DEG,
                sweepAngle = M.SPINNER_SWEEP_DEG,
            )
        }
    }
}

/** The chosen room's name and its devices, each with a teal line under it; a prompt until a room is chosen. */
private fun DocContext.devicesColumn(tileId: String, room: LightsRoom?, layout: LightsLayout) {
    val pad = units.px(layout.dp(M.DEVICES_PAD_DP))

    rcScope.Column(
        Modifier.horizontalWeight(1f).fillMaxHeight()
            .padding(start = pad, top = units.px(layout.dp(M.COLUMN_TOP_DP)), end = pad, bottom = pad),
    ) {
        val doc = this@devicesColumn

        if (room == null) {
            doc.selectRoomPrompt(layout)

            return@Column
        }

        val headerH = layout.devicesHeaderHeight()
        val devices = room.entityIds.filter { it in doc.states }

        Box(Modifier.fillMaxWidth().height(doc.units.px(layout.devicesBodyHeight()))) {
            Column(doc.scrollingList("lights.$tileId.devices", layout.devicesBodyHeight())) {
                Spacer(Modifier.height(doc.units.px(headerH)))

                devices.forEachIndexed { index, entityId ->
                    if (index > 0) Spacer(Modifier.height(doc.units.px(layout.dp(M.DEVICE_GAP_DP))))

                    doc.deviceRow(tileId = tileId, entityId = entityId, layout = layout)

                    Box(
                        Modifier.fillMaxWidth()
                            .height(doc.units.px(maxOf(layout.dp(M.DIVIDER_DP), M.DIVIDER_DP)))
                            .background(doc.surfaceColor(Role.ACCENT_DARK)),
                    )
                }
            }

            Column(
                Modifier.fillMaxWidth()
                    .height(doc.units.px(layout.devicesPlateHeight()))
                    .background(doc.surfaceColor(Role.PAGE)),
            ) {
                doc.label(
                    text = room.name,
                    sp = layout.sp(M.ROOM_TITLE_SP),
                    color = doc.role(Role.INK),
                    modifier = Modifier.padding(
                        start = doc.units.px(layout.dp(M.ROOM_TITLE_START_DP)),
                        top = 0f,
                        end = 0f,
                        bottom = 0f,
                    )
                        .height(doc.units.px(layout.line(M.ROOM_TITLE_SP))),
                )
            }
        }
    }
}

/**
 * The list's viewport. Weight on a scroller is ignored, so the height is exact, capped, and clipped, as the light
 * dialog and the music lists are.
 */
private fun DocContext.scrollingList(name: String, heightDp: Float): Modifier {
    val viewport = units.px(heightDp)

    return Modifier.fillMaxWidth()
        .height(viewport)
        .requiredHeightIn(max = viewport)
        .clip(RcShape.Rectangle)
        .keptVerticalScroll(name)
}

private fun DocContext.selectRoomPrompt(layout: LightsLayout) {
    rcScope.Column(
        modifier = Modifier.fillMaxSize(),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@selectRoomPrompt
        doc.icon(name = "gesture-tap", sizeDp = layout.dp(M.PROMPT_ICON_DP), color = doc.role(Role.INK_DIM))
        Spacer(Modifier.height(doc.units.px(layout.dp(M.PROMPT_GAP_DP))))

        doc.label(
            text = doc.i18n.t("ui.lights_select_room"),
            sp = layout.sp(M.PROMPT_SP),
            color = doc.role(Role.INK_DIM),
            align = RcTextAlign.Center,
        )
    }
}
