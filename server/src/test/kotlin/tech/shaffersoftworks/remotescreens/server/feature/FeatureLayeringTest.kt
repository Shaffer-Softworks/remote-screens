package tech.shaffersoftworks.remotescreens.server.feature

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Each feature slice owns its data and verbs. Renderers depend on a slice, never the other way round, and no slice
 * depends on another, so a panel can change without touching the rest.
 */
class FeatureLayeringTest {
    private val root = File("src/main/kotlin/tech/shaffersoftworks/remotescreens/server/feature")

    private val slices: List<File> = root.listFiles { file -> file.isDirectory }.orEmpty().sortedBy { it.name }

    private fun importsOf(slice: File): List<Pair<String, String>> = slice.walkTopDown()
        .filter { it.extension == "kt" }
        .flatMap { file -> file.readLines().filter { it.startsWith("import ") }.map { file.name to it } }
        .toList()

    @Test
    fun everySliceIsFound() {
        val names = slices.map { it.name }

        assertTrue(names.containsAll(listOf("alarm", "cameras", "lights")), "slices under ${root.absolutePath}: $names")
    }

    @Test
    fun noSliceImportsFromRender() {
        val offenders = slices.flatMap { slice ->
            importsOf(slice).filter { (_, line) -> line.startsWith("import $SERVER.render.") }
                .map { (file, line) -> "${slice.name}/$file: $line" }
        }

        assertTrue(offenders.isEmpty(), "feature slices import render: $offenders")
    }

    @Test
    fun noSliceImportsAnotherSlice() {
        val offenders = slices.flatMap { slice ->
            importsOf(slice).filter { (_, line) ->
                line.startsWith("import $SERVER.feature.") && !line.startsWith("import $SERVER.feature.${slice.name}.")
            }.map { (file, line) -> "${slice.name}/$file: $line" }
        }

        assertTrue(offenders.isEmpty(), "feature slices import each other: $offenders")
    }

    private companion object {
        const val SERVER = "tech.shaffersoftworks.remotescreens.server"
    }
}
