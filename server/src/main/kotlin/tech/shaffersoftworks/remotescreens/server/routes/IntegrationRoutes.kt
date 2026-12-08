package tech.shaffersoftworks.remotescreens.server.routes

import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.player.PlayerHub
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.routes.model.IntegrationScreenResponse
import tech.shaffersoftworks.remotescreens.server.routes.model.MediaRequest
import tech.shaffersoftworks.remotescreens.server.routes.model.OpenPageRequest
import tech.shaffersoftworks.remotescreens.server.routes.model.TargetsRequest
import tech.shaffersoftworks.remotescreens.server.service.ScreenService
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.util.getOrFail
import kotlinx.serialization.json.JsonObject

/** The API the Home Assistant integration polls and calls, under `/integration` and its key. */
fun Route.integrationRoutes(screenService: ScreenService, playerHub: PlayerHub) {
    notificationRoutes(playerHub, NotificationSource.AUTOMATION)
    mediaRoutes(playerHub)

    get("/screens") {
        val players = playerHub.playerStatuses()

        val screens = screenService.screens().map { screen ->
            IntegrationScreenResponse(
                id = screen.id,
                name = screen.name,
                settings = screen.settings,
                pages = screen.pages.map { it.title },
                players = players.filter { it.screenId == screen.id },
            )
        }

        call.respond(screens)
    }

    get("/players") {
        call.respond(playerHub.playerStatuses())
    }

    post("/screens/{id}/settings") {
        val isPatched = screenService.patchSettings(
            call.parameters.getOrFail("id"),
            call.receive<JsonObject>(),
        )

        call.respond(if (isPatched) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
    }

    post("/alert") {
        playerHub.showAlert(call.receive<Alert>())
        call.respond(HttpStatusCode.NoContent)
    }

    post("/open_page") {
        val request = call.receive<OpenPageRequest>()
        playerHub.openPage(request.targets, request.page)
        call.respond(HttpStatusCode.NoContent)
    }

    post("/wake") {
        playerHub.wake(call.receive<TargetsRequest>().targets)
        call.respond(HttpStatusCode.NoContent)
    }

    post("/close") {
        playerHub.closeOverlays(call.receive<TargetsRequest>().targets)
        call.respond(HttpStatusCode.NoContent)
    }

    post("/identify") {
        playerHub.identify(call.receive<TargetsRequest>().targets)
        call.respond(HttpStatusCode.NoContent)
    }

    post("/reload") {
        playerHub.reload(call.receive<TargetsRequest>().targets)
        call.respond(HttpStatusCode.NoContent)
    }

    post("/restart") {
        playerHub.sendTo(call.receive<TargetsRequest>().targets, ServerMessage.Restart) { it.restart }
        call.respond(HttpStatusCode.NoContent)
    }
}

/** The tablets' speakers, which the integration's media players drive. See [MediaRequest]. */
private fun Route.mediaRoutes(playerHub: PlayerHub) {
    post("/media") {
        val request = call.receive<MediaRequest>()
        val command = request.command()

        if (command == null) {
            call.respond(HttpStatusCode.BadRequest, "play and announce need an http or https url")
        } else {
            playerHub.notifications.sendMedia(request.targets, command)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

