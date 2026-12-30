@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.vacuum

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumRoom
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumRooms
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumUiState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Rpi
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb
import tech.shaffersoftworks.remotescreens.server.render.panels.vacuum.VacuumDialogMetrics as D

/**
 * Select-rooms dialog over a scrim: checklist of [vacuumRooms], Cancel, and Clean N rooms.
 * [screenW] sizes the card; the scrim fills the document so it covers the bars like the lights dialog.
 */
fun DocContext.vacuumRoomsDialog(
    tileId: String,
    vacuumName: String,
    vacuumRooms: VacuumRooms,
    ui: VacuumUiState,
    screenW: Float,
) {
    val dismiss = ActionRef(tileId, Verb.VACUUM_ROOMS_DISMISS)
    val rooms = vacuumRooms.rooms
    val selected = ui.selectedRooms
    val selectedCount = vacuumRooms.selectedIds(selected).size
    val cardW = minOf(D.CARD_W_DP, screenW - 2 * D.DIALOG_PAD_H_DP)
    val listH = minOf(D.LIST_MAX_H_DP, rooms.size * (D.ROW_H_DP + D.ROW_GAP_DP))

    val cardH = D.CARD_PAD_DP * 2 + D.CLOSE_DP + D.TITLE_SUB_GAP_DP + D.SUB_SP +
        D.HEADER_EXTRA_DP + listH + D.FOOTER_GAP_DP + D.KEY_H_DP + D.CAPTION_GAP_DP + D.CAPTION_SP

    rcScope.Box(
        modifier = withTapAction(Modifier.fillMaxSize().background(role(Role.SCRIM)), dismiss),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@vacuumRoomsDialog
        val pad = doc.units.px(D.CARD_PAD_DP)

        Column(
            doc.withTapAction(
                Modifier.size(doc.units.px(cardW), doc.units.px(cardH))
                    .clip(doc.rounded(D.CARD_CORNER_DP))
                    .background(doc.constantColor(Rpi.LightDetailCard)),
                ActionRef("_", "noop"),
            ).padding(pad),
        ) {
            doc.roomsDialogHeader(vacuumName = vacuumName, dismiss = dismiss)
            doc.spacer(D.TITLE_SUB_GAP_DP)

            Column(
                Modifier.fillMaxWidth()
                    .height(doc.units.px(listH))
                    .keptVerticalScroll("vacuum.$tileId.rooms"),
            ) {
                rooms.forEachIndexed { index, room ->
                    if (index > 0) Spacer(Modifier.height(doc.units.px(D.ROW_GAP_DP)))

                    doc.roomRow(
                        tileId = tileId,
                        room = room,
                        selected = room.id in selected,
                    )
                }
            }

            Spacer(Modifier.height(doc.units.px(D.FOOTER_GAP_DP)))
            doc.roomsDialogFooter(tileId = tileId, selectedCount = selectedCount)
        }
    }
}

private fun DocContext.roomsDialogHeader(vacuumName: String, dismiss: ActionRef) {
    rcScope.Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
        val doc = this@roomsDialogHeader

        Column(Modifier.horizontalWeight(1f)) {
            doc.label(
                text = doc.i18n.t("ui.rooms_select_title"),
                sp = D.TITLE_SP,
                color = doc.role(Role.INK),
                weight = Weight.SEMI_BOLD,
            )

            doc.label(
                text = doc.i18n.t("ui.rooms_select_subtitle", "name" to vacuumName),
                sp = D.SUB_SP,
                color = doc.role(Role.INK_DIM),
            )
        }

        doc.key(
            ref = dismiss,
            icon = "close",
            heightDp = D.CLOSE_DP,
            widthDp = D.CLOSE_DP,
            round = true,
        )
    }
}

internal fun DocContext.roomRow(tileId: String, room: VacuumRoom, selected: Boolean) {
    rcScope.Row(
        withTapAction(
            Modifier.fillMaxWidth().height(units.px(D.ROW_H_DP)),
            ActionRef(tile = tileId, verb = Verb.VACUUM_ROOMS_TOGGLE, arg = room.id),
        ),
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@roomRow

        Box(
            modifier = Modifier.size(doc.units.px(D.CHECK_DP), doc.units.px(D.CHECK_DP))
                .clip(doc.rounded(D.CHECK_DP / 2f))
                .background(doc.role(if (selected) Role.ACCENT else Role.KEY)),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            if (selected) {
                doc.icon(name = "check", sizeDp = D.CHECK_DP * D.CHECK_ICON_RATIO, color = doc.role(Role.INK_DARK))
            }
        }

        Spacer(Modifier.width(doc.units.px(D.ROW_ICON_GAP_DP)))
        doc.label(text = room.name, sp = Type.BODY, color = doc.role(Role.INK))
    }
}

private fun DocContext.roomsDialogFooter(tileId: String, selectedCount: Int) {
    rcScope.Row(Modifier.fillMaxWidth()) {
        val doc = this@roomsDialogFooter

        doc.key(
            ref = ActionRef(tileId, Verb.VACUUM_ROOMS_DISMISS),
            text = doc.i18n.t("ui.cancel"),
            heightDp = D.KEY_H_DP,
            modifier = Modifier.horizontalWeight(1f),
        )

        Spacer(Modifier.width(doc.units.px(D.KEY_GAP_DP)))

        doc.cleanRoomsKey(
            tileId = tileId,
            selectedCount = selectedCount,
            modifier = Modifier.horizontalWeight(1f),
        )
    }

    spacer(D.CAPTION_GAP_DP)

    label(
        text = i18n.t("ui.rooms_clears_after_start"),
        sp = D.CAPTION_SP,
        color = role(Role.INK_FAINT),
    )
}

/** Clean N rooms, dim until a room is chosen. */
internal fun DocContext.cleanRoomsKey(tileId: String, selectedCount: Int, modifier: Modifier) {
    val canClean = selectedCount > 0

    key(
        ref = ActionRef(tileId, Verb.VACUUM_ROOMS_CLEAN),
        text = if (selectedCount == 1) {
            i18n.t("ui.rooms_clean_one")
        } else {
            i18n.t("ui.rooms_clean_many", "count" to selectedCount)
        },
        heightDp = D.KEY_H_DP,
        bg = role(if (canClean) Role.ACCENT else Role.KEY),
        ink = role(if (canClean) Role.INK_DARK else Role.INK_DIM),
        modifier = modifier,
    )
}
