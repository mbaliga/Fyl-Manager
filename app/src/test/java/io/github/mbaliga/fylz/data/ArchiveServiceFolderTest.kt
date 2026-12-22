package io.github.mbaliga.fylz.data

import android.net.Uri
import io.github.mbaliga.fylz.storage.FylzDocumentsProviderTestBase
import io.github.mbaliga.fylz.storage.FylzFilesDocumentsProvider
import io.github.mbaliga.fylz.storage.testing.TreeNode
import io.github.mbaliga.fylz.storage.testing.buildTree
import io.github.mbaliga.fylz.storage.testing.diffTrees
import java.io.File
import kotlinx.coroutines.runBlocking
import net.lingala.zip4j.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/** Zips real folders read through the app's own documents provider. */
class ArchiveServiceFolderTest : FylzDocumentsProviderTestBase() {
    private fun uri(path: String): Uri =
        FylzFilesDocumentsProvider.documentUri(FylzFilesDocumentsProvider.PRIMARY_ROOT_ID, path)

    private fun archive(vararg paths: String, password: String? = null, limits: ArchiveExtractionLimits = ArchiveExtractionLimits()): File {
        val output = File(rootDir, "out.zip").apply { createNewFile() }
        runBlocking {
            ArchiveService(RuntimeEnvironment.getApplication(), limits)
                .createZip(paths.map(::uri), uri("out.zip"), password?.toCharArray())
        }
        return output
    }

    private fun buildAlbum() = buildTree(
        File(rootDir, "album"),
        listOf(
            TreeNode.FileNode("a.jpg", 5_000),
            TreeNode.FileNode("empty.txt", 0),
            TreeNode.DirNode("day 1", listOf(TreeNode.FileNode("a.jpg", 300), TreeNode.DirNode("later", emptyList()))),
        ),
    )

    @Test
    fun `a folder and a file unzip to what was selected`() {
        buildAlbum()
        File(rootDir, "note.txt").writeText("hello")

        val zip = archive("album", "note.txt")

        val unzipped = tempFolder.newFolder("unzipped")
        ZipFile(zip).extractAll(unzipped.path)
        assertEquals(emptyList<String>(), diffTrees(File(rootDir, "album"), File(unzipped, "album")))
        assertEquals("hello", File(unzipped, "note.txt").readText())
        assertTrue(File(unzipped, "album/day 1/later").isDirectory)
    }

    @Test
    fun `a password protects the files inside a folder`() {
        buildAlbum()
        val headers = ZipFile(archive("album", password = "correct horse")).fileHeaders
        assertTrue(headers.filterNot { it.isDirectory }.all { it.isEncrypted })
    }

    @Test
    fun `a refused selection leaves no empty archive behind`() {
        buildAlbum()
        assertThrows(IllegalArgumentException::class.java) {
            archive("album", limits = ArchiveExtractionLimits(maxEntries = 2))
        }
        assertFalse(File(rootDir, "out.zip").exists())
    }
}
