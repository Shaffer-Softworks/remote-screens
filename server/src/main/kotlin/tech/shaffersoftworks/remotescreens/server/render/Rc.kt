@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.creation.JvmRcPlatformServices
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.RcHeaderTag
import androidx.compose.remote.creation.dsl.RcPathData
import androidx.compose.remote.creation.dsl.RcProfile
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.createRcBuffer
import androidx.compose.remote.creation.profile.Profile
import java.io.ByteArrayInputStream

/**
 * The only door to the Remote Compose creation library (still alpha). Everything else builds through [document],
 * so an upgrade of the library touches this file and the tile renderers' DSL calls, nothing else.
 */
object Rc {
    /** The prefix the player's `setUserLocal*` puts before a name. */
    const val USER = "USER:"

    private const val ERROR_SNIPPET_LENGTH = 40

    /**
     * AndroidX operations plus the experimental ones. Long press (`MODIFIER_MULTI_CLICK`) and `Flow` stay on the
     * experimental profile. The player reads the same profile from the header.
     */
    const val PROFILES = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

    val profile: Profile = Profile(
        CoreDocument.DOCUMENT_API_LEVEL,
        PROFILES,
        JvmRcPlatformServices(),
    ) { info, p, callback ->
        RemoteComposeWriter(info, null, p, callback)
    }

    /** Writes one Remote Compose document of [widthPx] by [heightPx] pixels and returns its bytes. */
    fun document(widthPx: Int, heightPx: Int, description: String, content: RcScope.() -> Unit): ByteArray =
        createRcBuffer(
            profile = RcProfile(profile),
            RcHeaderTag.docWidth(widthPx),
            RcHeaderTag.docHeight(heightPx),
            RcHeaderTag.contentDescription(description),
            RcHeaderTag.raw(tag = Header.DOC_PROFILES, value = PROFILES),
        ) { content() }

    /**
     * [document] with everything after its header deflated, for players that send `deflate`.
     *
     * From alpha25 the library puts a [Header.COMPRESSED_STREAM_MARKER] byte before the zlib stream. Players built
     * on alpha24 inflate straight after the header and fail on that byte, and alpha25 players still read a stream
     * without it, so the marker is dropped until no tablet runs an alpha24 player.
     */
    fun compress(document: ByteArray): ByteArray {
        val compressed = Header.compressDocument(document, document.size)
        val stream = ByteArrayInputStream(compressed)

        Header.readDirect(stream)
        val headerSize = compressed.size - stream.available()

        val hasMarker = headerSize < compressed.size &&
            compressed[headerSize].toInt() == Header.COMPRESSED_STREAM_MARKER

        return if (hasMarker) {
            compressed.copyOfRange(0, headerSize) + compressed.copyOfRange(headerSize + 1, compressed.size)
        } else {
            compressed
        }
    }

    /**
     * A path from `M`, `L`, `C` and `Z` with absolute coordinates, as `tools/generate_icons.py` writes them.
     * The library's own parser reads neither relative commands nor `V`, so icons never go through it.
     *
     * [scale] multiplies every coordinate. Icons are authored on a small grid; scaling them with the canvas
     * makes the player rasterise that grid and stretch the bitmap. Scaling the coordinates keeps the path sharp.
     */
    fun path(commands: String, scale: Float = 1f): RcPathData {
        val remotePath = RcPathData()
        val tokens = commands.split(' ')
        var i = 0
        fun nextNumber() = tokens[i++].toFloat() * scale

        while (i < tokens.size) {
            when (tokens[i++]) {
                "M" -> remotePath.moveTo(nextNumber(), nextNumber())
                "L" -> remotePath.lineTo(nextNumber(), nextNumber())
                "C" -> remotePath.cubicTo(
                    x1 = nextNumber(),
                    y1 = nextNumber(),
                    x2 = nextNumber(),
                    y2 = nextNumber(),
                    x3 = nextNumber(),
                    y3 = nextNumber(),
                )
                "Z" -> remotePath.close()
                "" -> Unit
                else -> throw IllegalArgumentException(
                    "Unexpected path command at $i in ${commands.take(ERROR_SNIPPET_LENGTH)}",
                )
            }
        }

        return remotePath
    }
}
