package tech.shaffersoftworks.remotescreens.server.service

import kotlinx.coroutines.CancellationException

private const val PLAYER_PACKAGE = "tech.shaffersoftworks.remotescreens.player"
private const val PINNED_ERROR = "DELETE_FAILED_APP_PINNED"
private val ACCOUNT_COUNT = Regex("^\\s*Accounts:\\s*(\\d+)", RegexOption.MULTILINE)

/**
 * Makes the player app a tablet's device owner over ADB, so Kiosk lock can fully lock it: the add-on's version of
 * `scripts/enroll-device-owner.sh`. [adb] runs one command on the tablet and fails when ADB does; [installPlayer]
 * installs the packaged app.
 *
 * Android refuses a device owner while the tablet has accounts, so that is checked before anything is changed.
 */
internal class DeviceOwnerSetup(
    private val adb: suspend (List<String>) -> String,
    private val installPlayer: suspend () -> Unit,
) {
    /**
     * Installs the app when it is missing and makes it the device owner. With [shouldReinstall], the app is
     * uninstalled first, which clears a stuck admin and all its data, so the tablet has to be paired again.
     */
    suspend fun run(shouldReinstall: Boolean): String {
        if (isOwner()) return "Remote Screens is already this tablet's device owner. Nothing was changed."

        check(!hasAccounts()) {
            "This tablet has accounts, so Android will not allow a device owner. Remove them in Settings, Accounts, " +
                "or factory reset it. Nothing was changed."
        }

        val isInstalled = isInstalled()

        if (shouldReinstall && isInstalled) uninstall()

        if (shouldReinstall || !isInstalled) installPlayer()

        setOwner()
        val isExempt = attempt("shell", "dumpsys", "deviceidle", "whitelist", "+$PLAYER_PACKAGE") != null

        val batteryNote = if (isExempt) {
            ""
        } else {
            " It could not be exempted from battery optimization; allow that in the tablet's settings."
        }

        return "Remote Screens is now this tablet's device owner. Turn on its screen's Kiosk lock to lock it." +
            batteryNote
    }

    private suspend fun uninstall() {
        attempt("shell", "am", "force-stop", PLAYER_PACKAGE)

        // Only some Android versions have this.
        attempt("shell", "cmd", "activity", "stop-app-pinning")

        try {
            val output = adb(listOf("uninstall", PLAYER_PACKAGE))
            check("Failure" !in output) { output.trim() }
        } catch (exception: IllegalStateException) {
            if (exception is CancellationException) throw exception

            val advice = if (PINNED_ERROR in exception.message.orEmpty()) {
                "The app is pinned to the screen. Unpin it or restart the tablet, then try again."
            } else {
                "The app could not be uninstalled: ${exception.message}"
            }

            throw IllegalStateException(advice, exception)
        }
    }

    /** Some Android versions report a refusal only in the output, so success has to be in it. */
    private suspend fun setOwner() {
        val output = try {
            adb(listOf("shell", "dpm", "set-device-owner", EnrollmentService.ADMIN_COMPONENT))
        } catch (exception: IllegalStateException) {
            if (exception is CancellationException) throw exception

            throw IllegalStateException("Android refused the device owner: ${exception.message}", exception)
        }

        check(output.contains("Success")) { "Android refused the device owner: ${output.trim()}" }
    }

    /** Older Android versions cannot list owners; setting it then fails with Android's own message. */
    private suspend fun isOwner(): Boolean = attempt("shell", "dpm", "list-owners").orEmpty().lineSequence()
        .any { line -> "$PLAYER_PACKAGE/" in line && "DeviceOwner" in line }

    private suspend fun hasAccounts(): Boolean = ACCOUNT_COUNT.findAll(attempt("shell", "dumpsys", "account").orEmpty())
        .any { match -> match.groupValues[1].toInt() > 0 }

    private suspend fun isInstalled(): Boolean = adb(listOf("shell", "pm", "list", "packages", PLAYER_PACKAGE))
        .lineSequence().any { line -> line.trim() == "package:$PLAYER_PACKAGE" }

    private suspend fun attempt(vararg args: String): String? = try {
        adb(args.toList())
    } catch (exception: IllegalStateException) {
        if (exception is CancellationException) throw exception

        null
    }
}
