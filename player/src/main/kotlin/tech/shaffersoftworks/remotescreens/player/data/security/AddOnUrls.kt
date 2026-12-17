package tech.shaffersoftworks.remotescreens.player.data.security

import tech.shaffersoftworks.remotescreens.player.data.preferences.PinnedAddOn

/**
 * A URL on the add-on at [server] (`host:port`, the plain port). With [pinned] it is `wss` or `https` on the TLS
 * port, else `ws` or `http` on [server] as it is.
 */
fun addOnUrl(
    server: String,
    pinned: PinnedAddOn?,
    path: String,
    isWebSocket: Boolean,
): String {
    if (pinned == null) {
        val scheme = if (isWebSocket) "ws" else "http"

        return "$scheme://$server$path"
    }

    val scheme = if (isWebSocket) "wss" else "https"

    return "$scheme://${hostOf(server)}:${pinned.port}$path"
}

/** The host of `host:port`, keeping a bracketed IPv6 address whole. */
fun hostOf(server: String): String {
    val address = server.substringBefore('/')

    return if (address.startsWith("[")) {
        address.substringBefore(']') + "]"
    } else {
        address.substringBefore(':')
    }
}
