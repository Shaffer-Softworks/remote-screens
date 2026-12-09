package tech.shaffersoftworks.remotescreens.server.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.time.Duration.Companion.days

private const val LOG_FILE_NAME = "notifications.json"
private const val MAX_ENTRIES = 1_000

/** How long after an announcement was sent a tablet's "now announcing" still counts as playing it. */
private const val PLAYED_WINDOW_MS = 10L * 60L * 1_000L

/** Who a notification goes to, as [NotificationLog.record] lists them before anything is sent. */
data class Recipient(val deviceId: String, val name: String)

/**
 * Every notification, alert and spoken announcement sent to the tablets, and what each tablet did with it, kept for
 * [NotificationLogSettings.retentionDays]. The editor's Notifications tab reads it, and each tablet's shade is built
 * from its own copies.
 *
 * Saved beside the layouts in `notifications.json`, written to a temporary file first and moved into place, so a
 * power cut never leaves half a file. With no [dataDir] it lives in memory only. Every change bumps [revision], so
 * the tablets can refresh their pull tab and an open shade.
 */
class NotificationLog(
    dataDir: File? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val logger = LoggerFactory.getLogger(NotificationLog::class.java)
    private val file = dataDir?.let { File(it, LOG_FILE_NAME) }
    private val lock = Any()
    private var entries: List<LoggedNotification>
    private var currentSettings: NotificationLogSettings
    private val _revision = MutableStateFlow(0L)

    /** Counts changes. Collect it to hear about every one. */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    init {
        val stored = load()
        currentSettings = stored.settings.validated()
        // The offline queue lives in memory, so nothing queued before a restart will be delivered.
        entries = stored.entries.map { entry -> entry.withQueuedSettled(at = clock(), detail = RESTARTED) }
    }

    val settings: NotificationLogSettings get() = synchronized(lock) { currentSettings }

    /** Saves [settings] and drops what is now older than its retention. Returns what was saved. */
    fun updateSettings(settings: NotificationLogSettings): NotificationLogSettings = change {
        currentSettings = settings.validated()
        entries = pruned(entries)
        currentSettings
    }

    /** Logs a new notification going to [recipients], none of them sent yet, and returns its id. */
    fun record(entry: LoggedNotification, recipients: List<Recipient> = emptyList()): String = change {
        val id = entry.id.ifBlank { UUID.randomUUID().toString() }
        val at = clock()

        val deliveries = recipients.map { recipient ->
            TabletDelivery(deviceId = recipient.deviceId, name = recipient.name, status = TabletStatus.QUEUED)
        }

        entries = pruned(listOf(entry.copy(id = id, at = at, deliveries = deliveries)) + entries)
        id
    }

    /**
     * Records [status] for [deviceId]'s copy of [id] and adds it to that tablet's timeline. A tablet the entry does not
     * list yet is added under [name]. Answering it (acknowledge, close, a button) counts as reading it, except that
     * closing an alert that waits to be acknowledged only adds to the timeline: it still needs someone, in the shade.
     */
    fun update(
        id: String,
        deviceId: String,
        status: TabletStatus,
        detail: String? = null,
        name: String = deviceId,
    ) {
        change {
            entries = entries.map { entry ->
                if (entry.id != id) return@map entry

                val event = TabletEvent(at = clock(), status = status, detail = detail)
                val existing = entry.delivery(deviceId)
                val keepsWaiting = status == TabletStatus.CLOSED && existing != null && entry.needsYou(deviceId)
                val isAnswer = status in ANSWERS && !keepsWaiting

                val delivery = existing?.copy(
                    status = if (keepsWaiting) existing.status else status,
                    isRead = existing.isRead || isAnswer,
                    events = existing.events + event,
                ) ?: TabletDelivery(
                    deviceId = deviceId,
                    name = name,
                    status = status,
                    isRead = isAnswer,
                    events = listOf(event),
                )

                entry.copy(deliveries = entry.deliveries.filterNot { it.deviceId == deviceId } + delivery)
            }
        }
    }

    /**
     * Records [status] (expired or replaced) for [deviceId]'s copy of [id] when that copy is still queued. A copy that
     * was delivered, or that the log already found expired, keeps what it has.
     */
    fun settleQueued(id: String, deviceId: String, status: TabletStatus) {
        val isQueued = entry(id)?.delivery(deviceId)?.status == TabletStatus.QUEUED

        if (!isQueued) return

        change {
            entries = entries.map { entry ->
                if (entry.id != id) return@map entry

                entry.copy(
                    deliveries = entry.deliveries.map { delivery ->
                        if (delivery.deviceId != deviceId || delivery.status != TabletStatus.QUEUED) {
                            delivery
                        } else {
                            delivery.settled(status = status, at = clock())
                        }
                    },
                )
            }
        }
    }

    /** Marks the latest announcement [deviceId] was sent in the last few minutes as played there. */
    fun markAnnouncementPlayed(deviceId: String) {
        val now = clock()

        val announcement = synchronized(lock) {
            entries.firstOrNull { entry ->
                entry.kind == NotificationKind.ANNOUNCEMENT && now - entry.at <= PLAYED_WINDOW_MS &&
                    entry.delivery(deviceId)?.status == TabletStatus.SENT
            }
        } ?: return

        update(id = announcement.id, deviceId = deviceId, status = TabletStatus.PLAYED)
    }

    /** Marks [ids] read on [deviceId], or everything there when [ids] is empty. Returns how many changed. */
    fun markRead(deviceId: String, ids: Collection<String> = emptyList()): Int = changeDeliveries(deviceId, ids) {
        it.takeIf { delivery -> !delivery.isRead }?.copy(isRead = true)
    }

    /**
     * Takes [ids] out of [deviceId]'s shade, or everything except alerts still waiting to be acknowledged when [ids]
     * is empty. Returns how many changed.
     */
    fun dismiss(deviceId: String, ids: Collection<String> = emptyList()): Int {
        val waiting = synchronized(lock) {
            if (ids.isEmpty()) entries.filter { it.needsYou(deviceId) }.map { it.id }.toSet() else emptySet()
        }

        return changeDeliveries(deviceId, ids, skip = waiting) { delivery ->
            delivery.takeIf { !it.isDismissed }?.copy(isDismissed = true, isRead = true)
        }
    }

    /** Removes [id] from the log and from every shade. Returns what was removed. */
    fun remove(id: String): LoggedNotification? = change {
        val removed = entries.firstOrNull { it.id == id }
        entries = entries.filterNot { it.id == id }
        removed
    }

    /** Removes everything. */
    fun clear() {
        change { entries = emptyList() }
    }

    fun entry(id: String): LoggedNotification? = synchronized(lock) { entries.firstOrNull { it.id == id } }

    /** Entries that match [query], newest first, after dropping what is past retention. */
    fun list(query: NotificationQuery = NotificationQuery()): List<LoggedNotification> {
        prune()

        return synchronized(lock) { entries.filter(query::matches) }
    }

    /** What [deviceId] shows in its shade: entries it has that it has not dismissed, newest first. */
    fun shade(deviceId: String): List<LoggedNotification> = list(NotificationQuery(deviceId = deviceId))
        .filter { entry ->
            val delivery = entry.delivery(deviceId)

            delivery != null && delivery.status.isOnTablet && !delivery.isDismissed
        }

    /** Entries unread on [deviceId]. */
    fun unread(deviceId: String): List<LoggedNotification> = shade(deviceId).filter {
        it.delivery(deviceId)?.isUnread == true
    }

    /** Drops what is older than the retention, and marks queued copies past their time to live expired. */
    fun prune() {
        val isStale = synchronized(lock) { tidied(entries) != entries }

        if (isStale) change { entries = tidied(entries) }
    }

    private fun changeDeliveries(
        deviceId: String,
        ids: Collection<String>,
        skip: Set<String> = emptySet(),
        transform: (TabletDelivery) -> TabletDelivery?,
    ): Int {
        var changed = 0

        change {
            entries = entries.map { entry ->
                val delivery = entry.delivery(deviceId)
                val isPicked = (ids.isEmpty() || entry.id in ids) && entry.id !in skip
                val next = delivery?.takeIf { isPicked && it.status.isOnTablet }?.let(transform)

                if (next == null) {
                    entry
                } else {
                    changed++
                    entry.copy(deliveries = entry.deliveries.map { if (it.deviceId == deviceId) next else it })
                }
            }
        }

        return changed
    }

    /**
     * [list] pruned, with every copy still queued past its time to live marked expired at the moment it expired. The
     * queue drops such a copy only when that tablet reconnects or gets something new, so the log does not wait for it.
     */
    private fun tidied(list: List<LoggedNotification>): List<LoggedNotification> {
        val now = clock()

        return pruned(list).map { entry ->
            val expiresAt = entry.at + entry.offlineTtlMs

            if (now - entry.at > entry.offlineTtlMs) entry.withQueuedSettled(at = expiresAt) else entry
        }
    }

    private fun pruned(list: List<LoggedNotification>): List<LoggedNotification> {
        val oldest = clock() - currentSettings.retentionDays.days.inWholeMilliseconds

        return list.filter { it.at >= oldest }.take(MAX_ENTRIES)
    }

    /** Runs [block] under the lock, saves, and tells the tablets. */
    private fun <T> change(block: () -> T): T {
        val result = synchronized(lock) {
            val value = block()
            save(StoredLog(settings = currentSettings, entries = entries))
            value
        }

        _revision.value += 1

        return result
    }

    private fun load(): StoredLog {
        val source = file?.takeIf { it.exists() } ?: return StoredLog()

        return runCatching { JSON.decodeFromString(StoredLog.serializer(), source.readText()) }
            .getOrElse { error ->
                val aside = File(source.parentFile, "$LOG_FILE_NAME.unreadable")
                source.copyTo(aside, overwrite = true)
                logger.warn("{} could not be read ({}); kept it as {}", LOG_FILE_NAME, error.message, aside)
                StoredLog()
            }
    }

    private fun save(log: StoredLog) {
        val target = file ?: return

        runCatching {
            target.parentFile?.mkdirs()
            val temporaryFile = File(target.parentFile, "$LOG_FILE_NAME.tmp")
            temporaryFile.writeText(JSON.encodeToString(StoredLog.serializer(), log))

            Files.move(
                temporaryFile.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        }.onFailure { error -> logger.warn("Could not save {}: {}", LOG_FILE_NAME, error.message) }
    }

    @Serializable
    private data class StoredLog(
        val settings: NotificationLogSettings = NotificationLogSettings(),
        val entries: List<LoggedNotification> = emptyList(),
    )

    private companion object {
        /** The timeline detail for copies that were queued when the add-on stopped. */
        const val RESTARTED = "add-on restarted"

        val ANSWERS = setOf(TabletStatus.ACKNOWLEDGED, TabletStatus.CLOSED, TabletStatus.PRESSED, TabletStatus.PLAYED)

        val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

/** This entry with every copy still queued marked expired [at], with [detail] in its timeline. */
private fun LoggedNotification.withQueuedSettled(at: Long, detail: String? = null): LoggedNotification {
    if (deliveries.none { it.status == TabletStatus.QUEUED }) return this

    return copy(
        deliveries = deliveries.map { delivery ->
            if (delivery.status == TabletStatus.QUEUED) {
                delivery.settled(status = TabletStatus.EXPIRED, at = at, detail = detail)
            } else {
                delivery
            }
        },
    )
}

private fun TabletDelivery.settled(status: TabletStatus, at: Long, detail: String? = null): TabletDelivery =
    copy(status = status, events = events + TabletEvent(at = at, status = status, detail = detail))
