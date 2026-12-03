package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUi
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb

/** One tap on a feature's key, as [ActionRouter] resolved it. */
data class FeatureTap(
    val ref: ActionRef,
    val target: TapTarget,
    /** The target entity's state with any remembered prediction applied, or null without an entity. */
    val entity: EntityState?,
    val memory: TapMemory,
    val nowMs: Long,
    /** The tapping tablet's page choices on this screen. A feature keeps its UI state here, never in shared data. */
    val panels: PanelUi,
)

/**
 * The verbs one feature owns and what a tap on each does. A feature registers itself with [ActionRouter] through
 * its `features` list, so the router does not name the feature's verbs.
 */
interface FeatureActions {
    /** The verbs this feature answers. No two features, and no verb the router routes itself, may share one. */
    val verbs: Set<Verb>

    /** What a tap with [verb], one of [verbs], does. Throwing becomes [TapOutcome.Failed]. */
    suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome
}

/** The registered features by verb. Two features that claim the same verb fail at start-up. */
class FeatureRegistry(features: List<FeatureActions>) {
    private val byVerb: Map<Verb, FeatureActions> = buildMap {
        for (feature in features) {
            for (verb in feature.verbs) {
                val previous = put(verb, feature)
                require(previous == null) { "Verb ${verb.wire} is registered twice" }
            }
        }
    }

    /** Every verb a feature answers. */
    val verbs: Set<Verb> get() = byVerb.keys

    /** The feature that answers [verb], or null when none does. */
    fun handlerFor(verb: Verb): FeatureActions? = byVerb[verb]
}
