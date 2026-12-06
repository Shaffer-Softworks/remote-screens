package tech.shaffersoftworks.remotescreens.player.ui.screens.player

import tech.shaffersoftworks.remotescreens.shared.ScheduledHome
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.time.LocalTime
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Test

/** The kitchen page from 06:00, the bedside page from 21:00; home (0) is the screen's own home page. */
private val SCHEDULE = listOf(ScheduledHome(minute = 360, page = 1), ScheduledHome(minute = 1260, page = 2))

private fun document(wakePage: Int? = null, homeSchedule: List<ScheduledHome> = emptyList()) =
    ServerMessage.Document(
        slot = Slot.MAIN,
        rev = 7,
        data = "AAAA",
        pageCount = 3,
        wakePage = wakePage,
        homeSchedule = homeSchedule,
    )

/** The tablet opens a page on wake and follows the home page by time of day by itself. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelPageRulesTest : PlayerViewModelTestBase() {
    private val page: Int get() = viewModel.viewState.value.remoteScreen.page

    private fun at(hour: Int, minute: Int) {
        viewModel.timeOfDay = { LocalTime.of(hour, minute) }
    }

    @Test
    fun `waking opens the wake page`() {
        receive(document(wakePage = 2))
        receive(ServerMessage.Wake(awake = false))

        viewModel.onUserInteraction()

        assertEquals(2, page)
    }

    @Test
    fun `a touch while awake does not open the wake page`() {
        receive(document(wakePage = 2))

        viewModel.onUserInteraction()

        assertEquals(0, page)
    }

    @Test
    fun `without a wake page waking stays on the page`() {
        receive(document())
        viewModel.onBack()
        receive(ServerMessage.Wake(awake = false))

        viewModel.onUserInteraction()

        assertEquals(0, page)
    }

    @Test
    fun `back goes to the home page of the time of day`() {
        at(hour = 22, minute = 0)
        receive(document(homeSchedule = SCHEDULE))

        viewModel.onBack()

        assertEquals(2, page)
    }

    @Test
    fun `before the first time the evening home page still holds`() {
        at(hour = 3, minute = 0)
        receive(document(homeSchedule = SCHEDULE))

        viewModel.onBack()

        assertEquals(2, page)
    }

    @Test
    fun `a tablet left on the old home page moves to the new one`() {
        at(hour = 20, minute = 59)
        receive(document(homeSchedule = SCHEDULE))
        viewModel.onBack()
        assertEquals(1, page)

        at(hour = 21, minute = 0)
        testDispatcher.scheduler.advanceTimeBy(1.minutes)
        runCurrent()

        assertEquals(2, page)
    }

    @Test
    fun `a tablet someone moved elsewhere stays put`() {
        at(hour = 20, minute = 59)
        receive(document(homeSchedule = SCHEDULE))

        at(hour = 21, minute = 0)
        testDispatcher.scheduler.advanceTimeBy(1.minutes)
        runCurrent()

        assertEquals(0, page)
    }
}
