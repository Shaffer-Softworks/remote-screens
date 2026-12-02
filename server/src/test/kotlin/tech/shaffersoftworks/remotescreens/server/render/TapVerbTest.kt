package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.CardType
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.Verb
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertTrue

/** Every tap a document can send names a verb something handles: the add-on, the catalogue, or the player. */
class TapVerbTest : RenderFixture() {
    private val catalogueActions = Catalogue.types.values.flatMap { it.actions.keys }.toSet()

    private fun isHandled(ref: ActionRef): Boolean = when {
        ref.tile == "_" -> ref.local
        else -> ref.routedVerb != null || ref.verb in catalogueActions
    }

    private fun screenTaps(): Set<String> {
        val demo = DemoLayout.screen()
        val screen = demo.copy(pages = demo.pages + DemoLayout.docsCapturePages())
        val data = runBlocking { RenderDataRepository(ha).loadForScreen(screen) }

        val rendered = ScreenRenderer.render(
            screen = screen,
            device = tablet,
            input = RenderInput(
                states = ha.states.value,
                i18n = i18n,
                homeAssistantConfig = ha.config.value,
                data = data,
                capabilities = PlayerCapabilities(calendarDialogs = true),
            ),
        )

        return rendered.docContext.tapActions
    }

    private fun cardTaps(): Set<String> {
        val repository = RenderDataRepository(ha)

        val cards = ha.states.value.keys.map { it to null } + listOf(
            "sensor.grid_energy" to CardType.HISTORY.wire,
            "sensor.grid_energy" to CardType.ENERGY.wire,
        )

        return cards.flatMap { (entityId, kind) ->
            val data = runBlocking { repository.loadForCard(entityId, kind) }

            CardRenderer.render(entityId = entityId, kind = kind, device = tablet, input = input(data))
                .docContext
                .tapActions
        }.toSet()
    }

    @Test
    fun everyTapInTheDemoScreenAndItsCardsNamesAHandledVerb() {
        val encoded = screenTaps() + cardTaps()
        val refs = encoded.map { checkNotNull(ActionRef.decode(it)) { "Undecodable tap $it" } }
        val unhandled = refs.filterNot(::isHandled).map { it.encode() }.sorted()

        assertTrue(refs.isNotEmpty())
        assertTrue(unhandled.isEmpty(), "Taps no one handles: $unhandled")

        val unused = Verb.entries - refs.mapNotNull { it.routedVerb }.toSet()
        println("Verbs the demo screen and cards never send: ${unused.map { it.wire }}")
    }
}
