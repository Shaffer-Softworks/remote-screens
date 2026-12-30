package tech.shaffersoftworks.remotescreens.server.render

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUi
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.PanelCardRenderer
import tech.shaffersoftworks.remotescreens.server.render.freeform.FreeFormFixture
import tech.shaffersoftworks.remotescreens.server.render.notifications.PanelNotificationRenderer
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.ColorRule
import tech.shaffersoftworks.remotescreens.shared.ColorTarget
import tech.shaffersoftworks.remotescreens.shared.Condition
import tech.shaffersoftworks.remotescreens.shared.ConditionOp
import tech.shaffersoftworks.remotescreens.shared.GridSize
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import tech.shaffersoftworks.remotescreens.shared.NodeStyle
import tech.shaffersoftworks.remotescreens.shared.NodeTypes
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TapAction
import tech.shaffersoftworks.remotescreens.shared.TapType
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TileKind
import tech.shaffersoftworks.remotescreens.shared.TopBar
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The operations a clock and a few entity tiles emit. The ESP32 player implements this set.
 * Shaders, flow, bitmaps and long-press stay out of the page. A bitmap may be in a card.
 *
 * Each screen is drawn at both [DEVICES] sizes. A failure lists the operations the player does not know, and the ones
 * the clock and tiles no longer send at any size. `WRITE_PANEL_RC=1` also replaces the document the firmware's host
 * test reads.
 */
class PanelOpcodeBudgetTest : RenderFixture() {
    @Test
    fun aClockAndTilesStayInsideThePanelOpcodeSet() {
        val docs = DEVICES.map { device ->
            val doc = ScreenRenderer.render(panelScreen(), device, panelInput(panelScreen()))

            writePanelDocument(device, doc.bytes)
            assertTrue(doc.bytes.size < PANEL_BYTE_BUDGET, "panel document is ${doc.bytes.size} bytes")

            doc
        }

        assertDrawsOnPanel(panelScreen())

        // Each size leaves some out: only the small one drops lines that don't fit, only the board has a level bar.
        val unusedParsed = PANEL_OPCODES - docs.flatMap(::parsedOpcodes).toSet()
        val unusedOnWire = WIRE_OPCODES - docs.flatMap(::wireOpcodes).toSet()

        assertEquals(emptySet(), unusedParsed, "no longer parsed")
        assertEquals(emptySet(), unusedOnWire, "no longer on the wire")
    }

    @Test
    fun aRicherScreenDropsWhatThePanelCannotDraw() {
        val richer = panelScreen().copy(
            topBar = TopBar(show = true),
            navBar = NavBar(show = true),
            pages = listOf(
                panelScreen().pages.single().copy(
                    tiles = panelScreen().pages.single().tiles + listOf(
                        Tile(
                            id = "climate",
                            kind = TileKind.CLIMATE.wire,
                            col = 0,
                            row = 0,
                            full = true,
                            hold = TapAction(type = TapType.CARD),
                        ),
                        Tile(
                            id = "camera",
                            entityId = "camera.front_door",
                            col = 1,
                            row = 0,
                        ),
                        Tile(
                            id = "person",
                            kind = TileKind.PERSON.wire,
                            entityId = "person.michael",
                            col = 0,
                            row = 1,
                        ),
                    ),
                ),
            ),
        )

        val profile = richer.forPanel()
        val tileIds = profile.pages.single().tiles.map { tile -> tile.id }

        assertEquals(listOf("home"), profile.pages.map { page -> page.id })
        assertEquals(true, profile.topBar.show)
        assertEquals(true, profile.navBar.show)
        assertEquals(listOf("clock", "lamp", "temp"), tileIds)
        assertTrue(profile.pages.single().tiles.all { tile -> tile.hold.type == TapType.NONE })

        assertDrawsOnPanel(profile)
    }

    @Test
    fun whatOnlyATabletHasLeavesTheTopBar() {
        val screen = panelScreen().copy(topBar = TopBar(wifi = true, battery = true, people = false))
        val shown = screen.copy(settings = screen.settings.copy(assist = true, brightness = 40)).forPanel()

        assertEquals(TopBar(wifi = true, people = false), shown.topBar)
        assertFalse(shown.settings.assist)
        assertEquals(40, shown.settings.brightness)
    }

    @Test
    fun theEditorHearsWhatAPanelDraws() {
        val support = PanelSupport.CURRENT

        for (type in NodeTypes.ALL) {
            val shown = panelScreen().copy(
                pages = listOf(Page(id = "home", title = "Home", root = Node(id = "part", type = type))),
            ).forPanel().pages.single().root

            // Space that was asked for looks the same as space for a component that cannot be drawn.
            assertEquals(type == "spacer" || shown?.type != "spacer", type in support.components, type)
        }

        assertEquals(setOf("button", "clock", "input_button", "nav", "scene", "script", "sensor"), support.tileKinds)
        assertTrue(listOf("camera", "person", "energy").all { kind -> kind in support.kindsWithoutCard })
        assertFalse("light" in support.kindsWithoutCard)
    }

    @Test
    fun aSecondPageStaysInOrder() {
        val clock = Node(
            id = "face",
            type = "column",
            children = listOf(Node(id = "time", type = "clock", props = mapOf("show" to "time"))),
        )

        val screen = panelScreen().copy(
            topBar = TopBar(show = true, wifi = true),
            navBar = NavBar(show = true),
            pages = panelScreen().pages + Page(id = "more", title = "Page 2", root = clock),
        )

        val profile = screen.forPanel()

        assertEquals(listOf("home", "more"), profile.pages.map { page -> page.id })
        assertEquals("home", profile.homePage)
        assertEquals("time", profile.pages[1].root?.children?.single()?.id)

        assertDrawsOnPanel(profile)
    }

    @Test
    fun aFreeFormPageKeepsTheLayoutTheEditorShows() {
        val designed = panelScreen().copy(
            pages = listOf(
                panelScreen().pages.single().copy(
                    root = Node(
                        id = "page",
                        type = "column",
                        children = listOf(
                            Node(id = "title", type = "text", props = mapOf("text" to "Kitchen")),
                        ),
                    ),
                ),
            ),
        )

        val profile = designed.forPanel()

        assertEquals("column", profile.pages.single().root?.type)
        assertEquals("title", profile.pages.single().root?.children?.single()?.id)
        assertEquals(false, profile.topBar.show)
        assertDrawsOnPanel(profile)
    }

    /** Each component of a free-form page alone in a column, so a failure names the ones the panel cannot draw. */
    @Test
    fun everyFreeFormComponentStaysInsideThePanelOpcodeSet() {
        val problems = freeFormComponents().mapNotNull { node ->
            val root = Node(id = "alone", type = "column", size = NodeSize("fill", "fill"), children = listOf(node))
            val page = Page(id = "home", title = "Home", root = root)
            val drawn = DRAWN_BY_COMPONENT[node.type].orEmpty() + OUTLINE
            val unknown = unknownOpcodes(panelScreen().copy(pages = listOf(page)).forPanel()) - drawn

            if (unknown.isEmpty()) null else "${node.type} (${node.id}): ${unknown.joinToString()}"
        }

        assertTrue(problems.isEmpty(), "outside the budget:\n${problems.joinToString(separator = "\n")}")
    }

    /** Alone, and then all together inside every container, beside a grid page and with every effect turned on. */
    @Test
    fun noFreeFormComponentMakesThePanelRefuseTheDocument() {
        val dressed = freeFormComponents().map { node -> node.dressed() }

        val nested = listOf("flow", "column", "tabs", "box", "row").fold(dressed) { inside, type ->
            listOf(
                Node(
                    id = "in-$type",
                    type = type,
                    size = NodeSize("fill", "fill"),
                    children = inside,
                    props = mapOf("scroll" to "true"),
                ),
            )
        }

        val drawnByComponents = DRAWN_BY_COMPONENT.values.flatten().toSet() + OUTLINE
        val later = Node(id = "later", type = "hologram", size = NodeSize("dp:40", "dp:40"))

        val problems = (dressed + nested + later).mapNotNull { node ->
            val page = Page(id = "free", title = "Free", root = node, backgroundImage = "1735000000000")
            val screen = panelScreen().let { it.copy(pages = it.pages + page) }
            val refused = unknownOpcodes(screen.forPanel(), states = withPhotos()) - drawnByComponents

            if (refused.isEmpty()) null else "${node.type} (${node.id}): ${refused.joinToString()}"
        }

        assertTrue(problems.isEmpty(), problems.joinToString(separator = "\n"))
    }

    /** Every tile kind and demo entity in a free-form page and on a grid, at the sizes a panel's grid can give. */
    @Test
    fun noTileMakesThePanelRefuseTheDocument() {
        val kinds = TileKind.entries.map { kind -> Tile(id = "tile", kind = kind.wire) }

        val people = listOf("circle", "rounded").map { shape ->
            Tile(id = "tile", entityId = PERSON, options = mapOf("shape" to shape))
        }

        val entities = ha.states.value.keys.map { entityId -> Tile(id = "tile", entityId = entityId) }

        val problems = (kinds + people + entities).flatMap { tile ->
            TILE_GRIDS.mapNotNull { grid ->
                val free = Node(id = "card", type = "tile", size = NodeSize("fill", "fill"), tile = tile)

                val screen = panelScreen().copy(
                    grid = grid,
                    pages = listOf(
                        Page(id = "home", title = "Home", tiles = listOf(tile)),
                        Page(id = "free", title = "Free", root = free),
                    ),
                )

                val readAnyway = if (tile.entityId?.startsWith("fan.") == true) FAN_ICON_OPCODES else emptySet()
                val refused = unknownOpcodes(screen.forPanel(), states = withPhotos()) - readAnyway

                if (refused.isEmpty()) null else "${tile.kind ?: tile.entityId} in $grid: ${refused.joinToString()}"
            }
        }

        assertTrue(problems.isEmpty(), problems.joinToString(separator = "\n"))
    }

    /** A component keeps its outline, and a rule's colour for it comes as a live value like any other. */
    @Test
    fun anOutlineAndItsRuleReachThePanel() {
        val lampIsOff = Condition(entityId = LAMP, op = ConditionOp.OFF)
        val rule = ColorRule(condition = lampIsOff, color = "#FF8800", target = ColorTarget.BORDER)
        val framed = Node(id = "framed", type = "box", style = NodeStyle(border = 3f, borderColor = "accent"))
        val ruled = Node(id = "ruled", type = "box", colorWhen = listOf(rule))
        val root = Node(id = "root", type = "column", children = listOf(framed, ruled))
        val screen = panelScreen().copy(pages = listOf(Page(id = "home", title = "Home", root = root))).forPanel()
        val shown = screen.pages.single().root ?: error("the page keeps its layout")
        val doc = ScreenRenderer.render(screen, SMALL_PANEL, panelInput(screen))
        val colors = doc.vars(ha.states.value).filterKeys { name -> "rule_border" in name }

        assertEquals(listOf(framed.style, ruled.style), shown.children.map { node -> node.style })
        assertTrue(OUTLINE in wireOpcodes(doc))
        assertEquals(1, colors.size, "one colour that follows the rule")
    }

    /** Firmware that tells where a finger moves gets the scrolling that a tablet gets, and older firmware none. */
    @Test
    fun aRowOrColumnScrollsOnlyWhereThePanelCan() {
        val rows = List(SCROLLED_ROWS) { index ->
            Node(id = "row-$index", type = "text", size = NodeSize("fill", "dp:80"), props = mapOf("text" to "$index"))
        }

        val list = Node(
            id = "list",
            type = "column",
            size = NodeSize("fill", "fill"),
            children = rows,
            props = mapOf("scroll" to "true"),
        )

        val screen = panelScreen().copy(pages = listOf(Page(id = "home", title = "Home", root = list)))

        for (canScroll in listOf(true, false)) {
            val shown = screen.panelProfile(canScroll = canScroll, hasSignal = true)
            val doc = ScreenRenderer.render(shown, SMALL_PANEL, panelInput(shown))

            assertEquals(canScroll, SCROLLED in wireOpcodes(doc), "can scroll: $canScroll")
            assertEquals(emptySet(), wireOpcodes(doc) - WIRE_OPCODES - SCROLLING)
        }
    }

    @Test
    fun whatThePanelCannotReadLeavesItsRoomAndItsWords() {
        val gauge = Node(id = "ring", type = "gauge", props = mapOf("size" to "120"), bind = NodeBinding(LAMP))
        val glide = Node(id = "glide", type = "text", props = mapOf("text" to "Long words", "marquee" to "true"))
        val photo = Node(id = "cam", type = "image", size = NodeSize("fill", "dp:90"))
        val hands = Node(id = "hands", type = "analog", props = mapOf("size" to "140"))
        val root = Node(id = "root", type = "flow", children = listOf(gauge, glide, photo, hands))
        val screen = panelScreen().copy(pages = listOf(Page(id = "home", title = "Home", root = root)))
        val shown = screen.forPanel().pages.single().root ?: error("the page keeps its layout")
        val (ring, words, space, clock) = shown.children

        assertEquals("row", shown.type)
        assertEquals("spacer" to NodeSize("dp:120.0", "dp:120.0"), ring.type to ring.size)
        assertEquals(TapType.NONE, ring.asTile()?.tap?.type)
        assertEquals("Long words", words.props["text"])
        assertFalse("marquee" in words.props)
        assertEquals("spacer" to NodeSize("fill", "dp:90"), space.type to space.size)
        assertEquals("spacer" to NodeSize("dp:140.0", "dp:140.0"), clock.type to clock.size)
    }

    /** The hold for Settings, on the top bar or in the corner without bars, is for tablets only. */
    @Test
    fun onlyATabletGetsTheSettingsLongPress() {
        val bare = panelScreen()
        val barred = bare.copy(topBar = TopBar(show = true), navBar = NavBar(show = true))

        for (screen in listOf(bare, barred).map { it.forPanel() }) {
            for (device in DEVICES) {
                val onPanel = parsedOpcodes(ScreenRenderer.render(screen, device, panelInput(screen)))
                val onTablet = parsedOpcodes(ScreenRenderer.render(screen, device, input()))

                assertFalse(LONG_PRESS in onPanel, "a panel at ${device.label()}")
                assertTrue(LONG_PRESS in onTablet, "a tablet at ${device.label()}")
            }
        }
    }

    /** The Slate look: the left bar (at the bottom on the small size) and a tile with show and colour rules. */
    @Test
    fun aSlateScreenWithALeftBarAndRulesStaysInsideThePanelOpcodeSet() {
        val lampIsOff = Condition(entityId = "light.table_lamp", op = ConditionOp.OFF)
        val home = panelScreen().pages.single()

        val slate = panelScreen().copy(
            topBar = TopBar(show = true),
            navBar = NavBar(show = true, position = NavBar.LEFT),
            pages = listOf(
                home.copy(
                    tiles = home.tiles.map { tile ->
                        if (tile.id == "lamp") {
                            tile.copy(
                                showWhen = listOf(lampIsOff),
                                colorWhen = listOf(ColorRule(condition = lampIsOff, color = "#FF8800")),
                            )
                        } else {
                            tile
                        }
                    },
                ),
                Page(id = "more", title = "More"),
            ),
        )

        assertDrawsOnPanel(slate.forPanel(), palette = Themes.SLATE)
    }

    /** At every size and in every built-in theme: one operation too many and the panel shows nothing at all. */
    @Test
    fun alertsAndBannersStayInsideThePanelOpcodeSet() {
        val levels = listOf("info", "warning", "danger")

        val alerts = levels.flatMap { level ->
            (0..MOST_BUTTONS).map { count ->
                ALERT.copy(level = level, camera = "camera.front_door", buttons = ALERT.buttons.take(count))
            }
        } + Alert(title = "Mail")

        val problems = (DEVICES + UPRIGHT_PANEL).flatMap { device ->
            Themes.BUILTIN.values.map { it.second }.flatMap { palette ->
                val input = panelInput(panelScreen(), palette)

                alerts.flatMap { alert ->
                    refusedIn(PanelNotificationRenderer.alert(alert, device, input)) +
                        refusedIn(PanelNotificationRenderer.banner(alert, device, input))
                }
            }
        }

        assertEquals(emptySet(), problems.toSet())
    }

    private fun refusedIn(doc: RenderedDoc): Set<String> =
        parsedOpcodes(doc) - PANEL_OPCODES + (wireOpcodes(doc) - WIRE_OPCODES) - OUTLINE

    /** What the firmware's tests show and tap: an alert with three buttons, one without any, and a banner. */
    @Test
    fun theAlertsOfTheFirmwareTestsNameTheirTaps() {
        val input = panelInput(panelScreen())

        val documents = mapOf(
            "alert.rc" to PanelNotificationRenderer.alert(ALERT, SMALL_PANEL, input),
            "alert_plain.rc" to PanelNotificationRenderer.alert(ALERT.copy(buttons = emptyList()), SMALL_PANEL, input),
            "banner.rc" to PanelNotificationRenderer.banner(
                alert = ALERT.copy(buttons = ALERT.buttons.take(1)),
                device = SMALL_PANEL,
                input = input,
            ),
        )

        for ([name, doc] in documents) {
            writePanelDocument(SMALL_PANEL, doc.bytes, File(PANEL_DOCUMENT).resolveSibling(name))
        }

        assertEquals(
            setOf("alert|dismiss", "alert|button|0", "alert|button|1", "alert|button|2"),
            tapsOf(documents.getValue("alert.rc")),
        )

        assertEquals(setOf("alert|dismiss"), tapsOf(documents.getValue("alert_plain.rc")))
        assertEquals(setOf("banner|dismiss", "banner|button|0"), tapsOf(documents.getValue("banner.rc")))
    }

    /** Every device of the demo home whose card a panel shows, at every size a panel has. */
    @Test
    fun cardsStayInsideThePanelOpcodeSet() {
        val shown = ha.states.value.keys.filter { entityId ->
            CardRenderer.cardTypeOf(kind = null, entityId = entityId) !in PanelCardRenderer.NOT_ON_PANEL
        }

        val problems = CARD_DEVICES.flatMap { device ->
            shown.mapNotNull { entityId ->
                val doc = panelCard(entityId, device)
                val art = if (entityId.startsWith("media_player.")) PICTURE else emptySet()
                val inCards = SCROLLING + FAN_ICON_OPCODES + DRAWN_BY_COMPONENT.values.flatten() + art
                val drawn = PANEL_OPCODES + inCards
                val onWire = WIRE_OPCODES + inCards
                val refused = (parsedOpcodes(doc) - drawn) + (wireOpcodes(doc) - onWire)
                val isTooLarge = doc.bytes.size >= PANEL_BYTE_BUDGET

                if (refused.isEmpty() && !isTooLarge) {
                    null
                } else {
                    "$entityId ${device.label()} (${doc.bytes.size} bytes): $refused"
                }
            }
        }

        assertTrue(problems.isEmpty(), problems.joinToString(separator = "\n"))
    }

    /** What the firmware's tests open over a page. It is longer than the panel, so it scrolls. */
    @Test
    fun theCardOfTheFirmwareTestsNamesItsTaps() {
        val doc = panelCard(entityId = "light.living_room", device = SMALL_PANEL)
        val text = doc.bytes.toString(Charsets.ISO_8859_1)

        writePanelDocument(SMALL_PANEL, doc.bytes, File(PANEL_DOCUMENT).resolveSibling("card.rc"))
        assertTrue("_|close" in text)
        assertTrue("e:light.living_room|toggle" in text)
    }

    @Test
    fun theRoomsOfAVacuumStayInsideThePanelOpcodeSet() {
        val panels = PanelUi().apply { vacuum.openRooms("e:vacuum.robot") }
        panels.vacuum.toggleRoom("e:vacuum.robot", "17", roomIds = setOf("17"))

        for (device in CARD_DEVICES) {
            val doc = panelCard("vacuum.robot", device, panels)

            assertEquals(emptySet(), parsedOpcodes(doc) - PANEL_OPCODES - SCROLLING, device.label())
            assertEquals(emptySet(), wireOpcodes(doc) - WIRE_OPCODES - SCROLLING, device.label())
            assertTrue(doc.bytes.size < PANEL_BYTE_BUDGET, "${device.label()} is ${doc.bytes.size} bytes")
        }
    }

    private fun panelCard(entityId: String, device: Device, panels: PanelUi = PanelUi()) = PanelCardRenderer.render(
        entityId = entityId,
        kind = null,
        device = device,
        input = panelInput(
            screen = panelScreen(),
            data = runBlocking { RenderDataRepository(ha).loadForCard(entityId, null, panels) },
        ),
    )

    /** A tile opens its card only on a panel that shows cards, and only when that card can be drawn. */
    @Test
    fun aTapOpensOnlyACardThatThePanelShows() {
        val openCard = TapAction(type = TapType.CARD)

        fun tapsOn(entityId: String, canOpenCards: Boolean): Boolean {
            val part = Node(id = "words", type = "text", bind = NodeBinding(entityId), tap = openCard)
            val root = Node(id = "root", type = "column", children = listOf(part))
            val screen = panelScreen().copy(pages = listOf(Page(id = "home", title = "Home", root = root))).forPanel()

            val input = panelInput(screen = screen, canOpenCards = canOpenCards)

            return "|card" in ScreenRenderer.render(screen, SMALL_PANEL, input).bytes.toString(Charsets.ISO_8859_1)
        }

        assertTrue(tapsOn(LAMP, canOpenCards = true))
        assertFalse(tapsOn(LAMP, canOpenCards = false))
        assertFalse(tapsOn("camera.front_door", canOpenCards = true))
        assertFalse(tapsOn(PERSON, canOpenCards = true))
    }

    @Test
    fun aNavigationTileGoesToItsPage() {
        val link = Tile(id = "go", kind = TileKind.NAV.wire, col = 0, row = 0, options = mapOf("page" to "more"))

        val screen = panelScreen().copy(
            pages = listOf(Page(id = "home", title = "Home", tiles = listOf(link)), Page(id = "more", title = "More")),
        ).forPanel()

        val drawn = ScreenRenderer.render(screen, SMALL_PANEL, panelInput(screen)).bytes.toString(Charsets.ISO_8859_1)

        assertTrue("_|page|1" in drawn)
        assertDrawsOnPanel(screen)
    }

    /** What the panel does by itself in the firmware's tests: a key to another page, one back, and tabs. */
    @Test
    fun thePagesOfTheFirmwareTestsLinkToEachOther() {
        fun words(id: String) = Node(id = id, type = "text", props = mapOf("text" to id))

        val more = TapAction(type = TapType.PAGE, page = "more")
        val link = Node(id = "link", type = "button", size = NodeSize("fill", "dp:60"), tap = more)

        val tabs = Node(
            id = "tabs",
            type = "tabs",
            size = NodeSize("fill", "dp:140"),
            children = listOf(words("First"), words("Second")),
            props = mapOf("labels" to "First,Second"),
        )

        val screen = panelScreen().copy(
            topBar = TopBar(show = true),
            pages = listOf(
                Page(id = "home", title = "Home", root = column(link, tabs)),
                Page(id = "more", title = "More", hidden = true, root = column(words("More"))),
            ),
        ).forPanel()

        val doc = ScreenRenderer.render(screen, SMALL_PANEL, panelInput(screen))
        val drawn = doc.bytes.toString(Charsets.ISO_8859_1)

        writePanelDocument(SMALL_PANEL, doc.bytes, File(PANEL_DOCUMENT).resolveSibling("links.rc"))
        assertTrue(listOf("_|page|1", "_|back|0", "_|set|").all { tap -> tap in drawn })
    }

    private fun column(vararg children: Node): Node =
        Node(id = "column", type = "column", size = NodeSize("fill", "fill"), children = children.toList())

    private fun tapsOf(doc: RenderedDoc): Set<String> =
        Regex("(alert|banner)\\|(dismiss|button\\|[0-9])").findAll(doc.bytes.toString(Charsets.ISO_8859_1))
            .map { it.value }
            .toSet()

    /** As a panel with the newest firmware gets it. */
    private fun Screen.forPanel(): Screen = panelProfile(canScroll = true, hasSignal = true)

    /** Fails with every operation in [screen] that the panel does not implement, at each size. */
    private fun assertDrawsOnPanel(screen: Screen, palette: Palette = Themes.RPI) {
        val problems = DEVICES.mapNotNull { device ->
            val doc = ScreenRenderer.render(screen, device, panelInput(screen, palette))
            val unknown = parsedOpcodes(doc) - PANEL_OPCODES
            val unknownOnWire = wireOpcodes(doc) - WIRE_OPCODES

            if (unknown.isEmpty() && unknownOnWire.isEmpty()) {
                null
            } else {
                "${device.label()} (${doc.bytes.size} bytes) parsed: $unknown, wire: $unknownOnWire"
            }
        }

        assertTrue(problems.isEmpty(), "outside the budget:\n${problems.joinToString(separator = "\n")}")
    }

    /** What a panel's session draws [screen] from. */
    private fun panelInput(
        screen: Screen,
        palette: Palette = Themes.RPI,
        states: Map<String, EntityState> = ha.states.value,
        data: RenderData = runBlocking { RenderDataRepository(ha).loadForScreen(screen) },
        canOpenCards: Boolean = true,
    ): RenderInput = RenderInput(
        states = states,
        i18n = i18n,
        homeAssistantConfig = ha.config.value,
        data = data,
        palette = palette,
        capabilities = PlayerCapabilities(
            panel = true,
            panelScroll = true,
            panelCards = canOpenCards,
            panelPictures = canOpenCards,
        ),
    )

    /** Every operation [screen] draws with, at either size, that the panel does not implement. */
    private fun unknownOpcodes(
        screen: Screen,
        states: Map<String, EntityState> = ha.states.value,
    ): Set<String> = DEVICES.flatMap { device ->
        val doc = ScreenRenderer.render(screen, device, panelInput(screen = screen, states = states))

        (parsedOpcodes(doc) - PANEL_OPCODES - SCROLLING) + (wireOpcodes(doc) - WIRE_OPCODES - SCROLLING)
    }.toSortedSet()

    /** The free-form tests' page of every component type, taken apart. A container holds one text. */
    private fun freeFormComponents(): List<Node> {
        val words = Node(id = "words", type = "text", props = mapOf("text" to "Kitchen"))

        return EveryComponent().root.walk().toList().map { node ->
            if (node.type in NodeTypes.CONTAINERS) node.copy(children = listOf(words)) else node
        }
    }

    /** This component with an outline, gliding words, and a condition that fades it in and out. */
    private fun Node.dressed(): Node = copy(
        style = style.copy(border = 2f, corner = 8f),
        props = props + mapOf("marquee" to "true", "animate" to "up"),
        showWhen = listOf(Condition(entityId = LAMP, op = ConditionOp.OFF)),
        colorWhen = listOf(
            ColorRule(
                condition = Condition(entityId = LAMP, op = ConditionOp.OFF),
                color = "accent",
                target = ColorTarget.BORDER,
            ),
        ),
    )

    /** The demo home with a photo for every person. */
    private fun withPhotos(): Map<String, EntityState> = ha.states.value.mapValues { (entityId, entityState) ->
        if (entityId.startsWith("person.")) {
            val picture = "entity_picture" to JsonPrimitive("/api/image/serve/$entityId/512x512")

            entityState.copy(attributes = JsonObject(entityState.attributes + picture))
        } else {
            entityState
        }
    }

    private class EveryComponent : FreeFormFixture() {
        val root: Node get() = everyType
    }

    private fun Device.label(): String = "${widthDp}x$heightDp"

    private fun parsedOpcodes(doc: RenderedDoc): Set<String> =
        everyOperation(documentRoots(parse(doc.bytes))).map(::nameOf).toSortedSet()

    private fun wireOpcodes(doc: RenderedDoc): Set<String> {
        val flat = ArrayList<Operation>()

        RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(doc.bytes)).inflateFromBuffer(flat)

        return flat.map(::nameOf).toSortedSet()
    }

    private fun nameOf(operation: Operation): String = "${operation.javaClass.simpleName}#${opcodeOf(operation)}"

    private fun panelScreen(): Screen {
        val quiet = TapAction(type = TapType.NONE)

        return Screen(
            id = "panel",
            name = "Panel",
            grid = GridSize(cols = PANEL_COLUMNS, rows = PANEL_ROWS),
            topBar = TopBar(show = false),
            navBar = NavBar(show = false),
            pages = listOf(
                Page(
                    id = "home",
                    title = "Home",
                    tiles = listOf(
                        Tile(
                            id = "clock",
                            kind = TileKind.CLOCK.wire,
                            col = 0,
                            row = 0,
                            w = PANEL_COLUMNS,
                            h = 1,
                            tap = quiet,
                            hold = quiet,
                        ),
                        Tile(
                            id = "lamp",
                            entityId = "light.table_lamp",
                            col = 0,
                            row = 1,
                            tap = TapAction(type = TapType.TOGGLE),
                            hold = quiet,
                        ),
                        Tile(
                            id = "temp",
                            entityId = "sensor.kitchen_temperature",
                            col = 1,
                            row = 1,
                            tap = quiet,
                            hold = quiet,
                        ),
                    ),
                ),
            ),
        )
    }

    private fun opcodeOf(operation: Operation): Int {
        val type = operation.javaClass

        val field = type.declaredFields.firstOrNull { it.name == "OP_CODE" }
            ?: type.fields.firstOrNull { it.name == "OP_CODE" }

        if (field != null) {
            field.isAccessible = true

            return field.getInt(null)
        }

        val method = type.methods.firstOrNull { it.name == "id" && it.parameterCount == 0 }

        return if (method != null) method.invoke(null) as Int else -1
    }

    private fun documentRoots(document: CoreDocument): List<Operation> {
        val operations = CoreDocument::class.java.getDeclaredField("mOperations")

        operations.isAccessible = true

        return (operations.get(document) as List<*>).filterIsInstance<Operation>()
    }

    private fun everyOperation(roots: List<Operation>): List<Operation> {
        val found = mutableListOf<Operation>()
        val seen = Collections.newSetFromMap(IdentityHashMap<Operation, Boolean>())

        fun visit(operation: Operation) {
            if (!seen.add(operation)) return

            found += operation

            val nested = when (operation) {
                is ComponentModifiers -> operation.list
                is LayoutComponent -> listOfNotNull(
                    operation.canvasOperations,
                    operation.drawContentOperations,
                ).flatMap { it.list } + operation.list
                is Container -> operation.list
                is Component -> operation.list
                else -> emptyList()
            }

            nested.forEach { visit(it) }
        }

        roots.forEach { visit(it) }

        return found
    }

    private fun writePanelDocument(device: Device, bytes: ByteArray, out: File = File(PANEL_DOCUMENT)) {
        if (device != SMALL_PANEL || System.getenv(WRITE_PANEL_DOCUMENT) != "1") return

        out.parentFile?.mkdirs()
        out.writeBytes(bytes)
    }

    private companion object {
        /** The size the firmware's host test draws at. */
        val SMALL_PANEL = Device(widthDp = 320, heightDp = 240, density = 1f)

        /** The real board. */
        val BOARD = Device(widthDp = 720, heightDp = 720, density = 1f)
        val DEVICES = listOf(SMALL_PANEL, BOARD)

        /** The smallest board, the way it hangs most. */
        val UPRIGHT_PANEL = Device(widthDp = 240, heightDp = 320, density = 1f)

        /** Every size a panel has, upright and on its side. */
        val CARD_DEVICES = DEVICES + UPRIGHT_PANEL + listOf(
            Device(widthDp = 320, heightDp = 480, density = 1f),
            Device(widthDp = 480, heightDp = 320, density = 1f),
            Device(widthDp = 800, heightDp = 480, density = 1f),
            Device(widthDp = 480, heightDp = 800, density = 1f),
        )

        const val MOST_BUTTONS = 3

        val ALERT = Alert(
            title = "Water leak in the basement",
            message = "The sensor behind the washing machine is wet. The main valve is still open.",
            level = "danger",
            timeout = 0,
            buttons = listOf("Close valve", "Snooze", "Acknowledge").map { AlertButton(title = it) },
        )

        const val PANEL_COLUMNS = 2
        const val PANEL_ROWS = 2
        const val PANEL_BYTE_BUDGET = 96 * 1024
        const val PANEL_DOCUMENT = "../firmware/esp32/testdata/panel.rc"
        const val LAMP = "light.table_lamp"
        const val PERSON = "person.sam"

        /** What the album art of a media card adds. */
        val PICTURE = setOf("BitmapData#101", "ImageLayout#234")
        val TILE_GRIDS = listOf(GridSize(1, 1), GridSize(2, 2), GridSize(1, 4), GridSize(4, 1), GridSize(4, 4))

        /** What only these free-form components draw with. No other component, and no tile, may send them. */
        val DRAWN_BY_COMPONENT = mapOf(
            "graph" to setOf("DrawLine#47"),
            "progress" to setOf("DrawRect#42"),
        )

        /**
         * A fan's icon turns while it is on. The panel reads the turn and skips it, so the icon shows but stands still.
         * Nothing else may send it: what needs a turn to be right, such as a clock's hands, would be wrong.
         */
        val FAN_ICON_OPCODES = setOf("MatrixRotate#129")

        /** The outline of a free-form component. A tile paints its own edge, so a grid page never sends it. */
        const val OUTLINE = "BorderModifierOperation#107"
        const val LONG_PRESS = "MultiClickModifier#83"
        const val SCROLLED = "ScrollModifierOperation#226"
        const val SCROLLED_ROWS = 8

        /** What a row or column that scrolls adds. The panel reads these too. */
        val SCROLLING = setOf(SCROLLED, "TouchExpression#157", "ClipRectModifierOperation#108")
        const val WRITE_PANEL_DOCUMENT = "WRITE_PANEL_RC"

        val PANEL_OPCODES = setOf(
            "BackgroundModifierOperation#55",
            "BoxLayout#202",
            "CanvasLayout#205",
            "ClickModifierOperation#59",
            "CollapsibleColumnLayout#233",
            "ColorConstant#138",
            "ColumnLayout#204",
            "ComponentModifiers#-1",
            "ComponentVisibilityOperation#211",
            "CoreSemantics#-1",
            "CoreText#239",
            "DimensionConstraintsModifierOperation#243",
            "DrawPath#124",
            "DrawRoundRect#51",
            "DrawTextAnchored#133",
            "FitBoxLayout#176",
            "FloatConstant#80",
            "FloatExpression#81",
            "Header#0",
            "HeightModifierOperation#67",
            "HostActionMetadataOperation#216",
            "IntegerConstant#140",
            "MatrixRestore#131",
            "MatrixSave#130",
            "NamedVariable#137",
            "PaddingModifierOperation#58",
            "PaintData#40",
            "PathData#123",
            "RootLayoutComponent#200",
            "RoundedClipRectModifierOperation#54",
            "RowLayout#203",
            "StateLayout#217",
            "TextData#102",
            "WidthModifierOperation#16",
        )

        val WIRE_OPCODES = setOf(
            "BackgroundModifierOperation#55",
            "BoxLayout#202",
            "CanvasLayout#205",
            "ClickModifierOperation#59",
            "CollapsibleColumnLayout#233",
            "ColorConstant#138",
            "ColumnLayout#204",
            "ComponentVisibilityOperation#211",
            "ContainerEnd#214",
            "CoreSemantics#-1",
            "CoreText#239",
            "DimensionConstraintsModifierOperation#243",
            "DrawPath#124",
            "DrawRoundRect#51",
            "DrawTextAnchored#133",
            "FitBoxLayout#176",
            "FloatConstant#80",
            "FloatExpression#81",
            "Header#0",
            "HeightModifierOperation#67",
            "HostActionMetadataOperation#216",
            "IntegerConstant#140",
            "LayoutComponentContent#201",
            "MatrixRestore#131",
            "MatrixSave#130",
            "NamedVariable#137",
            "PaddingModifierOperation#58",
            "PaintData#40",
            "PathData#123",
            "RootLayoutComponent#200",
            "RoundedClipRectModifierOperation#54",
            "RowLayout#203",
            "StateLayout#217",
            "TextData#102",
            "WidthModifierOperation#16",
        )
    }
}
