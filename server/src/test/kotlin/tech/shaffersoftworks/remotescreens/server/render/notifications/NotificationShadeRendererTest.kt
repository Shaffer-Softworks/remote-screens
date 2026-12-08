package tech.shaffersoftworks.remotescreens.server.render.notifications

import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLog
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.notifications.Recipient
import tech.shaffersoftworks.remotescreens.server.notifications.ShadeView
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.notifications.toLogEntry
import tech.shaffersoftworks.remotescreens.server.render.RenderFixture
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.NotificationButton
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.Verb
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

class NotificationShadeRendererTest : RenderFixture() {
    private val zone = ZoneId.of("UTC")
    private val today = ZonedDateTime.of(2026, 12, 8, 17, 40, 0, 0, zone)
    private var now = today.toInstant().toEpochMilli()
    private val log = NotificationLog(clock = { now })

    private fun send(request: NotificationRequest): String {
        val id = log.record(request.toLogEntry(NotificationSource.AUTOMATION), listOf(Recipient("kitchen", "Kitchen")))
        log.update(id, "kitchen", TabletStatus.SENT)

        return id
    }

    private fun view(expandedId: String? = null, showOlder: Boolean = false) = ShadeView.build(
        deviceId = "kitchen",
        entries = log.shade("kitchen"),
        i18n = i18n,
        zone = zone,
        now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone),
        expandedId = expandedId,
        showOlder = showOlder,
    )

    @Test
    fun alertsThatNeedSomeoneComeFirstThenTodayThenEarlier() {
        now -= 2.days.inWholeMilliseconds
        send(NotificationRequest("Smoke test", all = true))
        now += 2.days.inWholeMilliseconds
        send(NotificationRequest("Garage open", all = true, level = "warning"))
        send(NotificationRequest("Leak", all = true, presentation = "alert", timeout = 0, level = "danger"))

        val view = view()

        assertEquals(listOf("Leak"), view.needsYou.map { it.title })
        assertEquals(listOf("Garage open"), view.today.map { it.title })
        assertEquals(listOf("Smoke test"), view.older.map { it.title })
        assertEquals(3, view.unread)
        assertTrue(view.today.single().meta.startsWith("17:40 · Banner"))
    }

    @Test
    fun theShadeOffersEveryActionItsRowsNeed() {
        val leak = send(NotificationRequest("Leak", all = true, presentation = "alert", timeout = 0, level = "danger"))

        val door = send(
            NotificationRequest(
                "Front door",
                all = true,
                presentation = "alert",
                camera = "camera.front_door",
                buttons = listOf(NotificationButton("Unlock", "lock.unlock")),
            ),
        )

        val rendered = NotificationShadeRenderer.render(view(expandedId = door), tablet, input())
        val taps = rendered.docContext.tapActions.mapNotNull(ActionRef::decode).map { it.routedVerb to it.arg }.toSet()

        assertTrue(Verb.SHADE_BUTTON to "$leak:ack" in taps)
        assertTrue(Verb.SHADE_BUTTON to "$door:0" in taps)
        assertTrue(Verb.SHADE_EXPAND to door in taps)
        assertTrue(Verb.SHADE_DISMISS to door in taps)
        assertTrue(Verb.SHADE_MARK_READ to "" in taps)
        assertTrue(Verb.SHADE_CLEAR_ALL to "" in taps)
        assertEquals(listOf("shade.cam.$door"), rendered.docContext.pictures.map { it.name })
    }

    @Test
    fun anEmptyShadeSaysSoAndOffersOnlyClose() {
        val rendered = NotificationShadeRenderer.render(view(), tablet, input())
        val text = String(rendered.bytes, Charsets.ISO_8859_1)

        assertTrue("You're all caught up" in text)
        assertTrue(rendered.docContext.tapActions.mapNotNull(ActionRef::decode).none { it.tile == "shade" })
    }
}
