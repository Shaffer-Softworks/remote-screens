package tech.shaffersoftworks.remotescreens.server.plugins

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.plugins.origin
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.respond
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.config.ServerConfig
import tech.shaffersoftworks.remotescreens.server.intercom.IntercomAccess

class OnlyIngressConfig {
    /** Off outside the Supervisor, where the editor listens on 127.0.0.1 only. */
    var isEnforced: Boolean = false
}

/** Refuses editor requests that do not come through Home Assistant's ingress. */
val OnlyIngress = createRouteScopedPlugin("OnlyIngress", ::OnlyIngressConfig) {
    val logger = LoggerFactory.getLogger("tech.shaffersoftworks.remotescreens.server.OnlyIngress")
    val isEnforced = pluginConfig.isEnforced

    onCall { call ->
        val peer = call.request.origin.remoteAddress

        if (isEnforced && !ServerConfig.isIngressPeer(peer)) {
            logger.warn("Refused an editor request from {}", peer)
            call.respond(HttpStatusCode.Forbidden)
        }
    }
}

class IntercomKeyConfig {
    var access: IntercomAccess? = null
}

/**
 * Refuses intercom requests on port 8766 that carry neither a paired tablet's token nor the add-on's API key, before
 * a WebSocket is opened. Without it any device on the network could list the stations or register as one.
 */
val IntercomKey = createRouteScopedPlugin("IntercomKey", ::IntercomKeyConfig) {
    val logger = LoggerFactory.getLogger("tech.shaffersoftworks.remotescreens.server.IntercomKey")
    val access = pluginConfig.access

    onCall { call ->
        if (access?.allows(call.request.header(HttpHeaders.Authorization)) != true) {
            logger.warn(
                "Refused an intercom request to {} from {}: no tablet token or API key",
                call.request.path(),
                call.request.origin.remoteAddress,
            )

            call.respond(HttpStatusCode.Unauthorized)
        }
    }
}

class IntegrationKeyConfig {
    var apiKey: String = ""
}

/** Refuses integration requests without the add-on's API key as their bearer token. */
val IntegrationKey = createRouteScopedPlugin("IntegrationKey", ::IntegrationKeyConfig) {
    val expectedHeader = "Bearer ${pluginConfig.apiKey}"

    onCall { call ->
        if (call.request.header(HttpHeaders.Authorization) != expectedHeader) {
            call.respond(HttpStatusCode.Unauthorized)
        }
    }
}
