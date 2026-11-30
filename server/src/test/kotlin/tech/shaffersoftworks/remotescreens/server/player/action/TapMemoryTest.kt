package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TapMemoryTest {
    private val entityId = "climate.living_room"

    private fun live(
        low: Double = 18.0,
        high: Double = 24.0,
    ) = EntityState(
        entityId = entityId,
        state = "heat_cool",
        attributes = JsonObject(
            mapOf(
                "target_temp_low" to JsonPrimitive(low),
                "target_temp_high" to JsonPrimitive(high),
            ),
        ),
    )

    @Test
    fun applyMergesRememberedAttributes() {
        val memory = TapMemory()

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("target_temp_low" to JsonPrimitive(19.0)),
            nowMs = 1_000,
        )

        val merged = memory.apply(live())
        assertEquals(19.0, merged.attributeNumber("target_temp_low"))
        assertEquals(24.0, merged.attributeNumber("target_temp_high"))
    }

    @Test
    fun clearCaughtUpDropsTimedOutOverlays() {
        val memory = TapMemory()

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("target_temp_low" to JsonPrimitive(19.0)),
            nowMs = 1_000,
        )

        memory.clearCaughtUp(states = mapOf(entityId to live()), nowMs = 1_000 + 5_001)
        assertFalse(memory.hasOptimistic)
    }

    @Test
    fun aReplacedOverlayIsNotDroppedByAStaleTimeoutDecision() {
        val memory = TapMemory()

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("target_temp_low" to JsonPrimitive(19.0)),
            nowMs = 0,
        )

        // A later tap replaces the overlay before cleanup runs.
        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("target_temp_low" to JsonPrimitive(19.5)),
            nowMs = 4_000,
        )

        // Old sinceMs=0 would be timed out at 5001; the replacement must survive.
        memory.clearCaughtUp(states = mapOf(entityId to live()), nowMs = 5_001)
        assertTrue(memory.hasOptimistic)
        assertEquals(19.5, memory.apply(live()).attributeNumber("target_temp_low"))
    }

    @Test
    fun equivalentWholeDegreeClearsTheOverlay() {
        val memory = TapMemory()

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("temperature" to JsonPrimitive(71)),
            nowMs = 1_000,
        )

        val reported = EntityState(
            entityId = entityId,
            state = "heat",
            attributes = JsonObject(mapOf("temperature" to JsonPrimitive(71.0))),
        )

        memory.clearCaughtUp(states = mapOf(entityId to reported), nowMs = 1_500)
        assertFalse(memory.hasOptimistic)
        assertEquals(71.0, memory.apply(reported).attributeNumber("temperature"))
    }

    @Test
    fun aConfirmedSetpointClearsWhileFanIsStillPending() {
        val memory = TapMemory()

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("temperature" to JsonPrimitive(71)),
            nowMs = 1_000,
        )

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("fan_mode" to JsonPrimitive("on")),
            nowMs = 2_000,
        )

        val reported = EntityState(
            entityId = entityId,
            state = "heat",
            attributes = JsonObject(
                mapOf(
                    "temperature" to JsonPrimitive(71.0),
                    "fan_mode" to JsonPrimitive("auto"),
                ),
            ),
        )

        memory.clearCaughtUp(states = mapOf(entityId to reported), nowMs = 2_500)

        assertTrue(memory.hasOptimistic)
        assertEquals(71.0, memory.apply(reported).attributeNumber("temperature"))
        assertEquals("on", memory.apply(reported).attributeText("fan_mode"))
    }

    @Test
    fun aLaterFanTapDoesNotExtendTheSetpointTimeout() {
        val memory = TapMemory()
        val commandedAt = 1_000L

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("temperature" to JsonPrimitive(71)),
            nowMs = commandedAt,
        )

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf("fan_mode" to JsonPrimitive("on")),
            nowMs = commandedAt + 4_000,
        )

        val reported = EntityState(
            entityId = entityId,
            state = "heat",
            attributes = JsonObject(
                mapOf(
                    "temperature" to JsonPrimitive(68.0),
                    "fan_mode" to JsonPrimitive("auto"),
                ),
            ),
        )

        memory.clearCaughtUp(states = mapOf(entityId to reported), nowMs = commandedAt + 5_001)

        assertTrue(memory.hasOptimistic)
        assertEquals(68.0, memory.apply(reported).attributeNumber("temperature"))
        assertEquals("on", memory.apply(reported).attributeText("fan_mode"))
    }

    @Test
    fun clearCaughtUpDropsWhenHomeAssistantMatches() {
        val memory = TapMemory()

        memory.remember(
            entityId = entityId,
            state = null,
            attributes = mapOf(
                "target_temp_low" to JsonPrimitive(19.0),
                "target_temp_high" to JsonPrimitive(24.0),
            ),
            nowMs = 1_000,
        )

        memory.clearCaughtUp(states = mapOf(entityId to live(low = 19.0)), nowMs = 1_500)
        assertFalse(memory.hasOptimistic)
    }
}
