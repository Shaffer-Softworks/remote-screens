package tech.shaffersoftworks.remotescreens.server.feature.vacuum

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityRegistryGet
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.rooms.RoomsRepository
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

private const val AREA_ROOMS_TTL_MS = 60_000L

/**
 * The rooms a vacuum's dialog lists. A vacuum with `CLEAN_AREA` lists the Home Assistant areas its entity settings
 * map to segments (`options.vacuum.area_mapping`); any other falls back to its `room_list` attributes.
 *
 * The mapped areas are kept in memory for a minute per vacuum, shared by all tablets; a failed fetch keeps the last
 * list for another minute. Their names come from [areas], the rooms the lights and blinds pages share; an area it
 * does not know is shown by its id. The `room_list` fallback is read from the entity's current state each time.
 */
class VacuumRoomsRepository(
    private val homeAssistant: HomeAssistant,
    private val areas: RoomsRepository,
) {
    private val logger = LoggerFactory.getLogger(VacuumRoomsRepository::class.java)
    private val areaRooms = ConcurrentHashMap<String, Pair<List<VacuumRoom>, Long>>()

    /** The vacuum's areas, or its segment rooms when it maps none; null when it has no rooms to choose from. */
    suspend fun rooms(entityId: String): VacuumRooms? {
        val entityState = homeAssistant.states.value[entityId]
        val mapped = if (entityState?.supportsCleanArea() == true) mappedAreas(entityId) else emptyList()

        val rooms = if (mapped.isNotEmpty()) {
            VacuumRooms(VacuumCleanMethod.AREA, mapped)
        } else {
            VacuumRooms(VacuumCleanMethod.SEGMENT, entityState?.vacuumSegmentRooms().orEmpty())
        }

        return rooms.takeIf { it.rooms.isNotEmpty() }
    }

    /** Drops the cached areas, so the next [rooms] reads the entity registry again. */
    fun clear() {
        areaRooms.clear()
    }

    private suspend fun mappedAreas(entityId: String): List<VacuumRoom> {
        areaRooms[entityId]
            ?.takeIf { System.currentTimeMillis() - it.second < AREA_ROOMS_TTL_MS }
            ?.let { return it.first }

        val rooms = runCatching { fetchMappedAreas(entityId) }
            .onFailure { logger.debug("Vacuum areas of {} failed: {}", entityId, it.message) }
            .getOrElse { areaRooms[entityId]?.first.orEmpty() }

        areaRooms[entityId] = rooms to System.currentTimeMillis()

        return rooms
    }

    private suspend fun fetchMappedAreas(entityId: String): List<VacuumRoom> {
        val mapping = homeAssistant.send(EntityRegistryGet(entityId)).options.vacuum?.areaMapping.orEmpty()
        val areaIds = mapping.filterValues { segments -> segments.isNotEmpty() }.keys

        if (areaIds.isEmpty()) return emptyList()

        val names = areas.areaNames()

        return areaIds
            .map { areaId -> VacuumRoom(id = areaId, name = names[areaId] ?: areaId) }
            .sortedBy { room -> room.name }
    }
}
