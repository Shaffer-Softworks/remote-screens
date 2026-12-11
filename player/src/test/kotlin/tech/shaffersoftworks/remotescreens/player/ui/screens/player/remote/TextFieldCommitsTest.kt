package tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.shaffersoftworks.remotescreens.shared.TextInputField

class TextFieldCommitsTest {
    private val note = TextInputField(name = "e.input_text.note.input", metadata = "e:input_text.note|value|")
    private val todo = TextInputField(name = "new_item", metadata = "e:todo.shopping|add|")
    private val strings = mutableMapOf("USER:${note.name}" to "Door code", "USER:${todo.name}" to "")
    private val sent = mutableListOf<Pair<String, String>>()

    private val commits = TextFieldCommits(fields = listOf(note, todo), read = strings::get) { field, text ->
        sent += field.metadata to text
    }

    @Test
    fun doneSendsOnlyTheFieldThatChanged() {
        commits.opened()
        strings["USER:${todo.name}"] = "Milk"
        commits.closed()

        assertEquals(listOf(todo.metadata to "Milk"), sent)
    }

    @Test
    fun aKeyboardClosedWithoutDoneSendsNothing() {
        commits.opened()
        commits.closed()

        assertTrue(sent.isEmpty())
    }

    @Test
    fun clearingAFieldSendsTheEmptyText() {
        commits.opened()
        strings["USER:${note.name}"] = ""
        commits.closed()

        assertEquals(listOf(note.metadata to ""), sent)
    }

    @Test
    fun aCloseWithoutAnOpenSendsNothing() {
        strings["USER:${note.name}"] = "Changed elsewhere"
        commits.closed()

        assertTrue(sent.isEmpty())
    }
}
