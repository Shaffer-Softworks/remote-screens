package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUi
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUiRegistry
import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmNotice
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TypeSpec
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.util.concurrent.ConcurrentHashMap

/** What a tap is about: a tile of the screen, or an entity named by a card. */
data class TapTarget(
    val tileId: String,
    val entityId: String?,
    val kind: String,
    val tile: Tile?,
) {
    val spec: TypeSpec? get() = Catalogue.of(kind)
}

/**
 * The per-player memory taps need: a code being typed, an action waiting for its second tap, an alarm dialog, and
 * the tablet's page choices. One tablet's session owns it, so nothing here reaches another tablet. All of it but the
 * page choices goes when the tablet disconnects.
 */
class TapMemory(
    /**
     * This tablet's page choices on a screen, by screen id. The session hands in the add-on's `PanelUiRegistry` for
     * its device, so they outlive a reconnect; the default keeps them in this memory only.
     */
    private val panelsFor: (screenId: String) -> PanelUi = PanelUiRegistry().let { registry ->
        { screenId -> registry.forTablet(deviceId = "", screenId = screenId) }
    },
) {
    val codes = HashMap<String, String>()

    /** This tablet's page choices on [screenId] (an empty id for a tap with no screen). */
    fun panels(screenId: String?): PanelUi = panelsFor(screenId.orEmpty())

    /**
     * The alarm dialog open on this tablet, by alarm page tile id. Only this tablet's documents draw it, so a wrong
     * pin typed here does not open the dialog on other tablets showing the same screen.
     */
    val alarmNotices: MutableMap<String, AlarmNotice> = ConcurrentHashMap()

    var pendingConfirm: PendingConfirm? = null

    /**
     * Last foreseen setpoints and fan mode per entity. Each field waits on its own until Home
     * Assistant reports the same value, so a pending fan change cannot pin a confirmed setpoint
     * and a later fan tap cannot extend the setpoint's timeout.
     *
     * Guarded by [lock]: handle, refresh, and tick can touch this map from different coroutines.
     */
    private val optimistic = HashMap<String, OptimisticOverlay>()
    private val lock = Any()

    val hasOptimistic: Boolean
        get() = synchronized(lock) { optimistic.isNotEmpty() }

    /** [live] with any pending optimistic attributes/state merged in. */
    fun apply(live: EntityState): EntityState = synchronized(lock) {
        val overlay = optimistic[live.entityId] ?: return@synchronized live

        live.with(
            state = overlay.state?.value ?: live.state,
            attrs = overlay.attributes.mapValues { (_, field) -> field.value },
        )
    }

    fun remember(
        entityId: String,
        state: String?,
        attributes: Map<String, JsonElement>,
        nowMs: Long,
    ) = synchronized(lock) {
        if (state == null && attributes.isEmpty()) return@synchronized

        val overlay = optimistic.getOrPut(entityId) { OptimisticOverlay() }

        if (state != null) {
            overlay.state = PendingField(value = state, sinceMs = nowMs)
        }

        for ((key, value) in attributes) {
            overlay.attributes[key] = PendingAttribute(value = value, sinceMs = nowMs)
        }
    }

    /**
     * Drop fields Home Assistant has confirmed, or that have timed out. A confirmed temperature
     * leaves while the fan is still pending. Numbers match by value, so `71` and `71.0` agree.
     */
    fun clearCaughtUp(
        states: Map<String, EntityState>,
        nowMs: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val entityIds = optimistic.keys.toList()

        for (entityId in entityIds) {
            val overlay = optimistic[entityId] ?: continue
            val live = states[entityId]

            if (live == null) {
                optimistic.remove(entityId)
            } else {
                dropCaughtUpFields(overlay = overlay, live = live, nowMs = nowMs)

                if (overlay.isEmpty()) optimistic.remove(entityId)
            }
        }
    }

    private fun dropCaughtUpFields(overlay: OptimisticOverlay, live: EntityState, nowMs: Long) {
        val stateField = overlay.state

        if (stateField != null && isFieldDone(
                sinceMs = stateField.sinceMs,
                matches = live.state == stateField.value,
                nowMs = nowMs,
            )
        ) {
            if (overlay.state === stateField) overlay.state = null
        }

        val keys = overlay.attributes.keys.toList()

        for (key in keys) {
            val field = overlay.attributes[key] ?: continue
            val matches = matchesAttribute(expected = field.value, actual = live.attributes[key])
            val isSameField = overlay.attributes[key] === field

            if (isFieldDone(sinceMs = field.sinceMs, matches = matches, nowMs = nowMs) && isSameField) {
                overlay.attributes.remove(key)
            }
        }
    }

    private fun isFieldDone(sinceMs: Long, matches: Boolean, nowMs: Long): Boolean =
        matches || nowMs - sinceMs > OPTIMISTIC_TTL_MS

    private companion object {
        const val OPTIMISTIC_TTL_MS = 5_000L
    }
}

/** One entity's pending fields. Each attribute keeps the time it was commanded. */
private class OptimisticOverlay {
    var state: PendingField? = null
    val attributes: MutableMap<String, PendingAttribute> = HashMap()

    fun isEmpty(): Boolean = state == null && attributes.isEmpty()
}

/** A predicted entity state, kept until Home Assistant reports it or it times out. */
private class PendingField(
    val value: String,
    val sinceMs: Long,
)

/** A predicted attribute, kept until Home Assistant reports the same value or it times out. */
private class PendingAttribute(
    val value: JsonElement,
    val sinceMs: Long,
)

/** True when both sides are the same JSON, or the same number written as `71` and `71.0`. */
private fun matchesAttribute(expected: JsonElement, actual: JsonElement?): Boolean {
    val expectedNumber = (expected as? JsonPrimitive)?.doubleOrNull
    val actualNumber = (actual as? JsonPrimitive)?.doubleOrNull
    val numbersMatch = expectedNumber != null && actualNumber != null && expectedNumber == actualNumber

    return actual != null && (expected == actual || numbersMatch)
}

/** An action, keyed by tile and verb, waiting since [sinceMs] for its second tap. */
data class PendingConfirm(val key: String, val sinceMs: Long)
