package tech.shaffersoftworks.remotescreens.server.data.rooms

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AreaRegistryList
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.DeviceRegistryList
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityRegistryListForDisplay
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import org.slf4j.LoggerFactory

private const val ROOMS_TTL_MS = 60_000L

/** The domains RPI's lights page lists in a room: its `LightAttributes`, `SwitchAttributes` and `CoverAttributes`. */
val LIGHTS_DOMAINS: Set<Domain> = setOf(Domain.LIGHT, Domain.SWITCH, Domain.COVER)

/** Covers only, for the blinds page. */
val BLINDS_DOMAINS: Set<Domain> = setOf(Domain.COVER)

/** A Home Assistant area and its entities of the domains asked for, in the order Home Assistant lists states. */
data class Room(
    val areaId: String,
    val name: String,
    val entityIds: List<String>,
)

/**
 * Home Assistant's areas as rooms, read from its registries, for the lights and blinds pages and for the names of a
 * vacuum's areas. An entity is in its own area, or in its device's area when it has none, as the `area_entities()`
 * template RPI asks for.
 *
 * The rooms are kept in memory for a minute per set of domains, shared by all tablets. A failed fetch keeps the
 * last rooms (or none) for another minute. One instance serves the add-on, held by `RenderDataRepository.rooms`.
 */
class RoomsRepository(private val homeAssistant: HomeAssistant) {
    private val logger = LoggerFactory.getLogger(RoomsRepository::class.java)

    @Volatile
    private var cachedByDomains: Map<String, Pair<List<Room>, Long>> = emptyMap()

    /**
     * Every area, sorted by name, with its entities of [domains]. Blinds lists only rooms that have a cover; lights
     * keeps empty rooms.
     */
    suspend fun rooms(domains: Set<Domain> = LIGHTS_DOMAINS): List<Room> {
        val cacheKey = domains.map { it.value }.sorted().joinToString(",")

        cachedByDomains[cacheKey]
            ?.takeIf { System.currentTimeMillis() - it.second < ROOMS_TTL_MS }
            ?.let { return it.first }

        val rooms = runCatching { fetchRooms(domains) }
            .onFailure { logger.debug("Rooms failed ({}): {}", cacheKey, it.message) }
            .getOrElse { cachedByDomains[cacheKey]?.first.orEmpty() }

        cachedByDomains = cachedByDomains + (cacheKey to (rooms to System.currentTimeMillis()))

        return rooms
    }

    /**
     * Every area's name by its id. Read from the [LIGHTS_DOMAINS] rooms, which keep every area, so it shares their
     * cache with the lights page.
     */
    suspend fun areaNames(): Map<String, String> = rooms(LIGHTS_DOMAINS).associate { room -> room.areaId to room.name }

    /** Drops the cached rooms, so the next [rooms] fetches them again. */
    fun clear() {
        cachedByDomains = emptyMap()
    }

    private suspend fun fetchRooms(domains: Set<Domain>): List<Room> {
        val areas = homeAssistant.send(AreaRegistryList)
        val devices = homeAssistant.send(DeviceRegistryList)
        val entityAreas = homeAssistant.send(EntityRegistryListForDisplay).entityAreaIds(devices)
        val ordered = homeAssistant.states.value.keys.filter { entityId -> EntityId(entityId).domain in domains }

        val rooms = areas
            .map { area ->
                val areaId = area.areaId

                Room(
                    areaId = areaId,
                    name = area.displayName,
                    entityIds = ordered.filter { entityId -> entityAreas[entityId] == areaId },
                )
            }
            .sortedBy { room -> room.name }

        // Blinds only lists rooms that have a cover; lights keeps empty rooms like RPI.
        return if (domains == BLINDS_DOMAINS) {
            rooms.filter { room -> room.entityIds.isNotEmpty() }
        } else {
            rooms
        }
    }
}
