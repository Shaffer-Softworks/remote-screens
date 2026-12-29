package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.util.concurrent.ConcurrentHashMap

/**
 * The document shown in each [Slot] of one tablet, the revision counter they share, and the lock that keeps two
 * builds from running at once. A tap names a slot and a revision; it is acted on only while that slot still shows
 * that revision.
 *
 * [SessionDocument] installs documents; the session and its helpers read them and close slots.
 */
internal class SlotDocuments {
    private val shown = ConcurrentHashMap<Slot, ShownDocument>()
    private val buildLock = Mutex()
    private val sendLock = Mutex()
    private var lastRevision = 0

    /** The document in [slot], or null when it is empty. */
    operator fun get(slot: Slot): ShownDocument? = shown[slot]

    /** Every shown document, as a copy that may be iterated while slots change. */
    fun all(): List<ShownDocument> = shown.values.toList()

    /** Whether [document] is still the one in its slot: a rebuild or close replaces it. */
    fun isShowing(document: ShownDocument): Boolean = shown[document.slot] === document

    /**
     * Puts a new document in [slot] with the next revision, and returns it. With [keepsSentPictures], the new
     * document remembers which bitmaps the replaced one already sent: the player keeps every bitmap across a
     * document swap, so sending them again only makes it decode every picture on the screen at once.
     */
    fun install(
        slot: Slot,
        renderedDoc: RenderedDoc,
        builder: suspend () -> RenderedDoc?,
        sentVars: Map<String, VarValue>,
        keepsSentPictures: Boolean = true,
    ): ShownDocument {
        val document = ShownDocument(slot = slot, renderedDoc = renderedDoc, builder = builder)
        document.revision = ++lastRevision
        document.sentVars = sentVars

        val replaced = shown[slot]

        if (keepsSentPictures && replaced != null) {
            document.keepSentPicturesOf(replaced)
        }

        shown[slot] = document

        return document
    }

    /** Empties [slot]; returns what it held. */
    fun remove(slot: Slot): ShownDocument? = shown.remove(slot)

    /** Empties every slot. Revisions keep counting up. */
    fun clear() = shown.clear()

    /** Runs [build] while no other build for this tablet runs. */
    suspend fun <T> build(build: suspend () -> T): T = buildLock.withLock { build() }

    /**
     * Runs [send], which installs a document and sends it, while no other does. Two at once could arrive in the other
     * order: the player would show the older one, whose every tap is ignored.
     */
    suspend fun <T> inOrder(send: suspend () -> T): T = sendLock.withLock { send() }
}
