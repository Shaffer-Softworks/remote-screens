package tech.shaffersoftworks.remotescreens.server.routes

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.util.getOrFail
import kotlinx.serialization.Serializable
import tech.shaffersoftworks.remotescreens.server.esp32.Esp32PanelService
import tech.shaffersoftworks.remotescreens.server.routes.model.ErrorResponse

@Serializable
data class AddEsp32PanelRequest(val address: String, val name: String = "", val screenId: String)

@Serializable
data class Esp32PanelCodeRequest(val code: String)

@Serializable
data class Esp32PanelRotationRequest(val rotation: Int)

/** Mounted only on the editor server, inside its ingress protection. */
fun Route.esp32PanelRoutes(panels: Esp32PanelService) {
    route("/esp32-panels") {
        get { call.respond(panels.statuses()) }

        get("/found") { call.respond(panels.find()) }

        post {
            val request = call.receive<AddEsp32PanelRequest>()

            call.panelOperation {
                call.respond(
                    HttpStatusCode.Created,
                    panels.add(address = request.address, name = request.name, screenId = request.screenId),
                )
            }
        }

        route("/{id}") {
            post("/pair") { call.panelOperation { call.respond(panels.pair(call.parameters.getOrFail("id"))) } }

            post("/code") {
                val request = call.receive<Esp32PanelCodeRequest>()
                call.panelOperation { call.respond(panels.typeCode(call.parameters.getOrFail("id"), request.code)) }
            }

            put("/rotation") {
                val request = call.receive<Esp32PanelRotationRequest>()
                call.panelOperation { call.respond(panels.rotate(call.parameters.getOrFail("id"), request.rotation)) }
            }

            route("/calibration") {
                post { call.panelOperation { call.respond(panels.calibrate(call.parameters.getOrFail("id"))) } }

                post("/stop") {
                    call.panelOperation { call.respond(panels.stopCalibration(call.parameters.getOrFail("id"))) }
                }

                delete {
                    call.panelOperation { call.respond(panels.resetCalibration(call.parameters.getOrFail("id"))) }
                }
            }

            delete {
                panels.remove(call.parameters.getOrFail("id"))
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

private suspend fun ApplicationCall.panelOperation(block: suspend () -> Unit) {
    try {
        block()
    } catch (exception: IllegalArgumentException) {
        respond(HttpStatusCode.BadRequest, ErrorResponse(exception.message.orEmpty()))
    } catch (exception: IllegalStateException) {
        respond(HttpStatusCode.Conflict, ErrorResponse(exception.message.orEmpty()))
    }
}
