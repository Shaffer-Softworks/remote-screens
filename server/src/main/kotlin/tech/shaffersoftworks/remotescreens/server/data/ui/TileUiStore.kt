package tech.shaffersoftworks.remotescreens.server.data.ui

import java.util.concurrent.ConcurrentHashMap

/**
 * Page UI state keyed by tile id, for what a page shows besides Home Assistant's states.
 * Tiles never touched read as [initial]. Subclasses expose the page's taps as named transitions over [update].
 *
 * Scope: one tablet on one screen. Every store is held by a [PanelUi], which [PanelUiRegistry] keeps per device and
 * screen, so a choice on one tablet never shows on another, nor on a duplicated screen (which keeps its tiles' ids).
 * A card's state is keyed `e:<entity id>`. State lives in memory only: it survives the tablet reconnecting and is gone
 * after an add-on restart.
 */
open class TileUiStore<S : Any>(private val initial: S) {
    private val byTile = ConcurrentHashMap<String, S>()

    /** [tileId]'s state, or [initial] when it has none yet. */
    fun state(tileId: String): S = byTile[tileId] ?: initial

    /** A copy of every tile's state, for one render. */
    fun snapshot(): Map<String, S> = HashMap(byTile)

    /** Atomically replaces [tileId]'s state; [transform] must not touch this store. */
    protected fun update(tileId: String, transform: (S) -> S): S {
        lateinit var updated: S

        byTile.compute(tileId) { _, current ->
            transform(current ?: initial).also { updated = it }
        }

        return updated
    }
}
