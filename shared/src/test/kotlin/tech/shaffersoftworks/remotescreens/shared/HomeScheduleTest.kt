package tech.shaffersoftworks.remotescreens.shared

import kotlinx.serialization.encodeToString
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeScheduleTest {
    private val pages = listOf("home", "kitchen", "bedside")
    private val pageIndex: (String) -> Int? = { id -> pages.indexOf(id).takeIf { it >= 0 } }

    @Test
    fun `times read as minutes of the day`() {
        assertEquals(390, minuteOfDay("06:30"))
        assertEquals(1439, minuteOfDay(LocalTime.of(23, 59)))
        assertNull(minuteOfDay("6:30"))
        assertNull(minuteOfDay("noon"))
    }

    @Test
    fun `the schedule is sorted and leaves out bad times and missing pages`() {
        val rules = PageRules(
            homeSchedule = listOf(
                HomeAt(at = "21:00", page = "bedside"),
                HomeAt(at = "06:00", page = "kitchen"),
                HomeAt(at = "25:00", page = "home"),
                HomeAt(at = "12:00", page = "gone"),
            ),
        )

        assertEquals(
            listOf(ScheduledHome(minute = 360, page = 1), ScheduledHome(minute = 1260, page = 2)),
            rules.scheduleFor(pageIndex),
        )
    }

    @Test
    fun `the last entry runs on past midnight`() {
        val schedule = listOf(ScheduledHome(minute = 360, page = 1), ScheduledHome(minute = 1260, page = 2))

        assertEquals(1, schedule.homeAt(minute = 360, fallback = 0))
        assertEquals(1, schedule.homeAt(minute = 1259, fallback = 0))
        assertEquals(2, schedule.homeAt(minute = 1300, fallback = 0))
        assertEquals(2, schedule.homeAt(minute = 120, fallback = 0))
        assertEquals(0, emptyList<ScheduledHome>().homeAt(minute = 120, fallback = 0))
    }

    @Test
    fun `an older document without page rules reads with none`() {
        val json = Protocol.json.encodeToString<ServerMessage>(
            ServerMessage.Document(slot = Slot.MAIN, rev = 1, data = ""),
        )

        val document = Protocol.json.decodeFromString<ServerMessage>(json) as ServerMessage.Document

        assertNull(document.wakePage)
        assertEquals(emptyList(), document.homeSchedule)
    }
}
