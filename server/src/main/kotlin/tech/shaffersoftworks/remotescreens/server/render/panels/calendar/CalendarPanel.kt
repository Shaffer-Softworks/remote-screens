@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.calendar

import tech.shaffersoftworks.remotescreens.server.data.renderdata.AGENDA_FIELD_SEPARATOR
import tech.shaffersoftworks.remotescreens.server.feature.calendar.AgendaCopy
import tech.shaffersoftworks.remotescreens.server.data.renderdata.AgendaEvent
import tech.shaffersoftworks.remotescreens.server.data.renderdata.AgendaSnapshot
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.surfaceColor
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxHeight
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.spinner
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Tile
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import tech.shaffersoftworks.remotescreens.shared.Verb

private const val AGENDA_REFRESH_SECONDS = 60

private object AgendaLayout {
    const val PAD_H = 24f
    const val PAD_V = 16f
    const val TITLE_GAP = 12f
    const val AFTER_RULE = 16f
    const val RULE = 2f
    const val LIST_GAP = 8f
    const val LIST_BOTTOM = 88f
    const val HEADER_TOP = 8f
    const val HEADER_BOTTOM = 4f
    const val ROW_H = 72f
    const val ROW_PAD_H = 16f
    const val ROW_PAD_V = 10f
    const val TIME_W = 110f
    const val META_GAP = 2f
    const val TITLE_SP = 28f
    const val SECTION_SP = 20f
    const val ROW_TITLE_SP = 22f
    const val TIME_SP = 18f
    const val META_SP = 16f
    const val SPINNER = 40f
    const val SPINNER_GAP = 16f
    const val FAB = 56f
    const val FAB_RADIUS = 28f
    const val FAB_INSET = 24f
    const val FAB_ICON = 24f
}

/** RPI calendar agenda colours. Fixed, so a light document theme still draws this page. */
private object AgendaColor {
    const val BACKGROUND = 0xFF333333.toInt()
    const val SECTION = 0xFF1DA48C.toInt()
    const val ROW = 0xFF3B3B3B.toInt()
    const val SECONDARY = 0xFFCACACA.toInt()
    const val DIVIDER = 0xFF4A4A4A.toInt()
    const val TEAL = 0xFF03DAC5.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
}

private val AGENDA_DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val AGENDA_TIME = DateTimeFormatter.ofPattern("h:mma", Locale.US)

/** The RPI calendar page: upcoming events, a teal add button, and hold-to-delete on a row. */
fun DocContext.calendarPanel(tile: Tile, box: TileBox) {
    val snapshot = data.agenda ?: AgendaSnapshot(isLoading = true)
    val zone = agendaZone()
    val calendarIds = (snapshot.calendars.map { it.entityId } + snapshot.events.map { it.entityId }).distinct()

    for (entityId in calendarIds) {
        rebuildWhenChanged(entityId) { entity ->
            listOf(
                entity?.calendar?.message,
                entity?.calendar?.startTime,
                entity?.features()?.toString(),
            ).joinToString("|")
        }
    }

    rebuildEvery(AGENDA_REFRESH_SECONDS)
    val background = if (tileAccentArgb == null) constantColor(AgendaColor.BACKGROUND) else surfaceColor(Role.PAGE)
    val showAdd = capabilities.calendarDialogs && snapshot.calendars.any { it.canCreate }

    rcScope.Box(Modifier.size(units.px(box.w), units.px(box.h)).background(background)) {
        this@calendarPanel.agendaColumn(tileId = tile.id, snapshot = snapshot, zone = zone)

        if (showAdd) this@calendarPanel.agendaAddButton(tile.id)
    }
}

private fun DocContext.agendaColumn(tileId: String, snapshot: AgendaSnapshot, zone: ZoneId) {
    val teal = constantColor(AgendaColor.TEAL)
    val mark = agendaMark()
    val white = constantColor(AgendaColor.WHITE)

    rcScope.Column(
        Modifier.fillMaxSize().padding(
            start = units.px(AgendaLayout.PAD_H),
            top = units.px(AgendaLayout.PAD_V),
            end = units.px(AgendaLayout.PAD_H),
            bottom = units.px(AgendaLayout.PAD_V),
        ),
    ) {
        val doc = this@agendaColumn
        doc.label(text = AgendaCopy.TITLE, sp = AgendaLayout.TITLE_SP, color = white, weight = Weight.LIGHT)
        Spacer(Modifier.height(doc.units.px(AgendaLayout.TITLE_GAP)))
        Box(Modifier.fillMaxWidth().height(doc.units.px(AgendaLayout.RULE)).background(mark))
        val notice = doc.data.agendaNotices[tileId]

        if (!notice.isNullOrBlank()) {
            Spacer(Modifier.height(doc.units.px(AgendaLayout.TITLE_GAP)))
            doc.label(text = notice, sp = AgendaLayout.META_SP, color = teal)
        }

        Spacer(Modifier.height(doc.units.px(AgendaLayout.AFTER_RULE)))
        doc.agendaBody(tileId = tileId, snapshot = snapshot, zone = zone)
    }
}

private fun DocContext.agendaBody(tileId: String, snapshot: AgendaSnapshot, zone: ZoneId) {
    val message = snapshot.errorMessage

    when {
        snapshot.isLoading && snapshot.events.isEmpty() -> agendaStatus(AgendaCopy.LOADING, showSpinner = true)
        message != null && snapshot.events.isEmpty() -> agendaStatus(
            message.ifBlank { AgendaCopy.ERROR },
            showSpinner = false,
        )
        snapshot.events.isEmpty() -> agendaStatus(AgendaCopy.EMPTY, showSpinner = false)
        else -> agendaList(tileId = tileId, events = snapshot.events, zone = zone)
    }
}

private fun DocContext.agendaStatus(message: String, showSpinner: Boolean) {
    val color = constantColor(if (showSpinner) AgendaColor.SECONDARY else AgendaColor.WHITE)

    rcScope.Box(
        modifier = Modifier.fillMaxWidth().verticalWeight(1f),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        Column {
            val doc = this@agendaStatus

            if (showSpinner) {
                doc.spinner(AgendaLayout.SPINNER, agendaMark())
                Spacer(Modifier.height(doc.units.px(AgendaLayout.SPINNER_GAP)))
            }

            doc.label(text = message, sp = AgendaLayout.ROW_TITLE_SP, color = color)
        }
    }
}

private fun DocContext.agendaList(tileId: String, events: List<AgendaEvent>, zone: ZoneId) {
    val grouped = linkedMapOf<String, List<AgendaEvent>>()

    for (event in events) {
        val label = agendaDay(event, zone)
        grouped[label] = grouped[label].orEmpty() + event
    }

    rcScope.Column(Modifier.fillMaxWidth().verticalWeight(1f).keptVerticalScroll("calendar.$tileId")) {
        val doc = this@agendaList
        var shown = 0

        for ((label, dayEvents) in grouped) {
            if (shown > 0) Spacer(Modifier.height(doc.units.px(AgendaLayout.LIST_GAP)))

            shown += 1
            doc.agendaDayHeader(label)

            for (event in dayEvents) {
                Spacer(Modifier.height(doc.units.px(AgendaLayout.LIST_GAP)))
                doc.agendaRow(tileId = tileId, event = event, zone = zone)
            }
        }

        Spacer(Modifier.height(doc.units.px(AgendaLayout.LIST_BOTTOM)))
    }
}

private fun DocContext.agendaDayHeader(label: String) {
    label(
        text = label,
        sp = AgendaLayout.SECTION_SP,
        color = constantColor(AgendaColor.SECTION),
        weight = Weight.SEMI_BOLD,
        modifier = Modifier.padding(
            start = 0f,
            top = units.px(AgendaLayout.HEADER_TOP),
            end = 0f,
            bottom = units.px(AgendaLayout.HEADER_BOTTOM),
        ),
    )
}

private fun DocContext.agendaRow(tileId: String, event: AgendaEvent, zone: ZoneId) {
    val hold = event.uid?.takeIf { capabilities.calendarDialogs && event.canDelete }?.let { uid ->
        ActionRef(
            tile = tileId,
            verb = Verb.CALENDAR_DELETE,
            arg = listOf(event.entityId, uid, event.recurrenceId.orEmpty()).joinToString(AGENDA_FIELD_SEPARATOR),
        )
    }

    val row = Modifier.fillMaxWidth()
        .height(units.px(AgendaLayout.ROW_H))
        .background(constantColor(AgendaColor.ROW))
        .padding(
            start = units.px(AgendaLayout.ROW_PAD_H),
            top = units.px(AgendaLayout.ROW_PAD_V),
            end = units.px(AgendaLayout.ROW_PAD_H),
            bottom = units.px(AgendaLayout.ROW_PAD_V),
        )

    rcScope.Row(withTapAction(modifier = row, ref = null, hold = hold), vertical = RcVerticalPositioning.Center) {
        val doc = this@agendaRow

        doc.label(
            text = agendaTime(event, zone),
            sp = AgendaLayout.TIME_SP,
            color = doc.constantColor(AgendaColor.WHITE),
            weight = Weight.LIGHT,
            modifier = Modifier.width(doc.units.px(AgendaLayout.TIME_W)),
        )

        Box(
            Modifier
                .fillMaxHeight()
                .width(doc.units.px(AgendaLayout.RULE))
                .background(doc.constantColor(AgendaColor.DIVIDER)),
        )

        Spacer(Modifier.width(doc.units.px(AgendaLayout.ROW_PAD_H)))

        Column(Modifier.horizontalWeight(1f)) {
            doc.label(
                text = event.summary,
                sp = AgendaLayout.ROW_TITLE_SP,
                color = doc.constantColor(AgendaColor.WHITE),
            )

            Spacer(Modifier.height(doc.units.px(AgendaLayout.META_GAP)))

            doc.label(
                text = agendaMeta(event),
                sp = AgendaLayout.META_SP,
                color = doc.constantColor(AgendaColor.SECONDARY),
            )
        }
    }
}

private fun DocContext.agendaAddButton(tileId: String) {
    val inset = units.px(AgendaLayout.FAB_INSET)

    rcScope.Box(
        modifier = Modifier.fillMaxSize().padding(start = inset, top = inset, end = inset, bottom = inset),
        horizontal = RcHorizontalPositioning.End,
        vertical = RcVerticalPositioning.Bottom,
    ) {
        val doc = this@agendaAddButton

        Box(
            modifier = doc.withTapAction(
                Modifier.size(doc.units.px(AgendaLayout.FAB))
                    .clip(doc.rounded(AgendaLayout.FAB_RADIUS))
                    .background(agendaMark()),
                ActionRef(tileId, Verb.CALENDAR_CREATE),
            ),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            doc.icon(name = "plus", sizeDp = AgendaLayout.FAB_ICON, color = doc.constantColor(AgendaColor.BACKGROUND))
        }
    }
}

private fun DocContext.agendaMark(): RcColor =
    if (tileAccentArgb == null) constantColor(AgendaColor.TEAL) else surfaceColor(Role.ACCENT)

private fun DocContext.agendaZone(): ZoneId =
    runCatching { ZoneId.of(homeAssistantConfig.timeZone) }.getOrDefault(ZoneId.of("UTC"))

private fun agendaDay(event: AgendaEvent, zone: ZoneId): String {
    val start = event.start ?: return ""

    return start.atZone(zone).format(AGENDA_DAY)
}

private fun agendaTime(event: AgendaEvent, zone: ZoneId): String {
    val start = event.start

    return when {
        event.isAllDay -> AgendaCopy.ALL_DAY
        start == null -> ""
        else -> start.atZone(zone).format(AGENDA_TIME)
    }
}

private fun DocContext.agendaMeta(event: AgendaEvent): String {
    val hold = if (capabilities.calendarDialogs && event.canDelete) AgendaCopy.HOLD_SUFFIX else ""

    return listOfNotNull(
        event.calendarName.takeIf { it.isNotBlank() },
        event.location,
    ).joinToString(AgendaCopy.META_SEPARATOR) + hold
}
