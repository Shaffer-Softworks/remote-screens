package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.render.overlaysOf
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveVideo
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveSearch
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveMap
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveEnergyDashboard
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveAssist
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.CardType
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.security.MessageDigest
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Golden digests of what the renderers produce, so a refactor that should change nothing can prove it. Each case is
 * the demo screen or one card per [CardType], and its digest covers the document bytes, the vars, the bindings, the
 * predictions, the pictures, the live overlays, the drawn dependencies and the rebuild interval.
 *
 * The demo home's data is relative to now (history, forecasts, tomorrow's calendar event), so [fixed] moves it to
 * fixed times first: the digests stay the same from one run, and one day, to the next.
 *
 * When a render change is meant to change a document, run with `-DupdateGolden=true` once (or set the environment
 * variable `UPDATE_GOLDEN=1`) and review the diff of [GOLDEN_PATH].
 */
class GoldenRenderTest {
    private val home = DemoHome()
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val tablet = Device(widthDp = 1280, heightDp = 800, density = 1.5f)
    private val renderData = RenderDataRepository(home)
    private val router = ActionRouter(homeAssistant = home, i18n = { i18n }, renderData = renderData)

    @Test
    fun everyDemoDocumentMatchesItsGoldenDigest() {
        val actual = cases().mapValues { (_, doc) -> digest(doc.second, doc.first) }
        val text = actual.entries.joinToString(separator = "\n", postfix = "\n") { "${it.key} ${it.value}" }

        if (System.getProperty("updateGolden") == "true" || System.getenv("UPDATE_GOLDEN") == "1") {
            File(GOLDEN_PATH).apply { parentFile.mkdirs() }.writeText(text)

            return
        }

        val expected = javaClass.getResourceAsStream(GOLDEN_RESOURCE)?.bufferedReader()?.readText().orEmpty()

        assertEquals(expected, text, "A render changed. If that was meant, update $GOLDEN_PATH (see the KDoc).")
    }

    private fun cases(): Map<String, Pair<Screen?, RenderedDoc>> = runBlocking {
        val cases = LinkedHashMap<String, Pair<Screen?, RenderedDoc>>()
        val demo = DemoLayout.screen()
        val everyPage = demo.copy(pages = demo.pages + DemoLayout.docsCapturePages() + DemoLayout.alarmPage())

        for ((name, screen, capabilities) in listOf(
            Triple("screen.demo", demo, PlayerCapabilities.NONE),
            Triple("screen.every-page", everyPage, PlayerCapabilities.NONE),
            Triple("screen.every-page.capable", everyPage, ALL),
        )) {
            val input = input(data = renderData.loadForScreen(screen), capabilities = capabilities)
            cases[name] = screen to ScreenRenderer.render(screen = screen, device = tablet, input = input)
        }

        for ((card, entityId, kind) in cardCases()) {
            val input = input(data = renderData.loadForCard(entityId, kind), capabilities = ALL)

            cases["card.${card.wire}"] = null to CardRenderer.render(
                entityId = entityId ?: "card.$kind",
                kind = kind,
                device = tablet,
                input = input,
            )
        }

        cases
    }

    /** One entity of the demo home for each card type its catalogue opens, plus history and energy by kind. */
    private fun cardCases(): List<Triple<CardType, String?, String?>> {
        val byType = LinkedHashMap<CardType, String>()

        for (entityId in home.states.value.keys.sorted()) {
            val spec = Catalogue.of(EntityId(entityId).domain.value) ?: continue
            byType.putIfAbsent(CardType.fromWire(spec.card), entityId)
        }

        val sensor = home.states.value.keys.sorted().first { it.startsWith("sensor.") }

        return byType.map { (type, entityId) -> Triple(type, entityId, null) } +
            Triple(CardType.HISTORY, sensor, CardType.HISTORY.wire) +
            Triple(CardType.ENERGY, null, CardType.ENERGY.wire)
    }

    private fun input(data: RenderData, capabilities: PlayerCapabilities) =
        RenderInput(
            states = states,
            i18n = i18n,
            homeAssistantConfig = home.config.value,
            data = fixed(data),
            capabilities = capabilities,
        )

    /** The demo states with every date moved to [FIXED_DAY], so an event is never today or past. */
    private val states: Map<String, EntityState> by lazy {
        home.states.value.mapValues { (_, state) ->
            val attributes = state.attributes.mapValues { (_, value) ->
                val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content

                if (text != null && DATE.containsMatchIn(text)) JsonPrimitive(DATE.replace(text, FIXED_DAY)) else value
            }

            state.copy(attributes = JsonObject(attributes))
        }
    }

    /** [data] with its history ending, and its forecast starting, at fixed times. */
    private fun fixed(data: RenderData): RenderData = data.copy(
        history = data.history.mapValues { (_, points) ->
            val last = points.lastOrNull()?.first ?: 0L
            points.map { (time, value) -> FIXED_EPOCH_MS - (last - time) to value }
        },
        forecasts = data.forecasts.mapValues { (_, forecasts) ->
            val first = forecasts.firstOrNull()?.time?.toLocalDate()

            forecasts.map { forecast ->
                val days = first?.let { ChronoUnit.DAYS.between(it, forecast.time.toLocalDate()) } ?: 0L
                forecast.copy(time = FIXED_START.plusDays(days))
            }
        },
    )

    private fun digest(doc: RenderedDoc, screen: Screen?): String {
        val docContext = doc.docContext

        val predictions = doc.predictions(states) { ref, entity ->
            router.predictState(ref = ref, target = router.resolveTapTarget(ref, screen), entity = entity)
        }

        val parts = listOf(
            "bytes" to sha(doc.bytes),
            "vars" to doc.vars(states).values.map { "${it.name}=$it" }.sorted().joinToString(";"),
            "bindings" to docContext.bindings.joinToString(";") { binding ->
                "${binding.entityId}:" + runCatching { binding.compute(states) }.getOrDefault(emptyList())
                    .joinToString(",") { "${it.name}=$it" }
            },
            "predictions" to predictions.entries.joinToString(";") { (meta, values) -> "$meta=$values" },
            "pictures" to docContext.pictures.joinToString(";"),
            "overlays" to overlays(docContext).joinToString(";"),
            "drawn" to docContext.drawnDependencies.joinToString(";") { "${it.first}=${it.third}" },
            "taps" to docContext.tapActions.sorted().joinToString(";"),
            "refresh" to docContext.refreshSeconds.toString(),
            "pages" to "${doc.pageIds} ${doc.homePage} ${doc.swipePages} ${doc.navigationDrawer}",
        )

        return parts.joinToString(" ") { (name, value) -> "$name=${sha(value.toByteArray()).take(DIGEST_CHARS)}" }
    }

    /** The live overlays, in the order the session sends them. */
    private fun overlays(docContext: DocContext): List<Any> =
        docContext.overlaysOf<LiveMap>() +
            docContext.overlaysOf<LiveEnergyDashboard>() +
            docContext.overlaysOf<LiveAssist>() +
            docContext.overlaysOf<LiveVideo>() +
            docContext.overlaysOf<LiveSearch>()

    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val GOLDEN_RESOURCE = "/golden/render-digests.txt"
        const val GOLDEN_PATH = "src/test/resources/golden/render-digests.txt"
        const val DIGEST_CHARS = 12
        const val FIXED_DAY = "2030-01-08"
        const val FIXED_EPOCH_MS = 1_893_456_000_000L
        val FIXED_START: ZonedDateTime = ZonedDateTime.of(2030, 1, 7, 12, 0, 0, 0, ZoneOffset.UTC)
        val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

        val ALL = PlayerCapabilities(
            deflate = true,
            video = true,
            map = true,
            musicSearch = true,
            calendarDialogs = true,
            energyDashboard = true,
            assist = true,
            intercom = true,
            notifications = true,
            screensaver = true,
            sentryTest = true,
        )
    }
}
