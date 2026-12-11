@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.widgets

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcImeAction
import androidx.compose.remote.creation.dsl.RcKeyboardType
import androidx.compose.remote.creation.dsl.RcText
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.shared.ActionRef

/**
 * A text field: tapping it opens the tablet's keyboard over its text, and when the keyboard closes with new text the
 * player sends [action] with that text as its arg (`PlayerMessage.TextInput`). [name] is the string the keyboard
 * writes into, without `USER:`; its value comes from a binding like any other variable. [content] draws the field and
 * is handed that string; the keyboard lines up with a text drawn from it. [hint] shows in the editor while it is
 * empty.
 *
 * Only for a player with `textInputClipPath`: older players crash on the layout.
 */
@Suppress("LongParameterList")
fun DocContext.textInput(
    name: String,
    action: ActionRef,
    modifier: Modifier = Modifier,
    hint: String? = null,
    maxLength: Int = 0,
    isPassword: Boolean = false,
    imeAction: RcImeAction = RcImeAction.Done,
    content: DocContext.(RcText) -> Unit,
) {
    outputs.textInputs[name] = action
    val text = text(name)

    rcScope.TextInputLayout(
        text = text,
        modifier = modifier,
        keyboardType = if (isPassword) RcKeyboardType.Password else RcKeyboardType.Text,
        imeAction = imeAction,
        singleLine = true,
        commitOnEveryKeystroke = false,
        maxLength = maxLength.coerceAtLeast(0),
        hint = hint?.let(::constantText),
    ) {
        this@textInput.content(text)
    }
}
