package tech.shaffersoftworks.remotescreens.player.data.device

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verifyBlocking
import tech.shaffersoftworks.remotescreens.player.data.preferences.PlayerPreferencesRepository
import java.io.IOException

class NetworkDebuggingRepositoryTest {
    private val preferencesRepository: PlayerPreferencesRepository = mock()

    @Test
    fun `refused root saves nothing`() = runTest {
        val repository = repository(StandardTestDispatcher(testScheduler)) { false }

        assertEquals(NetworkDebuggingResult.NO_ROOT, repository.setEnabled(true))
        verifyBlocking(preferencesRepository, never()) { setNetworkDebuggingEnabled(any()) }
    }

    @Test
    fun `a tablet without su is not rooted`() = runTest {
        val repository = repository(StandardTestDispatcher(testScheduler)) { throw IOException("no su") }

        assertEquals(NetworkDebuggingResult.NO_ROOT, repository.setEnabled(true))
    }

    private fun repository(
        dispatcher: CoroutineDispatcher,
        onRun: (List<String>) -> Boolean,
    ) = NetworkDebuggingRepository(
        context = mock(),
        preferencesRepository = preferencesRepository,
        rootShell = object : RootShell {
            override fun run(commands: List<String>): Boolean = onRun(commands)
        },
        ioDispatcher = dispatcher,
    )
}
