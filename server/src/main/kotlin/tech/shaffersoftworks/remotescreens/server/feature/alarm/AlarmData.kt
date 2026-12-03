package tech.shaffersoftworks.remotescreens.server.feature.alarm

/**
 * The alarm feature's data: the [ui] state of each alarm page (the chosen zone). `RenderDataRepository` copies it
 * into `RenderData.alarmUi`, and [AlarmActions] changes it.
 *
 * The typed pin and the open dialog are not here: they are per tablet, in the tapping session's `TapMemory`
 * (`codes` and `alarmNotices`), and the session adds its dialog to `RenderData.alarmUi` when it draws.
 *
 * One instance serves the whole add-on, so every tablet shares it (see [AlarmUiStore]).
 */
class AlarmData(
    val ui: AlarmUiStore = AlarmUiStore(),
)
