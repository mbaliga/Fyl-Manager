package io.github.mbaliga.fylz.backup

import android.net.Uri
import io.github.mbaliga.fylz.storage.FylzDocumentsProviderTestBase
import io.github.mbaliga.fylz.storage.FylzFilesDocumentsProvider
import io.github.mbaliga.fylz.storage.testing.TreeNode
import io.github.mbaliga.fylz.storage.testing.buildTree
import io.github.mbaliga.fylz.storage.testing.diffTrees
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/** Backs up and restores real folders through the app's own documents provider. */
class BackupServiceTest : FylzDocumentsProviderTestBase() {
    private lateinit var store: BackupStore
    private lateinit var service: BackupService

    private val shape = listOf(
        TreeNode.FileNode("notes", 40),
        TreeNode.FileNode("photo.jpg", 70_000),
        TreeNode.FileNode(".hidden", 12),
        TreeNode.DirNode(
            "nested",
            listOf(
                TreeNode.FileNode("photo.jpg", 9_000),
                TreeNode.DirNode("deeper", listOf(TreeNode.FileNode("empty.bin", 0))),
                TreeNode.DirNode("empty folder", emptyList()),
            ),
        ),
    )

    @Before
    fun setUp() {
        store = BackupStore(RuntimeEnvironment.getApplication())
        service = BackupService(RuntimeEnvironment.getApplication(), store)
        buildTree(File(rootDir, "source"), shape)
        File(rootDir, "backups").mkdirs()
        File(rootDir, "restored").mkdirs()
    }

    private fun tree(path: String): Uri =
        FylzFilesDocumentsProvider.treeUri(FylzFilesDocumentsProvider.PRIMARY_ROOT_ID, path)

    private fun plan(source: String = "source", destination: String = "backups", keep: Int = 5): BackupPlan = BackupPlan(
        name = "Test plan",
        sourceTreeUri = tree(source).toString(),
        destinationTreeUri = tree(destination).toString(),
        retentionCount = keep,
    ).also(store::putPlan)

    private fun backUp(plan: BackupPlan) = runBlocking { service.runBackup(plan.id) }

    @Test
    fun `a backup restores byte for byte`() {
        val plan = plan()
        val run = backUp(plan)
        assertEquals(run.message, BackupRunStatus.SUCCEEDED, run.status)
        val snapshot = store.snapshots(plan.id).single()
        assertEquals(5, snapshot.fileCount)

        val result = runBlocking { service.restoreSnapshot(snapshot.id, tree("restored")) }

        assertEquals(result.message, BackupRestoreStatus.RESTORED, result.status)
        assertEquals(5, result.restoredFiles)
        val restored = File(rootDir, "restored").listFiles().orEmpty().single()
        assertEquals(emptyList<String>(), diffTrees(File(rootDir, "source"), restored))
    }

    @Test
    fun `restoring twice never writes into the first restore`() {
        val snapshot = backUp(plan()).snapshotId!!
        repeat(2) {
            val result = runBlocking { service.restoreSnapshot(snapshot, tree("restored")) }
            assertEquals(result.message, BackupRestoreStatus.RESTORED, result.status)
        }
        assertEquals(2, File(rootDir, "restored").listFiles().orEmpty().size)
    }

    @Test
    fun `a damaged backup is refused and leaves nothing behind`() {
        val snapshot = backUp(plan()).snapshotId!!
        val folder = File(rootDir, "backups").listFiles().orEmpty().single()
        File(folder, "nested/photo.jpg").appendBytes(byteArrayOf(1))

        val result = runBlocking { service.restoreSnapshot(snapshot, tree("restored")) }

        assertEquals(BackupRestoreStatus.FAILED_ROLLED_BACK, result.status)
        assertEquals(0, File(rootDir, "restored").listFiles().orEmpty().size)
    }

    @Test
    fun `a destination inside the source is refused`() {
        File(rootDir, "source/nested/backups").mkdirs()
        val run = backUp(plan(destination = "source/nested/backups"))
        assertEquals(BackupRunStatus.FAILED, run.status)
        assertEquals(0, File(rootDir, "source/nested/backups").listFiles().orEmpty().size)
    }

    @Test
    fun `only the chosen number of backups is kept`() {
        val plan = plan(keep = 1)
        backUp(plan)
        Thread.sleep(5) // Snapshots are ordered by their creation time in milliseconds.
        val latest = backUp(plan)
        assertEquals(BackupRunStatus.SUCCEEDED, latest.status)
        assertEquals(listOf(latest.snapshotId), store.snapshots(plan.id).map { it.id })
        assertEquals(1, File(rootDir, "backups").listFiles().orEmpty().size)
    }

    @Test
    fun `a plan with backups is only removed after them`() {
        val plan = plan()
        val snapshot = backUp(plan).snapshotId!!
        assertFalse(store.removePlan(plan.id))
        assertTrue(service.deleteSnapshot(snapshot))
        assertEquals(0, File(rootDir, "backups").listFiles().orEmpty().size)
        assertTrue(store.removePlan(plan.id))
    }
}
