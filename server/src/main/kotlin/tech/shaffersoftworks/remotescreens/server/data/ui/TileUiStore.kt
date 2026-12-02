package tech.shaffersoftworks.remotescreens.server.data.ui

import java.util.concurrent.ConcurrentHashMap

/**
 * Page UI state keyed by tile id, for what a page shows besides Home Assistant's states.
 * Tiles never touched read as [initial]. Subclasses expose the page's taps as named transitions over [update].
 *
 * Scope: each store is a single instance for the whole add-on, held by `RenderDataRepository`. It is not per
 * tablet: every tablet showing the same screen shares the state of that screen's tiles, so a room chosen on one
 * tablet is chosen on the others after their next rebuild. A card's state is keyed `e:<entity id>` and is shared
 * by every tablet that opens that entity's card. State lives in memory only and is gone after an add-on restart.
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
