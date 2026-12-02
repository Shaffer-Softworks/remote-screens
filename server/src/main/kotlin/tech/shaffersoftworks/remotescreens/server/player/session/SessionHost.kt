package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.player.PlayerSessionContext
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities

/**
 * What [SessionDocument], [SessionMedia], [SessionLifecycle] and [SessionBanner] read from their
 * [tech.shaffersoftworks.remotescreens.server.player.PlayerSession]: the tablet, its socket, its live values, and the
 * objects that own its state ([SlotDocuments], [ShownScreen], [AlertState]).
 *
 * It holds no state of its own and nothing on it can be set: each piece of session state has one owner, and only
 * that owner's functions change it. Still to come: narrow constructor arguments for each helper, then this goes.
 * See docs/SERVER.md.
 */
internal interface SessionHost {
    val context: PlayerSessionContext
    val hello: PlayerMessage.Hello
    val device: Device
    val capabilities: PlayerCapabilities
    val intercomView: IntercomView
    val slots: SlotDocuments
    val newPairingCode: () -> String
    val features: List<String>

    /** Paired or pairing, preview and theme; [SessionLifecycle] changes it. */
    val screenState: ShownScreen
    val alerts: AlertState
    /** The page the tablet last reported, baked into rebuilt main documents so they do not flash home. */
    val page: Int

    /** Writes one protocol message to the tablet. A closed socket is counted and swallowed. */
    suspend fun send(message: ServerMessage)

    /** 1 when Home Assistant is connected, otherwise 0, for the connection indicator. */
    fun connectionVar(): VarValue

    /** Tablet battery and Wi-Fi for the top bar. */
    fun deviceStatusVars(): List<VarValue>

    /**
     * The state Home Assistant is expected to report after [ref], or null when that next state
     * cannot be told.
     */
    fun predictState(ref: ActionRef, entity: EntityState): EntityState?

    /**
     * States the tablet should paint. Pending setpoint and fan overlays stand in for Home Assistant
     * attributes that have not caught up, so a new card or a full var send cannot flash the pre-tap value.
     */
    fun displayStates(): Map<String, EntityState>
}
