package tech.shaffersoftworks.remotescreens.server.feature.calendar

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant

/**
 * The calendar feature's data: the 14-day [agenda] every calendar page draws (with the short notice under its title),
 * and the [mutations] that create and delete events from the page's dialogs. `RenderDataRepository` copies the agenda
 * into `RenderData`; [CalendarActions] opens the dialogs.
 *
 * One instance serves the whole add-on, so every tablet shares the agenda (see [CalendarAgendaStore]).
 */
class CalendarData(
    homeAssistant: HomeAssistant,
    val agenda: CalendarAgendaStore = CalendarAgendaStore(homeAssistant),
    val mutations: CalendarMutations = CalendarMutations(homeAssistant = homeAssistant, agendas = agenda),
)
