package tech.shaffersoftworks.remotescreens.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

const val NOTIFICATION_MAX_DURATION = 3600
private const val MAX_TITLE_LENGTH = 100
private const val MAX_MESSAGE_LENGTH = 500
private const val MAX_BUTTON_TITLE_LENGTH = 60

/** How a notification is shown. [wire] is the `presentation` string in a [NotificationRequest]. */
enum class NotificationPresentation(val wire: String) {
    /** A strip at the top of the page that closes itself. */
    BANNER("banner"),

    /** A full alert over the page, with buttons; a timeout of 0 keeps it until acknowledged. */
    ALERT("alert"),
    ;

    companion object {
        fun fromWire(wire: String): NotificationPresentation? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * What happened to a notification for one tablet. [wire] is the `status` string in a [NotificationDelivery].
 */
enum class DeliveryStatus(val wire: String) {
    /** Dispatched on the live connection. Not proof that it was shown or read. */
    SENT("sent"),

    /** The tablet is offline; the add-on sends it on reconnect, within the notification TTL. */
    QUEUED("queued"),

    /** The tablet's app is too old to show this notification. */
    UNSUPPORTED("unsupported"),

    /** Sending on the live connection failed. */
    FAILED("failed"),
}

/** Immediate local delivery. Empty targets are invalid unless all is explicitly true. */
@Serializable
data class NotificationRequest(
    val title: String,
    val message: String = "",
    val targets: List<String> = emptyList(),
    val all: Boolean = false,
    val presentation: String = "banner",
    val level: String = "info",
    val timeout: Int? = null,
    val wake: Boolean = false,
    val icon: String? = null,
    val camera: String? = null,
    val buttons: List<NotificationButton> = emptyList(),
    val tag: String? = null,
) {
    /** [presentation] as a type; null for a string [validate] rejects. */
    val presentationKind: NotificationPresentation? get() = NotificationPresentation.fromWire(presentation)

    val isAlert: Boolean get() = presentationKind == NotificationPresentation.ALERT

    val duration: Int get() = timeout ?: if (presentationKind == NotificationPresentation.BANNER) 10 else 30

    fun validate() {
        require(title.isNotBlank() && title.length <= MAX_TITLE_LENGTH) { "Title must contain 1–100 characters" }
        require(message.length <= MAX_MESSAGE_LENGTH) { "Message must be at most 500 characters" }
        require(presentationKind != null) { "Presentation must be banner or alert" }
        require(level in setOf("info", "warning", "danger")) { "Invalid level" }
        require(all.xor(targets.isNotEmpty())) { "Choose targets or explicitly select all" }
        require(targets.all { it.isNotBlank() }) { "Invalid target" }

        val isBanner = presentationKind == NotificationPresentation.BANNER

        require(duration in 0..NOTIFICATION_MAX_DURATION && (!isBanner || duration > 0)) {
            "Invalid timeout"
        }

        require(camera == null || (isAlert && camera.startsWith("camera."))) {
            "Cameras are supported only on alerts"
        }

        val validButtons = buttons.all { it.title.isNotBlank() && it.title.length <= MAX_BUTTON_TITLE_LENGTH }

        require(buttons.size <= 2 && validButtons) {
            "Provide up to two labeled buttons"
        }

        require(buttons.all { it.service == null || it.service.matches(Regex("[a-z0-9_]+\\.[a-z0-9_]+")) }) {
            "Button services must use domain.service"
        }
    }
}

@Serializable
data class NotificationButton(
    val title: String,
    val service: String? = null,
    val data: JsonObject? = null,
    val action: String? = null,
)

/**
 * Per-tablet delivery row. `sent` means dispatched on the live connection (not displayed or read).
 * `queued` means the tablet was offline and the add-on will flush within the notification TTL on reconnect.
 */
@Serializable
data class NotificationDelivery(val deviceId: String, val name: String, val status: String) {
    constructor(deviceId: String, name: String, status: DeliveryStatus) : this(
        deviceId = deviceId,
        name = name,
        status = status.wire,
    )
}

@Serializable
data class NotificationResult(val devices: List<NotificationDelivery>)
