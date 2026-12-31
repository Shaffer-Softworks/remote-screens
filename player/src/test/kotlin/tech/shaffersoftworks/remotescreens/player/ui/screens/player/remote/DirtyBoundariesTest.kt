package tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote

import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasurePool
import androidx.compose.remote.core.operations.layout.measure.MeasurePass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class DirtyBoundariesTest {
    private val context = mock<RemoteContext> { on { componentMeasurePool } doReturn ComponentMeasurePool() }
    private val laidOut = mutableListOf<Int>()
    private val root = RootLayoutComponent(ROOT_ID)

    /** A box that, while it is laid out, makes [alsoDirty] need a layout too, as a text with a new value does. */
    private inner class Boundary(id: Int, private val alsoDirty: Component? = null) :
        Component(root, id, NO_ANIMATION, 0f, 0f, BOX_SIZE, BOX_SIZE) {
        override fun layout(context: RemoteContext, measure: MeasurePass) {
            laidOut += componentId
            mNeedsMeasure = false
            alsoDirty?.let(root::registerDirtyBoundary)
        }
    }

    private fun registerThreeWithOneAddedDuringTheLayout() {
        root.registerDirtyBoundary(Boundary(id = 1, alsoDirty = Boundary(id = 3)))
        root.registerDirtyBoundary(Boundary(id = 2))
        // Only the boundaries are dirty, so the library takes its partial pass.
        root.mNeedsMeasure = false
    }

    @Test
    fun theLibraryStillFailsOnItsOwn() {
        registerThreeWithOneAddedDuringTheLayout()

        assertThrows(ConcurrentModificationException::class.java) { root.performPartialLayoutPass(context) }
    }

    @Test
    fun aBoundaryAddedDuringTheLayoutIsLaidOutInTheSamePass() {
        DirtyBoundaries.allowChangesWhileMeasuring(root)
        registerThreeWithOneAddedDuringTheLayout()

        root.performPartialLayoutPass(context)

        assertEquals(listOf(1, 2, 3), laidOut)
        assertFalse(root.needsMeasure())
    }

    @Test
    fun boundariesThatWereAlreadyDirtyAreKept() {
        registerThreeWithOneAddedDuringTheLayout()
        DirtyBoundaries.allowChangesWhileMeasuring(root)

        root.performPartialLayoutPass(context)

        assertEquals(listOf(1, 2, 3), laidOut)
    }

    private companion object {
        const val ROOT_ID = 100
        const val NO_ANIMATION = -1
        const val BOX_SIZE = 10f
    }
}
