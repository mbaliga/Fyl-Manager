package io.github.mbaliga.fylz.operations

import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import io.github.mbaliga.fylz.backup.BackupPlan
import io.github.mbaliga.fylz.backup.BackupRunStatus
import io.github.mbaliga.fylz.backup.BackupService
import io.github.mbaliga.fylz.backup.BackupStore
import io.github.mbaliga.fylz.storage.FaultyDocumentsProvider
import io.github.mbaliga.fylz.storage.FylzFilesDocumentsProvider
import io.github.mbaliga.fylz.storage.SafStorageProvider
import io.github.mbaliga.fylz.storage.VolumeDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * An original is only ever removed once everything in it is known to be somewhere else. Two volumes
 * stand in for the phone and a card, so both ways of moving are covered: the rename inside one
 * storage and the verified copy between two.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FileSafetyTest {

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private lateinit var phone: File
    private lateinit var card: File
    private lateinit var faulty: FaultyDocumentsProvider
    private lateinit var journal: OperationJournal
    private lateinit var service: FileOperationService
    private lateinit var bin: RecycleBinService
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        phone = tempFolder.newFolder("phone")
        card = tempFolder.newFolder("card")
        faulty = FaultyDocumentsProvider.install()
        faulty.volumeOverride = listOf(volume(PHONE, phone, primary = true), volume(CARD, card, primary = false))
        journal = OperationJournal(context)
        bin = RecycleBinService(context, journal = journal)
        service = FileOperationService(context, journal, bin)
    }

    private fun volume(rootId: String, directory: File, primary: Boolean) = VolumeDescriptor(
        rootId = rootId,
        title = rootId,
        directory = directory,
        primary = primary,
        removable = !primary,
        readOnly = false,
    )

    /** Anchored at the volume's root, like the uris the browser hands out. */
    private fun uri(path: String, rootId: String = PHONE): Uri =
        DocumentsContract.buildDocumentUriUsingTree(FylzFilesDocumentsProvider.treeUri(rootId), "$rootId:$path")

    private fun write(path: String, content: String = path, modified: Long = OLD_DATE): File =
        File(phone, path).apply {
            parentFile?.mkdirs()
            writeText(content)
            setLastModified(modified)
        }

    private fun fileKey(file: File): Any? =
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()

    private fun names(directory: File): Set<String> = directory.list().orEmpty().toSet()

    private fun listingOf(folder: String, fault: (Cursor) -> Cursor) {
        faulty.onList = { parent, listing -> if (parent == "$PHONE:$folder") fault(listing) else listing }
    }

    private val listingFaults: List<(Cursor) -> Cursor> = listOf(
        { _ -> throw FileNotFoundException("simulated: no listing") },
        { listing -> listing.apply { extras = Bundle().apply { putString(DocumentsContract.EXTRA_ERROR, "offline") } } },
    )

    // ---- a folder that cannot be listed

    @Test
    fun `a folder that cannot be listed in full is never moved to another storage`() {
        write("trip/day1/a.txt")
        listingFaults.forEach { fault ->
            listingOf("trip/day1", fault)
            assertThrows(FolderListingException::class.java) {
                runBlocking { service.move(listOf(uri("trip")), uri("", CARD)) }
            }
            assertTrue(File(phone, "trip/day1/a.txt").exists())
            assertEquals(emptySet<String>(), names(card))
        }
    }

    @Test
    fun `a folder that is still loading is never moved to another storage`() {
        write("trip/a.txt")
        listingOf("trip") { it.apply { extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) } } }

        assertThrows(FolderListingException::class.java) {
            runBlocking { service.move(listOf(uri("trip")), uri("", CARD)) }
        }

        assertTrue(File(phone, "trip/a.txt").exists())
        assertEquals(emptySet<String>(), names(card))
    }

    @Test
    fun `a folder that finishes loading is copied whole`() = runBlocking {
        write("trip/a.txt")
        var asked = 0
        listingOf("trip") { listing ->
            asked += 1
            listing.apply { extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, asked < 3) } }
        }

        service.copy(listOf(uri("trip")), uri("", CARD))

        assertEquals("trip/a.txt", File(card, "trip/a.txt").readText())
    }

    @Test
    fun `a folder that cannot be listed in full is never recycled by copying`() {
        write("trip/a.txt")
        val root = runBlocking { bin.recycleRootFor(FylzFilesDocumentsProvider.treeUri(PHONE)) }
        faulty.refuseMove = true
        listingFaults.forEach { fault ->
            listingOf("trip", fault)
            assertThrows(FolderListingException::class.java) {
                runBlocking { bin.recycle(uri("trip"), uri(""), root.uri) }
            }
            assertTrue(File(phone, "trip/a.txt").exists())
            assertTrue(bin.records().isEmpty())
            assertEquals(emptySet<String>(), names(File(phone, ".fylz-trash")))
        }
    }

    @Test
    fun `a folder that cannot be listed in full stops a backup and keeps the earlier one`() = runBlocking {
        write("source/album/a.txt")
        val store = BackupStore(context)
        val backups = BackupService(context, store)
        val plan = BackupPlan(
            name = "Plan",
            sourceTreeUri = FylzFilesDocumentsProvider.treeUri(PHONE, "source").toString(),
            destinationTreeUri = FylzFilesDocumentsProvider.treeUri(CARD).toString(),
            retentionCount = 1,
        ).also(store::putPlan)
        assertEquals(BackupRunStatus.SUCCEEDED, backups.runBackup(plan.id).status)
        val kept = names(card)

        listingFaults.forEach { fault ->
            listingOf("source/album", fault)
            assertEquals(BackupRunStatus.FAILED, backups.runBackup(plan.id).status)
            assertEquals(kept, names(card))
            assertEquals(1, store.snapshots(plan.id).size)
        }
    }

    @Test
    fun `something added to a folder during its move keeps the original`() {
        write("trip/a.txt")
        assertThrows(IllegalStateException::class.java) {
            runBlocking { service.move(listOf(uri("trip")), uri("", CARD)) { write("trip/new.txt") } }
        }
        assertEquals(setOf("a.txt", "new.txt"), names(File(phone, "trip")))
        assertEquals(emptySet<String>(), names(card))
    }

    @Test
    fun `finishing a move keeps an original that has something new in it`() = runBlocking {
        write("trip/a.txt")
        faulty.refuseDelete = true
        service.move(listOf(uri("trip")), uri("", CARD))
        faulty.refuseDelete = false
        write("trip/new.txt")

        val finished = service.finishMoveCleanup(journal.list().first().id)

        assertEquals(OperationState.NEEDS_ATTENTION, finished.state)
        assertEquals(setOf("a.txt", "new.txt"), names(File(phone, "trip")))
    }

    // ---- one storage: a rename

    @Test
    fun `a move inside one storage rewrites nothing and keeps the date`() = runBlocking {
        val photo = write("camera/a.jpg")
        val key = fileKey(photo)
        File(phone, "album").mkdirs()

        val moved = service.move(listOf(uri("camera/a.jpg"), uri("camera")), uri("album")).first()

        val now = File(phone, "album/a.jpg")
        assertEquals(key, fileKey(now))
        assertEquals(OLD_DATE, now.lastModified())
        assertNotNull(DocNode.load(context.contentResolver, moved))
        assertEquals(setOf("a.jpg", "camera"), names(File(phone, "album")))
        assertFalse(File(phone, "camera").exists())
        assertEquals(OperationState.SUCCEEDED, journal.list().first().state)
    }

    @Test
    fun `a move that keeps both renames in the same step`() = runBlocking {
        val key = fileKey(write("camera/a.jpg", "new"))
        write("album/a.jpg", "old")

        service.move(listOf(uri("camera/a.jpg")), uri("album"), ConflictPolicy.KEEP_BOTH)

        assertEquals("old", File(phone, "album/a.jpg").readText())
        assertEquals("new", File(phone, "album/a (2).jpg").readText())
        assertEquals(key, fileKey(File(phone, "album/a (2).jpg")))
        assertFalse(File(phone, "camera/a.jpg").exists())
    }

    @Test
    fun `a refused rename falls back to the verified copy`() = runBlocking {
        val key = fileKey(write("camera/a.jpg"))
        File(phone, "album").mkdirs()
        faulty.refuseMove = true

        service.move(listOf(uri("camera/a.jpg")), uri("album"))

        val now = File(phone, "album/a.jpg")
        assertEquals("camera/a.jpg", now.readText())
        assertNotEquals(key, fileKey(now))
        assertEquals(OLD_DATE, now.lastModified())
        assertFalse(File(phone, "camera/a.jpg").exists())
    }

    @Test
    fun `recycling and restoring rewrite nothing and keep the date`() = runBlocking {
        val file = write("docs/video.mp4")
        val key = fileKey(file)
        val root = bin.recycleRootFor(FylzFilesDocumentsProvider.treeUri(PHONE))

        val record = bin.recycle(uri("docs/video.mp4"), uri("docs"), root.uri)

        assertFalse(file.exists())
        assertNotNull(DocNode.load(context.contentResolver, record.recycledUri))
        assertEquals(record.recycledUri, bin.records().single().recycledUri)

        bin.restore(record.itemId)

        assertEquals(key, fileKey(file))
        assertEquals(OLD_DATE, file.lastModified())
        assertTrue(bin.records().isEmpty())
        assertEquals(emptySet<String>(), names(File(phone, ".fylz-trash")))
    }

    @Test
    fun `a folder that holds the recycle bin is not recycled into it`() {
        write("docs/a.txt")
        val root = runBlocking { bin.recycleRootFor(FylzFilesDocumentsProvider.treeUri(PHONE, "docs")) }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { bin.recycle(uri("docs"), uri(""), root.uri) }
        }
        assertTrue(File(phone, "docs/a.txt").exists())
    }

    // ---- two storages: a copy

    @Test
    fun `copies keep the dates of files and folders`() = runBlocking {
        write("trip/day1/a.txt")
        File(phone, "trip/day1").setLastModified(OLD_DATE)

        service.copy(listOf(uri("trip")), uri("", CARD))

        assertEquals(OLD_DATE, File(card, "trip/day1/a.txt").lastModified())
        assertEquals(OLD_DATE, File(card, "trip/day1").lastModified())
    }

    @Test
    fun `a move to another storage arrives whole and leaves nothing behind`() = runBlocking {
        write("trip/day1/a.txt")
        service.move(listOf(uri("trip")), uri("", CARD))
        assertEquals("trip/day1/a.txt", File(card, "trip/day1/a.txt").readText())
        assertFalse(File(phone, "trip").exists())
    }

    // ---- places that make no sense

    @Test
    fun `a folder cannot be placed inside itself`() {
        write("trip/day1/a.txt")
        write("b.txt")
        listOf(uri("trip"), uri("trip/day1")).forEach { destination ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { service.copy(listOf(uri("b.txt"), uri("trip")), destination) }
            }
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { service.move(listOf(uri("b.txt"), uri("trip")), destination) }
            }
        }
        assertEquals(setOf("trip", "b.txt"), names(phone))
        assertEquals(setOf("day1"), names(File(phone, "trip")))
        assertEquals(setOf("a.txt"), names(File(phone, "trip/day1")))
    }

    @Test
    fun `the same folder is recognised when it comes from the system folder picker`() {
        val resolver = context.contentResolver
        fun picked(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(
            DocumentsContract.buildTreeDocumentUri(SafStorageProvider.EXTERNAL_STORAGE_AUTHORITY, id),
            id,
        )
        assertTrue(DeviceStorage.isSameOrInside(resolver, picked("primary:Trip/day1"), uri("Trip")))
        assertTrue(DeviceStorage.isSameOrInside(resolver, picked("primary:trip"), uri("Trip")))
        assertTrue(DeviceStorage.isSameOrInside(resolver, picked("home:Work"), uri("Documents")))
        assertFalse(DeviceStorage.isSameOrInside(resolver, picked("primary:Trip 2"), uri("Trip")))
        assertFalse(DeviceStorage.isSameOrInside(resolver, picked("$CARD:Trip/day1"), uri("Trip")))
        assertFalse(DeviceStorage.isSameOrInside(resolver, picked("primary:Trip"), uri("Trip/day1")))
    }

    @Test
    fun `moving an item to the folder it is in leaves it alone`() = runBlocking {
        val key = fileKey(write("docs/a.txt"))
        ConflictPolicy.entries.forEach { policy ->
            service.move(listOf(uri("docs/a.txt")), uri("docs"), policy)
            assertEquals(setOf("a.txt"), names(File(phone, "docs")))
            assertEquals(key, fileKey(File(phone, "docs/a.txt")))
        }
    }

    // ---- replace

    @Test
    fun `a replaced item goes to the recycle bin under its own name`() = runBlocking {
        write("a.txt", "old")
        write("docs/a.txt", "new")
        bin.recycleRootFor(FylzFilesDocumentsProvider.treeUri(PHONE))

        service.move(listOf(uri("docs/a.txt")), uri(""), ConflictPolicy.REPLACE)

        assertEquals("new", File(phone, "a.txt").readText())
        val record = bin.records().single()
        assertEquals("a.txt", record.originalDisplayName)
        assertEquals("a.txt", DocNode.load(context.contentResolver, record.recycledUri)?.name)
    }

    @Test
    fun `a replaced item that cannot be recycled stays next to its replacement`() = runBlocking {
        write("photos/old.txt")
        write("docs/photos/new.txt")
        bin.recycleRootFor(FylzFilesDocumentsProvider.treeUri(PHONE))
        faulty.onList = { parent, listing ->
            if ("fylz-replaced" in parent) throw FileNotFoundException("simulated: no listing") else listing
        }
        faulty.refuseMove = true

        service.copy(listOf(uri("docs/photos")), uri(""), ConflictPolicy.REPLACE)

        assertEquals(setOf("new.txt"), names(File(phone, "photos")))
        assertEquals(setOf("old.txt"), names(File(phone, "photos (2)")))
    }

    // ---- a batch rename cut short

    /** The record a dead process leaves behind, as the journal relabels it at the next start. */
    private fun interruptedRename(vararg items: Triple<String, String, String>, errorCode: String = "PROCESS_INTERRUPTED") {
        journal.put(
            FileOperation(
                id = "rename",
                type = FileOperationType.RENAME,
                items = items.map { (old, parked, new) ->
                    OperationItem(
                        source = uri("docs/$old"),
                        destination = uri("docs"),
                        displayName = old,
                        state = OperationState.NEEDS_ATTENTION,
                        errorCode = errorCode,
                        parkedName = parked,
                        targetName = new,
                    )
                },
                state = OperationState.NEEDS_ATTENTION,
            ),
        )
    }

    private fun recover() = runBlocking { OperationRunner.recover(journal, context.contentResolver) }

    @Test
    fun `a rename cut short while parking gets its old names back`() {
        write("docs/.fylz-rename-1", "one")
        write("docs/two.txt", "two")
        interruptedRename(Triple("one.txt", ".fylz-rename-1", "File-01.txt"), Triple("two.txt", ".fylz-rename-2", "File-02.txt"))

        recover()

        assertEquals("one", File(phone, "docs/one.txt").readText())
        assertEquals(setOf("one.txt", "two.txt"), names(File(phone, "docs")))
        assertEquals(OperationState.INTERRUPTED, journal.find("rename")!!.state)
    }

    @Test
    fun `a rename cut short while naming is finished, a swap included`() {
        write("docs/b.txt", "A")
        write("docs/.fylz-rename-2", "B")
        interruptedRename(Triple("a.txt", ".fylz-rename-1", "b.txt"), Triple("b.txt", ".fylz-rename-2", "a.txt"))

        recover()

        assertEquals("A", File(phone, "docs/b.txt").readText())
        assertEquals("B", File(phone, "docs/a.txt").readText())
        assertEquals(OperationState.SUCCEEDED, journal.find("rename")!!.state)
    }

    @Test
    fun `a parked file whose name is taken stays recorded for the next start`() {
        write("docs/.fylz-rename-1", "one")
        val taken = write("docs/one.txt", "someone else")
        interruptedRename(Triple("one.txt", ".fylz-rename-1", "File-01.txt"))

        recover()
        assertEquals("someone else", taken.readText())
        assertEquals("one", File(phone, "docs/.fylz-rename-1").readText())
        assertEquals(OperationState.NEEDS_ATTENTION, journal.find("rename")!!.state)

        taken.delete()
        recover()
        assertEquals("one", taken.readText())
        assertEquals(OperationState.INTERRUPTED, journal.find("rename")!!.state)
    }

    @Test
    fun `a rename whose folder is out of reach stays recorded`() {
        interruptedRename(Triple("one.txt", ".fylz-rename-1", "File-01.txt"))
        recover()
        assertEquals(".fylz-rename-1", journal.find("rename")!!.items.single().parkedName)
    }

    @Test
    fun `the parked names are on record before the first file loses its name`() {
        write("docs/one.txt")
        write("docs/two.txt")
        val tools = FileTools(context, journal)
        val plans = tools.planBatchRename(listOf(uri("docs/one.txt") to "one.txt", uri("docs/two.txt") to "two.txt"), "File-")
        // Everything from the second rename on is refused, the way back included.
        faulty.onRename = { call -> if (call >= 2) throw FileNotFoundException("simulated: rename refused") }
        assertThrows(Exception::class.java) { runBlocking { tools.executeBatchRename(uri("docs"), plans) } }
        assertFalse(File(phone, "docs/one.txt").exists())

        faulty.onRename = null
        recover()

        assertEquals("docs/one.txt", File(phone, "docs/one.txt").readText())
        assertEquals(setOf("one.txt", "two.txt"), names(File(phone, "docs")))
    }

    private companion object {
        const val PHONE = "primary"
        const val CARD = "1234-ABCD"

        /** A whole second, which every file system can store. */
        const val OLD_DATE = 1_500_000_000_000L
    }
}
