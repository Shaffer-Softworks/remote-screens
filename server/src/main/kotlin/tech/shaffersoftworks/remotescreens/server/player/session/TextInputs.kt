package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage

/** The most typed text the add-on passes on; Home Assistant's own text helpers stop at 255. */
internal const val MAX_TEXT_INPUT_LENGTH = 1024

/**
 * The tap that text typed into a field stands for: the field's action with the text as its arg. Null when the
 * document shown in the message's slot has no such field. The text is cut to [MAX_TEXT_INPUT_LENGTH].
 */
internal fun SlotDocuments.textInputAction(message: PlayerMessage.TextInput): PlayerMessage.Action? {
    val declared = this[message.slot]?.renderedDoc?.docContext?.outputs?.textInputs?.values.orEmpty()
    val field = ActionRef.decode(message.metadata)?.takeIf { it in declared } ?: return null

    return PlayerMessage.Action(
        slot = message.slot,
        rev = message.rev,
        metadata = field.copy(arg = message.text.take(MAX_TEXT_INPUT_LENGTH)).encode(),
        page = message.page,
    )
}
