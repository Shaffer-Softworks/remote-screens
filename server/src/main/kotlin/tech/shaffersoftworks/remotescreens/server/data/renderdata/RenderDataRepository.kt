package tech.shaffersoftworks.remotescreens.server.data.renderdata

import tech.shaffersoftworks.remotescreens.server.feature.calendar.CalendarData
import tech.shaffersoftworks.remotescreens.server.feature.energydashboard.EnergyDashboardData
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUi
import tech.shaffersoftworks.remotescreens.server.data.rooms.BLINDS_DOMAINS
import tech.shaffersoftworks.remotescreens.server.data.rooms.RoomsRepository
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightsData
import tech.shaffersoftworks.remotescreens.server.feature.music.MusicData
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumRooms
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumData
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TileKind
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.call
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.WeatherGetForecasts
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.TodoGetItems
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HistoryDuringPeriod
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EnergyGetPrefs
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.BrowseMedia
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain

private const val MS_PER_MINUTE = 60_000L
private const val SECONDS_PER_HOUR = 3600L
private const val FORECAST_TTL_MS = 15 * MS_PER_MINUTE
private const val HISTORY_TTL_MS = 5 * MS_PER_MINUTE
private const val BROWSE_TTL_MS = 10 * MS_PER_MINUTE
private const val ENERGY_TTL_MS = 30 * MS_PER_MINUTE
private const val DEFAULT_HISTORY_HOURS = 24

/** A sample of an entity's history: when, in epoch milliseconds, and its value. */
typealias HistoryPoint = Pair<Long, Double>

/**
 * Fetches what documents draw that is not an entity's state: forecasts, history, the energy setup, a player's
 * library. Each is kept for a while, so a page of five weather tiles asks once. Music Assistant's browse rows and
 * queue are [music]'s, which this asks for the screen's music tiles.
 *
 * Entry points: [loadForScreen] when a screen's main document is built, [loadForCard] when a card opens. Both fetch
 * over the network on a cache miss, so call them from a coroutine, not while holding a lock other work waits on.
 *
 * One instance serves the whole add-on, so every cache here is shared by all tablets. Page choices are not: each
 * load is given the tablet's own [PanelUi] and copies it into the [RenderData] it returns. The caches live in memory
 * and are dropped on restart:
 * - forecasts per weather entity, 15 minutes
 * - history per entity and hour span, 5 minutes
 * - a media player's library and a to-do list's items, 10 minutes. A screen's to-dos are dropped on every
 *   [loadForScreen], so a completed item shows on the next rebuild.
 * - energy preferences, 30 minutes
 *
 * A fetch that fails keeps the last value (or an empty one) and stamps it fresh, so a failing call is retried only
 * after its time runs out. [calendar], [rooms], [vacuum] and the energy dashboard keep their
 * own caches; see those classes.
 */
class RenderDataRepository(
    private val homeAssistant: HomeAssistant,
    /** Home Assistant's areas as rooms, shared by the lights and blinds pages and the vacuum dialog. */
    val rooms: RoomsRepository = RoomsRepository(homeAssistant),
    /** The music feature's shared data: Music Assistant, its config entries and queues. */
    val music: MusicData = MusicData(homeAssistant),
    /** The lights feature's shared data: [rooms]. */
    val lights: LightsData = LightsData(rooms = rooms),
    /** The vacuum feature's shared data: each vacuum's rooms. */
    val vacuum: VacuumData = VacuumData(homeAssistant = homeAssistant, areas = rooms),
    /** The Energy dashboard feature's shared data: the energy setup its charts are drawn from. */
    val energyDashboard: EnergyDashboardData = EnergyDashboardData(homeAssistant),
    /** The calendar feature's data: the agenda every calendar page draws, and event create and delete. */
    val calendar: CalendarData = CalendarData(homeAssistant),
) {
    private val logger = LoggerFactory.getLogger(RenderDataRepository::class.java)

    private data class Cached<T>(val value: T, val fetchedAtMs: Long) {
        fun isFresh(ttlMs: Long): Boolean = System.currentTimeMillis() - fetchedAtMs < ttlMs
    }

    private val forecasts = ConcurrentHashMap<String, Cached<List<Forecast>>>()
    private val histories = ConcurrentHashMap<String, Cached<List<HistoryPoint>>>()
    private val libraries = ConcurrentHashMap<String, Cached<List<BrowseItem>>>()
    private val todos = ConcurrentHashMap<String, Cached<List<TodoItem>>>()

    /**
     * What the screen needs, for its tiles and for any card that may be opened from them: forecasts, to-dos,
     * history, libraries, Music Assistant rows, the agenda, energy, rooms, and a copy of [panels], the page choices
     * of the tablet being drawn for. Fetches only for the tile kinds the screen has. Called for every main document
     * build.
     */
    suspend fun loadForScreen(screen: Screen, panels: PanelUi = PanelUi()): RenderData {
        val tiles = screen.pages.flatMap { it.allTiles() }

        val weatherEntities = tiles.mapNotNull { it.entityId }.filter { it.startsWith(
            "weather.",
        ) }.distinct()

        val todoEntities = tiles.mapNotNull { it.entityId }.filter { it.startsWith(
            "todo.",
        ) }.distinct()

        val graphedEntities = tiles.filter(::isGraphed).mapNotNull { it.entityId }.distinct()
        val mediaPlayers = tiles.filter { it.tileKind() == TileKind.MEDIA_PLAYER }.mapNotNull { it.entityId }.distinct()
        val musicTiles = tiles.filter { it.tileKind() == TileKind.MUSIC }
        val needsAgenda = tiles.any { it.full && it.tileKind() == TileKind.CALENDAR }
        val needsEnergy = tiles.any { it.tileKind() == TileKind.ENERGY }
        val needsLights = tiles.any { it.tileKind() == TileKind.LIGHTS }
        val energyDashboardTiles = tiles.filter { it.tileKind() == TileKind.ENERGY_DASHBOARD }
        val needsBlinds = tiles.any { it.tileKind() == TileKind.BLINDS }

        val historyHours = tiles.firstOrNull { it.tileKind() == TileKind.HISTORY }
            ?.options?.get("hours")?.toIntOrNull()
            ?: DEFAULT_HISTORY_HOURS

        // Drop cached to-dos so a complete on the page is visible after the next rebuild.
        for (entityId in todoEntities) todos.remove(entityId)

        val musicPayload = music.payload(musicTiles, ui = panels.music)
        val zone = runCatching { ZoneId.of(homeAssistant.config.value.timeZone) }.getOrDefault(ZoneId.of("UTC"))
        val agenda = if (needsAgenda) calendar.agenda.snapshot(homeAssistant.states.value, zone) else null
        val homeName = homeAssistant.config.value.locationName.takeIf { it.isNotBlank() } ?: "Home"

        val energyDashboards = energyDashboard.snapshots(
            dashboardTiles = energyDashboardTiles,
            ui = panels.energyDashboard,
            zone = zone,
            homeName = homeName,
        )

        return RenderData(
            forecasts = weatherEntities.associateWith { forecast(it) },
            history = graphedEntities.associateWith { history(it, historyHours) },
            energy = if (needsEnergy) energy() else null,
            browse = mediaPlayers.associateWith { browse(it) },
            todos = todoEntities.associateWith { todoItems(it) },
            musicBrowse = musicPayload.browse,
            musicQueue = musicPayload.queue,
            musicConfigEntry = musicPayload.configEntries,
            musicUi = musicPayload.ui,
            musicBrowseHasMore = musicPayload.hasMore,
            agenda = agenda,
            agendaNotices = panels.calendarNotices.toMap(),
            alarmUi = panels.alarm.snapshot(),
            lightsRooms = if (needsLights) rooms.rooms() else emptyList(),
            lightsUi = panels.lights.snapshot(),
            camerasUi = panels.cameras.snapshot(),
            energyDashboards = energyDashboards,
            energyDashboardUi = panels.energyDashboard.snapshot(),
            blindsRooms = if (needsBlinds) rooms.rooms(BLINDS_DOMAINS) else emptyList(),
            blindsUi = panels.blinds.snapshot(),
            vacuumUi = panels.vacuum.snapshot(),
            vacuumRooms = if (tiles.any(::isVacuumPage)) allVacuumRooms() else emptyMap(),
            securityUi = panels.security.snapshot(),
        )
    }

    /** The rooms [entityId] can clean selectively, or null when it has none. */
    private suspend fun vacuumRooms(entityId: String): VacuumRooms? = vacuum.rooms.rooms(entityId)

    private suspend fun allVacuumRooms(): Map<String, VacuumRooms> =
        homeAssistant.states.value.keys
            .filter(Domain.VACUUM::owns)
            .mapNotNull { entityId -> vacuumRooms(entityId)?.let { entityId to it } }
            .toMap()

    private fun isVacuumPage(tile: Tile): Boolean = tile.full && tile.tileKind() == TileKind.VACUUM

    /**
     * What the card of [entityId], or of a [kind] with no entity such as energy, needs: a weather forecast, a
     * sensor's 24-hour history, a player's library, a to-do list, or a vacuum's rooms with the tablet's own choices
     * in [panels]. Empty for other entities.
     */
    suspend fun loadForCard(entityId: String?, kind: String?, panels: PanelUi = PanelUi()): RenderData = when {
        entityId == null -> RenderData(energy = if (TileKind.fromWire(kind) == TileKind.ENERGY) energy() else null)
        Domain.WEATHER.owns(entityId) -> RenderData(forecasts = mapOf(entityId to forecast(entityId)))
        TileKind.fromWire(kind) == TileKind.HISTORY ||
            Domain.SENSOR.owns(entityId) || Domain.BINARY_SENSOR.owns(entityId) ->
            RenderData(history = mapOf(entityId to history(entityId, DEFAULT_HISTORY_HOURS)))
        Domain.MEDIA_PLAYER.owns(entityId) -> RenderData(browse = mapOf(entityId to browse(entityId)))
        Domain.TODO.owns(entityId) -> RenderData(todos = mapOf(entityId to todoItems(entityId)))
        Domain.VACUUM.owns(entityId) -> RenderData(
            vacuumUi = panels.vacuum.snapshot(),
            vacuumRooms = vacuumRooms(entityId)?.let { mapOf(entityId to it) }.orEmpty(),
        )
        else -> RenderData()
    }

    /** The weather entity's forecast from `weather.get_forecasts`, cached 15 minutes. */
    suspend fun forecast(entityId: String): List<Forecast> = cached(
        cache = forecasts,
        key = entityId,
        ttlMs = FORECAST_TTL_MS,
    ) {
        val result = homeAssistant.call(WeatherGetForecasts(EntityId(entityId)), returnResponse = true)
        HomeAssistantResponseParser.forecasts(result, entityId)
    }

    /** The entity's numeric history over the last [hours], cached 5 minutes per entity and span. */
    suspend fun history(entityId: String, hours: Int): List<HistoryPoint> =
        cached(cache = histories, key = "$entityId@$hours", ttlMs = HISTORY_TTL_MS) {
            val request = HistoryDuringPeriod(
                startTime = Instant.now().minusSeconds(hours * SECONDS_PER_HOUR).toString(),
                entityIds = listOf(entityId),
            )

            HomeAssistantResponseParser.history(homeAssistant.send(request), entityId)
        }

    /** Home Assistant's energy preferences, cached 30 minutes; null when it has none or the call fails. */
    suspend fun energy(): EnergyPrefs? {
        energyPreferences?.takeIf { it.isFresh(ENERGY_TTL_MS) }?.let { return it.value }

        val value = runCatching {
            HomeAssistantResponseParser.energy(homeAssistant.send(EnergyGetPrefs))
        }.onFailure { logger.debug("No energy preferences: {}", it.message) }.getOrNull()

        energyPreferences = Cached(value, System.currentTimeMillis())

        return value
    }

    /** The top level of a media player's library from `media_player/browse_media`, cached 10 minutes. */
    suspend fun browse(entityId: String): List<BrowseItem> = cached(
        cache = libraries,
        key = entityId,
        ttlMs = BROWSE_TTL_MS,
    ) {
        HomeAssistantResponseParser.library(homeAssistant.send(BrowseMedia(entityId)))
    }

    /** A to-do list's items from `todo.get_items`, cached 10 minutes. */
    suspend fun todoItems(entityId: String): List<TodoItem> = cached(
        cache = todos,
        key = entityId,
        ttlMs = BROWSE_TTL_MS,
    ) {
        val result = homeAssistant.call(TodoGetItems(EntityId(entityId)), returnResponse = true)
        HomeAssistantResponseParser.todos(result, entityId)
    }

    /** Drops every cache here and in the agenda, room lists and energy dashboard, so the next build fetches again. */
    fun clear() {
        forecasts.clear()
        histories.clear()
        libraries.clear()
        todos.clear()
        music.clear()
        energyPreferences = null
        calendar.agenda.clear()
        energyDashboard.clear()
        rooms.clear()
        vacuum.rooms.clear()
    }

    private fun isGraphed(tile: Tile): Boolean =
        tile.tileKind() == TileKind.HISTORY ||
            (tile.tileKind() == TileKind.SENSOR && tile.options[Tile.OPTION_GRAPH] == Tile.OPTION_TRUE)

    @Volatile
    private var energyPreferences: Cached<EnergyPrefs?>? = null

    /** [cache]'s fresh value for [key], or [load]ed now; a failed load keeps the old value but restarts its time. */
    private suspend fun <T> cached(
        cache: ConcurrentHashMap<String, Cached<List<T>>>,
        key: String,
        ttlMs: Long,
        load: suspend () -> List<T>,
    ): List<T> {
        cache[key]?.takeIf { it.isFresh(ttlMs) }?.let { return it.value }

        val value = runCatching { load() }
            .onFailure { logger.debug("Fetch {} failed: {}", key, it.message) }
            .getOrDefault(cache[key]?.value.orEmpty())

        cache[key] = Cached(value, System.currentTimeMillis())

        return value
    }
}
