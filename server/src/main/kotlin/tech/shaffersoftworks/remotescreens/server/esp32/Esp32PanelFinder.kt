package tech.shaffersoftworks.remotescreens.server.esp32

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.di.serverIoDispatcher
import tech.shaffersoftworks.remotescreens.server.network.siteLocalAddress
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What every ESPHome device announces itself as. */
private const val ESPHOME_TYPE = "_esphomelib._tcp.local."
private const val PROJECT_PROPERTY = "project_name"

/** The ready-made firmware says `Remote Screens.` and then its board, see `firmware/esphome-mirror/common`. */
private const val PROJECT_PREFIX = "Remote Screens."
private const val SEARCH_HOST_NAME = "remote-screens-search"
private const val MAX_LABEL_LENGTH = 60
private const val MAX_FOUND = 50
private val SEARCH_TIME = 4.seconds

/** A board on the network that says it runs the Remote Screens firmware. Whether it is paired it does not say. */
@Serializable
data class FoundEsp32Panel(
    /** Its own name on the network, which ends in a part of its hardware address: `remote-screens-78d5f8`. */
    val name: String,
    val address: String,
    /** The board's model, such as `ESP32-3248S035C`. */
    val board: String,
)

/** Looks for ESP32 boards on the network. */
fun interface Esp32PanelFinder {
    suspend fun find(): List<FoundEsp32Panel>
}

/**
 * Listens for some seconds to what ESPHome devices announce over mDNS. It never connects to a board, so one that is
 * paired with another add-on does not notice.
 *
 * It only looks while somebody asks, and starts afresh each time, so a board that is gone does not linger. mDNS stays
 * inside one network: a board in another one needs its address typed.
 */
class MdnsEsp32PanelFinder(
    private val scope: CoroutineScope,
    private val localAddress: () -> InetAddress? = ::siteLocalAddress,
    private val searchTime: Duration = SEARCH_TIME,
    private val ioDispatcher: CoroutineDispatcher = serverIoDispatcher(),
) : Esp32PanelFinder {
    private val logger = LoggerFactory.getLogger(MdnsEsp32PanelFinder::class.java)
    private val mutex = Mutex()

    override suspend fun find(): List<FoundEsp32Panel> = mutex.withLock {
        try {
            search()
        } catch (exception: IOException) {
            logger.warn("Cannot look for ESP32 panels: {}", exception.message)
            emptyList()
        }
    }

    private suspend fun search(): List<FoundEsp32Panel> {
        val services = ConcurrentHashMap<String, ServiceInfo>()
        val mdns = withContext(ioDispatcher) { JmDNS.create(localAddress(), SEARCH_HOST_NAME) }

        try {
            withContext(ioDispatcher) { mdns.addServiceListener(ESPHOME_TYPE, Collector(services)) }
            delay(searchTime)
        } finally {
            // Closing takes seconds, and nobody has to wait for it.
            scope.launch(ioDispatcher) { runCatching { mdns.close() } }
        }

        return services.values.mapNotNull { it.toFoundPanel() }.sortedBy { it.name }.take(MAX_FOUND)
    }

    private class Collector(private val services: MutableMap<String, ServiceInfo>) : ServiceListener {
        override fun serviceAdded(event: ServiceEvent) = event.dns.requestServiceInfo(event.type, event.name)

        override fun serviceRemoved(event: ServiceEvent) {
            services.remove(event.name)
        }

        override fun serviceResolved(event: ServiceEvent) {
            services[event.name] = event.info
        }
    }
}

private fun ServiceInfo.toFoundPanel(): FoundEsp32Panel? = foundPanel(
    name = name,
    project = getPropertyString(PROJECT_PROPERTY),
    address = inet4Addresses.firstOrNull()?.hostAddress,
)

/** The board that announced this, or null for any other ESPHome device. Anybody on the network can announce one. */
internal fun foundPanel(name: String, project: String?, address: String?): FoundEsp32Panel? {
    if (project == null || !project.startsWith(PROJECT_PREFIX) || address == null) return null

    return FoundEsp32Panel(
        name = name.take(MAX_LABEL_LENGTH),
        address = address,
        board = project.removePrefix(PROJECT_PREFIX).take(MAX_LABEL_LENGTH),
    )
}
