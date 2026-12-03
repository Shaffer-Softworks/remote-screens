package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.player.PlayerSession
import tech.shaffersoftworks.remotescreens.server.player.PlayerTokens
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.ALL_CAPABILITIES
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.PAIRING_CODE
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.SCREEN
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.TOKEN
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Page choices belong to the tablet that made them: a choice on one tablet neither rebuilds nor changes another
 * tablet on the same screen, a duplicated screen starts from the defaults, and a tablet that reconnects finds its own.
 */
class PanelChoicesPerTabletTest {
    /** One page choice: the page that offers it, the tap that makes it, and what of the tablet's view shows it. */
    private data class Choice(
        val name: String,
        val page: Page,
        val tap: String,
        val view: (FakePlayerSocket) -> String? = ::mainDocument,
    )

    private val choices = listOf(
        Choice("alarm zone", DemoLayout.alarmPage(), "a1|alarm_zone|alarm_control_panel.basement"),
        Choice("lights room", DemoLayout.lightsPage(), "li1|lights_room|kitchen"),
        Choice("camera", DemoLayout.camerasPage(), "cm1|cameras_select|camera.driveway"),
        Choice("energy period", DemoLayout.energyDashboardPage(), "ed1|energy_dash_period|", ::energyPeriod),
        Choice("blinds room", DemoLayout.blindsPage(), "bl1|blinds_room|living_room"),
        Choice("vacuum rooms dialog", DemoLayout.vacuumPage(), "va1|vacuum_rooms|"),
        Choice("security section", DemoLayout.securityPage(), "se1|security_section|locks"),
        Choice("music browse type", DemoLayout.screen().pages.single { it.id == "music" }, "ma1|browse_type|album"),
    )

    /** Two tablets: A (the harness's own) and B, each paired to a screen of the harness's layout. */
    private class Tablets(screens: List<Screen>, screenOfB: String) {
        val harness = SessionHarness(
            screen = screens.first(),
            capabilities = ALL_CAPABILITIES + Protocol.CAPABILITY_ENERGY_DASHBOARD,
        )
        val a: PlayerSession = harness.session
        private val opened = mutableListOf<PlayerSession>()

        init {
            harness.layoutRepository.update { layout ->
                layout.copy(
                    screens = screens,
                    players = layout.players + PlayerRecord(
                        deviceId = OTHER_DEVICE_ID,
                        name = "Kitchen",
                        screenId = screenOfB,
                        tokenHash = PlayerTokens.hash(TOKEN),
                    ),
                )
            }
        }

        /** A new connection from [deviceId], greeted, as after the tablet's app starts or its Wi-Fi comes back. */
        suspend fun connect(deviceId: String, socket: FakePlayerSocket): PlayerSession {
            val session = PlayerSession(
                socket = socket,
                hello = harness.hello.copy(deviceId = deviceId),
                context = harness.context,
                newPairingCode = { PAIRING_CODE },
            )

            opened += session
            session.greetPlayer()

            return session
        }

        fun close() {
            opened.forEach { it.stop() }
            harness.close()
        }
    }

    /** Waits until [view] of [socket] shows something other than [before], and returns it; null on timeout. */
    private suspend fun awaitView(socket: FakePlayerSocket, view: (FakePlayerSocket) -> String?, before: String?) =
        withTimeoutOrNull(TIMEOUT_MS) {
            while (view(socket) == before) delay(POLL_MS)

            view(socket)
        }

    @Test
    fun aChoiceOnOneTabletNeverReachesAnotherOnTheSameScreen() = runBlocking {
        for (choice in choices) {
            val screen = SCREEN.copy(pages = SCREEN.pages + choice.page)
            val tablets = Tablets(screens = listOf(screen), screenOfB = screen.id)

            try {
                val socketA = tablets.harness.socket
                tablets.a.greetPlayer()
                val viewA = awaitView(socketA, choice.view, before = null)
                val socketB = FakePlayerSocket()
                tablets.connect(OTHER_DEVICE_ID, socketB)
                val viewB = awaitView(socketB, choice.view, before = null)
                val rebuildsOfB = rebuilds(socketB)

                tap(socketA, tablets.a, choice.tap)

                assertNotEquals(null, awaitView(socketA, choice.view, before = viewA), "${choice.name}: A shows it")
                assertEquals(rebuildsOfB, rebuilds(socketB), "${choice.name}: tablet B is not rebuilt")

                val socketB2 = FakePlayerSocket()
                tablets.connect(OTHER_DEVICE_ID, socketB2)
                assertEquals(viewB, awaitView(socketB2, choice.view, before = null), "${choice.name}: B is unchanged")
            } finally {
                tablets.close()
            }
        }
    }

    @Test
    fun aDuplicatedScreenStartsFromTheDefaults() = runBlocking {
        val original = SCREEN.copy(pages = SCREEN.pages + DemoLayout.camerasPage())
        val duplicate = original.copy(id = "home-copy", name = "Home (copy)")
        val tablets = Tablets(screens = listOf(original, duplicate), screenOfB = duplicate.id)

        try {
            val socketA = tablets.harness.socket
            tablets.a.greetPlayer()
            val viewA = mainDocument(socketA)
            val socketB = FakePlayerSocket()
            tablets.connect(OTHER_DEVICE_ID, socketB)
            val viewB = mainDocument(socketB)

            tap(socketA, tablets.a, "cm1|cameras_select|camera.driveway")
            assertNotEquals(null, awaitView(socketA, ::mainDocument, before = viewA), "A shows the driveway")

            val socketB2 = FakePlayerSocket()
            tablets.connect(OTHER_DEVICE_ID, socketB2)
            assertEquals(viewB, mainDocument(socketB2), "the copy keeps its tile ids but not A's camera")
        } finally {
            tablets.close()
        }
    }

    @Test
    fun aTabletFindsItsOwnChoiceAfterReconnecting() = runBlocking {
        val screen = SCREEN.copy(pages = SCREEN.pages + DemoLayout.securityPage())
        val tablets = Tablets(screens = listOf(screen), screenOfB = screen.id)

        try {
            val socketA = tablets.harness.socket
            tablets.a.greetPlayer()
            val before = mainDocument(socketA)
            tap(socketA, tablets.a, "se1|security_section|locks")
            val chosen = awaitView(socketA, ::mainDocument, before = before)

            val socket = FakePlayerSocket()
            tablets.connect(SessionHarness.DEVICE_ID, socket)
            assertEquals(chosen, mainDocument(socket), "the Locks section is still chosen")
        } finally {
            tablets.close()
        }
    }

    private suspend fun tap(socket: FakePlayerSocket, session: PlayerSession, ref: String) {
        val rev = socket.sent().filterIsInstance<ServerMessage.Document>().last { it.slot == Slot.MAIN }.rev
        session.handlePlayerMessage(PlayerMessage.Action(slot = Slot.MAIN, rev = rev, metadata = ref))
    }

    private companion object {
        const val OTHER_DEVICE_ID = "kitchen"
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 10L

        /** The bytes of the main document the tablet shows now. */
        fun mainDocument(socket: FakePlayerSocket): String? =
            socket.sent().filterIsInstance<ServerMessage.Document>().lastOrNull { it.slot == Slot.MAIN }?.data

        /** The main documents and Energy dashboards sent to the tablet so far: what a rebuild sends. */
        fun rebuilds(socket: FakePlayerSocket): Int = socket.sent().count { message ->
            (message is ServerMessage.Document && message.slot == Slot.MAIN) || message is ServerMessage.EnergyDashboard
        }

        /** The period the tablet's native Energy dashboard shows now ("Today", "This week"). */
        fun energyPeriod(socket: FakePlayerSocket): String? =
            socket.sent().filterIsInstance<ServerMessage.EnergyDashboard>().lastOrNull()?.periodLabel
    }
}
