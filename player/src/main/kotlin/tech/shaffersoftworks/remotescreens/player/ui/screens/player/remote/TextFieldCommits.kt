package tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote

import tech.shaffersoftworks.remotescreens.shared.TextInputField

/** How the document declares a named string: `USER:<name>`, as the add-on writes it. */
private const val USER_PREFIX = "USER:"

/**
 * Sends the text fields of one document that the keyboard changed. Remote Compose writes typed text only into the
 * document's own string, so the player notes every field's text when the keyboard [opened] and, once it [closed],
 * hands each field whose text is now different to [send]. A keyboard closed without Done writes nothing back, so
 * nothing is sent for it.
 */
internal class TextFieldCommits(
    private val fields: List<TextInputField>,
    private val read: (name: String) -> String?,
    private val send: (field: TextInputField, text: String) -> Unit,
) {
    private var before: Map<String, String?> = emptyMap()

    fun opened() {
        before = fields.associate { field -> field.name to read(USER_PREFIX + field.name) }
    }

    fun closed() {
        for (field in fields) {
            val text = read(USER_PREFIX + field.name) ?: continue

            if (field.name in before && before[field.name] != text) send(field, text)
        }

        before = emptyMap()
    }
}
