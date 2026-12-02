package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.player.PlayerSessionContext
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.VarValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared mutable state and hooks that [SessionDocument], [SessionMedia], and [SessionLifecycle] use.
 * Implemented by [tech.shaffersoftworks.remotescreens.server.player.PlayerSession].
 *
 * The bridge between the public [tech.shaffersoftworks.remotescreens.server.player.PlayerSession] and the helpers
 * it was split into: they read and change the session's state through this interface, so that state stays private
 * on the public type. It is a stopgap and will be removed in Phase 5.
 */
internal interface SessionHost {
    val context: PlayerSessionContext
    val hello: PlayerMessage.Hello
    val device: Device
    val supportsDeflate: Boolean
    val supportsVideo: Boolean
    val supportsMap: Boolean
    val supportsMusicSearch: Boolean
    val supportsCalendarDialogs: Boolean
    val supportsEnergyDashboard: Boolean
    val supportsAssist: Boolean
    val supportsIntercom: Boolean
    val intercomView: IntercomView
    val buildMutex: Mutex
    val shownDocuments: ConcurrentHashMap<Slot, ShownDocument>
    val jobs: MutableList<Job>
    val newPairingCode: () -> String
    val features: List<String>

    var lastRevision: Int
    var themeId: String
    var palette: Palette
    var pairingCode: String?
    var screenId: String?
    var previewScreen: Screen?
    var previewJob: Job?
    var currentAlert: Alert?
    /** The page the tablet last reported, baked into rebuilt main documents so they do not flash home. */
    val page: Int

    /** The screen this tablet is showing, including an editor preview when one is active. */
    fun screen(): Screen?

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
