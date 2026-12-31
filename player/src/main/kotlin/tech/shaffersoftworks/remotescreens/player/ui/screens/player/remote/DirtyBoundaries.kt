@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote

import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.player.view.RemoteComposePlayer
import timber.log.Timber

/**
 * Lets a document add a relayout boundary while the library lays out the ones it already has.
 *
 * [RootLayoutComponent.performPartialLayoutPass] walks its list of dirty boundaries and measures each one. A text or
 * a size that changes while it is measured adds another boundary to that list, the walk throws
 * [ConcurrentModificationException], and the player draws a red triangle until the next document. A check before the
 * draw is not enough: the paint applies new values itself, so a boundary can turn dirty after that check.
 */
internal object DirtyBoundaries {
    /** Call for each newly loaded document, before its first draw. */
    fun allowChangesWhileMeasuring(player: RemoteComposePlayer) {
        val root = runCatching { player.document.document.rootLayoutComponent }.getOrNull() ?: return

        allowChangesWhileMeasuring(root)
    }

    fun allowChangesWhileMeasuring(root: RootLayoutComponent) {
        runCatching {
            val field = RootLayoutComponent::class.java.getDeclaredField("mDirtyBoundaries")
            field.isAccessible = true
            val boundaries = GrowingList<Component>()
            (field.get(root) as? List<*>)?.filterIsInstanceTo(boundaries, Component::class.java)
            field.set(root, boundaries)
        }.onFailure { error -> Timber.w(error, "Could not replace the document's list of dirty boundaries") }
    }
}

/**
 * A list whose iterator also visits what is added during the walk. The library never adds a boundary that is already
 * listed, so the walk ends.
 */
private class GrowingList<T> : ArrayList<T>() {
    override fun iterator(): MutableIterator<T> = object : MutableIterator<T> {
        private var nextIndex = 0

        override fun hasNext(): Boolean = nextIndex < size

        override fun next(): T {
            if (!hasNext()) throw NoSuchElementException()

            return get(nextIndex++)
        }

        override fun remove() {
            removeAt(--nextIndex)
        }
    }
}
