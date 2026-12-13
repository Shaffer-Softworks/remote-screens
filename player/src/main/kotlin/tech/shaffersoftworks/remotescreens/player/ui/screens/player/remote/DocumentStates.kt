@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote

import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.managers.StateLayout
import androidx.compose.remote.player.view.RemoteComposePlayer

/**
 * Puts every [StateLayout] of a newly loaded document straight on the state its variable names, with no transition.
 *
 * A [StateLayout] starts on state 0 whatever its variable holds. On its first paint it sees the variable (the page
 * baked into the document, then `USER:page`) and animates from state 0, so a rebuilt main document on any page but
 * the first drew the home page fading out under the current page for about 200 ms after the covered swap raised it.
 */
internal object DocumentStates {
    /**
     * Opens a newly loaded document: sets [PAGE_VARIABLE] to [page] when [setsPage] (the main slot), then settles
     * every state layout on the state its variable names.
     */
    fun open(player: RemoteComposePlayer, page: Int, setsPage: Boolean) {
        if (setsPage) player.setUserLocalInt(PAGE_VARIABLE, page)

        settle(player)
    }

    fun settle(player: RemoteComposePlayer) {
        val root = runCatching { player.document.document.rootLayoutComponent }.getOrNull() ?: return
        val state = remoteContextOf(player)?.mRemoteComposeState ?: return

        settle(root) { indexId -> state.getInteger(indexId) }
    }

    /** Settles each [StateLayout] under [root] on the state [stateOf] returns for its index variable. */
    fun settle(root: Component, stateOf: (Int) -> Int) {
        walk(root) { component ->
            val layout = component as? StateLayout ?: return@walk
            val indexId = layout.indexId

            if (indexId == 0) return@walk

            val index = stateOf(indexId)

            if (!layout.inTransition && layout.currentLayoutIndex == index && layout.previousLayoutIndex == index) {
                return@walk
            }

            layout.previousLayoutIndex = index
            layout.currentLayoutIndex = index
            layout.measuredLayoutIndex = index
            layout.inTransition = false
            layout.hideLayoutsOtherThan(index)
            layout.invalidateMeasure()
        }
    }

    private fun walk(component: Component, visit: (Component) -> Unit) {
        val seen = HashSet<Component>()

        fun descend(current: Component) {
            if (!seen.add(current)) return

            visit(current)

            for (operation in current.mList) {
                val nested = operation as? Component ?: continue
                descend(nested)
            }

            val laidOut = (current as? LayoutComponent)?.childrenComponents ?: return

            for (child in laidOut) descend(child)
        }

        descend(component)
    }
}
