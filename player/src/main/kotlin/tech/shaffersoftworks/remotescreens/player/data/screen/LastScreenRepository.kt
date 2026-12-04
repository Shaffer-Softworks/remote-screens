package tech.shaffersoftworks.remotescreens.player.data.screen

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import tech.shaffersoftworks.remotescreens.player.di.IoDispatcher
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.VarValue
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

private const val DIRECTORY_NAME = "last-screen"
private const val DOCUMENT_FILE = "document.json"
private const val STATE_FILE = "state.json"
private const val BITMAPS_DIRECTORY = "bitmaps"
private const val BITMAP_SUFFIX = ".b64"
private const val TEMPORARY_SUFFIX = ".tmp"
private const val STATE_VALUES = "values"
private const val STATE_PAGE = "page"

/** A picture bigger than this (base64 characters, about 2 MB of image) is not kept. */
private const val MAX_BITMAP_CHARS = 3_000_000

/** At most this many pictures are kept, so a screen of camera stills cannot fill the tablet. */
private const val MAX_BITMAPS = 64

private val JSON = Json { ignoreUnknownKeys = true }
private val VALUES = ListSerializer(VarValue.serializer())

/** The last main screen the add-on sent, as [LastScreenRepository.load] finds it on disk. */
data class LastScreen(
    /** The main document as it arrived; its vars are the ones it started with. */
    val document: ServerMessage.Document,
    /** The newest values the screen had, or empty when none were saved after the document. */
    val values: List<VarValue>,
    val page: Int,
    /** Base64 pictures by name, as [ServerMessage.Bitmap] sent them. */
    val bitmaps: Map<String, String>,
)

/**
 * Keeps the last main screen on disk, so a tablet that restarts while the add-on is out of reach shows its screen
 * instead of a Connecting panel. The document is written when one arrives, its values and page now and then, and
 * each picture once per launch. The first document of a launch starts the pictures afresh, so pictures of tiles
 * that are gone do not pile up. Forgetting the pairing clears it all.
 */
@Singleton
class LastScreenRepository internal constructor(
    private val directory: File,
    private val ioDispatcher: CoroutineDispatcher,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(directory = File(context.filesDir, DIRECTORY_NAME), ioDispatcher = ioDispatcher)

    private val mutex = Mutex()
    private val bitmapsDirectory = File(directory, BITMAPS_DIRECTORY)

    /** Picture names written since the first document of this launch. */
    private val writtenBitmaps = mutableSetOf<String>()
    private var hasStartedBitmaps = false

    /** Saves [document], the main screen. The first one of a launch also drops the pictures saved before. */
    suspend fun saveDocument(document: ServerMessage.Document) = write {
        if (!hasStartedBitmaps) {
            bitmapsDirectory.deleteRecursively()
            writtenBitmaps.clear()
            hasStartedBitmaps = true
        }

        writeAtomically(
            file = File(directory, DOCUMENT_FILE),
            text = JSON.encodeToString(ServerMessage.Document.serializer(), document),
        )
    }

    /** Saves the screen's current [values] and [page]. */
    suspend fun saveState(values: List<VarValue>, page: Int) = write {
        val state = buildJsonObject {
            put(STATE_VALUES, JSON.encodeToJsonElement(VALUES, values))
            put(STATE_PAGE, page)
        }

        writeAtomically(file = File(directory, STATE_FILE), text = state.toString())
    }

    /**
     * Saves the picture [name] the first time it arrives after this launch's first document. Later copies (a camera
     * still refreshing) are not written again, and a picture too big or past [MAX_BITMAPS] is skipped.
     */
    suspend fun saveBitmap(name: String, data: String) = write {
        val isSkipped = !hasStartedBitmaps ||
            name in writtenBitmaps ||
            data.length > MAX_BITMAP_CHARS ||
            writtenBitmaps.size >= MAX_BITMAPS

        if (!isSkipped) {
            writtenBitmaps += name
            bitmapsDirectory.mkdirs()
            writeAtomically(file = File(bitmapsDirectory, fileNameFor(name)), text = "$name\n$data")
        }
    }

    /** The last screen saved, or null when there is none or it cannot be read. */
    suspend fun load(): LastScreen? = withContext(ioDispatcher) {
        mutex.withLock {
            runCatching { read() }
                .onFailure { error -> Timber.w("Could not read the last screen: %s", error.message) }
                .getOrNull()
        }
    }

    /** Forgets the saved screen, as when the tablet is unpaired. */
    suspend fun clear() = withContext(ioDispatcher) {
        mutex.withLock {
            directory.deleteRecursively()
            writtenBitmaps.clear()
            hasStartedBitmaps = false
        }
    }

    private fun read(): LastScreen? {
        val documentFile = File(directory, DOCUMENT_FILE)

        if (!documentFile.isFile) return null

        val document = JSON.decodeFromString(ServerMessage.Document.serializer(), documentFile.readText())
        val stateFile = File(directory, STATE_FILE)
        val state = if (stateFile.isFile) JSON.parseToJsonElement(stateFile.readText()).jsonObject else null
        val values = state?.get(STATE_VALUES)?.let { element -> JSON.decodeFromJsonElement(VALUES, element.jsonArray) }

        val bitmaps = bitmapsDirectory.listFiles { file -> file.name.endsWith(BITMAP_SUFFIX) }
            .orEmpty()
            .mapNotNull { file -> file.readText().split('\n', limit = 2).takeIf { parts -> parts.size == 2 } }
            .associate { (name, data) -> name to data }

        return LastScreen(
            document = document,
            values = values.orEmpty(),
            page = state?.get(STATE_PAGE)?.jsonPrimitive?.int ?: 0,
            bitmaps = bitmaps,
        )
    }

    private suspend fun write(block: () -> Unit) = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                directory.mkdirs()
                block()
            } catch (error: IOException) {
                Timber.w("Could not save the last screen: %s", error.message)
            }
        }
    }

    /** Writes [text] next to [file] and moves it into place, so a power cut never leaves half a file. */
    private fun writeAtomically(file: File, text: String) {
        val temporary = File(file.parentFile, file.name + TEMPORARY_SUFFIX)
        temporary.writeText(text)

        if (!temporary.renameTo(file)) {
            temporary.delete()

            throw IOException("Could not replace ${file.name}")
        }
    }

    /** A file name for the picture [name], which may hold characters a file name cannot. */
    private fun fileNameFor(name: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(name.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte) } + BITMAP_SUFFIX
}
