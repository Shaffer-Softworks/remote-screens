package tech.shaffersoftworks.remotescreens.player.data.device.intercom

import tech.shaffersoftworks.remotescreens.shared.Protocol

/** The signaling socket on [port] of the add-on this player already talks to (normally on 8100). */
internal fun intercomSignalingUrl(
    playerServer: String,
    port: Int = Protocol.INTERCOM_PORT,
): String {
    val host = playerServer.substringBefore('/').substringBefore(':')

    return "ws://$host:$port/webrtc"
}

/** A station id unique to this tablet. RPI's 8-character prefix can collide; the full device id cannot. */
internal fun intercomClientId(deviceId: String): String = "station-$deviceId"
