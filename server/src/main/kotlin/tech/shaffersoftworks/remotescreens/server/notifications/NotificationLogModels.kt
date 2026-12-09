package tech.shaffersoftworks.remotescreens.server.notifications

import tech.shaffersoftworks.remotescreens.shared.NOTIFICATION_MAX_DURATION
import tech.shaffersoftworks.remotescreens.shared.NotificationButton
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What kind of thing was sent: a banner, an alert, or an announcement spoken on the tablet's speaker. */
@Serializable
enum class NotificationKind(val wire: String) {
    @SerialName("banner") BANNER("banner"),
    @SerialName("alert") ALERT("alert"),
    @SerialName("announcement") ANNOUNCEMENT("announcement"),
    ;

    companion object {
        fun fromWire(wire: String?): NotificationKind? = entries.firstOrNull { it.wire == wire }
    }
}

/** Who sent it: a Home Assistant automation or service call, the editor's composer, or a spoken announcement. */
@Serializable
enum class NotificationSource {
    @SerialName("automation") AUTOMATION,
    @SerialName("editor") EDITOR,
    @SerialName("announcement") ANNOUNCEMENT,
}

/**
 * Where a notification stands on one tablet. The first four are what [NotificationService] reports when it sends;
 * the rest are what happened after.
 */
@Serializable
enum class TabletStatus(val wire: String) {
    @SerialName("sent") SENT("sent"),
    @SerialName("queued") QUEUED("queued"),
    @SerialName("unsupported") UNSUPPORTED("unsupported"),
    @SerialName("failed") FAILED("failed"),

    /** Not sent: the tablet was offline and the notification does not wait (alerts from `show_alert`, speech). */
    @SerialName("offline") OFFLINE("offline"),
    @SerialName("acknowledged") ACKNOWLEDGED("acknowledged"),
    @SerialName("closed") CLOSED("closed"),

    /** One of its buttons was pressed; the event's detail names it. */
    @SerialName("pressed") PRESSED("pressed"),

    /** A spoken announcement started playing. */
    @SerialName("played") PLAYED("played"),

    /** Queued for a tablet that did not come back in time, or the add-on restarted (the queue is in memory). */
    @SerialName("expired") EXPIRED("expired"),

    /** Queued, then dropped for a newer one: same tag or presentation, or the tablet's queue was full. */
    @SerialName("replaced") REPLACED("replaced"),
    ;

    /** The tablet has it: it was shown or spoken there. */
    val isOnTablet: Boolean get() = this in ON_TABLET

    companion object {
        private val ON_TABLET = setOf(SENT, ACKNOWLEDGED, CLOSED, PRESSED, PLAYED)

        fun fromWire(wire: String): TabletStatus? = entries.firstOrNull { it.wire == wire }
    }
}

private const val MS_PER_SECOND = 1_000L

/**
 * How long a notification waits for an offline tablet: its duration, or [NOTIFICATION_MAX_DURATION] for an alert that
 * waits to be acknowledged. The offline queue and the log use the same rule.
 */
fun offlineTtlMs(isAlert: Boolean, durationSeconds: Int): Long {
    val seconds = if (isAlert && durationSeconds == 0) NOTIFICATION_MAX_DURATION else durationSeconds

    return seconds * MS_PER_SECOND
}

/** One step in a tablet's timeline, such as sent at 5:31 then acknowledged at 5:33. */
@Serializable
data class TabletEvent(
    /** Epoch milliseconds. */
    val at: Long,
    val status: TabletStatus,
    /** The button pressed, or who closed it. */
    val detail: String? = null,
)

/** One tablet's copy of a logged notification. */
@Serializable
data class TabletDelivery(
    val deviceId: String,
    val name: String,
    val status: TabletStatus,
    /** Read in the tablet's shade, or answered there. */
    @SerialName("read") val isRead: Boolean = false,
    /** Taken out of the tablet's shade. The log keeps it. */
    @SerialName("dismissed") val isDismissed: Boolean = false,
    val events: List<TabletEvent> = emptyList(),
) {
    /** Unread in this tablet's shade. */
    val isUnread: Boolean get() = status.isOnTablet && !isRead && !isDismissed
}

/** One notification in the log, with what each tablet did with it. */
@Serializable
data class LoggedNotification(
    val id: String,
    /** Epoch milliseconds when it was sent. */
    val at: Long,
    val kind: NotificationKind,
    val source: NotificationSource,
    val title: String,
    val message: String = "",
    val level: String = "info",
    val icon: String? = null,
    val camera: String? = null,
    val buttons: List<NotificationButton> = emptyList(),
    val tag: String? = null,
    /** Seconds it stays; 0 for an alert that waits to be acknowledged. */
    val timeout: Int = 0,
    val wake: Boolean = false,
    /** What to send again for "Send again"; null for a spoken announcement. */
    val request: NotificationRequest? = null,
    /** The audio of a spoken announcement, to play it again. */
    val mediaUrl: String? = null,
    val deliveries: List<TabletDelivery> = emptyList(),
) {
    /** An alert that stays until someone acknowledges it. */
    val isUntilAcknowledged: Boolean get() = kind == NotificationKind.ALERT && timeout == 0

    fun delivery(deviceId: String): TabletDelivery? = deliveries.firstOrNull { it.deviceId == deviceId }

    /** How long a copy queued for an offline tablet waits, from [at]. */
    val offlineTtlMs: Long get() = offlineTtlMs(isAlert = kind == NotificationKind.ALERT, durationSeconds = timeout)

    /** An alert open on [deviceId] that nobody there has acknowledged yet. */
    fun needsYou(deviceId: String): Boolean {
        val delivery = delivery(deviceId) ?: return false

        return isUntilAcknowledged && delivery.status == TabletStatus.SENT && !delivery.isDismissed
    }
}

/** How the log keeps notifications, and who gets the tablet's shade. */
@Serializable
data class NotificationLogSettings(
    /** Days a notification stays in the log. */
    val retentionDays: Int = DEFAULT_RETENTION_DAYS,
    /** Log announcements spoken on the tablets' speakers. */
    val logAnnouncements: Boolean = true,
    /** Show the pull tab at the top of each tablet that has the shade. */
    val showPullTab: Boolean = true,
    /** Every tablet gets the shade; otherwise only [shadeTablets]. */
    val allTablets: Boolean = true,
    /** Device ids of the tablets that get the shade when [allTablets] is false. */
    val shadeTablets: List<String> = emptyList(),
) {
    fun validated(): NotificationLogSettings = copy(
        retentionDays = retentionDays.coerceIn(MIN_RETENTION_DAYS, MAX_RETENTION_DAYS),
        shadeTablets = shadeTablets.filter { it.isNotBlank() }.distinct(),
    )

    /** Whether [deviceId] shows the pull tab and the shade. */
    fun hasShade(deviceId: String): Boolean = showPullTab && (allTablets || deviceId in shadeTablets)

    companion object {
        const val DEFAULT_RETENTION_DAYS = 7
        const val MIN_RETENTION_DAYS = 1
        const val MAX_RETENTION_DAYS = 90
    }
}

/** A search of the log. Every field left null matches everything. */
data class NotificationQuery(
    val deviceId: String? = null,
    val kind: NotificationKind? = null,
    val level: String? = null,
    /** Epoch milliseconds. */
    val since: Long? = null,
    val search: String? = null,
) {
    fun matches(entry: LoggedNotification): Boolean {
        val text = search?.trim()?.lowercase().orEmpty()

        return (deviceId == null || entry.delivery(deviceId) != null) &&
            (kind == null || entry.kind == kind) &&
            (level == null || entry.level == level) &&
            (since == null || entry.at >= since) &&
            (text.isEmpty() || text in entry.title.lowercase() || text in entry.message.lowercase())
    }
}

/** `GET /notifications/log`. Newest first. */
@Serializable
data class NotificationLogResponse(
    val entries: List<LoggedNotification>,
    val settings: NotificationLogSettings,
)

/** `POST /notifications/read`: marks [ids] read on [tablet], or everything there when [ids] is empty. */
@Serializable
data class MarkReadRequest(
    val tablet: String,
    val ids: List<String> = emptyList(),
)
