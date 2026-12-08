package tech.shaffersoftworks.remotescreens.server.notifications

import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.shared.NotificationButton
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest

/** The log entry for [request], before it is sent. */
fun NotificationRequest.toLogEntry(source: NotificationSource): LoggedNotification = LoggedNotification(
    id = "",
    at = 0,
    kind = if (isAlert) NotificationKind.ALERT else NotificationKind.BANNER,
    source = source,
    title = title,
    message = message,
    level = level,
    icon = icon,
    camera = camera,
    buttons = buttons,
    tag = tag,
    timeout = duration,
    wake = wake,
    request = this,
)

/**
 * The log entry for an alert from `remote_screens.show_alert` or the `remote_screens_alert` event. Its request sends
 * the same alert again through the notification path.
 */
fun Alert.toLogEntry(source: NotificationSource): LoggedNotification {
    val logButtons = buttons.map { button ->
        NotificationButton(title = button.title, service = button.service, data = button.data, action = button.action)
    }

    return LoggedNotification(
        id = "",
        at = 0,
        kind = NotificationKind.ALERT,
        source = source,
        title = title,
        message = message,
        level = level,
        icon = icon,
        camera = camera,
        buttons = logButtons,
        tag = tag,
        timeout = timeout,
        wake = wake,
        request = NotificationRequest(
            title = title,
            message = message,
            targets = targets,
            all = targets.isEmpty(),
            presentation = "alert",
            level = level,
            timeout = timeout,
            wake = wake,
            icon = icon,
            camera = camera,
            buttons = logButtons.take(2),
            tag = tag,
        ),
    )
}

/** The log entry for a spoken announcement of [url], titled [title] when Home Assistant gave one. */
fun announcementLogEntry(title: String?, url: String): LoggedNotification = LoggedNotification(
    id = "",
    at = 0,
    kind = NotificationKind.ANNOUNCEMENT,
    source = NotificationSource.ANNOUNCEMENT,
    title = title?.takeIf { it.isNotBlank() } ?: "Announcement",
    mediaUrl = url,
)
