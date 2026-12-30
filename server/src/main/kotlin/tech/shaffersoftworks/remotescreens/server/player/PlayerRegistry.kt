package tech.shaffersoftworks.remotescreens.server.player

import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord

/**
 * The saved players in `layout.players`, and the only class that writes them: a Hello's details, pairing to a
 * screen, renaming, removing, and the time a player was last seen. It also answers the token checks.
 *
 * It holds no state of its own; [LayoutRepository] saves every change. Who is connected now is [PlayerHub]'s.
 * See docs/SERVER.md.
 */
class PlayerRegistry(private val layoutRepository: LayoutRepository) {
    /** Every saved player, paired or not. */
    fun players(): List<PlayerRecord> = layoutRepository.layout.value.players

    /** The saved player [deviceId], or null. */
    fun player(deviceId: String): PlayerRecord? = players().firstOrNull { it.deviceId == deviceId }

    /** Whether [hello] may open a session: see [PlayerAuth.mayConnect]. */
    fun mayConnect(hello: PlayerMessage.Hello): Boolean = PlayerAuth.mayConnect(hello, player(hello.deviceId))

    /**
     * Saves what [hello] reports (size, app version, last seen), adding the player when it is new. A player whose
     * token does not match keeps its saved pairing and is not written: then this returns null. Otherwise it
     * returns the saved record, whose screen id is null unless the player is paired and its token matches.
     */
    fun recordHello(hello: PlayerMessage.Hello, nowMs: Long = System.currentTimeMillis()): PlayerRecord? {
        val record = player(hello.deviceId)
        val isTrusted = PlayerAuth.isTrusted(hello.token, record?.tokenHash)

        if (record?.tokenHash != null && !isTrusted) return null

        val capabilities = PlayerCapabilities.from(hello.capabilities)

        val updated = (record ?: PlayerRecord(hello.deviceId, hello.deviceName)).copy(
            widthDp = hello.widthDp,
            heightDp = hello.heightDp,
            appVersion = hello.appVersion,
            isPanel = capabilities.panel,
            canPanelScroll = capabilities.panelScroll,
            hasPanelSignal = capabilities.panelSignal,
            lastSeen = nowMs,
            screenId = if (isTrusted) record?.screenId else null,
            tokenHash = if (isTrusted) record?.tokenHash else null,
        )

        layoutRepository.update { layout ->
            layout.copy(players = layout.players.filterNot { it.deviceId == hello.deviceId } + updated)
        }

        return updated
    }

    /**
     * Pairs [deviceId] with [screenId], renaming it to [name] when one is given and storing [tokenHash] when a new
     * token was issued. False when there is no such screen.
     */
    fun assignScreen(
        deviceId: String,
        screenId: String,
        name: String? = null,
        tokenHash: String? = null,
    ): Boolean {
        if (layoutRepository.layout.value.screens.none { it.id == screenId }) return false

        updatePlayer(deviceId) { player ->
            player.copy(
                screenId = screenId,
                name = name ?: player.name,
                tokenHash = tokenHash ?: player.tokenHash,
            )
        }

        return true
    }

    /** Renames [deviceId] to [name]. */
    fun rename(deviceId: String, name: String) = updatePlayer(deviceId) { it.copy(name = name) }

    /** Notes that [deviceId] was last connected at [nowMs]. */
    fun markSeen(deviceId: String, nowMs: Long = System.currentTimeMillis()) =
        updatePlayer(deviceId) { it.copy(lastSeen = nowMs) }

    /** Forgets [deviceId], its screen and its token. */
    fun remove(deviceId: String) {
        layoutRepository.update { layout ->
            layout.copy(players = layout.players.filterNot { it.deviceId == deviceId })
        }
    }

    /** Whether [token] belongs to a paired player; used for the APK download. */
    fun isTrustedToken(token: String?): Boolean {
        if (token == null) return false

        val tokenHash = PlayerTokens.hash(token)

        return players().any { it.tokenHash == tokenHash && it.screenId != null }
    }

    private fun updatePlayer(deviceId: String, change: (PlayerRecord) -> PlayerRecord) {
        layoutRepository.update { layout ->
            layout.copy(
                players = layout.players.map { player ->
                    if (player.deviceId == deviceId) change(player) else player
                },
            )
        }
    }
}
