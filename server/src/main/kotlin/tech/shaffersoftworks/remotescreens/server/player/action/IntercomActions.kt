package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.shared.Verb

/** A tap on the intercom page. The add-on sends it back to that tablet; it is not a Home Assistant call. */
object IntercomActions {
    /** Turns an intercom [verb] into a command for this tablet. A blank call target is ignored. */
    fun dispatch(verb: Verb, clientId: String): TapOutcome = when (verb) {
        Verb.INTERCOM_CALL -> if (clientId.isBlank()) TapOutcome.Ignored else TapOutcome.Intercom("call", clientId)
        Verb.INTERCOM_HANGUP -> TapOutcome.Intercom("hangup", "")
        Verb.INTERCOM_MUTE -> TapOutcome.Intercom("mute", "")
        else -> TapOutcome.Ignored
    }
}
