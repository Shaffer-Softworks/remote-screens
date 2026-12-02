package tech.shaffersoftworks.remotescreens.server.data.pictures

import tech.shaffersoftworks.remotescreens.server.config.ServerConfig
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.render.widgets.QrBitmaps
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CompletableDeferred
import org.slf4j.LoggerFactory
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

private const val USER_AGENT = "RemoteScreens/1 (Home Assistant add-on)"
private const val MAX_CACHED_TILES = 400
private const val ATTRIBUTE_SOURCE_PREFIX = "attr:"
private const val MAP_SOURCE_PREFIX = "map:"
private const val QR_SOURCE_PREFIX = "qr:"

/**
 * The pictures documents show, fetched and sized here so a tablet never talks to Home Assistant or the internet:
 * camera frames and album art from Home Assistant, maps drawn from OpenStreetMap tiles with a marker for each person.
 *
 * Pictures are not cached here: loads of the same source and size that overlap share one fetch, and the session
 * decides when to send again by [sourceKey]. Map tiles are kept in memory, shared by all tablets, until more than
 * 400 are held; then all are dropped and fetched again as needed.
 */
class PictureRepository(
    private val homeAssistant: HomeAssistant,
    private val httpClient: HttpClient,
    private val tileUrl: String = ServerConfig.OPENSTREETMAP_TILE_URL,
    private val backgroundStore: BackgroundStore? = null,
) {
    private val logger = LoggerFactory.getLogger(PictureRepository::class.java)
    private val tileCache = ConcurrentHashMap<String, BufferedImage>()
    private val inflightLoads = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
    private val mapRenderer = MapRenderer(::tile)

    /** What the picture currently comes from: when it changes, the picture is sent again. */
    fun sourceKey(slot: PictureSlot, states: Map<String, EntityState>): String? = when {
        slot.source.startsWith(BackgroundStore.FILE_PREFIX) -> backgroundStore?.sourceKey(slot.source)
        slot.source.startsWith(ATTRIBUTE_SOURCE_PREFIX) -> {
            val (_, entityId, attribute) = slot.source.split(':', limit = 3)
            states[entityId]?.attributeText(attribute)
        }
        slot.source.startsWith(MAP_SOURCE_PREFIX) -> slot.source.removePrefix(MAP_SOURCE_PREFIX)
            .substringAfter(':')
            .split(',')
            .joinToString(";") { entityId ->
                states[entityId]?.let { "${it.common.latitude},${it.common.longitude},${it.state}" }.orEmpty()
            }
        slot.source.startsWith(QR_SOURCE_PREFIX) -> qrPayload(slot.source, states)
        else -> slot.source
    }

    /**
     * The picture of [slot] at its size, as JPEG or (when round) PNG; null when it cannot be had.
     * Concurrent loads of the same source and size share one fetch across tablets.
     */
    suspend fun load(slot: PictureSlot, states: Map<String, EntityState>): ByteArray? {
        val cacheKey = loadCacheKey(slot, states)

        while (true) {
            val existing = inflightLoads[cacheKey]

            if (existing != null) return existing.await()

            val created = CompletableDeferred<ByteArray?>()

            if (inflightLoads.putIfAbsent(cacheKey, created) != null) continue

            try {
                created.complete(loadOnce(slot, states))
            } finally {
                inflightLoads.remove(cacheKey, created)
            }

            return created.await()
        }
    }

    private fun loadCacheKey(slot: PictureSlot, states: Map<String, EntityState>): String {
        val source = sourceKey(slot, states) ?: slot.source

        return "$source|${slot.widthPx}x${slot.heightPx}|${slot.crop}|${slot.round}"
    }

    private suspend fun loadOnce(slot: PictureSlot, states: Map<String, EntityState>): ByteArray? = runCatching {
        val image = when {
            slot.source.startsWith(BackgroundStore.FILE_PREFIX) ->
                backgroundStore?.resolve(slot.source)?.let { ImageIO.read(it) }
            slot.source.startsWith(MAP_SOURCE_PREFIX) -> {
                val style = slot.source.removePrefix(MAP_SOURCE_PREFIX).substringBefore(':')
                val people = mapEntityIds(slot).mapNotNull { states[it] }

                mapRenderer.draw(
                    entities = people,
                    width = slot.widthPx,
                    height = slot.heightPx,
                    isDark = style == "dark",
                )
            }
            slot.source.startsWith(QR_SOURCE_PREFIX) ->
                QrBitmaps.encode(qrPayload(slot.source, states), maxOf(slot.widthPx, slot.heightPx))
            else -> fetchImage(slot, states)
        }

        image?.let { ImageEncoder.encode(
            ImageEncoder.fit(source = it, width = slot.widthPx, height = slot.heightPx, isCropped = slot.crop),
            slot.round,
        ) }
    }.onFailure { logger.warn("Picture {} failed: {}", slot.name, it.toString()) }.getOrNull()

    private suspend fun fetchImage(slot: PictureSlot, states: Map<String, EntityState>): BufferedImage? {
        val url = if (slot.source.startsWith(
                ATTRIBUTE_SOURCE_PREFIX,
            )) {
            sourceKey(slot, states)
        } else {
            slot.source
        }

        val bytes = url?.let { if (it.startsWith(
                "http",
            )) {
            fetchUrl(it)
        } else {
            homeAssistant.fetch(it)
        } }

        return bytes?.let { ImageIO.read(ByteArrayInputStream(it)) }
    }

    private fun mapEntityIds(slot: PictureSlot): List<String> =
        slot.source.removePrefix(MAP_SOURCE_PREFIX).substringAfter(':', "").split(',')

    /** Static text after `qr:`, or an entity's state when the source is `qr:@entity.id`. */
    private fun qrPayload(source: String, states: Map<String, EntityState>): String {
        val payload = source.removePrefix(QR_SOURCE_PREFIX)

        return if (payload.startsWith("@")) {
            states[payload.removePrefix("@")]?.state.orEmpty()
        } else {
            payload
        }
    }

    private suspend fun fetchUrl(url: String): ByteArray? {
        val response = httpClient.get(url) { header("User-Agent", USER_AGENT) }

        return if (response.status.isSuccess()) response.readRawBytes() else null
    }

    /** OpenStreetMap's own tiles by default: free for light use with a named User-Agent and caching. */
    private suspend fun tile(zoom: Int, x: Int, y: Int): BufferedImage? {
        val key = "$zoom/$x/$y"
        tileCache[key]?.let { return it }
        val url = tileUrl.replace("{z}", "$zoom").replace("{x}", "$x").replace("{y}", "$y")

        val image = runCatching { fetchUrl(
            url,
        ) }.getOrNull()?.let { ImageIO.read(ByteArrayInputStream(it)) }

        if (image != null) {
            if (tileCache.size > MAX_CACHED_TILES) tileCache.clear()

            tileCache[key] = image
        }

        return image
    }
}
