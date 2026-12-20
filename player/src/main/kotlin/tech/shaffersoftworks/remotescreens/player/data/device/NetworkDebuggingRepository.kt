package tech.shaffersoftworks.remotescreens.player.data.device

import android.content.Context
import android.net.ConnectivityManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import tech.shaffersoftworks.remotescreens.player.data.preferences.PlayerPreferencesRepository
import tech.shaffersoftworks.remotescreens.player.di.IoDispatcher
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

/** The port `adb connect` uses when none is given. */
const val NETWORK_DEBUGGING_PORT = 5555

private const val LOOPBACK_ADDRESS = "127.0.0.1"
private const val PORT_CHECK_ATTEMPTS = 10
private const val PORT_CHECK_TIMEOUT_MS = 500
private val PORT_CHECK_INTERVAL = 500.milliseconds
private val SU_DIRECTORIES = listOf(
    "/system/bin",
    "/system/xbin",
    "/sbin",
    "/su/bin",
    "/vendor/bin",
    "/debug_ramdisk",
)

enum class NetworkDebuggingResult { DONE, NO_ROOT, FAILED }

/**
 * Turns ADB over the network on and off on a rooted tablet, so the add-on can connect without a pairing code.
 *
 * `persist.adb.tcp.port` keeps the port after a restart; `service.adb.tcp.port` applies it now. ADB itself still asks
 * on the tablet before it trusts a new computer, and nothing here changes that.
 */
@Singleton
class NetworkDebuggingRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: PlayerPreferencesRepository,
    private val rootShell: RootShell,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    /** Whether an `su` program is in sight. Android may still refuse it to this app. */
    suspend fun isRooted(): Boolean = withContext(ioDispatcher) {
        val pathDirectories = System.getenv("PATH").orEmpty().split(File.pathSeparator).filter { it.isNotBlank() }

        (SU_DIRECTORIES + pathDirectories).any { directory -> File(directory, "su").exists() }
    }

    /** Whether network debugging was last turned on from this app. */
    suspend fun isEnabled(): Boolean = preferencesRepository.isNetworkDebuggingEnabled.first()

    /** Sets network debugging on or off, and checks that the port really opened or closed. */
    suspend fun setEnabled(isEnabled: Boolean): NetworkDebuggingResult = withContext(ioDispatcher) {
        val hasRun = try {
            rootShell.run(if (isEnabled) ENABLE_SCRIPT else DISABLE_SCRIPT)
        } catch (exception: IOException) {
            Timber.w(exception, "Could not run su")
            false
        }

        when {
            !hasRun -> NetworkDebuggingResult.NO_ROOT
            !waitForPort(isOpen = isEnabled) -> NetworkDebuggingResult.FAILED
            else -> {
                preferencesRepository.setNetworkDebuggingEnabled(isEnabled)
                NetworkDebuggingResult.DONE
            }
        }
    }

    /** This tablet's `host:port` for the editor's ADB panel, or null without an IPv4 address. */
    fun address(): String? {
        val connectivityManager = context.getSystemService(ConnectivityManager::class.java)

        val hostAddress = connectivityManager.getLinkProperties(connectivityManager.activeNetwork)
            ?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress

        return hostAddress?.let { "$it:$NETWORK_DEBUGGING_PORT" }
    }

    private suspend fun waitForPort(isOpen: Boolean): Boolean {
        repeat(PORT_CHECK_ATTEMPTS) {
            delay(PORT_CHECK_INTERVAL)

            if (isPortOpen() == isOpen) return true
        }

        return false
    }

    private fun isPortOpen(): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(LOOPBACK_ADDRESS, NETWORK_DEBUGGING_PORT), PORT_CHECK_TIMEOUT_MS)
        }

        true
    } catch (_: IOException) {
        false
    }

    internal companion object {
        val ENABLE_SCRIPT = listOf(
            "settings put global adb_enabled 1",
            "setprop persist.adb.tcp.port $NETWORK_DEBUGGING_PORT",
            "setprop service.adb.tcp.port $NETWORK_DEBUGGING_PORT",
            "stop adbd",
            "start adbd",
        )

        /** USB debugging stays as it is: it may have been on before. */
        val DISABLE_SCRIPT = listOf(
            "setprop persist.adb.tcp.port ''",
            "setprop service.adb.tcp.port -1",
            "stop adbd",
            "start adbd",
        )
    }
}
