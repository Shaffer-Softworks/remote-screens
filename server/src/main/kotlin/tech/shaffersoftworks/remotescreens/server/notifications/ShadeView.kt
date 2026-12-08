package tech.shaffersoftworks.remotescreens.server.notifications

import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** One notification as a tablet's shade shows it. */
data class ShadeItem(
    val id: String,
    val title: String,
    val message: String,
    /** "5:38 PM · Alert · Automation". */
    val meta: String,
    val level: String,
    val kind: NotificationKind,
    val icon: String,
    val camera: String?,
    /** Button titles, in order. */
    val buttons: List<String>,
    val isUnread: Boolean,
    val needsYou: Boolean,
    val isExpanded: Boolean,
)

/**
 * What one tablet's shade shows: alerts that still need someone, today's notifications, and the earlier ones, which
 * stay folded until [showOlder]. Built fresh from the [NotificationLog] each time the shade is drawn.
 */
data class ShadeView(
    val needsYou: List<ShadeItem>,
    val today: List<ShadeItem>,
    val older: List<ShadeItem>,
    val unread: Int,
    val showOlder: Boolean,
) {
    val isEmpty: Boolean get() = needsYou.isEmpty() && today.isEmpty() && older.isEmpty()

    companion object {
        /** The shade of [deviceId] from [entries] (its shade entries, newest first) at [now] in [zone]. */
        @Suppress("LongParameterList")
        fun build(
            deviceId: String,
            entries: List<LoggedNotification>,
            i18n: I18n,
            zone: ZoneId,
            now: ZonedDateTime,
            expandedId: String?,
            showOlder: Boolean,
        ): ShadeView {
            val startOfToday = now.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

            val items = entries.map { entry ->
                entry to entry.toShadeItem(
                    deviceId = deviceId,
                    i18n = i18n,
                    zone = zone,
                    isToday = entry.at >= startOfToday,
                    isExpanded = entry.id == expandedId,
                )
            }

            val [waiting, rest] = items.partition { [_, item] -> item.needsYou }
            val [today, older] = rest.partition { [entry, _] -> entry.at >= startOfToday }

            return ShadeView(
                needsYou = waiting.map { it.second },
                today = today.map { it.second },
                older = older.map { it.second },
                unread = items.count { [_, item] -> item.isUnread },
                showOlder = showOlder,
            )
        }

        private fun LoggedNotification.toShadeItem(
            deviceId: String,
            i18n: I18n,
            zone: ZoneId,
            isToday: Boolean,
            isExpanded: Boolean,
        ): ShadeItem {
            val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), zone)
            val whenText = if (isToday) i18n.time(time) else "${i18n.weekday(time)} ${i18n.time(time)}"

            val kindText = when (kind) {
                NotificationKind.BANNER -> i18n.t("ui.shade.banner")
                NotificationKind.ALERT -> i18n.t("ui.shade.alert")
                NotificationKind.ANNOUNCEMENT -> i18n.t("ui.shade.spoken")
            }

            val delivery = delivery(deviceId)

            val outcome = when (delivery?.status) {
                TabletStatus.ACKNOWLEDGED -> i18n.t("ui.shade.acknowledged")
                TabletStatus.PRESSED -> delivery.events.lastOrNull()?.detail
                else -> null
            }

            return ShadeItem(
                id = id,
                title = title,
                message = message,
                meta = listOfNotNull(whenText, kindText, outcome).joinToString(" · "),
                level = level,
                kind = kind,
                icon = icon ?: defaultIcon(),
                camera = camera,
                buttons = buttons.map { it.title },
                isUnread = delivery?.isUnread == true,
                needsYou = needsYou(deviceId),
                isExpanded = isExpanded,
            )
        }

        private fun LoggedNotification.defaultIcon(): String = when {
            kind == NotificationKind.ANNOUNCEMENT -> "volume-high"
            level == "info" -> "bell-ring"
            else -> "alert"
        }
    }
}
