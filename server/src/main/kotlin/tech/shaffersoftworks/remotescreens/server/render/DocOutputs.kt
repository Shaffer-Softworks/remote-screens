package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveOverlay
import tech.shaffersoftworks.remotescreens.shared.ActionRef

/**
 * What writing one document leaves behind for the session, beside its bytes: how to compute each variable, the
 * pictures to fetch, the native overlays, the taps whose result can be shown early, what is drawn into the document
 * from an entity, and how often to build it again. Renderers add to it through [DocContext]'s functions.
 */
class DocOutputs {
    /** How to compute each named variable from Home Assistant states. The session runs these to send live values. */
    val bindings = mutableListOf<Binding>()

    /** Bitmaps the session fetches and sends after the document, one per named image. */
    val pictures = mutableListOf<PictureSlot>()

    private val liveOverlays = mutableListOf<LiveOverlay>()

    /**
     * The native views the player draws over the document's boxes (camera video, maps, music search, Energy
     * dashboards, Assist pages), in the order they were registered. See [addOverlay].
     */
    val overlays: List<LiveOverlay> get() = liveOverlays

    /**
     * The editable text fields, by the name of the string the tablet's keyboard writes into, each with the action to
     * run with the typed text as its arg. Sent as `Document.textInputs`; see [DocContext.textInput].
     */
    val textInputs = LinkedHashMap<String, ActionRef>()

    /** Action metadata to the action and the entity it changes. */
    val predicted = LinkedHashMap<String, Pair<ActionRef, String>>()

    /** What of an entity is drawn into the document itself (an icon, a list of modes), and what it was. */
    val drawnDependencies = mutableListOf<Triple<String, (EntityState?) -> String, String>>()

    /** Rebuild after this many seconds (a forecast, a history graph), or 0 for never. */
    var refreshSeconds = 0

    /** Registers [overlay], drawn over the box with its component id, and returns that id. */
    fun addOverlay(overlay: LiveOverlay): Int {
        liveOverlays += overlay

        return overlay.componentId
    }

    /** The overlays of kind [T] so far. The next one of that kind numbers its id after them. */
    inline fun <reified T : LiveOverlay> overlaysOf(): List<T> = overlays.filterIsInstance<T>()

    /** Build again every [seconds]; the shortest interval asked for wins. */
    fun rebuildEvery(seconds: Int) {
        refreshSeconds = if (refreshSeconds == 0) {
            seconds
        } else {
            minOf(refreshSeconds, seconds)
        }
    }
}
