package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import tech.shaffersoftworks.remotescreens.shared.DeviceTelemetry
import tech.shaffersoftworks.remotescreens.shared.TabletMedia

/** What the editor and the integration show about a player. */
@Serializable
data class PlayerStatus(
    val deviceId: String,
    val name: String,
    val screenId: String?,
    @SerialName("online") val isOnline: Boolean,
    val pairingCode: String?,
    val widthDp: Int,
    val heightDp: Int,
    val appVersion: Int,
    val lastSeen: Long,
    @SerialName("awake") val isAwake: Boolean,
    val page: Int,
    val battery: Int?,
    /** `off`, `pinned` or `locked`, as the player reports it; null while offline or from older players. */
    val kiosk: String? = null,
    @SerialName("charging") val isCharging: Boolean? = null,
    /** Wi‑Fi signal level 0–4, or null when unknown. */
    val wifi: Int? = null,
    /** Sensors and diagnostics while the player is online and reports them. */
    val telemetry: DeviceTelemetry? = null,
    /** Epoch milliseconds of the last [telemetry]. */
    val telemetryAt: Long? = null,
    /** The tablet's speaker while it is online and can play media for Home Assistant; null otherwise. */
    val media: TabletMedia? = null,
    /** Whether the app is online and can restart itself, so Home Assistant offers a restart button. */
    val canRestart: Boolean = false,
    /** Whether it is a small panel, not a tablet with the app. The editor then hides what only a tablet does. */
    @SerialName("panel") val isPanel: Boolean = false,
    /** Whether its rows and columns scroll. A panel with older firmware shows only what fits. */
    @SerialName("panelScroll") val canPanelScroll: Boolean = false,
    /** Whether it reports its Wi-Fi signal. A panel with older firmware has no Wi-Fi icon in its top bar. */
    @SerialName("panelSignal") val hasPanelSignal: Boolean = false,
)
