package tech.shaffersoftworks.remotescreens.server.feature.lights

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.LightTurnOn
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.call
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.blue
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.green
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.red
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.supportsRgbColor
import tech.shaffersoftworks.remotescreens.server.render.theme.Rpi
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * The verbs of a full lights page: the chosen room and RPI's light dialog. Light changes (on, brightness, colour)
 * are catalogue actions on `e:<entity>`, which the router calls.
 */
class LightsActions(
    private val homeAssistant: HomeAssistant,
    private val lights: LightsData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(
        Verb.LIGHTS_ROOM,
        Verb.LIGHTS_DETAIL,
        Verb.LIGHTS_DISMISS,
        Verb.LIGHTS_MODE,
        Verb.LIGHTS_PALETTE,
        Verb.LIGHTS_EFFECTS,
        Verb.LIGHTS_EFFECT,
    )

    /**
     * Applies a lights-page [verb] and rebuilds. A swatch or effect calls `light.turn_on`.
     * Returns [TapOutcome.Ignored] when the tap is not on a tile.
     */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val tileId = tap.target.tile?.id
        val arg = tap.ref.arg
        val store = lights.ui

        val isHandled = when {
            tileId == null -> false
            verb == Verb.LIGHTS_PALETTE || verb == Verb.LIGHTS_EFFECT -> changeLight(
                store = store,
                tileId = tileId,
                verb = verb,
                arg = arg,
            )
            else -> changePage(store = store, tileId = tileId, verb = verb, arg = arg)
        }

        return if (isHandled) {
            TapOutcome.Rebuild
        } else {
            TapOutcome.Ignored
        }
    }

    private fun changePage(
        store: LightsUiStore,
        tileId: String,
        verb: Verb,
        arg: String,
    ): Boolean {
        val mode = LightDetailMode.of(arg)

        when (verb) {
            Verb.LIGHTS_ROOM -> store.selectRoom(tileId, arg)
            Verb.LIGHTS_DETAIL -> store.openDetail(tileId, arg)
            Verb.LIGHTS_DISMISS -> store.dismissDetail(tileId)
            Verb.LIGHTS_EFFECTS -> store.setEffectMenuOpen(tileId, !store.state(tileId).isEffectMenuOpen)
            Verb.LIGHTS_MODE -> if (mode != null) store.selectMode(tileId, mode)
            else -> Unit
        }

        return verb != Verb.LIGHTS_MODE || mode != null
    }

    private suspend fun changeLight(
        store: LightsUiStore,
        tileId: String,
        verb: Verb,
        arg: String,
    ): Boolean {
        if (verb == Verb.LIGHTS_EFFECT) {
            store.setEffectMenuOpen(tileId, false)
            turnOnDetailLight(tileId) { entityId -> LightTurnOn(entityId, effect = arg) }

            return true
        }

        val index = arg.toIntOrNull()

        if (index != null) {
            pickSwatch(tileId, index)
        }

        return index != null
    }

    /** RPI's swatch tap: the swatch is ringed, and a light that takes colour turns to it. */
    private suspend fun pickSwatch(tileId: String, index: Int) {
        val colour = Rpi.LightDetailPalette.getOrNull(index) ?: return
        lights.ui.selectPalette(tileId = tileId, index = index)
        val entityId = lights.ui.state(tileId).detailEntityId

        if (entityId != null && homeAssistant.states.value[entityId]?.supportsRgbColor() == true) {
            val channels = listOf(colour.red(), colour.green(), colour.blue())
            turnOnDetailLight(tileId) { entityId -> LightTurnOn(entityId, rgbColor = channels) }
        }
    }

    private suspend fun turnOnDetailLight(tileId: String, request: (EntityId) -> LightTurnOn) {
        val entityId = lights.ui.state(tileId).detailEntityId ?: return
        homeAssistant.call(request(EntityId(entityId)))
    }
}
