package tech.shaffersoftworks.remotescreens.server.render

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.managers.TextInputLayout
import androidx.compose.remote.core.operations.layout.modifiers.ClipPathModifierOperation
import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Text fields and path clips go only to tablets whose app can draw them; older ones keep what they had. */
class TextInputClipPathTest {
    private val ha = DemoHome()
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val tablet = Device(1280, 800, 1.5f)
    private val newApp = PlayerCapabilities(textInputClipPath = true)
    private val oldApp = PlayerCapabilities()

    private fun input(capabilities: PlayerCapabilities, data: RenderData = RenderData()) = RenderInput(
        states = ha.states.value,
        i18n = i18n,
        homeAssistantConfig = ha.config.value,
        data = data,
        capabilities = capabilities,
    )

    private fun card(entityId: String, capabilities: PlayerCapabilities): RenderedDoc {
        val data = runBlocking { RenderDataRepository(ha).loadForCard(entityId, null) }

        return CardRenderer.render(entityId = entityId, kind = null, device = tablet, input = input(capabilities, data))
    }

    private fun components(doc: RenderedDoc): List<Component> {
        val core = CoreDocument().also {
            it.initFromBuffer(RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(doc.bytes)))
        }

        fun walk(component: Component): List<Component> {
            val children = ArrayList<Component>()
            component.getComponents(children)

            return listOf(component) + children.flatMap(::walk)
        }

        return core.rootLayoutComponent?.let(::walk).orEmpty()
    }

    private fun hasTextField(doc: RenderedDoc) = components(doc).any { it is TextInputLayout }

    private fun hasPathClip(doc: RenderedDoc) = components(doc).any { component ->
        (component as? LayoutComponent)?.componentModifiers?.modifiersList.orEmpty()
            .any { it is ClipPathModifierOperation }
    }

    @Test
    fun anInputTextCardHasAFieldOnlyForTheNewApp() {
        val current = card("input_text.note", newApp)
        val old = card("input_text.note", oldApp)

        assertTrue(hasTextField(current))
        val field = current.docContext.outputs.textInputs.values.single()
        assertTrue(field.tile.endsWith("input_text.note"))
        assertEquals("value", field.verb)
        assertFalse(hasTextField(old))
        assertTrue(old.docContext.outputs.textInputs.isEmpty())
        assertTrue(String(old.bytes, Charsets.ISO_8859_1).contains("Door code for Sam"), "old app keeps the text")
    }

    @Test
    fun aToDoCardHasAnAddItemFieldOnlyForTheNewApp() {
        val current = card("todo.shopping", newApp)

        assertTrue(hasTextField(current))
        val field = current.docContext.outputs.textInputs.values.single()
        assertTrue(field.tile.endsWith("todo.shopping"))
        assertEquals("add", field.verb)
        assertFalse(hasTextField(card("todo.shopping", oldApp)))
    }

    @Test
    fun aHexagonImageIsAPathClipOnlyForTheNewApp() {
        val root = Node(
            "root",
            "column",
            size = NodeSize("fill", "fill"),
            children = listOf(
                Node(
                    "pic",
                    "image",
                    size = NodeSize("dp:120", "dp:120"),
                    bind = NodeBinding("camera.front_door"),
                    props = mapOf("shape" to "hexagon"),
                ),
            ),
        )

        val screen = Screen("s", "Free", pages = listOf(Page("home", "Home", root = root)))

        assertTrue(hasPathClip(ScreenRenderer.render(screen, tablet, input(newApp))))
        assertFalse(hasPathClip(ScreenRenderer.render(screen, tablet, input(oldApp))))
    }

    @Test
    fun aRoundedImageNeedsNoPathClip() {
        val root = Node(
            "pic",
            "image",
            size = NodeSize("dp:120", "dp:120"),
            bind = NodeBinding("camera.front_door"),
            props = mapOf("shape" to "rounded"),
        )

        val screen = Screen("s", "Free", pages = listOf(Page("home", "Home", root = root)))

        assertFalse(hasPathClip(ScreenRenderer.render(screen, tablet, input(newApp))))
    }
}
