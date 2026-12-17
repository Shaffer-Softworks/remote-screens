package tech.shaffersoftworks.remotescreens.player.data.device.intercom

/** The open signaling socket. Production uses the player's Ktor client; tests feed frames by hand. */
interface SignalingLink {
    /** Opens [url] with this tablet's player [token] as its bearer, which the add-on requires on port 8766. */
    suspend fun conversation(
        url: String,
        token: String,
        block: suspend SignalingConversation.() -> Unit,
    )
}

interface SignalingConversation {
    suspend fun send(text: String)
    suspend fun receive(): String?
}
