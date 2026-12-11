@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.input

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.visibility
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Availability
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.textInput
import tech.shaffersoftworks.remotescreens.shared.VarValue

/** The catalogue action `input_text` and `text` set their value with; the typed text is its arg. */
internal const val TEXT_VALUE_VERB = "value"

/** Wire key of an entity's raw text, the string its field edits: `e.<entityId>.input`. */
private const val KEY_INPUT = "input"

/** Wire key of what the field shows: the text, or dots for a password helper. */
private const val KEY_INPUT_SHOWN = "input_shown"

/** Wire key that is [Vars.VISIBLE] while the text is empty, to show the hint in its place. */
private const val KEY_INPUT_EMPTY = "input_empty"

private const val PASSWORD_MODE = "password"
private const val PASSWORD_DOT = "•"

/**
 * The field of an `input_text` or `text` entity: its state, set with the catalogue's [TEXT_VALUE_VERB] action when
 * the keyboard closes. A password helper shows dots and gets a password keyboard; the entity's `max` limits the
 * length. [hint] is drawn in [hintInk] while the entity is empty. Only for a player with `textInputClipPath`.
 */
@Suppress("LongParameterList")
internal fun DocContext.entityTextInput(
    entityId: String,
    entityState: EntityState?,
    sp: Float,
    ink: RcColor,
    hintInk: RcColor,
    hint: String,
    modifier: Modifier = Modifier,
) {
    val name = Vars.entity(entityId, KEY_INPUT)
    val shownName = Vars.entity(entityId, KEY_INPUT_SHOWN)
    val emptyName = Vars.entity(entityId, KEY_INPUT_EMPTY)
    val isPassword = entityState?.input?.mode == PASSWORD_MODE

    bindValues(entityId) { states ->
        val raw = states[entityId]?.state?.takeIf { Availability.of(it) == Availability.AVAILABLE }.orEmpty()

        listOf(
            VarValue.string(name, raw),
            VarValue.string(shownName, if (isPassword) PASSWORD_DOT.repeat(raw.length) else raw),
            VarValue.int(emptyName, if (raw.isEmpty()) Vars.VISIBLE else Vars.GONE),
        )
    }

    val isEmpty = int(emptyName, Vars.GONE)

    textInput(
        name = name,
        action = entityAction(entityId, TEXT_VALUE_VERB),
        modifier = modifier,
        hint = hint,
        maxLength = entityState?.input?.max?.toInt() ?: 0,
        isPassword = isPassword,
    ) { text ->
        label(text = hint, sp = sp, color = hintInk, modifier = Modifier.fillMaxWidth().visibility(isEmpty))

        label(
            text = if (isPassword) text(shownName) else text,
            sp = sp,
            color = ink,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
