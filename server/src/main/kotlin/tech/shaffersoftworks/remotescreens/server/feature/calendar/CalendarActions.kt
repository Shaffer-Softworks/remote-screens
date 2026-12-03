package tech.shaffersoftworks.remotescreens.server.feature.calendar

import tech.shaffersoftworks.remotescreens.server.data.renderdata.AGENDA_FIELD_SEPARATOR
import tech.shaffersoftworks.remotescreens.server.data.renderdata.AgendaSnapshot
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.shared.CalendarDialogMode
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * Taps on a full calendar page: the add key opens the create dialog, holding an event opens the delete dialog. Both
 * read the agenda the page was last drawn from ([CalendarAgendaStore.latest]). The dialogs' answers come back as
 * player messages, which `PlayerSession` hands to [CalendarData.mutations].
 */
class CalendarActions(
    private val calendar: CalendarData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(Verb.CALENDAR_CREATE, Verb.CALENDAR_DELETE)

    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val snapshot = calendar.agenda.latest
        val tileId = tap.target.tileId

        return when (verb) {
            Verb.CALENDAR_CREATE -> TapOutcome.OpenCalendar(
                tileId = tileId,
                mode = CalendarDialogMode.CREATE,
                calendars = snapshot.calendars.filter { it.canCreate },
            )
            Verb.CALENDAR_DELETE -> deleteDialog(arg = tap.ref.arg, tileId = tileId, snapshot = snapshot)
            else -> TapOutcome.Ignored
        }
    }

    /** The delete dialog for the event [arg] names (`entity␟uid␟recurrence`), or a notice when it cannot go. */
    private fun deleteDialog(
        arg: String,
        tileId: String,
        snapshot: AgendaSnapshot,
    ): TapOutcome {
        val parts = arg.split(AGENDA_FIELD_SEPARATOR)
        val entityId = parts.getOrNull(0).orEmpty()
        val uid = parts.getOrNull(1).orEmpty()

        if (entityId.isBlank() || uid.isBlank()) return TapOutcome.Ignored

        val recurrenceId = parts.getOrNull(2)?.takeIf { it.isNotEmpty() }

        val event = snapshot.events.firstOrNull { candidate ->
            candidate.entityId == entityId && candidate.uid == uid &&
                (recurrenceId == null || candidate.recurrenceId == recurrenceId)
        }

        return if (event == null || !event.canDelete) {
            TapOutcome.AgendaNotice(tileId, AgendaCopy.CANNOT_DELETE)
        } else {
            TapOutcome.OpenCalendar(tileId = tileId, mode = CalendarDialogMode.DELETE, event = event)
        }
    }
}
