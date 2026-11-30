package de.jeisfeld.songarchive.sync

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChordArchiveTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun installationMakesNewImagesAvailableBeforePublishing() = runBlocking {
        val images = files.newFolder("chords")
        File(images, "old.jpg").writeText("old image")
        val archive = archiveWithImage()

        installChordArchive(files.root, archive.inputStream(), setOf("new.jpg")) {
            assertEquals("new image", File(images, "new.jpg").readText())
        }
        assertEquals(listOf("new.jpg"), images.list()?.toList())
        assertEquals("new image", File(images, "new.jpg").readText())
        assertEquals(listOf("chords"), files.root.list()?.toList())
    }

    @Test
    fun invalidAndTruncatedDownloadsPreserveInstalledImages() {
        val images = files.newFolder("chords")
        File(images, "old.jpg").writeText("old image")
        val archive = archiveWithImage()

        for (invalid in listOf("Server error".toByteArray(), archive.copyOf(archive.size - 10))) {
            assertThrows(IOException::class.java) {
                runBlocking { installChordArchive(files.root, invalid.inputStream(), setOf("new.jpg")) { } }
            }
            assertEquals(listOf("old.jpg"), images.list()?.toList())
            assertEquals("old image", File(images, "old.jpg").readText())
        }
    }

    @Test
    fun emptyFallbackZipKeepsLocallyReferencedImages() = runBlocking {
        val images = files.newFolder("chords")
        File(images, "old.jpg").writeText("local image")
        File(images, "unused.jpg").writeText("unused image")
        val archive = ByteArrayOutputStream().also { ZipOutputStream(it).close() }.toByteArray()

        installChordArchive(files.root, archive.inputStream(), emptySet(), setOf("old.jpg")) { }
        assertEquals(listOf("old.jpg"), images.list()?.toList())
        assertEquals("local image", File(images, "old.jpg").readText())
    }

    @Test
    fun failedCatalogUpdateRestoresPreviousImages() {
        val images = files.newFolder("chords")
        File(images, "old.jpg").writeText("old image")
        assertThrows(IOException::class.java) {
            runBlocking {
                installChordArchive(files.root, archiveWithImage().inputStream(), setOf("new.jpg")) {
                    throw IOException("Catalog write failed")
                }
            }
        }
        assertEquals(listOf("old.jpg"), images.list()?.toList())
        assertEquals(listOf("chords"), files.root.list()?.toList())
    }

    private fun archiveWithImage(): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("new.jpg"))
            zip.write("new image".toByteArray())
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }
}
