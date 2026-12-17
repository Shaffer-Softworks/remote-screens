package tech.shaffersoftworks.remotescreens.server.network

import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.shared.Protocol
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo

/** Lets tablets on the network find the add-on without typing an address. */
class MdnsAdvertiser(
    private val playerPort: Int,
    private val tlsPort: Int,
    private val serverVersion: String,
    private val instanceName: String,
) {
    private val logger = LoggerFactory.getLogger(MdnsAdvertiser::class.java)
    private var jmdns: JmDNS? = null

    fun start() {
        runCatching {
            val address = siteLocalAddress()
            val mdns = JmDNS.create(address, "remote-screens")

            val properties = mapOf(
                "version" to serverVersion,
                "protocol" to Protocol.VERSION.toString(),
                // A hint only: a tablet trusts the key it is given in Welcome, not anything heard over mDNS.
                "tls_port" to tlsPort.toString(),
            )

            mdns.registerService(
                ServiceInfo.create(
                    Protocol.MDNS_TYPE,
                    instanceName,
                    playerPort,
                    0,
                    0,
                    properties,
                ),
            )

            logger.info(
                "Advertised {} as {} on {}:{}",
                Protocol.MDNS_TYPE,
                instanceName,
                address?.hostAddress,
                playerPort,
            )

            jmdns = mdns
        }.onFailure { logger.warn("mDNS not available: {}", it.message) }
    }

    fun stop() {
        jmdns?.unregisterAllServices()
        jmdns?.close()
        jmdns = null
    }
}
