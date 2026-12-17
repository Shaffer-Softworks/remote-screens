package tech.shaffersoftworks.remotescreens.server.network

import io.ktor.server.application.Application
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import tech.shaffersoftworks.remotescreens.server.data.security.ServerCertificate

private const val ALL_INTERFACES = "0.0.0.0"

/** No write timeout: an APK download or a camera stream to a slow tablet can take longer than Netty's default. */
private const val NO_WRITE_TIMEOUT_SECONDS = 0

/**
 * One server for [module] on [plainPort] and, with the add-on's [certificate], on [tlsPort]. Netty, because the CIO
 * server engine cannot serve TLS. The plain port stays while tablets on an older app still use it.
 */
fun plainAndTlsServer(
    plainPort: Int,
    tlsPort: Int,
    certificate: ServerCertificate,
    module: Application.() -> Unit,
): EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration> = embeddedServer(
    factory = Netty,
    configure = {
        responseWriteTimeoutSeconds = NO_WRITE_TIMEOUT_SECONDS

        connector {
            host = ALL_INTERFACES
            port = plainPort
        }

        sslConnector(
            keyStore = certificate.keyStore,
            keyAlias = ServerCertificate.ALIAS,
            keyStorePassword = { ServerCertificate.PASSWORD.toCharArray() },
            privateKeyPassword = { ServerCertificate.PASSWORD.toCharArray() },
        ) {
            host = ALL_INTERFACES
            port = tlsPort
        }
    },
    module = module,
)
