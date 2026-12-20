package tech.shaffersoftworks.remotescreens.player.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.whenever
import tech.shaffersoftworks.remotescreens.player.R
import tech.shaffersoftworks.remotescreens.player.data.device.NetworkDebuggingResult
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Slot

class PlayerViewModelNetworkDebuggingTest : PlayerViewModelTestBase() {
    @Test
    fun `settings offer network debugging only on a rooted tablet`() {
        openSettings()
        runCurrent()
        assertNull(viewModel.viewState.value.settingsDialog?.networkDebugging)

        whenever { networkDebuggingRepository.isRooted() } doReturn true
        openSettings()
        runCurrent()

        assertEquals(
            NetworkDebuggingState(isEnabled = false, address = "192.168.1.50:5555"),
            viewModel.viewState.value.settingsDialog?.networkDebugging,
        )
    }

    @Test
    fun `network debugging shows as on only after the change worked`() {
        whenever { networkDebuggingRepository.isRooted() } doReturn true
        whenever { networkDebuggingRepository.setEnabled(true) } doReturn NetworkDebuggingResult.NO_ROOT
        openSettings()
        runCurrent()

        viewModel.onNetworkDebuggingChangeRequested(true)
        assertTrue(viewModel.viewState.value.settingsDialog?.networkDebugging?.isBusy == true)
        runCurrent()

        val refused = viewModel.viewState.value.settingsDialog?.networkDebugging
        assertEquals(R.string.network_debugging_no_root, refused?.errorRes)
        assertFalse(refused?.isEnabled ?: true)

        whenever { networkDebuggingRepository.setEnabled(true) } doReturn NetworkDebuggingResult.DONE
        viewModel.onNetworkDebuggingChangeRequested(true)
        runCurrent()

        val enabled = viewModel.viewState.value.settingsDialog?.networkDebugging
        assertNull(enabled?.errorRes)
        assertTrue(enabled?.isEnabled == true)
    }

    private fun openSettings() {
        viewModel.onDocumentAction(
            Slot.MAIN,
            revision = 7,
            metadata = ActionRef("_", "settings").encode(),
        )

        runCurrent()
    }
}
