package tech.shaffersoftworks.remotescreens.server.render.freeform

import tech.shaffersoftworks.remotescreens.shared.Node
import kotlin.test.Test
import kotlin.test.assertEquals

/** A switch's `size` prop is the pill's height; it keeps the natural 52 by 30 dp proportions. */
class SwitchSizeTest {
    @Test
    fun aSwitchWithoutASizeIsItsNaturalSize() {
        assertEquals(Dims(w = 52f, h = 30f), Node(id = "s", type = "switch").natural())
    }

    @Test
    fun aSwitchGrowsInProportionToItsSize() {
        assertEquals(Dims(w = 104f, h = 60f), Node(id = "s", type = "switch", props = mapOf("size" to "60")).natural())
    }

    @Test
    fun aSwitchIsNeverSmallerThanItsMinimum() {
        val tiny = Node(id = "s", type = "switch", props = mapOf("size" to "4")).natural()

        assertEquals(16f, tiny.h)
    }
}
