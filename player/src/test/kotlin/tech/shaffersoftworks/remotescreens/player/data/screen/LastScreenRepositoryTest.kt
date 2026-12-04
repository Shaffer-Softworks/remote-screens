package tech.shaffersoftworks.remotescreens.player.data.screen

import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.VarValue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private val DOCUMENT = ServerMessage.Document(
    slot = Slot.MAIN,
    rev = 7,
    data = "AAAA",
    vars = listOf(VarValue.string(name = "light.kitchen", value = "off")),
    pageCount = 3,
)

@OptIn(ExperimentalCoroutinesApi::class)
class LastScreenRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val directory by lazy { File(temporaryFolder.root, "last-screen") }

    private fun repository() = LastScreenRepository(directory = directory, ioDispatcher = UnconfinedTestDispatcher())

    @Test
    fun `nothing saved loads as null`() = runTest {
        assertNull(repository().load())
    }

    @Test
    fun `the document, its values, page and pictures come back`() = runTest {
        val values = listOf(VarValue.string(name = "light.kitchen", value = "on"))

        repository().apply {
            saveDocument(DOCUMENT)
            saveState(values = values, page = 2)
            saveBitmap(name = "camera/front door", data = "iVBOR")
        }

        val saved = repository().load()

        assertEquals(DOCUMENT, saved?.document)
        assertEquals(values, saved?.values)
        assertEquals(2, saved?.page)
        assertEquals(mapOf("camera/front door" to "iVBOR"), saved?.bitmaps)
    }

    @Test
    fun `a document without saved state starts on page 0 with its own values`() = runTest {
        repository().saveDocument(DOCUMENT)

        val saved = repository().load()

        assertEquals(0, saved?.page)
        assertEquals(emptyList<VarValue>(), saved?.values)
    }

    @Test
    fun `the first document of a launch drops the pictures of the last launch`() = runTest {
        repository().apply {
            saveDocument(DOCUMENT)
            saveBitmap(name = "old", data = "AAAA")
        }

        repository().apply {
            saveDocument(DOCUMENT)
            saveBitmap(name = "new", data = "BBBB")
        }

        assertEquals(setOf("new"), repository().load()?.bitmaps?.keys)
    }

    @Test
    fun `a picture is written once per launch`() = runTest {
        repository().apply {
            saveDocument(DOCUMENT)
            saveBitmap(name = "camera", data = "first")
            saveBitmap(name = "camera", data = "second")
        }

        assertEquals("first", repository().load()?.bitmaps?.get("camera"))
    }

    @Test
    fun `a picture before any document is not written`() = runTest {
        repository().saveBitmap(name = "camera", data = "AAAA")

        assertFalse(File(directory, "bitmaps").exists())
    }

    @Test
    fun `clear forgets everything`() = runTest {
        val repository = repository()
        repository.saveDocument(DOCUMENT)
        repository.saveBitmap(name = "camera", data = "AAAA")

        repository.clear()

        assertNull(repository.load())
        assertFalse(directory.exists())
    }

    @Test
    fun `a damaged document loads as null`() = runTest {
        directory.mkdirs()
        File(directory, "document.json").writeText("{not json")

        assertNull(repository().load())
    }
}
