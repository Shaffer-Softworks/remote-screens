package tech.shaffersoftworks.remotescreens.server.esp32

import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.player.PlayerHub

/** The bridges as the players that [hub] serves. */
class HubEsp32Players(private val hub: PlayerHub, private val layoutRepository: LayoutRepository) : Esp32Players {
    override fun hasScreen(screenId: String): Boolean = layoutRepository.layout.value.screens.any { it.id == screenId }

    override suspend fun adopt(deviceId: String, screenId: String, name: String): Boolean {
        // Without a session there is nobody to give the token to.
        val isWaiting = hub.playerStatuses().any { it.deviceId == deviceId && it.pairingCode != null }

        return isWaiting && hub.assignScreen(codeOrDeviceId = deviceId, screenId = screenId, name = name)
    }

    override suspend fun setBoardAway(deviceId: String, isAway: Boolean) =
        hub.notifications.setBoardAway(deviceId, isAway)

    override suspend fun remove(deviceId: String) = hub.removePlayer(deviceId)
}
