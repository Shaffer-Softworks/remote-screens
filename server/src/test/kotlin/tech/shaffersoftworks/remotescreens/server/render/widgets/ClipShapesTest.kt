package tech.shaffersoftworks.remotescreens.server.render.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ClipShapesTest {
    @Test
    fun aHexagonIsSixPointsInPixels() {
        assertEquals(
            "M 50.0 0.0 L 100.0 50.0 L 100.0 150.0 L 50.0 200.0 L 0.0 150.0 L 0.0 50.0 Z",
            shapeOutline(PhotoShape.HEXAGON, width = 100f, height = 200f),
        )
    }

    @Test
    fun aSquircleIsFourCurvesThatCloseWhereTheyStart() {
        val outline = shapeOutline(PhotoShape.SQUIRCLE, width = 100f, height = 100f)

        assertEquals(4, outline.split(" ").count { it == "C" })
        assertEquals("M 50.0 0.0", outline.substringBefore(" C"))
        assertEquals("50.0 0.0 Z", outline.takeLast(10))
    }

    @Test
    fun circlesAndRoundedCornersHaveNoOutline() {
        assertFailsWith<IllegalStateException> { shapeOutline(PhotoShape.CIRCLE, width = 10f, height = 10f) }
    }

    @Test
    fun shapesComeFromTheirWireNames() {
        assertEquals(PhotoShape.SQUIRCLE, PhotoShape.fromWire("squircle"))
        assertNull(PhotoShape.fromWire("star"))
        assertNull(PhotoShape.fromWire(null))
    }
}
