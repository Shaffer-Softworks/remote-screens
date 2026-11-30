package tech.shaffersoftworks.remotescreens.player.ui.screensaver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.Locale

private const val SAMPLE_YEAR = 2026
private const val SAMPLE_MONTH = 11
private const val SAMPLE_DAY = 27
private const val EVENING_HOUR = 22
private const val EVENING_MINUTE = 18

class ScreensaverClockFormatTest {
    @Test
    fun `evening follows the locale hour cycle and language`() {
        val evening = LocalDateTime.of(SAMPLE_YEAR, SAMPLE_MONTH, SAMPLE_DAY, EVENING_HOUR, EVENING_MINUTE)
        val unitedStates = formatScreensaverTime(time = evening, locale = Locale.US)
        val germany = formatScreensaverTime(time = evening, locale = Locale.GERMANY)

        assertTrue(unitedStates.contains("10"))
        assertTrue(unitedStates.contains("PM"))
        assertTrue(germany.contains("22"))
        assertFalse(germany.contains("PM"))
        assertTrue(formatScreensaverDate(time = evening, locale = Locale.US).contains("Friday"))
        assertTrue(formatScreensaverDate(time = evening, locale = Locale.GERMANY).contains("Freitag"))
    }
}
