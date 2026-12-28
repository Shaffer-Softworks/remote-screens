package tech.shaffersoftworks.remotescreens.server.routes

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.util.getOrFail
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.data.pictures.BackgroundStore
import tech.shaffersoftworks.remotescreens.server.di.ServerDependencies
import tech.shaffersoftworks.remotescreens.server.esp32.Esp32PanelService
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.player.PlayerHub
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.PanelSupport
import tech.shaffersoftworks.remotescreens.server.render.widgets.Icons
import tech.shaffersoftworks.remotescreens.server.routes.model.AdoptPlayerRequest
import tech.shaffersoftworks.remotescreens.server.routes.model.BackgroundImageResponse
import tech.shaffersoftworks.remotescreens.server.routes.model.EnrollmentRequest
import tech.shaffersoftworks.remotescreens.server.routes.model.ErrorResponse
import tech.shaffersoftworks.remotescreens.server.routes.model.ReadingsRequest
import tech.shaffersoftworks.remotescreens.server.routes.model.RenamePlayerRequest
import tech.shaffersoftworks.remotescreens.server.routes.model.ServerInfoResponse
import tech.shaffersoftworks.remotescreens.server.service.CreateScreenRequest
import tech.shaffersoftworks.remotescreens.server.service.EnrollmentService
import tech.shaffersoftworks.remotescreens.server.service.EnrollmentUnavailableException
import tech.shaffersoftworks.remotescreens.server.service.HomeAssistantCatalogService
import tech.shaffersoftworks.remotescreens.server.service.ScreenFile
import tech.shaffersoftworks.remotescreens.server.service.ScreenService
import tech.shaffersoftworks.remotescreens.server.service.ThemeService
import tech.shaffersoftworks.remotescreens.server.service.validation.ScreenValidator
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.Preferences
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.Theme

private const val MAX_ICON_PATHS = 400
private const val MAX_PLAYER_NAME_LENGTH = 60

/** The editor's API, under ingress. */
fun Route.editorRoutes(dependencies: ServerDependencies) {
    route("/api") {
        sentryMappingRoutes(dependencies.sentryMappings)
        adbRoutes(dependencies.adbService)
        notificationRoutes(dependencies.playerHub, NotificationSource.EDITOR)
        infoRoutes(dependencies)
        screenRoutes(dependencies.screenService, dependencies.backgroundStore)
        themeRoutes(dependencies.themeService)

        playerManagementRoutes(
            playerHub = dependencies.playerHub,
            playerApkRepository = dependencies.playerApkRepository,
            esp32Panels = dependencies.esp32Panels,
        )

        esp32PanelRoutes(dependencies.esp32Panels)
        enrollmentRoutes(dependencies.enrollmentService)
        homeAssistantRoutes(dependencies.homeAssistantCatalogService)

        post("/alert") {
            dependencies.playerHub.showAlert(call.receive<Alert>(), NotificationSource.EDITOR)
            call.respond(HttpStatusCode.NoContent)
        }

        get("/assist/pipelines") {
            call.respond(dependencies.assistRuns.listPipelines())
        }

        get("/grid") {
            val width = call.request.queryParameters["w"]?.toFloatOrNull() ?: throw BadRequestException(
                "w",
            )

            val height = call.request.queryParameters["h"]?.toFloatOrNull() ?: throw BadRequestException(
                "h",
            )

            call.respond(Grid.suggest(width, height))
        }
    }
}

private fun Route.infoRoutes(dependencies: ServerDependencies) {
    get("/info") {
        val config = dependencies.config
        val homeAssistant = dependencies.homeAssistant
        val homeAssistantConfig = homeAssistant.config.value

        val info = ServerInfoResponse(
            version = config.version,
            isDemo = config.isDemo,
            isConnected = homeAssistant.isConnected.value,
            language = dependencies.screenService.preferences().language ?: homeAssistantConfig.language,
            haVersion = homeAssistantConfig.version,
            locationName = homeAssistantConfig.locationName,
            playerApp = dependencies.playerApkRepository.current()?.displayVersion,
            isIntegrationInstalled = config.isDemo || homeAssistantConfig.isIntegrationLoaded,
            hasEsp32Panels = dependencies.esp32Panels.isAvailable,
            panelSupport = PanelSupport.CURRENT,
        )

        call.respond(info)
    }
}

private fun Route.screenRoutes(screenService: ScreenService, backgrounds: BackgroundStore) {
    get("/layout") { call.respond(screenService.redactedLayout()) }

    put("/preferences") {
        call.respond(screenService.updatePreferences(call.receive<Preferences>()))
    }

    post("/screens") {
        call.respond(
            HttpStatusCode.Created,
            screenService.createScreen(call.receive<CreateScreenRequest>()),
        )
    }

    post("/screens/import") {
        call.respond(
            HttpStatusCode.Created,
            screenService.importScreen(call.receive<ScreenFile>()),
        )
    }

    put("/screens/{id}") {
        val screenId = call.parameters.getOrFail("id")
        val updated = screenService.updateScreen(screenId, call.receive<Screen>())

        if (updated == null) call.respond(HttpStatusCode.NotFound) else call.respond(updated)
    }

    delete("/screens/{id}") {
        screenService.deleteScreen(call.parameters.getOrFail("id"))
        call.respond(HttpStatusCode.NoContent)
    }

    route("/screens/{id}/pages/{pageId}/background") {
        post {
            val screenId = call.parameters.getOrFail("id")
            val pageId = call.parameters.getOrFail("pageId")

            if (!screenService.containsScreen(screenId)) {
                call.respond(HttpStatusCode.NotFound)

                return@post
            }

            val token = backgrounds.save(screenId = screenId, pageId = pageId, bytes = readBackground(call))
            call.respond(BackgroundImageResponse(token))
        }

        get {
            val image = backgrounds.read(
                screenId = call.parameters.getOrFail("id"),
                pageId = call.parameters.getOrFail("pageId"),
                token = call.request.queryParameters["v"].orEmpty(),
            )

            if (image == null) {
                call.respond(HttpStatusCode.NotFound)
            } else {
                val contentType = if (image.isPng) ContentType.Image.PNG else ContentType.Image.JPEG
                call.respondBytes(image.bytes, contentType)
            }
        }
    }
}

/** The uploaded file, or a 400 when it is missing or larger than the wallpaper limit. */
private suspend fun readBackground(call: ApplicationCall): ByteArray {
    val multipart = call.receiveMultipart(formFieldLimit = BackgroundStore.MAX_BYTES.toLong())
    var uploaded: ByteArray? = null

    multipart.forEachPart { part ->
        try {
            if (part is PartData.FileItem && uploaded == null) {
                val limit = BackgroundStore.MAX_BYTES.toLong() + 1
                val read = part.provider().readBuffer(limit).readByteArray()

                if (read.size > BackgroundStore.MAX_BYTES) {
                    throw BadRequestException("Image must be 8 MB or smaller")
                }

                uploaded = read
            }
        } finally {
            part.release()
        }
    }

    return uploaded ?: throw BadRequestException("Choose an image")
}

private fun Route.themeRoutes(themeService: ThemeService) {
    get("/themes") { call.respond(themeService.allThemes()) }

    put("/themes/{id}") {
        call.respond(themeService.saveTheme(call.parameters.getOrFail("id"), call.receive<Theme>()))
    }

    delete("/themes/{id}") {
        themeService.deleteTheme(call.parameters.getOrFail("id"))
        call.respond(HttpStatusCode.NoContent)
    }
}

private fun Route.playerManagementRoutes(
    playerHub: PlayerHub,
    playerApkRepository: PlayerApkRepository,
    esp32Panels: Esp32PanelService,
) {
    get("/players") { call.respond(playerHub.playerStatuses()) }

    get("/player.apk") {
        val apk = playerApkRepository.current()

        if (apk == null) call.respond(HttpStatusCode.NotFound) else call.respondApk(apk.file)
    }

    post("/pair") {
        val request = call.receive<AdoptPlayerRequest>()
        val code = request.code ?: throw BadRequestException("No code")
        val isAdopted = playerHub.assignScreen(codeOrDeviceId = code, screenId = request.screenId, name = request.name)
        call.respond(if (isAdopted) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
    }

    route("/players/{id}") {
        post("/adopt") {
            val request = call.receive<AdoptPlayerRequest>()

            val isAdopted = playerHub.assignScreen(
                codeOrDeviceId = call.parameters.getOrFail("id"),
                screenId = request.screenId,
                name = request.name,
            )

            call.respond(if (isAdopted) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
        }

        patch {
            val name = call.receive<RenamePlayerRequest>().name.trim().take(MAX_PLAYER_NAME_LENGTH)
            val deviceId = call.parameters.getOrFail("id")
            playerHub.rename(deviceId, name)
            esp32Panels.rename(deviceId, name)
            call.respond(HttpStatusCode.NoContent)
        }

        delete {
            val deviceId = call.parameters.getOrFail("id")
            // For an ESP32 panel this ends its bridge and drops its key as well.
            esp32Panels.remove(deviceId)
            playerHub.removePlayer(deviceId)
            call.respond(HttpStatusCode.NoContent)
        }

        post("/sentry-test") {
            call.respond(playerHub.testSentry(call.parameters.getOrFail("id")))
        }

        post("/identify") {
            playerHub.identify(call.parameters.getOrFail("id"))
            call.respond(HttpStatusCode.NoContent)
        }

        post("/preview") {
            val screen = ScreenValidator.validate(call.receive<Screen>())
            val isShown = playerHub.preview(call.parameters.getOrFail("id"), screen)
            call.respond(if (isShown) HttpStatusCode.NoContent else HttpStatusCode.NotFound)
        }
    }
}

private fun Route.enrollmentRoutes(enrollmentService: EnrollmentService) {
    post("/enrollment") {
        val request = call.receive<EnrollmentRequest>()

        try {
            call.respond(enrollmentService.createEnrollment(request))
        } catch (exception: EnrollmentUnavailableException) {
            call.respond(HttpStatusCode.Conflict, ErrorResponse(exception.message.orEmpty()))
        }
    }
}

private fun Route.homeAssistantRoutes(catalogService: HomeAssistantCatalogService) {
    get("/entities") { call.respond(catalogService.entities()) }
    post("/readings") { call.respond(catalogService.readings(call.receive<ReadingsRequest>())) }
    get("/areas") { call.respond(catalogService.areas()) }

    get("/icons") {
        call.respond(Icons.search(call.request.queryParameters["q"].orEmpty()))
    }

    get("/icons/paths") {
        val names = call.request.queryParameters["names"].orEmpty()
            .split(',')
            .filter { it.isNotBlank() }
            .take(MAX_ICON_PATHS)

        call.respond(names.associateWith { Icons.path(it) })
    }
}
