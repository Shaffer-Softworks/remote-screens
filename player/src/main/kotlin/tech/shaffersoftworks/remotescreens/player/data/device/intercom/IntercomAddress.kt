package tech.shaffersoftworks.remotescreens.player.data.device.intercom

import tech.shaffersoftworks.remotescreens.player.data.preferences.PinnedAddOn
import tech.shaffersoftworks.remotescreens.player.data.security.hostOf
import tech.shaffersoftworks.remotescreens.shared.Protocol

/**
 * The signaling socket on [port] of the add-on this player already talks to (normally on 8100). With [pinned], the
 * same add-on's intercom TLS port instead, which only the pinned key passes.
 */
internal fun intercomSignalingUrl(
    playerServer: String,
    port: Int = Protocol.INTERCOM_PORT,
    pinned: PinnedAddOn? = null,
): String {
    val host = hostOf(playerServer)

    return if (pinned != null) "wss://$host:${pinned.intercomPort}/webrtc" else "ws://$host:$port/webrtc"
}

/** A station id unique to this tablet. RPI's 8-character prefix can collide; the full device id cannot. */
internal fun intercomClientId(deviceId: String): String = "station-$deviceId"
