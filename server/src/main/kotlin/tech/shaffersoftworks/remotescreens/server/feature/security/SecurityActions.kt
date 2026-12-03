package tech.shaffersoftworks.remotescreens.server.feature.security

import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureTap
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.shared.Verb

/** The verb of a full security page: choosing Overview, Locks or Doors & windows. */
class SecurityActions(
    private val security: SecurityData,
) : FeatureActions {
    override val verbs: Set<Verb> = setOf(Verb.SECURITY_SECTION)

    /** Selects the section the tap's arg names. Returns [TapOutcome.Ignored] when it is not a section. */
    override suspend fun handle(verb: Verb, tap: FeatureTap): TapOutcome {
        val tileId = tap.target.tile?.id
        val section = SecuritySection.of(tap.ref.arg)

        return if (tileId == null || section == null) {
            TapOutcome.Ignored
        } else {
            security.ui.selectSection(tileId, section)
            TapOutcome.Rebuild
        }
    }
}
