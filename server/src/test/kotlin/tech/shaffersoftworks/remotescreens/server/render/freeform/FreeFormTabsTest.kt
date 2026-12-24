package tech.shaffersoftworks.remotescreens.server.render.freeform

import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** `tabs` as a saved page has them, without the `body` prop that the editor's starter pages set. */
class FreeFormTabsTest : FreeFormFixture() {
    private fun tabs(height: String, props: Map<String, String> = emptyMap(), first: Node = text("first")) = Node(
        "tabs",
        "tabs",
        size = NodeSize("fill", height),
        props = mapOf("labels" to "A,B") + props,
        children = listOf(first, text("second")),
    )

    private fun text(id: String) = Node(id, "text", props = mapOf("text" to id))

    private fun page(tabs: Node, isScrolling: Boolean = false) = Node(
        "root",
        "column",
        size = NodeSize("fill", "fill"),
        props = if (isScrolling) mapOf("scroll" to "true") else emptyMap(),
        children = listOf(tabs, text("after")),
    )

    private fun render(root: Node) = ScreenRenderer.render(screen(root), tablet, input()).bytes

    private fun Component.stateLayouts(): List<StateLayout> =
        listOfNotNull(this as? StateLayout) + list.filterIsInstance<Component>().flatMap { it.stateLayouts() }

    @Test
    fun savedTabsDrawTheChosenTabInABoxBelowTheirNames() {
        val layouts = assertNotNull(parse(render(page(tabs("dp:200")))).rootLayoutComponent).stateLayouts()
        val [names, chosen] = layouts.takeLast(2)

        assertIs<BoxLayout>(chosen.parent)
        assertEquals(names.parent, chosen.parent?.parent)
    }

    @Test
    fun savedTabsOfEveryHeightDrawAsTheStarterPagesDo() {
        val below = mapOf("body" to "below")

        for (height in listOf("dp:200", "wrap", "fill", "weight:1")) {
            for (isScrolling in listOf(false, true)) {
                assertContentEquals(
                    render(page(tabs(height, below), isScrolling)),
                    render(page(tabs(height), isScrolling)),
                    "$height, scrolling $isScrolling",
                )
            }
        }
    }

    @Test
    fun tabsInsideTabsDraw() {
        val inner = tabs("fill").copy(id = "inner", children = listOf(text("third"), text("fourth")))
        val document = parse(render(page(tabs("dp:360", first = inner))))

        assertNotNull(document.rootLayoutComponent)
    }
}
