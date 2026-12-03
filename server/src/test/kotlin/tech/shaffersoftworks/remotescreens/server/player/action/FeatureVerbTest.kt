package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.di.ServerFeatures
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Every [Verb] has exactly one owner: the router's own route or one registered feature. */
class FeatureVerbTest {
    private val ha = DemoHome()
    private val renderData = RenderDataRepository(ha)
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val features = ServerFeatures.actions(homeAssistant = ha, renderData = renderData, i18n = { i18n })

    private val router = ActionRouter(
        homeAssistant = ha,
        i18n = { i18n },
        renderData = renderData,
        features = features,
    )

    @Test
    fun everyVerbHasARouteOrAFeature() {
        val unrouted = Verb.entries.filterNot(router::routes).map { it.wire }

        assertTrue(unrouted.isEmpty(), "Verbs with neither a router route nor a registered feature: $unrouted")
    }

    @Test
    fun noFeatureTakesAVerbTheRouterRoutes() {
        val both = router.featureVerbs.filter { ActionRouter.routeOf(it) != null }.map { it.wire }

        assertTrue(both.isEmpty(), "Verbs both the router and a feature claim: $both")
    }

    @Test
    fun twoFeaturesCannotClaimOneVerb() {
        val music = features.first()

        assertFailsWith<IllegalArgumentException> { FeatureRegistry(listOf(music, music)) }
    }

    @Test
    fun aFeatureVerbWithoutItsFeatureIsIgnored() {
        val bare = ActionRouter(ha, { I18n("en", I18n.load("en"), emptyMap(), true) }, renderData)
        val ref = checkNotNull(ActionRef.decode("ma1|browse_type|album"))
        val memory = TapMemory()
        val outcome = runBlocking { bare.dispatch(ref, DemoLayout.screen(), memory, 0) }

        assertEquals(TapOutcome.Ignored, outcome)
        assertEquals("artist", memory.panels(DemoLayout.screen().id).music.state("ma1").browseMediaType)
    }

    @Test
    fun theRetiredPrimaryTabIsNoLongerAVerb() {
        val ref = checkNotNull(ActionRef.decode("ma1|primary_tab|listen"))
        val outcome = runBlocking { router.dispatch(ref, DemoLayout.screen(), TapMemory(), 0) }

        assertEquals(TapOutcome.Ignored, outcome)
    }
}
