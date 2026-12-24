package tech.shaffersoftworks.remotescreens.server.render.freeform

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import kotlinx.serialization.Serializable
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.plugins.ApiJson
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.service.validation.ScreenValidator
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The editor's starter pages, as its `starterPages.test.ts` writes them to the shared fixture. */
class StarterPagesTest {
    @Serializable
    private data class Sample(val widthDp: Int, val heightDp: Int, val page: Page)

    private val home = DemoHome()

    private val samples = ApiJson.decodeFromString<List<Sample>>(
        File(System.getProperty("fixtures.dir") ?: "../tests/fixtures", "starter_pages.json").readText(),
    )

    private fun screenOf(page: Page): Screen =
        DemoLayout.screen().copy(pages = listOf(page), homePage = page.id)

    @Test
    fun everyPageComesInBothSizes() {
        val sizes = samples.groupBy({ it.page.title }, { it.widthDp })

        assertEquals(setOf("Home", "Room", "Climate"), sizes.keys)
        assertTrue(sizes.values.all { it.toSet().size == 2 }, "$sizes")
    }

    @Test
    fun theValidatorTakesEveryPageAsItIs() {
        for (sample in samples) {
            val saved = ScreenValidator.validate(screenOf(sample.page))

            assertEquals(sample.page, saved.pages.single())
        }
    }

    @Test
    fun everyPageHasNothingLinked() {
        for (node in samples.flatMap { sample -> assertNotNull(sample.page.root).walk() }) {
            assertEquals(null, node.bind, node.id)
            assertEquals(null, node.tap, node.id)
        }
    }

    @Test
    fun everyPageDrawsInEveryTheme() {
        for (sample in samples) {
            for ((themeName, palette) in Themes.BUILTIN.values) {
                val document = ScreenRenderer.render(
                    screen = screenOf(sample.page),
                    device = Device(widthDp = sample.widthDp, heightDp = sample.heightDp, density = 1f),
                    input = RenderInput(
                        states = home.states.value,
                        i18n = I18n("en", I18n.load("en"), emptyMap(), true),
                        homeAssistantConfig = home.config.value,
                        data = RenderData(),
                        palette = palette,
                        capabilities = PlayerCapabilities.NONE,
                    ),
                )

                val parsed = CoreDocument()
                parsed.initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(document.bytes)))

                assertNotNull(parsed.rootLayoutComponent, "${sample.page.id} in $themeName")
            }
        }
    }
}
