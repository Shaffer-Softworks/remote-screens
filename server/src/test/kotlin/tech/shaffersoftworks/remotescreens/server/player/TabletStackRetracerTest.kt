package tech.shaffersoftworks.remotescreens.server.player

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val MAP_ID = "cdde1af755a6ea90d44faa91b28330fcf7b11681d006a68e03a4b94eede444c0"
private const val OTHER_MAP_ID = "a1cc1bfb7dec5b864fc6e859a0fa9758a1a4d715ae96b02f8df3f16fa4d1dcef"

class TabletStackRetracerTest {
    private val directory: File = Files.createTempDirectory("mappings").toFile()

    private val mapping = """
        # compiler: R8
        # compiler_version: 9.5.29
        # min_api: 26
        # {"id":"com.android.tools.r8.mapping","version":"2.2"}
        # pg_map_id: $MAP_ID
        tech.shaffersoftworks.remotescreens.player.data.device.LocationReporter -> kh6:
        # {"id":"sourceFile","fileName":"LocationReporter.kt"}
            1:4:void requestAccuracy(int):120:123 -> i
        com.google.android.gms.common.api.ApiException -> rj:
        # {"id":"sourceFile","fileName":"ApiException.java"}
    """.trimIndent() + "\n"

    private val obfuscated = "kh6\n" +
        "rj: 17: API not available\n" +
        "\tat kh6.i(r8-map-id-$MAP_ID:3)\n" +
        "\tat android.os.Looper.loop(Looper.java:164)"

    @AfterTest
    fun deleteDirectory() {
        directory.deleteRecursively()
    }

    @Test
    fun framesAreRetracedButTheLogTextAboveTheExceptionIsNot() {
        File(directory, "6f1c.txt").writeText(mapping)

        assertEquals(
            "kh6\n" +
                "com.google.android.gms.common.api.ApiException: 17: API not available\n" +
                "\tat tech.shaffersoftworks.remotescreens.player.data.device.LocationReporter" +
                ".requestAccuracy(LocationReporter.kt:122)\n" +
                "\tat android.os.Looper.loop(Looper.java:164)",
            TabletStackRetracer(directory).retrace(obfuscated),
        )
    }

    @Test
    fun aBuildArchivedAfterTheFirstTraceIsFoundLater() {
        val retracer = TabletStackRetracer(directory)
        assertEquals(obfuscated, retracer.retrace(obfuscated))

        File(directory, "6f1c.txt").writeText(mapping)

        assertEquals(true, retracer.retrace(obfuscated).contains("LocationReporter.requestAccuracy"))
    }

    @Test
    fun aMessageFromAnotherBuildOrWithoutFramesIsUnchanged() {
        File(directory, "6f1c.txt").writeText(mapping)
        val retracer = TabletStackRetracer(directory)
        val otherBuild = obfuscated.replace(MAP_ID, OTHER_MAP_ID)

        assertEquals(otherBuild, retracer.retrace(otherBuild))
        assertEquals("Video stopped (HTTP 404)", retracer.retrace("Video stopped (HTTP 404)"))
    }

    @Test
    fun anUnreadableMappingLeavesTheMessageUnchanged() {
        File(directory, "6f1c.txt").writeText("# pg_map_id: $MAP_ID\nnot a mapping ->\n    garbage")

        assertEquals(obfuscated, TabletStackRetracer(directory).retrace(obfuscated))
    }
}
