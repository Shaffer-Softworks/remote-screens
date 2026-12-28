package tech.shaffersoftworks.remotescreens.server.routes.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import tech.shaffersoftworks.remotescreens.server.player.PlayerStatus
import tech.shaffersoftworks.remotescreens.server.render.PanelSupport
import tech.shaffersoftworks.remotescreens.shared.MediaAction
import tech.shaffersoftworks.remotescreens.shared.ScreenSettings
import tech.shaffersoftworks.remotescreens.shared.ServerMessage

@Serializable
data class ServerInfoResponse(
    val version: String,
    @SerialName("demo") val isDemo: Boolean,
    @SerialName("connected") val isConnected: Boolean,
    val language: String,
    val haVersion: String,
    val locationName: String,
    /** The version of the player app the add-on can hand out, or null when it has none. */
    val playerApp: String? = null,
    /** True when Home Assistant has loaded the Remote Screens integration (always true in demo). */
    @SerialName("integrationInstalled") val isIntegrationInstalled: Boolean = false,
    /** Whether ESP32 panels can be added: only where the bridge program is. */
    @SerialName("esp32Panels") val hasEsp32Panels: Boolean = false,
    /** What the players with [PlayerStatus.isPanel] can draw. */
    val panelSupport: PanelSupport? = null,
)

@Serializable
data class EntityResponse(
    val entityId: String,
    val name: String,
    val state: String,
    val domain: String,
    val area: String?,
    val icon: String?,
    val unit: String?,
    /** `#RRGGBB` from the entity's `rgb_color`, when Home Assistant sends one. */
    val rgb: String? = null,
)

/** What the editor's canvas shows on a free-form page besides the listed entities, see [ReadingsResponse]. */
@Serializable
data class ReadingsRequest(
    val templates: Set<String> = emptySet(),
    val entityIds: Set<String> = emptySet(),
    /** The attributes to read of each entity. */
    val attributes: Map<String, Set<String>> = emptyMap(),
)

/** The readings of a [ReadingsRequest]. What Home Assistant has no value for is left out. */
@Serializable
data class ReadingsResponse(
    /** The rendered text by template. Only the templates of saved screens are rendered. */
    val templates: Map<String, String>,
    /** The state by entity, also of entities the registry hides. */
    val states: Map<String, String>,
    /** The attributes' text by entity, then by attribute. */
    val attributes: Map<String, Map<String, String>>,
)

@Serializable
data class AreaResponse(val id: String, val name: String)

@Serializable
data class AdoptPlayerRequest(val screenId: String, val name: String? = null, val code: String? = null)

@Serializable
data class RenamePlayerRequest(val name: String)

@Serializable
data class BackgroundImageResponse(val backgroundImage: String)

@Serializable
data class OpenPageRequest(val page: String, val targets: List<String> = emptyList())

@Serializable
data class TargetsRequest(val targets: List<String> = emptyList())

/** For the tablets' speakers: [url] to play or announce, or [volume] (0 to 1) and [isMuted] to set. */
@Serializable
data class MediaRequest(
    val action: MediaAction,
    val targets: List<String> = emptyList(),
    val url: String? = null,
    val title: String? = null,
    val volume: Float? = null,
    @SerialName("muted") val isMuted: Boolean? = null,
) {
    /** What the tablets are sent, or null when [action] needs a web address and [url] is not one. */
    fun command(): ServerMessage.Media? {
        val needsUrl = action == MediaAction.PLAY || action == MediaAction.ANNOUNCE
        val isWebAddress = url != null && (url.startsWith("http://") || url.startsWith("https://"))

        return ServerMessage.Media(
            action = action,
            url = url,
            title = title,
            volume = volume?.coerceIn(0f, 1f),
            isMuted = isMuted,
        ).takeUnless { needsUrl && !isWebAddress }
    }
}

@Serializable
data class IntegrationScreenResponse(
    val id: String,
    val name: String,
    val settings: ScreenSettings,
    val pages: List<String>,
    val players: List<PlayerStatus>,
)

@Serializable
data class ErrorResponse(val error: String)

/** What the editor asks for a QR enrollment code. The Wi-Fi password only goes into the code; it is never stored. */
@Serializable
data class EnrollmentRequest(
    val wifiSsid: String? = null,
    val wifiPassword: String? = null,
    /** `WPA`, `WEP` or `NONE`. */
    val wifiSecurity: String? = null,
    /** The add-on's address as tablets reach it, when the one it finds by itself is wrong. */
    val host: String? = null,
)

@Serializable
data class EnrollmentResponse(
    /** The JSON to put in the QR code. */
    val provisioning: String,
    val downloadUrl: String,
    /** Epoch milliseconds after which the code no longer downloads the app. */
    val expiresAt: Long,
)
