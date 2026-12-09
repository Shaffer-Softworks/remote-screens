package tech.shaffersoftworks.remotescreens.server.notifications

import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

class NotificationLogTest {
    private var now = 1_000_000_000_000L
    private val log = NotificationLog(clock = { now })
    private val kitchen = Recipient("kitchen", "Kitchen")
    private val hall = Recipient("hall", "Hallway")

    private fun banner(title: String = "Laundry") =
        NotificationRequest(title, all = true).toLogEntry(NotificationSource.AUTOMATION)

    private fun untilAcknowledged(title: String = "Leak") =
        NotificationRequest(title, all = true, presentation = "alert", timeout = 0, level = "danger")
            .toLogEntry(NotificationSource.AUTOMATION)

    private fun sendTo(entry: LoggedNotification, vararg recipients: Recipient): String {
        val id = log.record(entry, recipients.toList())

        for (recipient in recipients) log.update(id, recipient.deviceId, TabletStatus.SENT)

        return id
    }

    @Test
    fun aRecordedNotificationListsEveryRecipientAsQueuedUntilSent() {
        val id = log.record(banner(), listOf(kitchen, hall))
        log.update(id, "kitchen", TabletStatus.SENT)

        val entry = log.list().single()

        assertEquals(TabletStatus.SENT, entry.delivery("kitchen")?.status)
        assertEquals(TabletStatus.QUEUED, entry.delivery("hall")?.status)
        assertEquals(listOf(TabletStatus.SENT), entry.delivery("kitchen")?.events?.map { it.status })
        assertEquals(now, entry.at)
    }

    @Test
    fun onlyWhatATabletHasCountsAsUnreadThere() {
        val id = log.record(banner(), listOf(kitchen, hall))
        log.update(id, "kitchen", TabletStatus.SENT)

        assertEquals(1, log.unread("kitchen").size)
        assertTrue(log.unread("hall").isEmpty())
    }

    @Test
    fun anUntilAcknowledgedAlertNeedsYouUntilAcknowledgedThere() {
        val id = sendTo(untilAcknowledged(), kitchen, hall)

        assertTrue(log.entry(id)!!.needsYou("kitchen"))

        log.update(id, "kitchen", TabletStatus.ACKNOWLEDGED)
        val entry = log.entry(id)!!

        assertFalse(entry.needsYou("kitchen"))
        assertTrue(entry.needsYou("hall"))
        assertTrue(entry.delivery("kitchen")!!.isRead)
    }

    @Test
    fun closingAnAlertThatWaitsForAcknowledgeLeavesItWaitingInTheShade() {
        val id = sendTo(untilAcknowledged(), kitchen)

        log.update(id, "kitchen", TabletStatus.CLOSED)
        val delivery = log.entry(id)!!.delivery("kitchen")!!

        assertTrue(log.entry(id)!!.needsYou("kitchen"))
        assertFalse(delivery.isRead)
        assertEquals(listOf(TabletStatus.SENT, TabletStatus.CLOSED), delivery.events.map { it.status })
    }

    @Test
    fun clearAllKeepsAlertsThatStillNeedSomeone() {
        sendTo(banner(), kitchen)
        val leak = sendTo(untilAcknowledged(), kitchen)

        assertEquals(1, log.dismiss("kitchen"))
        assertEquals(listOf(leak), log.shade("kitchen").map { it.id })
    }

    @Test
    fun markReadEmptiesTheUnreadCount() {
        sendTo(banner("One"), kitchen)
        sendTo(banner("Two"), kitchen)

        assertEquals(2, log.markRead("kitchen"))
        assertTrue(log.unread("kitchen").isEmpty())
        assertEquals(2, log.shade("kitchen").size)
    }

    @Test
    fun removeTakesItOutEverywhere() {
        val id = sendTo(banner(), kitchen, hall)

        assertEquals(id, log.remove(id)?.id)
        assertTrue(log.shade("kitchen").isEmpty())
        assertNull(log.remove(id))
    }

    @Test
    fun entriesPastRetentionAreDropped() {
        sendTo(banner("Old"), kitchen)
        now += 8.days.inWholeMilliseconds
        sendTo(banner("New"), kitchen)

        assertEquals(listOf("New"), log.list().map { it.title })
    }

    @Test
    fun shorterRetentionDropsAtOnceAndIsClamped() {
        sendTo(banner("Two days old"), kitchen)
        now += 2.days.inWholeMilliseconds

        val saved = log.updateSettings(NotificationLogSettings(retentionDays = 0))

        assertEquals(NotificationLogSettings.MIN_RETENTION_DAYS, saved.retentionDays)
        assertTrue(log.list().isEmpty())
    }

    @Test
    fun theQueryFiltersByTabletKindLevelTimeAndText() {
        sendTo(banner("Laundry is done"), kitchen)
        now += 1.minutes.inWholeMilliseconds
        val since = now
        sendTo(untilAcknowledged("Leak under the sink"), hall)

        assertEquals(listOf("Laundry is done"), log.list(NotificationQuery(deviceId = "kitchen")).map { it.title })
        assertEquals(1, log.list(NotificationQuery(kind = NotificationKind.ALERT)).size)
        assertEquals(1, log.list(NotificationQuery(level = "danger")).size)
        assertEquals(1, log.list(NotificationQuery(since = since)).size)
        assertEquals(1, log.list(NotificationQuery(search = "SINK")).size)
    }

    @Test
    fun anAnnouncementIsPlayedOnlyShortlyAfterItWasSent() {
        val id = log.record(announcementLogEntry("Dinner", "http://ha/tts.mp3"), listOf(kitchen))
        log.update(id, "kitchen", TabletStatus.SENT)

        log.markAnnouncementPlayed("kitchen")

        assertEquals(TabletStatus.PLAYED, log.entry(id)?.delivery("kitchen")?.status)

        val later = log.record(announcementLogEntry("Late", "http://ha/tts.mp3"), listOf(kitchen))
        log.update(later, "kitchen", TabletStatus.SENT)
        now += 1.days.inWholeMilliseconds
        log.markAnnouncementPlayed("kitchen")

        assertEquals(TabletStatus.SENT, log.entry(later)?.delivery("kitchen")?.status)
    }

    @Test
    fun everyChangeBumpsTheRevision() {
        val before = log.revision.value
        sendTo(banner(), kitchen)

        assertTrue(log.revision.value > before)
    }

    @Test
    fun theLogAndItsSettingsSurviveARestart() {
        val dir = Files.createTempDirectory("notification-log").toFile()
        val first = NotificationLog(dataDir = dir, clock = { now })
        val settings = NotificationLogSettings(retentionDays = 3, allTablets = false, shadeTablets = listOf("hall"))

        first.updateSettings(settings)
        first.record(banner(), listOf(kitchen))

        val second = NotificationLog(dataDir = dir, clock = { now })

        assertEquals(3, second.settings.retentionDays)
        assertFalse(second.settings.hasShade("kitchen"))
        assertTrue(second.settings.hasShade("hall"))
        assertEquals(listOf("Laundry"), second.list().map { it.title })
    }

    @Test
    fun anUnreadableFileIsSetAsideNotLost() {
        val dir = Files.createTempDirectory("notification-log").toFile()
        dir.resolve("notifications.json").writeText("{not json")

        val log = NotificationLog(dataDir = dir, clock = { now })

        assertTrue(log.list().isEmpty())
        assertTrue(dir.resolve("notifications.json.unreadable").exists())
    }

    @Test
    fun aQueuedCopyPastItsTimeToLiveIsExpiredAtTheMomentItExpired() {
        val entry = NotificationRequest("Fridge door closed", all = true, timeout = 8)
            .toLogEntry(NotificationSource.AUTOMATION)

        val sentAt = now
        val id = log.record(entry, listOf(kitchen, hall))
        log.update(id, "kitchen", TabletStatus.SENT)

        now += 8_000L

        assertEquals(TabletStatus.QUEUED, log.list().single().delivery("hall")?.status)

        now += 1L
        val hallCopy = log.list().single().delivery("hall")

        assertEquals(TabletStatus.EXPIRED, hallCopy?.status)
        assertEquals(sentAt + 8_000L, hallCopy?.events?.last()?.at)
        assertEquals(TabletStatus.SENT, log.entry(id)?.delivery("kitchen")?.status)
    }

    @Test
    fun anAlertThatWaitsForAcknowledgeStaysQueuedForAnHour() {
        log.record(untilAcknowledged(), listOf(hall))

        now += 59.minutes.inWholeMilliseconds

        assertEquals(TabletStatus.QUEUED, log.list().single().delivery("hall")?.status)

        now += 2.minutes.inWholeMilliseconds

        assertEquals(TabletStatus.EXPIRED, log.list().single().delivery("hall")?.status)
    }

    @Test
    fun settlingTouchesOnlyACopyThatIsStillQueued() {
        val id = log.record(banner(), listOf(kitchen, hall))
        log.update(id, "kitchen", TabletStatus.SENT)

        log.settleQueued(id, "kitchen", TabletStatus.REPLACED)
        log.settleQueued(id, "hall", TabletStatus.REPLACED)
        log.settleQueued(id, "hall", TabletStatus.EXPIRED)

        val entry = log.entry(id)!!

        assertEquals(TabletStatus.SENT, entry.delivery("kitchen")?.status)
        assertEquals(TabletStatus.REPLACED, entry.delivery("hall")?.status)
        assertEquals(listOf(TabletStatus.REPLACED), entry.delivery("hall")?.events?.map { it.status })
        assertFalse(entry.delivery("hall")!!.isUnread)
    }

    @Test
    fun copiesQueuedWhenTheAddOnStoppedAreExpiredAfterARestart() {
        val dir = Files.createTempDirectory("notification-log").toFile()
        val first = NotificationLog(dataDir = dir, clock = { now })
        val id = first.record(untilAcknowledged(), listOf(kitchen, hall))
        first.update(id, "kitchen", TabletStatus.SENT)

        val hallCopy = NotificationLog(dataDir = dir, clock = { now }).entry(id)!!.delivery("hall")!!

        assertEquals(TabletStatus.EXPIRED, hallCopy.status)
        assertEquals("add-on restarted", hallCopy.events.last().detail)
    }
}
