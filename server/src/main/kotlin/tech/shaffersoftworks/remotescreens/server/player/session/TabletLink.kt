package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.ServerMessage

/**
 * One tablet as the session helpers see it: who it is ([hello], [device]), what its app can do ([capabilities]),
 * the [page] it shows, and the way to send it a message. It holds no state of its own that changes.
 */
internal class TabletLink(
    /** The Hello the tablet opened its session with. */
    val hello: PlayerMessage.Hello,
    /** What the tablet's app can do, read once from [hello]. */
    val capabilities: PlayerCapabilities,
    private val currentPage: () -> Int,
    private val sender: suspend (ServerMessage) -> Unit,
) {
    /** The tablet's screen size and density, for building documents. */
    val device = Device(widthDp = hello.widthDp, heightDp = hello.heightDp, density = hello.density)

    /** The index of the page the tablet last said it shows. */
    val page: Int get() = currentPage()

    /** Writes one protocol message to the tablet. A closed socket is counted and swallowed. */
    suspend fun send(message: ServerMessage) = sender(message)
}
