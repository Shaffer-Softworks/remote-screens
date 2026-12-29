package tech.shaffersoftworks.remotescreens.server.routes

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.application.install
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import tech.shaffersoftworks.remotescreens.server.config.ServerConfig
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.di.ServerDependencies
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLogResponse
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLogSettings
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.player.PlayerTokens
import tech.shaffersoftworks.remotescreens.server.plugins.configureErrorHandling
import tech.shaffersoftworks.remotescreens.server.plugins.configureSerialization
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.NotificationButton
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.NotificationResult
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.TopBar
import tech.shaffersoftworks.remotescreens.shared.Verb
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets

class NotificationRouteTest {
    /** The page the player shows now: the hub may send it again right after the player connects. */
    private var mainRevision = 0

    private fun withHub(test: suspend (HttpClient, ServerDependencies) -> Unit) = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val http = HttpClient()
        val data = Files.createTempDirectory("notifications").toFile()

        val config = ServerConfig(
            isSupervisor = false, isDemo = true, homeAssistantWebSocketUrl = "",
            homeAssistantRestUrl = "", accessToken = "", dataDir = data,
            staticDir = null, apkDir = null, ingressHost = "127.0.0.1",
            ingressPort = 0, playerPort = 0, hostname = "localhost", version = "test",
        )

        val dependencies = ServerDependencies(config, http, scope)

        dependencies.layoutRepository.update { layout ->
            layout.copy(
                screens = listOf(Screen("home", "Home")),
                players = listOf(
                    PlayerRecord("one", "Kitchen", screenId = "home", tokenHash = PlayerTokens.hash("token")),
                    PlayerRecord("two", "Hallway", screenId = "home"),
                    PlayerRecord("unpaired", "Waiting"),
                ),
            )
        }

        application {
            install(WebSockets)
            configureSerialization()
            configureErrorHandling()

            routing {
                route("/integration") { integrationRoutes(dependencies.screenService, dependencies.playerHub) }
                route("/api") { notificationRoutes(dependencies.playerHub, NotificationSource.EDITOR) }
                webSocket("/player") { dependencies.playerHub.serve(this, "test") }
            }
        }

        try {
            test(createClient { install(ClientWebSockets) }, dependencies)
        } finally {
            scope.cancel()
            http.close()
        }
    }

    private suspend fun HttpClient.notify(request: NotificationRequest, path: String = "/integration/notifications"):
        NotificationResult {
        val response = post(path) {
            contentType(ContentType.Application.Json)
            setBody(Protocol.json.encodeToString(NotificationRequest.serializer(), request))
        }

        assertEquals(HttpStatusCode.OK, response.status)

        return Protocol.json.decodeFromString(NotificationResult.serializer(), response.bodyAsText())
    }

    private suspend fun DefaultWebSocketSession.hello(
        capable: Boolean = true,
        shade: Boolean = false,
        bar: Boolean = false,
    ): ServerMessage.Document {
        val capabilities = buildList {
            if (capable) add(Protocol.CAPABILITY_NOTIFICATIONS)

            if (shade) add(Protocol.CAPABILITY_NOTIFICATION_SHADE)

            if (bar) add(Protocol.CAPABILITY_NOTIFICATION_BAR)
        }

        send(Frame.Text(Protocol.encode(PlayerMessage.Hello(
            deviceId = "one",
            deviceName = "Kitchen",
            token = "token",
            widthDp = 800,
            heightDp = 480,
            density = 1f,
            appVersion = 1,
            capabilities = capabilities,
        ))))

        return untilMessage { it is ServerMessage.Document && it.slot == Slot.MAIN } as ServerMessage.Document
    }

    private suspend fun DefaultWebSocketSession.untilMessage(predicate: (ServerMessage) -> Boolean): ServerMessage =
        withTimeout(10_000) {
            var found: ServerMessage? = null

            while (found == null) {
                val frame = incoming.receive() as? Frame.Text
                val message = frame?.let { Protocol.decodeServer(it.readText()) }

                if (message is ServerMessage.Document && message.slot == Slot.MAIN) mainRevision = message.rev

                if (message != null && predicate(message)) found = message
            }

            found
        }

    /** Taps [ref] on the page and waits for [predicate]. Taps again when a newer page arrives: that tap was too old. */
    private suspend fun DefaultWebSocketSession.tapMainUntil(
        ref: ActionRef,
        predicate: (ServerMessage) -> Boolean,
    ): ServerMessage {
        var answer: ServerMessage

        do {
            val tapped = mainRevision

            send(Frame.Text(Protocol.encode(PlayerMessage.Action(Slot.MAIN, tapped, ref.encode()))))
            answer = untilMessage { predicate(it) || mainRevision != tapped }
        } while (!predicate(answer))

        return answer
    }

    @Test
    fun offlineRecipientsAreQueuedAndUnpairedTabletsExcluded() = withHub { client, _ ->
        val result = client.notify(NotificationRequest("Hi", all = true))
        assertEquals(setOf("one", "two"), result.devices.map { it.deviceId }.toSet())
        assertTrue(result.devices.all { it.status == "queued" })
    }

    @Test
    fun queuedNotificationsFlushWhenTheTabletReconnects() = withHub { client, _ ->
        val queued = client.notify(NotificationRequest("Laundry", targets = listOf("one")))
        assertEquals("queued", queued.devices.single().status)

        client.webSocket("/player") {
            hello()
            val banner = untilMessage { it is ServerMessage.NotificationBanner } as ServerMessage.NotificationBanner
            assertEquals("Laundry", banner.title)
        }
    }

    @Test
    fun exactTargetDoesNotReachOtherTabletsOnTheScreen() = withHub { client, _ ->
        client.webSocket("/player") {
            hello()
            val result = client.notify(NotificationRequest("Laundry", targets = listOf("one")))
            assertEquals(listOf("one"), result.devices.map { it.deviceId })
            assertEquals("sent", result.devices.single().status)
            val banner = untilMessage { it is ServerMessage.NotificationBanner } as ServerMessage.NotificationBanner
            assertEquals("Laundry", banner.title)
            assertEquals(10, banner.timeout)
        }
    }

    @Test
    fun overlappingTargetsAreDeduplicatedAndPartialResultsReturned() = withHub { client, _ ->
        client.webSocket("/player") {
            hello()

            val result = client.notify(
                NotificationRequest("Hi", targets = listOf("one", "home", "home")),
                "/api/notifications",
            )

            assertEquals(2, result.devices.size)
            assertEquals("sent", result.devices.first { it.deviceId == "one" }.status)
            assertEquals("queued", result.devices.first { it.deviceId == "two" }.status)
        }
    }

    @Test
    fun legacyPlayersSkipBannersButReceiveWakeEnabledAlerts() = withHub { client, _ ->
        client.webSocket("/player") {
            hello(capable = false)
            val banner = NotificationRequest("Hi", targets = listOf("one"))
            val alert = banner.copy(presentation = "alert")
            assertEquals("unsupported", client.notify(banner).devices.single().status)
            assertEquals("unsupported", client.notify(alert).devices.single().status)
            assertEquals("sent", client.notify(alert.copy(wake = true)).devices.single().status)
            assertTrue(untilMessage { it is ServerMessage.Wake } is ServerMessage.Wake)
            untilMessage { it is ServerMessage.Document && it.slot == Slot.ALERT }
        }
    }

    @Test
    fun silentAlertHasNoWakeAndRepeatedContentGetsANewRevision() = withHub { client, _ ->
        client.webSocket("/player") {
            hello()

            val request = NotificationRequest(
                "Check garage",
                targets = listOf("one"),
                presentation = "alert",
                timeout = 0,
            )

            client.notify(request)
            val received = untilMessage { it is ServerMessage.Document || it is ServerMessage.Wake }
            val first = received as ServerMessage.Document
            assertFalse(first.wakeOnShow)
            assertEquals(0, first.timeout)
            client.notify(request)
            val second = untilMessage { it is ServerMessage.Document } as ServerMessage.Document
            assertTrue(second.rev > first.rev)
        }
    }

    @Test
    fun staleOrRepeatedBannerActionsCannotInvokeServices() = withHub { client, dependencies ->
        client.webSocket("/player") {
            hello()
            val home = dependencies.homeAssistant as DemoHome

            val request = NotificationRequest(
                "Open?",
                targets = listOf("one"),
                buttons = listOf(NotificationButton("Open", "lock.open")),
            )

            client.notify(request)
            val first = untilMessage { it is ServerMessage.NotificationBanner } as ServerMessage.NotificationBanner
            client.notify(request)
            val second = untilMessage { it is ServerMessage.NotificationBanner } as ServerMessage.NotificationBanner

            val event = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(10_000) { home.events.first { it.type == "remote_screens_alert_action" } }
            }

            send(Frame.Text(Protocol.encode(PlayerMessage.NotificationAction(first.id, 0))))
            send(Frame.Text(Protocol.encode(PlayerMessage.NotificationAction(second.id, 0))))
            send(Frame.Text(Protocol.encode(PlayerMessage.NotificationAction(second.id, 0))))
            send(Frame.Text(Protocol.encode(PlayerMessage.Ping)))
            untilMessage { it == ServerMessage.Pong }
            assertEquals(1, home.calls.count { it.first == "lock" && it.second == "open" })
            assertEquals("one", event.await().data["device"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun invalidRequestsReturn400WithoutBroadcasting() = withHub { client, _ ->
        for (request in listOf(
            NotificationRequest("Hi"),
            NotificationRequest("Hi", targets = listOf("missing")),
            NotificationRequest("Hi", all = true, timeout = 0),
            NotificationRequest("Hi", all = true, camera = "camera.door"),
        )) {
            val response = client.post("/integration/notifications") {
                contentType(ContentType.Application.Json)
                setBody(Protocol.json.encodeToString(NotificationRequest.serializer(), request))
            }

            assertEquals(HttpStatusCode.BadRequest, response.status)
        }
    }

    private suspend fun HttpClient.log(query: String = ""): NotificationLogResponse {
        val response = get("/api/notifications/log$query")
        assertEquals(HttpStatusCode.OK, response.status)

        return LOG_JSON.decodeFromString(NotificationLogResponse.serializer(), response.bodyAsText())
    }

    @Test
    fun everyNotificationIsLoggedWithItsSourceAndEachTabletsStatus() = withHub { client, _ ->
        client.notify(NotificationRequest("Laundry", targets = listOf("one")))

        client.notify(
            NotificationRequest("Leak", all = true, presentation = "alert", timeout = 0),
            "/api/notifications",
        )

        val entries = client.log().entries

        assertEquals(listOf("Leak", "Laundry"), entries.map { it.title })
        assertEquals(NotificationSource.EDITOR, entries.first().source)
        assertEquals(NotificationSource.AUTOMATION, entries.last().source)
        assertEquals(setOf("one", "two"), entries.first().deliveries.map { it.deviceId }.toSet())
        assertTrue(entries.first().deliveries.all { it.status == TabletStatus.QUEUED })
        assertEquals(listOf("Leak"), client.log("?kind=alert").entries.map { it.title })
        assertEquals(listOf("Laundry"), client.log("?search=laun").entries.map { it.title })
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/notifications/log?kind=fax").status)
    }

    @Test
    fun aQueuedNotificationIsLoggedAsSentWhenTheTabletReconnects() = withHub { client, _ ->
        client.notify(NotificationRequest("Laundry", targets = listOf("one")))

        client.webSocket("/player") {
            hello()
            untilMessage { it is ServerMessage.NotificationBanner }
        }

        val delivery = client.log().entries.single().delivery("one")!!

        assertEquals(TabletStatus.SENT, delivery.status)
        assertEquals(listOf(TabletStatus.QUEUED, TabletStatus.SENT), delivery.events.map { it.status })
    }

    @Test
    fun aBannerButtonPressIsLogged() = withHub { client, _ ->
        client.webSocket("/player") {
            hello()

            client.notify(
                NotificationRequest("Open?", targets = listOf("one"), buttons = listOf(NotificationButton("Open"))),
            )

            val banner = untilMessage { it is ServerMessage.NotificationBanner } as ServerMessage.NotificationBanner
            send(Frame.Text(Protocol.encode(PlayerMessage.NotificationAction(banner.id, 0))))
            send(Frame.Text(Protocol.encode(PlayerMessage.Ping)))
            untilMessage { it == ServerMessage.Pong }
        }

        val delivery = client.log().entries.single().delivery("one")!!

        assertEquals(TabletStatus.PRESSED, delivery.status)
        assertEquals("Open", delivery.events.last().detail)
    }

    @Test
    fun clearOneEverywhereAndSendAgain() = withHub { client, _ ->
        client.notify(NotificationRequest("Laundry", targets = listOf("one")))
        val id = client.log().entries.single().id

        val resent = client.post("/api/notifications/log/$id/resend")
        assertEquals(HttpStatusCode.OK, resent.status)
        assertEquals(2, client.log().entries.size)
        assertEquals(NotificationSource.EDITOR, client.log().entries.first().source)

        assertEquals(HttpStatusCode.NoContent, client.delete("/api/notifications/log/$id").status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/api/notifications/log/$id").status)
        assertEquals(1, client.log().entries.size)
    }

    @Test
    fun settingsAreSavedAndValidated() = withHub { client, _ ->
        val response = client.put("/api/notifications/settings") {
            contentType(ContentType.Application.Json)

            setBody(
                """{"retentionDays":500,"logAnnouncements":false,"showPullTab":true,""" +
                    """"allTablets":false,"shadeTablets":["one"]}""",
            )
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val saved = client.log().settings

        assertEquals(NotificationLogSettings.MAX_RETENTION_DAYS, saved.retentionDays)
        assertFalse(saved.logAnnouncements)
        assertEquals(listOf("one"), saved.shadeTablets)
    }

    @Test
    fun anAnnouncementIsLoggedPerTabletWhenTheSettingsAskForIt() = withHub { client, _ ->
        val announce = """{"action":"announce","targets":[],"url":"http://ha/tts.mp3","title":"Dinner"}"""

        client.post("/integration/media") {
            contentType(ContentType.Application.Json)
            setBody(announce)
        }

        val entry = client.log().entries.single()

        assertEquals("Dinner", entry.title)
        assertTrue(entry.deliveries.all { it.status == TabletStatus.OFFLINE })

        client.put("/api/notifications/settings") {
            contentType(ContentType.Application.Json)
            setBody("""{"logAnnouncements":false}""")
        }

        client.post("/integration/media") {
            contentType(ContentType.Application.Json)
            setBody(announce)
        }

        assertEquals(1, client.log().entries.size)
    }

    @Test
    fun theShadeTabCountsUnreadAndTheShadeMarksThemRead() = withHub { client, dependencies ->
        // The hub's loop passes log changes on to the tablets.
        dependencies.playerHub.start()

        client.webSocket("/player") {
            hello(shade = true)
            untilMessage { it is ServerMessage.NotificationTab }

            client.notify(NotificationRequest("Laundry", targets = listOf("one")))

            val tab = untilMessage {
                it is ServerMessage.NotificationTab && it.unread == 1
            } as ServerMessage.NotificationTab

            assertTrue(tab.visible)

            send(Frame.Text(Protocol.encode(PlayerMessage.NotificationShade)))

            val shade = untilMessage {
                it is ServerMessage.Document && it.slot == Slot.OVERLAY
            } as ServerMessage.Document

            val markRead = ActionRef(tile = "shade", verb = Verb.SHADE_MARK_READ).encode()

            send(Frame.Text(Protocol.encode(PlayerMessage.Action(Slot.OVERLAY, shade.rev, markRead))))
            untilMessage { it is ServerMessage.NotificationTab && it.unread == 0 }

            val unread = client.get("/api/notifications/unread?tablet=one").bodyAsText()
            assertEquals("[]", unread)
        }
    }

    @Test
    fun theTopBarBellCountsUnreadAndOpensTheShade() = withHub { client, dependencies ->
        // The hub's loop passes log changes on to the tablets.
        dependencies.playerHub.start()

        client.webSocket("/player") {
            hello(shade = true, bar = true)

            val tab = untilMessage { it is ServerMessage.NotificationTab } as ServerMessage.NotificationTab

            assertTrue(tab.visible)
            assertFalse(tab.showTab)

            client.notify(NotificationRequest("Laundry", targets = listOf("one")))

            val bell = untilMessage { message ->
                message is ServerMessage.Vars &&
                    message.vars.any { it.name == Vars.NOTIFICATION_UNREAD && it.value == "1" }
            } as ServerMessage.Vars

            val values = bell.vars.associate { it.name to it.value }

            assertEquals(Vars.VISIBLE.toString(), values[Vars.NOTIFICATION_BELL])
            assertEquals(Vars.VISIBLE.toString(), values[Vars.NOTIFICATION_QUIET])
            assertEquals(Vars.GONE.toString(), values[Vars.NOTIFICATION_NEEDS_YOU])

            tapMainUntil(ActionRef(tile = "shade", verb = Verb.SHADE_OPEN)) {
                it is ServerMessage.Document && it.slot == Slot.OVERLAY
            }
        }
    }

    private suspend fun ServerDependencies.useTopBar(topBar: TopBar) {
        layoutRepository.update { layout -> layout.copy(screens = layout.screens.map { it.copy(topBar = topBar) }) }
    }

    @Test
    fun aHiddenTopBarLeavesThePullTabByDefault() = withHub { client, dependencies ->
        dependencies.useTopBar(TopBar(show = false))

        client.webSocket("/player") {
            hello(shade = true, bar = true)

            val tab = untilMessage { it is ServerMessage.NotificationTab } as ServerMessage.NotificationTab

            assertTrue(tab.visible)
            assertTrue(tab.showTab)
        }
    }

    @Test
    fun aHiddenTopBarCanHideThePullTabAndKeepTheSwipe() = withHub { client, dependencies ->
        dependencies.useTopBar(TopBar(show = false, notifications = false))

        client.webSocket("/player") {
            hello(shade = true, bar = true)

            val tab = untilMessage { it is ServerMessage.NotificationTab } as ServerMessage.NotificationTab

            assertTrue(tab.visible)
            assertFalse(tab.showTab)

            send(Frame.Text(Protocol.encode(PlayerMessage.NotificationShade)))
            untilMessage { it is ServerMessage.Document && it.slot == Slot.OVERLAY }
        }
    }

    @Test
    fun aPlayerThatIgnoresShowTabGetsNoTabAtAll() = withHub { client, dependencies ->
        dependencies.useTopBar(TopBar(show = false, notifications = false))

        client.webSocket("/player") {
            hello(shade = true)

            val tab = untilMessage { it is ServerMessage.NotificationTab } as ServerMessage.NotificationTab

            assertFalse(tab.visible)
        }
    }

    @Test
    fun notificationsOffHideTheTabWithTheTopBarShown() = withHub { client, dependencies ->
        dependencies.useTopBar(TopBar(show = true, notifications = false))

        client.webSocket("/player") {
            hello(shade = true, bar = true)

            val tab = untilMessage { it is ServerMessage.NotificationTab } as ServerMessage.NotificationTab

            assertTrue(tab.visible)
            assertFalse(tab.showTab)
        }
    }

    @Test
    fun theRetiredHiddenBarSwitchFoldsIntoNotifications() {
        assertFalse(TopBar(show = false, tabWhenHidden = false).validated().notifications)
        assertTrue(TopBar(show = false).validated().notifications)
    }

    @Test
    fun acknowledgingInTheShadeClosesTheOpenAlert() = withHub { client, dependencies ->
        // The hub's loop passes log changes on to the tablets.
        dependencies.playerHub.start()

        client.webSocket("/player") {
            hello(shade = true)

            client.notify(NotificationRequest("Leak", targets = listOf("one"), presentation = "alert", timeout = 0))
            untilMessage { it is ServerMessage.Document && it.slot == Slot.ALERT }
            untilMessage { it is ServerMessage.NotificationTab && it.needsYou }

            send(Frame.Text(Protocol.encode(PlayerMessage.NotificationShade)))

            val shade = untilMessage {
                it is ServerMessage.Document && it.slot == Slot.OVERLAY
            } as ServerMessage.Document

            val id = client.log().entries.single().id
            val ack = ActionRef(tile = "shade", verb = Verb.SHADE_BUTTON, arg = "$id:ack").encode()

            send(Frame.Text(Protocol.encode(PlayerMessage.Action(Slot.OVERLAY, shade.rev, ack))))
            untilMessage { it == ServerMessage.Close(Slot.ALERT) }
            untilMessage { it is ServerMessage.NotificationTab && !it.needsYou }
        }

        assertEquals(TabletStatus.ACKNOWLEDGED, client.log().entries.single().delivery("one")?.status)
    }

    @Test
    fun aTabletLeftOutOfTheShadeSettingsGetsNoTab() = withHub { client, _ ->
        client.put("/api/notifications/settings") {
            contentType(ContentType.Application.Json)
            setBody("""{"allTablets":false,"shadeTablets":["two"]}""")
        }

        client.webSocket("/player") {
            hello(shade = true)
            val tab = untilMessage { it is ServerMessage.NotificationTab } as ServerMessage.NotificationTab

            assertFalse(tab.visible)
        }
    }

    private companion object {
        val LOG_JSON = Json { ignoreUnknownKeys = true }
    }
}
