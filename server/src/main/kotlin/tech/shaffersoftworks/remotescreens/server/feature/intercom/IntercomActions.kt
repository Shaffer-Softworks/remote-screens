package tech.shaffersoftworks.remotescreens.server.feature.intercom

import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * A tap on the intercom page. The add-on sends it back to that tablet as an intercom command; it is not a Home
 * Assistant call. There is no data to hold: the stations and call state are what the tablet reports, and the calls
 * themselves go through the intercom server (`server.intercom`).
 */
object IntercomActions : FeatureActions {
    override val verbs: Set<Verb> = setOf(Verb.INTERCOM_CALL, Verb.INTERCOM_HANGUP, Verb.INTERCOM_MUTE)

    /** Turns an intercom [verb] into a command for this tablet. A blank call target is ignored. */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val clientId = tap.ref.arg

        return when (verb) {
            Verb.INTERCOM_CALL -> if (clientId.isBlank()) TapOutcome.Ignored else TapOutcome.Intercom("call", clientId)
            Verb.INTERCOM_HANGUP -> TapOutcome.Intercom("hangup", "")
            Verb.INTERCOM_MUTE -> TapOutcome.Intercom("mute", "")
            else -> TapOutcome.Ignored
        }
    }
}
