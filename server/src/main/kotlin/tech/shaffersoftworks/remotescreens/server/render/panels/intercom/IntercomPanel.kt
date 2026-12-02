package tech.shaffersoftworks.remotescreens.server.render.panels.intercom

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.border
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
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.width
import androidx.compose.remote.creation.dsl.RcShape
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.surfaceColor
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.IntercomStation
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomMetrics as M
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * RPI's `IntercomScreen`: a left column with the status and the Mute / Hang Up keys, and one card per station.
 * A page too narrow for that column stacks it as a header so the keys and the cards stay on screen.
 * An older tablet still gets the page, with a status line asking for an app update and no call actions.
 */
fun DocContext.intercomPanel(tile: Tile, box: TileBox) {
    val view = intercom ?: IntercomView.from(report = null, supportsCalls = false, i18n = i18n)
    val statusLines = if (view.supportsCalls) 1 else M.UPDATE_STATUS_LINES
    val layout = IntercomLayout.of(pageW = box.w, pageH = box.h, statusLines = statusLines)

    if (layout.isStacked) {
        stackedPage(tileId = tile.id, view = view, layout = layout)
    } else {
        widePage(tileId = tile.id, view = view, layout = layout)
    }
}

private fun DocContext.widePage(tileId: String, view: IntercomView, layout: IntercomLayout) {
    rcScope.Row(Modifier.fillMaxSize().background(intercomSurface(paint = IntercomPaint.PAGE, role = Role.PAGE))) {
        val doc = this@widePage
        doc.sideColumn(tileId = tileId, view = view, layout = layout)
        doc.stationList(tileId = tileId, view = view, layout = layout)
    }
}

private fun DocContext.stackedPage(tileId: String, view: IntercomView, layout: IntercomLayout) {
    // The list is the full page. The header is drawn after it, so a scroll cannot cover the keys.
    rcScope.Box(Modifier.fillMaxSize().background(intercomSurface(paint = IntercomPaint.PAGE, role = Role.PAGE))) {
        val doc = this@stackedPage
        doc.stationList(tileId = tileId, view = view, layout = layout)
        doc.stackedHeader(tileId = tileId, view = view, layout = layout)
    }
}

/**
 * The side column drawn across the top: accent, title, status, then Mute and Hang Up.
 * A plain height stretches to the page, which centres the keys and hides the stations. The cap is what keeps this band.
 */
private fun DocContext.stackedHeader(tileId: String, view: IntercomView, layout: IntercomLayout) {
    val top = units.px(layout.dp(M.STACK_TOP_DP))
    val bottom = units.px(layout.dp(M.STACK_BOTTOM_DP))
    val band = units.px(layout.headerH)

    rcScope.Column(
        Modifier.fillMaxWidth().height(band).requiredHeightIn(max = band)
            .background(intercomSurface(paint = IntercomPaint.COLUMN, role = Role.STRIP))
            .padding(start = 0f, top = top, end = 0f, bottom = bottom),
    ) {
        val doc = this@stackedHeader
        doc.accentBar(layout)
        Spacer(Modifier.height(doc.units.px(layout.dp(M.TITLE_GAP_DP))))

        doc.label(
            text = doc.i18n.t("ui.intercom_title"),
            sp = layout.sp(M.TITLE_SP),
            color = doc.constantColor(IntercomPaint.INK),
            modifier = Modifier.padding(
                start = doc.units.px(layout.dp(M.TITLE_START_DP)),
                top = 0f,
                end = 0f,
                bottom = 0f,
            ),
        )

        doc.statusAndKeys(tileId = tileId, view = view, layout = layout, center = false)
    }
}

/** The grey column: the accent, "INTERCOM", then the status and the two keys centred under it. */
private fun DocContext.sideColumn(tileId: String, view: IntercomView, layout: IntercomLayout) {
    rcScope.Column(
        Modifier.width(units.px(layout.columnW)).fillMaxHeight().background(
            intercomSurface(paint = IntercomPaint.COLUMN, role = Role.STRIP),
        ).padding(start = 0f, top = units.px(layout.dp(M.COLUMN_TOP_DP)), end = 0f, bottom = 0f),
    ) {
        val doc = this@sideColumn
        doc.accentBar(layout)
        Spacer(Modifier.height(doc.units.px(layout.dp(M.TITLE_GAP_DP))))

        doc.label(
            text = doc.i18n.t("ui.intercom_title"),
            sp = layout.sp(M.TITLE_SP),
            color = doc.constantColor(IntercomPaint.INK),
            modifier = Modifier.padding(
                start = doc.units.px(layout.dp(M.TITLE_START_DP)),
                top = 0f,
                end = 0f,
                bottom = 0f,
            ),
        )

        doc.statusAndKeys(tileId = tileId, view = view, layout = layout, center = true)
    }
}

private fun DocContext.statusAndKeys(
    tileId: String,
    view: IntercomView,
    layout: IntercomLayout,
    center: Boolean,
) {
    val modifier = if (center) Modifier.verticalWeight(1f).fillMaxWidth() else Modifier.fillMaxWidth()
    val vertical = if (center) RcColumnVerticalPositioning.Center else RcColumnVerticalPositioning.Top

    rcScope.Column(
        modifier = modifier,
        horizontal = RcHorizontalPositioning.Center,
        vertical = vertical,
    ) {
        val doc = this@statusAndKeys
        doc.statusLine(view, layout)
        Spacer(Modifier.height(doc.units.px(layout.dp(M.BUTTON_TOP_DP))))

        rcScope.Row(vertical = RcVerticalPositioning.Center) {
            doc.muteKey(tileId = tileId, view = view, layout = layout)
            Spacer(Modifier.width(doc.units.px(layout.dp(M.BUTTON_GAP_DP))))
            doc.hangupKey(tileId = tileId, view = view, layout = layout)
        }
    }
}

private fun DocContext.accentBar(layout: IntercomLayout) {
    rcScope.Row {
        val doc = this@accentBar
        Spacer(Modifier.width(doc.units.px(layout.dp(M.ACCENT_START_DP))))

        Box(
            Modifier.size(
                doc.units.px(layout.dp(M.ACCENT_W_DP)),
                doc.units.px(layout.dp(M.ACCENT_H_DP)),
            ).background(doc.intercomSurface(paint = IntercomPaint.ACCENT, role = Role.ACCENT_DARK)),
        )
    }
}

private fun DocContext.statusLine(view: IntercomView, layout: IntercomLayout) {
    val side = units.px(layout.dp(M.TITLE_START_DP))
    val modifier = Modifier.fillMaxWidth().padding(start = side, top = 0f, end = side, bottom = 0f)

    if (view.supportsCalls) {
        label(
            text = text(IntercomVars.STATUS),
            sp = layout.sp(M.STATUS_SP),
            color = constantColor(IntercomPaint.INK),
            align = RcTextAlign.Center,
            modifier = modifier,
        )
    } else {
        label(
            text = view.status,
            sp = layout.sp(M.STATUS_SP),
            color = constantColor(IntercomPaint.INK),
            lines = 3,
            align = RcTextAlign.Center,
            modifier = modifier,
        )
    }
}

private fun DocContext.stationList(tileId: String, view: IntercomView, layout: IntercomLayout) {
    val start = units.px(layout.dp(M.LIST_START_DP))
    val top = units.px(layout.dp(M.LIST_TOP_DP))
    val end = units.px(layout.dp(M.LIST_END_DP))
    val bottom = units.px(layout.dp(M.LIST_BOTTOM_DP))

    val scroll = if (layout.isStacked) {
        val viewport = units.px(layout.pageH)

        Modifier.fillMaxWidth().height(viewport).requiredHeightIn(max = viewport)
            .padding(start = start, top = 0f, end = end, bottom = bottom)
            .clip(RcShape.Rectangle)
            .keptVerticalScroll("intercom.$tileId")
    } else {
        Modifier.horizontalWeight(1f).fillMaxHeight().keptVerticalScroll("intercom.$tileId")
            .padding(start = start, top = top, end = end, bottom = bottom)
    }

    rcScope.Column(scroll) {
        val doc = this@stationList

        if (layout.isStacked) {
            Spacer(Modifier.height(doc.units.px(layout.headerH) + top))
        }

        view.stations.forEachIndexed { index, station ->
            if (index > 0) Spacer(Modifier.height(doc.units.px(layout.dp(M.ROW_GAP_DP))))

            doc.stationCard(tileId = tileId, view = view, station = station, index = index, layout = layout)
        }
    }
}

private fun DocContext.stationCard(
    tileId: String,
    view: IntercomView,
    station: IntercomStation,
    index: Int,
    layout: IntercomLayout,
) {
    val corner = layout.dp(M.ROW_CORNER_DP)
    val pad = units.px(layout.dp(M.ROW_PAD_DP))

    rcScope.Box(Modifier.fillMaxWidth().height(units.px(layout.dp(M.ROW_H_DP))).padding(pad)) {
        val doc = this@stationCard

        Column(
            Modifier.fillMaxSize().clip(doc.rounded(corner)).background(doc.constantColor(IntercomPaint.CARD)).border(
                width = doc.units.px(layout.dp(M.ROW_BORDER_DP)),
                roundedCorner = doc.units.px(corner),
                color = doc.constantColor(IntercomPaint.BLACK),
                shape = RcBorderShape.RoundedRectangle,
            ),
        ) {
            doc.stationBody(tileId = tileId, view = view, station = station, index = index, layout = layout)

            Box(
                Modifier.fillMaxWidth().height(doc.units.px(layout.dp(M.ROW_BAR_DP)))
                    .background(doc.intercomSurface(paint = IntercomPaint.ACCENT, role = Role.ACCENT_DARK)),
            )
        }
    }
}

private fun DocContext.stationBody(
    tileId: String,
    view: IntercomView,
    station: IntercomStation,
    index: Int,
    layout: IntercomLayout,
) {
    val inset = units.px(layout.dp(M.ROW_INSET_DP))
    val canCall = view.supportsCalls && !view.isBusy && !station.inCall

    rcScope.Row(
        Modifier.verticalWeight(1f).fillMaxWidth().padding(inset),
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@stationBody

        doc.icon(
            name = "account-tie-voice-outline",
            sizeDp = layout.dp(M.ROW_ICON_DP),
            color = doc.constantColor(IntercomPaint.INK)
        )

        Spacer(Modifier.width(doc.units.px(layout.dp(M.ROW_INSET_DP))))

        Column(Modifier.horizontalWeight(1f)) {
            doc.label(
                text = station.displayName,
                sp = layout.sp(M.NAME_SP),
                color = doc.constantColor(IntercomPaint.INK),
            )

            doc.label(
                text = doc.text(IntercomVars.rowStatus(index)),
                sp = layout.sp(M.ROW_STATUS_SP),
                color = doc.constantColor(IntercomPaint.INK),
            )
        }

        doc.controlKey(
            caption = doc.i18n.t("ui.intercom_call"),
            layout = layout,
            heightDp = M.CALL_H_DP,
            action = if (canCall) ActionRef(tile = tileId, verb = Verb.INTERCOM_CALL, arg = station.clientId) else null,
        ) {
            doc.icon(
                name = "phone-outline",
                sizeDp = layout.dp(M.BUTTON_ICON_DP),
                color = doc.constantColor(IntercomPaint.INK),
            )
        }
    }
}

private fun DocContext.muteKey(tileId: String, view: IntercomView, layout: IntercomLayout) {
    val action = if (view.supportsCalls) ActionRef(tileId, Verb.INTERCOM_MUTE) else null

    controlKey(caption = i18n.t("ui.intercom_mute"), layout = layout, heightDp = M.BUTTON_H_DP, action = action) {
        muteGlyph(view, layout)
    }
}

/**
 * The tap stays on the key while the page is idle. A call only updates variables, so a tap baked in
 * once the tablet is busy never reaches it. The player ignores Hang Up when there is no peer.
 */
private fun DocContext.hangupKey(tileId: String, view: IntercomView, layout: IntercomLayout) {
    val action = if (view.supportsCalls) ActionRef(tileId, Verb.INTERCOM_HANGUP) else null

    controlKey(caption = i18n.t("ui.intercom_hangup"), layout = layout, heightDp = M.BUTTON_H_DP, action = action) {
        hangupGlyph(view, layout)
    }
}

private fun DocContext.muteGlyph(view: IntercomView, layout: IntercomLayout) {
    val size = layout.dp(M.BUTTON_ICON_DP)

    if (!view.supportsCalls) {
        icon(name = "microphone-outline", sizeDp = size, color = constantColor(IntercomPaint.MIC_LIVE))

        return
    }

    val edge = units.px(size)

    rcScope.Box(Modifier.size(edge, edge)) {
        icon(
            name = "microphone-outline",
            sizeDp = size,
            color = constantColor(IntercomPaint.MIC_LIVE),
            visible = int(IntercomVars.MIC_ON, if (view.isMuted) Vars.GONE else Vars.VISIBLE),
        )

        icon(
            name = "microphone-off",
            sizeDp = size,
            color = constantColor(IntercomPaint.MIC_MUTED),
            visible = int(IntercomVars.MIC_OFF, if (view.isMuted) Vars.VISIBLE else Vars.GONE),
        )
    }
}

private fun DocContext.hangupGlyph(view: IntercomView, layout: IntercomLayout) {
    val size = layout.dp(M.BUTTON_ICON_DP)

    if (!view.supportsCalls) {
        icon(name = "phone-outline", sizeDp = size, color = constantColor(IntercomPaint.INK))

        return
    }

    val live = view.connectedId != null
    val edge = units.px(size)

    rcScope.Box(Modifier.size(edge, edge)) {
        icon(
            name = "phone-hangup",
            sizeDp = size,
            color = constantColor(IntercomPaint.INK),
            visible = int(IntercomVars.HANGUP_LIVE, if (live) Vars.VISIBLE else Vars.GONE),
        )

        icon(
            name = "phone-outline",
            sizeDp = size,
            color = constantColor(IntercomPaint.INK),
            visible = int(IntercomVars.HANGUP_IDLE, if (live) Vars.GONE else Vars.VISIBLE),
        )
    }
}

private fun DocContext.controlKey(
    caption: String,
    layout: IntercomLayout,
    heightDp: Float,
    action: ActionRef?,
    glyph: () -> Unit,
) {
    val corner = layout.dp(M.BUTTON_CORNER_DP)

    val box = withTapAction(
        Modifier.width(units.px(layout.keyW)).height(units.px(layout.dp(heightDp)))
            .clip(rounded(corner))
            .background(constantColor(IntercomPaint.BUTTON))
            .border(
                width = units.px(layout.dp(M.BUTTON_BORDER_DP)),
                roundedCorner = units.px(corner),
                color = constantColor(IntercomPaint.BLACK),
                shape = RcBorderShape.RoundedRectangle,
            ),
        action,
    )

    rcScope.Row(
        modifier = box,
        horizontal = RcRowHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        glyph()
        Spacer(Modifier.width(units.px(layout.dp(M.ICON_TEXT_GAP_DP))))
        label(text = caption, sp = layout.sp(M.BUTTON_SP), color = constantColor(IntercomPaint.INK))
    }
}

private fun DocContext.intercomSurface(paint: Int, role: Role): RcColor =
    if (tileAccentArgb == null) constantColor(paint) else surfaceColor(role)
