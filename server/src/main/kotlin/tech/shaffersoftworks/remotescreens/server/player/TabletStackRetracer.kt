package tech.shaffersoftworks.remotescreens.server.player

import com.android.tools.r8.Diagnostic
import com.android.tools.r8.DiagnosticsHandler
import com.android.tools.r8.retrace.PartitionMappingSupplier
import com.android.tools.r8.retrace.ProguardMapPartitioner
import com.android.tools.r8.retrace.ProguardMapProducer
import com.android.tools.r8.retrace.RetraceOptions
import com.android.tools.r8.retrace.StreamSupplier
import com.android.tools.r8.retrace.StringRetrace
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

private const val MAP_ID_HEADER = "# pg_map_id: "
private const val CACHED_BUILDS = 2
private val MAP_ID = Regex("r8-map-id-([0-9a-f]{64})")

/**
 * Turns R8-renamed frames in a tablet's log message back into source names. A release player writes
 * `r8-map-id-<id>` as each frame's file, and [mappingDirectory] holds the archived `mapping.txt` of each build, whose
 * header carries the same `pg_map_id`. A message without that ID, or whose build has no archived mapping, comes back
 * unchanged, and so does one that fails to retrace.
 *
 * The first message from a build splits its mapping (about 100 MB) into per-class partitions, kept deflated in memory
 * (roughly a tenth of the size); the last [CACHED_BUILDS] builds stay cached. Not thread-safe: one caller at a time.
 */
class TabletStackRetracer(private val mappingDirectory: File) {
    private val logger = LoggerFactory.getLogger(TabletStackRetracer::class.java)
    private val mapIdsByFile = HashMap<File, MappingFileId>()
    private val partitionsByMapId = object : LinkedHashMap<String, BuildPartitions>(CACHED_BUILDS, 1f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BuildPartitions>): Boolean =
            size > CACHED_BUILDS
    }
    private val failedMapIds = HashSet<String>()

    /** [message] with its frames in source names, or [message] itself when it cannot be retraced. */
    fun retrace(message: String): String {
        val mapId = MAP_ID.find(message)?.groupValues?.get(1) ?: return message

        return try {
            partitionsFor(mapId)?.let { partitions -> retraceWith(partitions, message) } ?: message
        } catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
            // A broken or unexpected mapping must never cost the log line itself.
            if (failedMapIds.add(mapId)) {
                logger.warn("Could not retrace tablet stack traces for build {}", mapId, error)
            }

            message
        }
    }

    /** The cached partitions of [mapId], or a new split of its archived mapping; null when there is none. */
    private fun partitionsFor(mapId: String): BuildPartitions? = partitionsByMapId[mapId]
        ?: mapId.takeUnless { it in failedMapIds }?.let(::mappingFile)?.let { mapping ->
            partition(mapping).also { partitions -> partitionsByMapId[mapId] = partitions }
        }

    private fun partition(mapping: File): BuildPartitions {
        val payloads = HashMap<String, ByteArray>()

        val metadata = ProguardMapPartitioner.builder(QuietDiagnostics)
            .setProguardMapProducer(ProguardMapProducer.fromPath(mapping.toPath()))
            .setPartitionConsumer { partition -> payloads[partition.key] = deflate(partition.payload) }
            .setAllowExperimentalMapping(true)
            .build()
            .run()

        return BuildPartitions(metadata = metadata.bytes, payloads = payloads)
    }

    /** The archived mapping whose header names [mapId]. Headers are read once per file and modification time. */
    private fun mappingFile(mapId: String): File? {
        val mappings = mappingDirectory.listFiles { file -> file.isFile && file.extension == "txt" }.orEmpty()
        mapIdsByFile.keys.retainAll(mappings.toSet())

        return mappings.firstOrNull { file ->
            val known = mapIdsByFile[file]?.takeIf { it.modifiedAt == file.lastModified() }
            val fileId = known ?: MappingFileId(mapId = readMapId(file), modifiedAt = file.lastModified())
            mapIdsByFile[file] = fileId
            fileId.mapId == mapId
        }
    }

    private fun readMapId(file: File): String? = file.bufferedReader().useLines { lines ->
        lines.takeWhile { it.startsWith("#") }
            .firstOrNull { it.startsWith(MAP_ID_HEADER) }
            ?.removePrefix(MAP_ID_HEADER)
            ?.trim()
    }

    private fun retraceWith(partitions: BuildPartitions, message: String): String {
        val supplier = PartitionMappingSupplier.builder()
            .setMetadata(partitions.metadata)
            .setMappingPartitionFromKeySupplier { key -> partitions.payloads[key]?.let(::inflate) }
            .setAllowExperimental(true)
            .build()

        val retrace = StringRetrace.create(
            RetraceOptions.builder(QuietDiagnostics).setMappingSupplier(supplier).build(),
        )

        // Retrace also renames any line that is just a mapped class name, so the log text above the exception line
        // (the line before the first frame) stays as the tablet wrote it.
        val lines = message.lines()
        val firstFrame = lines.indexOfFirst { line -> line.trimStart().startsWith("at ") }
        val traceStart = (firstFrame - 1).coerceAtLeast(0)
        val retraced = lines.take(traceStart).toMutableList()
        val trace = lines.drop(traceStart).iterator()
        val nextLine = StreamSupplier<RuntimeException> { if (trace.hasNext()) trace.next() else null }
        retrace.retraceSupplier(nextLine) { line -> retraced.add(line) }

        return retraced.joinToString("\n")
    }

    private fun deflate(payload: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output).use { it.write(payload) }

        return output.toByteArray()
    }

    private fun inflate(payload: ByteArray): ByteArray =
        InflaterInputStream(payload.inputStream()).use { input -> input.readBytes() }

    private class BuildPartitions(val metadata: ByteArray, val payloads: Map<String, ByteArray>)

    private data class MappingFileId(val mapId: String?, val modifiedAt: Long)

    /** Retrace reports unmapped frames and ambiguous lines as diagnostics; the output already shows them. */
    private object QuietDiagnostics : DiagnosticsHandler {
        override fun error(error: Diagnostic) = Unit
        override fun warning(warning: Diagnostic) = Unit
        override fun info(info: Diagnostic) = Unit
    }
}
