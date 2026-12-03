package tech.shaffersoftworks.remotescreens.server.feature.alarm

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AlarmVerb
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.ServiceDataBuilder
import tech.shaffersoftworks.remotescreens.server.player.action.TapMemory
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.server.player.action.callNamedService
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.ALARM_PIN_LENGTH
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.alarmZones
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.hasOpenSensors
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.selectedZone
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * The verbs of a full alarm page, as RPI's `AlarmViewModel` handles them: choosing a zone, arming or disarming it
 * with the typed pin, and closing RPI's dialog.
 *
 * The pin keys are not here. `code_digit`, `code_back` and `code_clear` are the generic code verbs every keypad
 * uses (alarm and lock cards too), so the router handles them: it keeps the typed code per tablet in
 * [TapMemory.codes], keyed by the tile's entity, and lights the page's dots. This feature only reads and clears that
 * code, through [FeatureTap.memory].
 *
 * RPI's dialog (empty pin, a pin that is not four digits, open sensors) is per tablet too: it goes in
 * [TapMemory.alarmNotices] of the tablet that tapped, never in the shared [AlarmData]. The chosen zone is shared.
 */
class AlarmActions(
    private val homeAssistant: HomeAssistant,
    private val i18n: () -> I18n,
    private val alarm: AlarmData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(Verb.ALARM_ZONE, Verb.ALARM_ARM, Verb.ALARM_DISMISS)

    /**
     * Applies an alarm-page [verb]. Calls Home Assistant when arming.
     * Returns [TapOutcome.Ignored] when the tap is not on an alarm tile.
     */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val tile = tap.target.tile
        val entityId = tap.target.entityId
        val arg = tap.ref.arg
        val memory = tap.memory

        return if (tile == null || entityId == null) {
            TapOutcome.Ignored
        } else {
            when (verb) {
                Verb.ALARM_ZONE -> selectZone(tile = tile, entityId = entityId, zoneEntityId = arg, memory = memory)
                Verb.ALARM_DISMISS -> {
                    memory.alarmNotices.remove(tile.id)
                    TapOutcome.Rebuild
                }
                Verb.ALARM_ARM -> arm(tile = tile, entityId = entityId, verb = arg, memory = memory)
                else -> TapOutcome.Ignored
            }
        }
    }

    /** Shows [zoneEntityId] and arms it from now on. The pin is cleared, as the page is built again. */
    private fun selectZone(
        tile: Tile,
        entityId: String,
        zoneEntityId: String,
        memory: TapMemory,
    ): TapOutcome {
        if (tile.alarmZones().none { it.entityId == zoneEntityId }) return TapOutcome.Ignored

        alarm.ui.selectZone(tile.id, zoneEntityId)
        memory.codes.remove(entityId)

        return TapOutcome.Rebuild
    }

    /**
     * Arms or disarms the selected zone with the typed pin. An empty pin, one that is not four digits, or open
     * sensors show RPI's dialog instead. The pin is cleared either way.
     */
    private suspend fun arm(
        tile: Tile,
        entityId: String,
        verb: String,
        memory: TapMemory,
    ): TapOutcome {
        val action = Catalogue.of(Domain.ALARM_PANEL.value)?.actions?.get(verb) ?: return TapOutcome.Ignored
        val code = memory.codes.remove(entityId).orEmpty()
        val selected = alarm.ui.state(tile.id).selectedZone
        val zoneEntityId = tile.alarmZones().selectedZone(selected)?.entityId ?: entityId
        val zoneState = homeAssistant.states.value[zoneEntityId]
        val words = i18n()

        val notice = when {
            code.isEmpty() -> words.t("ui.alarm_pin_first_title") to words.t("ui.alarm_pin_first")
            code.length != ALARM_PIN_LENGTH -> words.t("ui.alarm_pin_invalid_title") to words.t("ui.alarm_pin_invalid")
            verb != AlarmVerb.DISARM && zoneState.hasOpenSensors() ->
                words.t("ui.alarm_open_sensors_title") to words.t("ui.alarm_open_sensors")
            else -> null
        }

        return if (notice != null) {
            memory.alarmNotices[tile.id] = AlarmNotice(title = notice.first, message = notice.second)

            TapOutcome.AlarmNotice(tileId = tile.id, title = notice.first, message = notice.second)
        } else {
            val data = ServiceDataBuilder.build(action = action, verb = verb, arg = "", entity = zoneState, code = code)

            homeAssistant.callNamedService(
                serviceText = action.service,
                target = listOf(EntityId(zoneEntityId)),
                data = data
            )
        }
    }
}
