@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.todo

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcImeAction
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.cards.cardWidth
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.server.render.widgets.textInput
import tech.shaffersoftworks.remotescreens.shared.VarValue

private const val TODO_CARD_TAKE = 12

/** Wire key of the to-do card's Add item field, which stays empty: `e.<entityId>.new_item`. */
private const val KEY_NEW_ITEM = "new_item"

/**
 * To-do card: up to 12 open items from render data, each tapping `complete` with its uid. No attributes read. On a
 * player with text input an Add item field comes first: closing the keyboard runs `add` with the text, and the card
 * is built again when the count of open items changes, which also empties the field.
 */
internal fun DocContext.todoCard(entityId: String) {
    val items = data.todos[entityId].orEmpty()
    spacer(CardChrome.FLOW_PAD_DP)

    if (capabilities.textInputClipPath) {
        addTodoField(entityId)
        spacer(CardChrome.FLOW_PAD_DP)
    }

    if (items.isEmpty()) {
        label(text = i18n.t("ui.no_todos"), sp = Type.HEADLINE, color = role(Role.INK_SOFT))

        return
    }

    items.take(TODO_CARD_TAKE).forEach { item ->
        key(
            ref = entityAction(entityId = entityId, verb = "complete", arg = item.uid),
            text = item.summary,
            icon = "checkbox-blank-outline",
            heightDp = CardChrome.FLOW_KEY_H_DP,
            modifier = cardWidth(),
        )

        spacer(CardChrome.FLOW_PAD_DP)
    }
}

private fun DocContext.addTodoField(entityId: String) {
    val name = Vars.entity(entityId, KEY_NEW_ITEM)
    val hint = i18n.t("ui.add_todo")

    rebuildWhenChanged(entityId) { entityState -> entityState?.state.orEmpty() }
    bindValues(entityId) { listOf(VarValue.string(name, "")) }

    rcScope.Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(units.px(CardChrome.FLOW_KEY_H_DP))
            .clip(rounded(CardChrome.FLOW_KEY_H_DP / 2f))
            .background(role(Role.TRACK))
            .padding(
                start = units.px(CardChrome.FLOW_PAD_DP),
                top = 0f,
                end = units.px(CardChrome.FLOW_PAD_DP),
                bottom = 0f,
            ),
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@addTodoField

        doc.icon(name = "plus", sizeDp = Type.HEADLINE, color = doc.role(Role.INK_SOFT))
        Spacer(Modifier.width(doc.units.px(CardChrome.FLOW_PAD_DP)))

        doc.textInput(
            name = name,
            action = entityAction(entityId = entityId, verb = "add"),
            modifier = Modifier.fillMaxWidth(),
            hint = hint,
            imeAction = RcImeAction.Send,
        ) {
            // Only the hint: the new item shows in the list once Home Assistant has it, and the card is rebuilt.
            label(text = hint, sp = Type.BODY, color = role(Role.INK_FAINT), modifier = Modifier.fillMaxWidth())
        }
    }
}
