package tech.shaffersoftworks.remotescreens.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VerbTest {
    @Test
    fun everyVerbRoundTripsThroughItsWireString() {
        for (verb in Verb.entries) {
            assertEquals(verb, Verb.fromWire(verb.wire))
        }
    }

    @Test
    fun noTwoVerbsShareAWireString() {
        val duplicates = Verb.entries.groupBy { it.wire }.filterValues { it.size > 1 }.keys

        assertTrue(duplicates.isEmpty(), "Shared wire strings: $duplicates")
    }

    @Test
    fun anUnknownStringIsNoVerb() {
        assertNull(Verb.fromWire("toggle"))
        assertNull(Verb.fromWire(""))
        assertNull(Verb.fromWire(null))
    }

    /** A catalogue action or a local verb with the same name as a [Verb] would never reach its service. */
    @Test
    fun noVerbIsACatalogueActionOrALocalVerb() {
        val catalogueActions = Catalogue.types.values.flatMap { it.actions.keys }.toSet()
        val clashes = Verb.entries.map { it.wire }.filter { it in catalogueActions || it in ActionRef.LOCAL_VERBS }

        assertTrue(clashes.isEmpty(), "Clashes: $clashes")
    }

    @Test
    fun aVerbBuildsTheSameEncodedRefAsItsString() {
        assertEquals(ActionRef("t1", "lights_room", "kitchen"), ActionRef("t1", Verb.LIGHTS_ROOM, "kitchen"))
        assertEquals("t1|card|", ActionRef("t1", Verb.CARD).encode())
        assertEquals(Verb.ALARM_ZONE, ActionRef.decode("t1|alarm_zone|alarm.home")?.routedVerb)
        assertNull(ActionRef.decode("t1|toggle|")?.routedVerb)
    }
}
