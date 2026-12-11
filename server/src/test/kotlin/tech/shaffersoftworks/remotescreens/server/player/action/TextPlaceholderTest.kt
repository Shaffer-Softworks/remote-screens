package tech.shaffersoftworks.remotescreens.server.player.action

import kotlinx.serialization.json.JsonPrimitive
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import kotlin.test.Test
import kotlin.test.assertEquals

/** Typed text goes to Home Assistant as a string, even when it looks like a number. */
class TextPlaceholderTest {
    private fun data(domain: String, verb: String, text: String) = ServiceDataBuilder.build(
        action = Catalogue.types.getValue(domain).actions.getValue(verb),
        verb = verb,
        arg = text,
        entity = null,
    ).fields

    @Test
    fun anInputTextValueStaysAString() {
        assertEquals(JsonPrimitive("42"), data("input_text", "value", "42")["value"])
        assertEquals(JsonPrimitive("true"), data("text", "value", "true")["value"])
    }

    @Test
    fun aToDoItemIsTheTypedText() {
        assertEquals(JsonPrimitive("Milk | eggs"), data("todo", "add", "Milk | eggs")["item"])
    }
}
