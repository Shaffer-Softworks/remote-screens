package tech.shaffersoftworks.remotescreens.server.data.pictures

import org.slf4j.LoggerFactory

private const val ATTRIBUTE_PREFIX = "attr:"
private const val MAP_PREFIX = "map:"
private const val QR_PREFIX = "qr:"
private const val FILE_PREFIX = "file:"
private const val CAMERA_PREFIX = "/api/camera_proxy/"
private const val URL_PREFIX = "http"
private const val QR_ENTITY_MARK = "@"
private const val MAX_ID_LENGTH = 64
private const val MAX_TOKEN_LENGTH = 20
private const val ATTRIBUTE_PARTS = 3
private const val ENTITY_PICTURE = "entity_picture"

private val RELATIVE_FILE = Regex(
    "^[A-Za-z0-9_-]{1,$MAX_ID_LENGTH}/[A-Za-z0-9_-]{1,$MAX_ID_LENGTH}-[0-9]{1,$MAX_TOKEN_LENGTH}$",
)

private val logger = LoggerFactory.getLogger(PictureSource::class.java)

/**
 * Where a picture comes from. [key] is the string form a source has always had (`attr:`, `map:`, `qr:`, `file:`, a
 * camera proxy path, another Home Assistant path or a URL), and [parse] reads it back: `parse(source.key())` gives
 * an equal source, so the strings documents and the session compare stay the same.
 *
 * [toString] is [key], so a [tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot] prints as before.
 */
sealed interface PictureSource {
    /** The source as one string: what the session compares, and what [parse] reads. */
    fun key(): String

    /** An entity's attribute that holds a picture path or URL, such as `attr:person.anna:entity_picture`. */
    data class Attribute(val entityId: String, val attribute: String) : PictureSource {
        override fun key(): String = "$ATTRIBUTE_PREFIX$entityId:$attribute"

        override fun toString(): String = key()

        companion object {
            /** The picture Home Assistant shows for [entityId]: a person's photo, a player's album art. */
            fun entityPicture(entityId: String): Attribute = Attribute(entityId = entityId, attribute = ENTITY_PICTURE)
        }
    }

    /** A map drawn from OpenStreetMap tiles with a marker for each of [entityIds]; [style] `dark` draws it dark. */
    data class Map(val style: String, val entityIds: List<String>) : PictureSource {
        override fun key(): String = "$MAP_PREFIX$style:${entityIds.joinToString(",")}"

        override fun toString(): String = key()
    }

    /** A QR code of [payload]; `@entity.id` encodes that entity's state. */
    data class Qr(val payload: String) : PictureSource {
        /** The entity whose state is encoded, or null when [payload] is the text itself. */
        val entityId: String? get() = payload.takeIf { it.startsWith(QR_ENTITY_MARK) }?.removePrefix(QR_ENTITY_MARK)

        override fun key(): String = "$QR_PREFIX$payload"

        override fun toString(): String = key()
    }

    /** A page wallpaper the editor uploaded, under [BackgroundStore]'s folder. */
    data class File(val screenId: String, val pageId: String, val token: String) : PictureSource {
        override fun key(): String = "$FILE_PREFIX$screenId/$pageId-$token"

        override fun toString(): String = key()
    }

    /** A camera's current frame from Home Assistant's camera proxy. */
    data class Camera(val entityId: String) : PictureSource {
        override fun key(): String = "$CAMERA_PREFIX$entityId"

        override fun toString(): String = key()
    }

    /** Any other path Home Assistant serves, fetched with its token. */
    data class HomeAssistantPath(val path: String) : PictureSource {
        override fun key(): String = path

        override fun toString(): String = key()
    }

    /** A picture on the internet, fetched without Home Assistant. */
    data class Url(val url: String) : PictureSource {
        override fun key(): String = url

        override fun toString(): String = key()
    }

    companion object {
        /**
         * Reads a source string. A path or URL with no prefix is always a source. A prefixed string whose parts are
         * missing (`attr:` without an attribute, `map:` without a style, a `file:` outside the wallpaper names) is
         * logged and gives null.
         */
        fun parse(text: String): PictureSource? {
            val source = when {
                text.startsWith(FILE_PREFIX) -> file(text.removePrefix(FILE_PREFIX))
                text.startsWith(ATTRIBUTE_PREFIX) -> attribute(text.removePrefix(ATTRIBUTE_PREFIX))
                text.startsWith(MAP_PREFIX) -> map(text.removePrefix(MAP_PREFIX))
                text.startsWith(QR_PREFIX) -> Qr(text.removePrefix(QR_PREFIX))
                text.startsWith(CAMERA_PREFIX) -> Camera(text.removePrefix(CAMERA_PREFIX))
                text.startsWith(URL_PREFIX) -> Url(text)
                else -> HomeAssistantPath(text)
            }

            if (source == null) logger.warn("Ignoring picture source {}", text)

            return source
        }

        private fun file(relative: String): File? {
            if (!RELATIVE_FILE.matches(relative)) return null

            val stem = relative.substringAfter('/')

            return File(
                screenId = relative.substringBefore('/'),
                pageId = stem.substringBeforeLast('-'),
                token = stem.substringAfterLast('-'),
            )
        }

        private fun attribute(rest: String): Attribute? {
            val parts = rest.split(':', limit = ATTRIBUTE_PARTS - 1)

            return if (parts.size == ATTRIBUTE_PARTS - 1) Attribute(entityId = parts[0], attribute = parts[1]) else null
        }

        private fun map(rest: String): Map? {
            if (':' !in rest) return null

            return Map(style = rest.substringBefore(':'), entityIds = rest.substringAfter(':').split(','))
        }
    }
}
