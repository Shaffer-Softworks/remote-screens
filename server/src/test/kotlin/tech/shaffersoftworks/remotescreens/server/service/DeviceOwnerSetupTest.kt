package tech.shaffersoftworks.remotescreens.server.service

import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val PLAYER = "tech.shaffersoftworks.remotescreens.player"

class DeviceOwnerSetupTest {
    private val steps = mutableListOf<String>()
    private var owners = "no owners"
    private var accounts = "User UserInfo{0:Owner:c13}:\n  Accounts: 0\n"
    private var packages = "package:$PLAYER\n"
    private var uninstallError: String? = null
    private var ownerOutput = "Success: Device owner set to package $PLAYER"

    private val setup = DeviceOwnerSetup(
        adb = { args ->
            val command = args.joinToString(" ")

            when {
                "list-owners" in command -> owners

                "dumpsys account" in command -> accounts

                "pm list" in command -> packages

                else -> {
                    steps += command.substringBefore(" $PLAYER")
                    uninstallError?.takeIf { command.startsWith("uninstall") }?.let { error(it) }

                    if ("set-device-owner" in command) ownerOutput else ""
                }
            }
        },
        installPlayer = { steps += "install" },
    )

    @Test
    fun keepsAnInstalledAppAndItsData() = runBlocking {
        setup.run(shouldReinstall = false)
        assertEquals("shell dpm set-device-owner", steps.first())
        assertEquals(2, steps.size)
    }

    @Test
    fun installsAMissingApp() = runBlocking {
        packages = "package:$PLAYER.other\n"
        setup.run(shouldReinstall = false)
        assertEquals(listOf("install", "shell dpm set-device-owner"), steps.take(2))
    }

    @Test
    fun reinstallsBeforeSettingTheOwner() = runBlocking {
        setup.run(shouldReinstall = true)
        assertEquals(listOf("uninstall", "install", "shell dpm set-device-owner"), steps.drop(2).take(3))
    }

    @Test
    fun changesNothingWhenAlreadyOwnerOrWhenAccountsExist() = runBlocking {
        accounts = "User UserInfo{0:Owner:c13}:\n  Accounts: 0\nUser UserInfo{10:Other:10}:\n  Accounts: 2\n"
        assertFailsWith<IllegalStateException> { setup.run(shouldReinstall = true) }

        owners = "1 owner:\nUser  0: admin=$PLAYER/.receiver.LockTaskDeviceAdminReceiver,DeviceOwner\n"
        assertContains(setup.run(shouldReinstall = true), "already")
        assertEquals(emptyList(), steps)
    }

    @Test
    fun stopsWhenTheAppIsPinned() = runBlocking {
        uninstallError = "Failure [DELETE_FAILED_APP_PINNED]"
        val failure = assertFailsWith<IllegalStateException> { setup.run(shouldReinstall = true) }
        assertContains(failure.message.orEmpty(), "pinned")
        assertEquals("uninstall", steps.last())
    }

    @Test
    fun reportsARefusalThatAdbCallsASuccess() = runBlocking {
        ownerOutput = "Error: Not allowed to set the device owner"
        val failure = assertFailsWith<IllegalStateException> { setup.run(shouldReinstall = false) }
        assertContains(failure.message.orEmpty(), "Not allowed")
    }
}
