package tech.shaffersoftworks.remotescreens.server.routes

import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.util.getOrFail
import tech.shaffersoftworks.remotescreens.server.notifications.MarkReadRequest
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationKind
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLogResponse
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLogSettings
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationQuery
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.player.PlayerHub
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest

/**
 * Sending notifications, and the notification log. Mounted under both existing authenticated API groups; [source] is
 * who a notification sent through this group comes from (the integration's automations, or the editor).
 *
 * - `POST /notifications`: send one.
 * - `GET /notifications/log?tablet=&kind=&level=&since=&search=`: the log, newest first, with its settings.
 * - `DELETE /notifications/log/{id}`: clear one everywhere. `DELETE /notifications/log`: clear the log.
 * - `POST /notifications/log/{id}/resend`: send one again.
 * - `GET` and `PUT /notifications/settings`.
 * - `GET /notifications/unread?tablet=`: what is unread on one tablet. `POST /notifications/read`: mark it read.
 */
fun Route.notificationRoutes(playerHub: PlayerHub, source: NotificationSource) {
    post("/notifications") {
        val request = call.receive<NotificationRequest>()

        val result = try {
            playerHub.notify(request, source)
        } catch (invalid: IllegalArgumentException) {
            throw BadRequestException(invalid.message ?: "Invalid notification", invalid)
        }

        call.respond(result)
    }

    notificationLogRoutes(playerHub)
}

private fun Route.notificationLogRoutes(playerHub: PlayerHub) {
    val log = playerHub.notificationLog

    get("/notifications/log") {
        val query = logQuery(call.request.queryParameters)

        call.respond(NotificationLogResponse(entries = log.list(query), settings = log.settings))
    }

    delete("/notifications/log") {
        log.clear()
        call.respond(HttpStatusCode.NoContent)
    }

    delete("/notifications/log/{id}") {
        val isCleared = playerHub.notifications.clear(call.parameters.getOrFail("id"))
        call.respond(if (isCleared) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
    }

    post("/notifications/log/{id}/resend") {
        val result = playerHub.notifications.resend(call.parameters.getOrFail("id"))

        if (result == null) call.respond(HttpStatusCode.NotFound) else call.respond(result)
    }

    get("/notifications/settings") {
        call.respond(log.settings)
    }

    put("/notifications/settings") {
        call.respond(log.updateSettings(call.receive<NotificationLogSettings>()))
    }

    get("/notifications/unread") {
        val tablet = call.request.queryParameters["tablet"]?.takeIf { it.isNotBlank() }
            ?: throw BadRequestException("tablet is required")

        call.respond(log.unread(tablet))
    }

    post("/notifications/read") {
        val request = call.receive<MarkReadRequest>()

        if (request.tablet.isBlank()) throw BadRequestException("tablet is required")

        log.markRead(request.tablet, request.ids)
        call.respond(HttpStatusCode.NoContent)
    }
}

/** `?tablet=&kind=&level=&since=&search=`; a blank parameter matches everything. */
private fun logQuery(parameters: Parameters): NotificationQuery {
    val kind = parameters["kind"]?.takeIf { it.isNotBlank() }

    return NotificationQuery(
        deviceId = parameters["tablet"]?.takeIf { it.isNotBlank() },
        kind = kind?.let { NotificationKind.fromWire(it) ?: throw BadRequestException("Unknown kind $it") },
        level = parameters["level"]?.takeIf { it.isNotBlank() },
        since = parameters["since"]?.let { it.toLongOrNull() ?: throw BadRequestException("since is epoch ms") },
        search = parameters["search"],
    )
}
