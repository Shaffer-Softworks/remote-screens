package tech.shaffersoftworks.remotescreens.shared

import java.time.LocalTime

private const val MINUTES_PER_HOUR = 60

/** The minute of the day [time] falls in. */
fun minuteOfDay(time: LocalTime): Int = time.hour * MINUTES_PER_HOUR + time.minute

/** The minute of the day `HH:MM` names, or null when [text] is not such a time. */
fun minuteOfDay(text: String): Int? = runCatching { LocalTime.parse(text) }.getOrNull()?.let(::minuteOfDay)

/**
 * The schedule these rules give a screen whose page ids [pageIndex] finds: by minute of the day, one entry per
 * minute, leaving out bad times and pages the screen no longer has.
 */
fun PageRules.scheduleFor(pageIndex: (String) -> Int?): List<ScheduledHome> =
    homeSchedule.mapNotNull { entry ->
        val minute = minuteOfDay(entry.at)
        val page = pageIndex(entry.page)

        if (minute == null || page == null) null else ScheduledHome(minute = minute, page = page)
    }
        .distinctBy { it.minute }
        .sortedBy { it.minute }

/**
 * The home page at [minute] past midnight on a schedule sorted by minute: the last entry that started by then, or
 * before the day's first entry the last one, which runs on past midnight. [fallback] when there are none.
 */
fun List<ScheduledHome>.homeAt(minute: Int, fallback: Int): Int =
    lastOrNull { it.minute <= minute }?.page ?: lastOrNull()?.page ?: fallback
