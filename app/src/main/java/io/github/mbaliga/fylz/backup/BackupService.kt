package io.github.mbaliga.fylz.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import io.github.mbaliga.fylz.operations.DeviceStorage
import io.github.mbaliga.fylz.operations.DocNode
import io.github.mbaliga.fylz.operations.FolderListingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.DigestInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext

class BackupService(
    private val context: Context,
    private val store: BackupStore = BackupStore(context),
) {
    private val resolver get() = context.contentResolver

    suspend fun runBackup(
        planId: String,
        trigger: BackupTrigger = BackupTrigger.MANUAL,
        onProgress: (BackupProgress) -> Unit = {},
    ): BackupRunRecord = withContext(Dispatchers.IO) {
        val plan = store.plan(planId) ?: error("Backup plan not found.")
        val run = BackupRunRecord(
            planId = plan.id,
            trigger = trigger,
            status = BackupRunStatus.RUNNING,
        )
        store.putRun(run)

        val source = loadTree(Uri.parse(plan.sourceTreeUri))
            ?: return@withContext finish(run, BackupRunStatus.FAILED, "Source folder is unavailable.")
        val destination = loadTree(Uri.parse(plan.destinationTreeUri))
            ?: return@withContext finish(run, BackupRunStatus.FAILED, "Backup destination is unavailable.")
        if (!source.isDirectory) {
            return@withContext finish(run, BackupRunStatus.FAILED, "The source is not a folder.")
        }
        if (!destination.isDirectory || !destination.canWrite) {
            return@withContext finish(run, BackupRunStatus.FAILED, "Backup destination is not writable.")
        }
        if (sameDocument(source.uri, destination.uri)) {
            return@withContext finish(run, BackupRunStatus.FAILED, "Source and backup destination must be different folders.")
        }
        val destinationInsideSource = try {
            containsDocument(source, destination.uri)
        } catch (failure: Exception) {
            return@withContext finish(run, BackupRunStatus.FAILED, failure.message ?: "The source folder could not be read.")
        }
        if (destinationInsideSource) {
            return@withContext finish(
                run,
                BackupRunStatus.FAILED,
                "The backup destination cannot be inside the source folder.",
            )
        }

        val snapshotId = UUID.randomUUID().toString()
        val incompleteName = ".fylz-backup-incomplete-$snapshotId"
        val staging = runCatching { destination.createChild(resolver, DIRECTORY, incompleteName) }.getOrNull()
            ?: return@withContext finish(run, BackupRunStatus.FAILED, "Unable to create backup staging folder.")

        try {
            val state = CopyState()
            source.children(resolver).sortedBy { it.name.lowercase(Locale.ROOT) }.forEach { child ->
                val childName = validatedSourceName(child)
                copyIntoSnapshot(
                    source = child,
                    destination = staging,
                    relativePath = childName,
                    state = state,
                    onProgress = onProgress,
                    depth = 1,
                    forbiddenDestinationUri = destination.uri,
                )
            }
            val createdAt = System.currentTimeMillis()
            val manifest = BackupManifest(
                backupId = snapshotId,
                planId = plan.id,
                sourceTreeUri = plan.sourceTreeUri,
                sourceDisplayName = source.name.ifBlank { plan.name },
                createdAtMillis = createdAt,
                entries = state.entries.sortedBy(BackupManifestEntry::relativePath),
            )
            val validation = BackupManifestPolicy.validate(manifest)
            check(validation.allowed) { validation.reason ?: "Backup manifest validation failed." }
            val manifestBytes = encodeManifest(manifest).toByteArray(Charsets.UTF_8)
            val manifestHash = sha256(manifestBytes)
            val manifestFile = createNamed(staging, FILE, BackupManifestPolicy.MANIFEST_FILE)
            resolver.openOutputStream(manifestFile.uri, "w")?.use { output ->
                output.write(manifestBytes)
                output.flush()
            } ?: error("Unable to write backup manifest.")

            val finalName = uniqueSnapshotName(
                destination = destination,
                sourceName = source.name.ifBlank { plan.name },
                createdAtMillis = createdAt,
            )
            val finished = runCatching { staging.rename(resolver, finalName) }.getOrElse {
                error("Backup data is complete, but the provider could not finalize its folder name.")
            }
            val snapshot = BackupSnapshotRecord(
                id = snapshotId,
                planId = plan.id,
                snapshotTreeUri = finished.uri.toString(),
                displayName = finished.name,
                sourceDisplayName = source.name.ifBlank { plan.name },
                createdAtMillis = createdAt,
                fileCount = state.fileCount,
                directoryCount = state.directoryCount,
                totalBytes = state.totalBytes,
                manifestSha256 = manifestHash,
            )
            store.putSnapshot(snapshot)
            pruneSnapshots(plan)
            if (trigger == BackupTrigger.MEDIA_THRESHOLD) {
                val media = store.mediaState(plan.id)
                store.putMediaState(plan.id, media.copy(pendingNewMedia = 0))
            }
            finish(
                run = run,
                status = BackupRunStatus.SUCCEEDED,
                message = "Backed up ${state.fileCount} files." + if (state.closedFolders.isEmpty()) {
                    ""
                } else {
                    " Android does not let apps read ${state.closedFolders.joinToString(" and ")}, so what is in there is not included."
                },
                snapshotId = snapshot.id,
            )
        } catch (cancelled: CancellationException) {
            val removed = staging.delete(resolver)
            val status = if (removed) BackupRunStatus.CANCELLED else BackupRunStatus.NEEDS_ATTENTION
            val message = if (removed) "Backup cancelled." else "Backup cancelled; incomplete staging data could not be removed."
            finish(run, status, message)
            throw cancelled
        } catch (failure: Throwable) {
            val removed = staging.delete(resolver)
            finish(
                run = run,
                status = if (removed) BackupRunStatus.FAILED else BackupRunStatus.NEEDS_ATTENTION,
                message = if (removed) {
                    failure.message ?: "Backup failed."
                } else {
                    "${failure.message ?: "Backup failed."} Incomplete staging data could not be removed."
                },
            )
        }
    }

    suspend fun restoreSnapshot(
        snapshotId: String,
        destinationTreeUri: Uri,
        onProgress: (BackupProgress) -> Unit = {},
    ): BackupRestoreResult = withContext(Dispatchers.IO) {
        val snapshot = store.snapshots().firstOrNull { it.id == snapshotId }
            ?: return@withContext BackupRestoreResult(BackupRestoreStatus.INVALID_BACKUP, message = "Backup record not found.")
        val snapshotRoot = loadTree(Uri.parse(snapshot.snapshotTreeUri))
            ?: return@withContext BackupRestoreResult(BackupRestoreStatus.SOURCE_UNAVAILABLE, message = "Backup folder is unavailable.")
        val destination = loadTree(destinationTreeUri)
            ?: return@withContext BackupRestoreResult(BackupRestoreStatus.DESTINATION_UNAVAILABLE, message = "Restore destination is unavailable.")
        if (!snapshotRoot.isDirectory) {
            return@withContext BackupRestoreResult(BackupRestoreStatus.SOURCE_UNAVAILABLE, message = "Backup folder is not readable.")
        }
        if (!destination.isDirectory || !destination.canWrite) {
            return@withContext BackupRestoreResult(BackupRestoreStatus.DESTINATION_UNAVAILABLE, message = "Restore destination is not writable.")
        }

        val manifestFile = snapshotRoot.findChild(resolver, BackupManifestPolicy.MANIFEST_FILE)
            ?: return@withContext BackupRestoreResult(BackupRestoreStatus.INVALID_BACKUP, message = "Backup manifest is missing.")
        val manifestBytes = resolver.openInputStream(manifestFile.uri)?.use { it.readBytes() }
            ?: return@withContext BackupRestoreResult(BackupRestoreStatus.INVALID_BACKUP, message = "Backup manifest is unreadable.")
        if (sha256(manifestBytes) != snapshot.manifestSha256) {
            return@withContext BackupRestoreResult(BackupRestoreStatus.INVALID_BACKUP, message = "Backup manifest verification failed.")
        }
        val manifest = decodeManifest(manifestBytes.toString(Charsets.UTF_8))
            ?: return@withContext BackupRestoreResult(BackupRestoreStatus.INVALID_BACKUP, message = "Backup manifest is malformed.")
        if (manifest.backupId != snapshot.id || manifest.planId != snapshot.planId) {
            return@withContext BackupRestoreResult(BackupRestoreStatus.INVALID_BACKUP, message = "Backup manifest does not match this snapshot.")
        }
        val validation = BackupManifestPolicy.validate(manifest)
        if (!validation.allowed) {
            return@withContext BackupRestoreResult(
                BackupRestoreStatus.INVALID_BACKUP,
                message = validation.reason ?: "Backup manifest validation failed.",
            )
        }

        val restoreName = uniqueDirectoryName(destination, "Restored ${generatedSegment(snapshot.sourceDisplayName)}")
        val restoreRoot = runCatching { destination.createChild(resolver, DIRECTORY, restoreName) }.getOrNull()
            ?: return@withContext BackupRestoreResult(BackupRestoreStatus.DESTINATION_UNAVAILABLE, message = "Unable to create restore folder.")
        var restoredFiles = 0
        var restoredBytes = 0L
        try {
            // Parents before children, so every folder exists before anything is put in it.
            val entries = manifest.entries.sortedWith(
                compareBy<BackupManifestEntry> { it.relativePath.count { char -> char == '/' } }
                    .thenByDescending(BackupManifestEntry::directory),
            )
            val sourceFolders = FolderCache(snapshotRoot)
            val restoredFolders = mutableMapOf("" to restoreRoot)
            entries.forEach { entry ->
                coroutineContext.ensureActive()
                val parentPath = entry.relativePath.substringBeforeLast('/', "")
                val parent = restoredFolders[parentPath] ?: error("Backup folder $parentPath is missing.")
                val name = entry.relativePath.substringAfterLast('/')
                if (entry.directory) {
                    restoredFolders[entry.relativePath] = createNamed(parent, DIRECTORY, name)
                } else {
                    val sourceFile = sourceFolders.find(entry.relativePath)
                        ?: error("Backup file ${entry.relativePath} is missing.")
                    val target = createNamed(parent, FILE, name)
                    val actual = copyAndHash(sourceFile.uri, target.uri) { bytes ->
                        onProgress(BackupProgress(name, restoredFiles, restoredBytes + bytes))
                    }
                    if (actual.bytes != entry.sizeBytes || actual.sha256 != entry.sha256) {
                        error("Backup file verification failed for ${entry.relativePath}.")
                    }
                    DeviceStorage.keepDate(resolver, target, entry.lastModifiedMillis)
                    restoredFiles += 1
                    restoredBytes += actual.bytes
                }
            }
            BackupRestoreResult(
                status = BackupRestoreStatus.RESTORED,
                restoredRootUri = restoreRoot.uri.toString(),
                restoredFiles = restoredFiles,
                restoredBytes = restoredBytes,
            )
        } catch (cancelled: CancellationException) {
            val removed = restoreRoot.delete(resolver)
            if (!removed) {
                return@withContext BackupRestoreResult(
                    status = BackupRestoreStatus.FAILED_ROLLBACK_INCOMPLETE,
                    restoredRootUri = restoreRoot.uri.toString(),
                    restoredFiles = restoredFiles,
                    restoredBytes = restoredBytes,
                    message = "Restore cancelled; partial files could not be removed.",
                )
            }
            throw cancelled
        } catch (failure: Throwable) {
            val removed = restoreRoot.delete(resolver)
            BackupRestoreResult(
                status = if (removed) BackupRestoreStatus.FAILED_ROLLED_BACK else BackupRestoreStatus.FAILED_ROLLBACK_INCOMPLETE,
                restoredRootUri = if (removed) null else restoreRoot.uri.toString(),
                restoredFiles = restoredFiles,
                restoredBytes = restoredBytes,
                message = failure.message,
            )
        }
    }

    fun snapshots(planId: String? = null): List<BackupSnapshotRecord> = store.snapshots(planId)
    fun runs(planId: String? = null): List<BackupRunRecord> = store.runs(planId)

    fun deleteSnapshot(snapshotId: String): Boolean {
        val snapshot = store.snapshots().firstOrNull { it.id == snapshotId } ?: return false
        if (!removeSnapshotFolder(snapshot)) return false
        store.removeSnapshot(snapshotId)
        return true
    }

    private suspend fun copyIntoSnapshot(
        source: DocNode,
        destination: DocNode,
        relativePath: String,
        state: CopyState,
        onProgress: (BackupProgress) -> Unit,
        depth: Int,
        forbiddenDestinationUri: Uri,
    ) {
        coroutineContext.ensureActive()
        require(depth <= BackupManifestPolicy.MAX_DEPTH) { "Source folder nesting exceeds the backup safety limit." }
        require(state.entries.size < BackupManifestPolicy.MAX_ENTRIES) { "Source folder contains too many entries for one backup." }
        check(!sameDocument(source.uri, forbiddenDestinationUri)) {
            "The backup destination appeared inside the source while the backup was running."
        }
        val key = BackupManifestPolicy.normalizedKey(relativePath)
        check(state.normalizedPaths.add(key)) { "Source contains duplicate or case-colliding paths." }
        if (source.isDirectory) {
            val sourceName = validatedSourceName(source)
            val target = createNamed(destination, DIRECTORY, sourceName)
            state.directoryCount += 1
            state.entries += BackupManifestEntry(
                relativePath = relativePath,
                directory = true,
                mimeType = null,
                sizeBytes = 0L,
                sha256 = null,
                lastModifiedMillis = source.lastModified?.takeIf { it > 0L },
            )
            val children = sourceChildren(source) { state.closedFolders += relativePath }
            children.sortedBy { it.name.lowercase(Locale.ROOT) }.forEach { child ->
                val childName = validatedSourceName(child)
                copyIntoSnapshot(
                    source = child,
                    destination = target,
                    relativePath = "$relativePath/$childName",
                    state = state,
                    onProgress = onProgress,
                    depth = depth + 1,
                    forbiddenDestinationUri = forbiddenDestinationUri,
                )
            }
            return
        }
        val sourceName = validatedSourceName(source)
        val target = createNamed(destination, FILE, sourceName)
        try {
            val result = copyAndHash(source.uri, target.uri) { bytes ->
                onProgress(BackupProgress(sourceName, state.fileCount, state.totalBytes + bytes))
            }
            val targetLength = target.refresh(resolver)?.size
            if (targetLength != null && targetLength != result.bytes) {
                error("Provider reported an incomplete copy for $relativePath.")
            }
            DeviceStorage.keepDate(resolver, target, source.lastModified)
            state.fileCount += 1
            state.totalBytes += result.bytes
            state.entries += BackupManifestEntry(
                relativePath = relativePath,
                directory = false,
                mimeType = source.mimeType,
                sizeBytes = result.bytes,
                sha256 = result.sha256,
                lastModifiedMillis = source.lastModified?.takeIf { it > 0L },
            )
        } catch (failure: Throwable) {
            target.delete(resolver)
            throw failure
        }
    }

    private suspend fun copyAndHash(
        sourceUri: Uri,
        destinationUri: Uri,
        onBytes: (Long) -> Unit,
    ): CopyResult {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = resolver.openInputStream(sourceUri) ?: error("Unable to read backup data.")
        val output = resolver.openOutputStream(destinationUri, "w") ?: error("Unable to write backup data.")
        var total = 0L
        DigestInputStream(input, digest).use { source ->
            output.use { target ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    target.write(buffer, 0, count)
                    total += count
                    onBytes(total)
                }
                target.flush()
            }
        }
        return CopyResult(total, digest.digest().toHex())
    }

    private fun pruneSnapshots(plan: BackupPlan) {
        val excess = store.snapshots(plan.id).drop(plan.retentionCount)
        excess.forEach { snapshot ->
            if (removeSnapshotFolder(snapshot)) store.removeSnapshot(snapshot.id)
        }
    }

    private fun finish(
        run: BackupRunRecord,
        status: BackupRunStatus,
        message: String,
        snapshotId: String? = null,
    ): BackupRunRecord = run.copy(
        status = status,
        completedAtMillis = System.currentTimeMillis(),
        message = message,
        snapshotId = snapshotId,
    ).also(store::putRun)

    private fun uniqueSnapshotName(destination: DocNode, sourceName: String, createdAtMillis: Long): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(Date(createdAtMillis))
        return uniqueDirectoryName(destination, "Fylz Backup - ${generatedSegment(sourceName)} - $stamp")
    }

    private fun uniqueDirectoryName(destination: DocNode, base: String): String {
        val taken = destination.children(resolver).mapTo(mutableSetOf()) { it.name.lowercase(Locale.ROOT) }
        if (base.lowercase(Locale.ROOT) !in taken) return base
        return (2..9_999).asSequence()
            .map { "$base ($it)" }
            .firstOrNull { it.lowercase(Locale.ROOT) !in taken }
            ?: error("Unable to find an available folder name.")
    }

    /**
     * Opens a folder from either form it is stored in: the tree uri the folder picker returned, or
     * a document inside such a tree (every snapshot folder is one). Null when it is gone or its
     * grant was revoked.
     */
    private fun loadTree(uri: Uri): DocNode? = runCatching {
        val documentId = if (uri.pathSegments.contains("document")) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
        DocNode.load(resolver, DocumentsContract.buildDocumentUriUsingTree(uri, documentId))
    }.getOrNull()

    /**
     * Creates a child under exactly [name]. The manifest records names, so a provider that adjusts
     * one (an added extension, a "(1)" for a clash) would leave a file the restore cannot find.
     */
    private fun createNamed(parent: DocNode, mimeType: String, name: String): DocNode {
        val created = parent.createChild(resolver, mimeType, name)
        if (created.name == name) return created
        val renamed = runCatching { created.rename(resolver, name) }.getOrNull()
        if (renamed?.name == name) return renamed
        (renamed ?: created).delete(resolver)
        error("The destination could not store \"$name\" under its own name.")
    }

    private fun removeSnapshotFolder(snapshot: BackupSnapshotRecord): Boolean =
        loadTree(Uri.parse(snapshot.snapshotTreeUri))?.delete(resolver) == true

    /** Finds files by relative path, listing each folder once however many files it holds. */
    private inner class FolderCache(private val root: DocNode) {
        private val listings = mutableMapOf<String, Map<String, DocNode>>()

        fun find(path: String): DocNode? {
            val parentPath = path.substringBeforeLast('/', "")
            val listing = listings[parentPath] ?: run {
                val parent = if (parentPath.isEmpty()) root else find(parentPath)
                if (parent?.isDirectory != true) return null
                parent.children(resolver).associateBy(DocNode::name).also { listings[parentPath] = it }
            }
            return listing[path.substringAfterLast('/')]
        }
    }

    private fun validatedSourceName(source: DocNode): String {
        val name = source.name
        val validation = BackupManifestPolicy.validateSourceSegment(name)
        check(validation.allowed) { validation.reason ?: "Invalid source entry name." }
        check(name != BackupManifestPolicy.MANIFEST_FILE) {
            "The source contains the reserved backup manifest filename."
        }
        return name
    }

    private fun generatedSegment(value: String): String = value
        .replace('/', '_')
        .replace('\\', '_')
        .filterNot { it.code in 0..31 || it.code == 127 }
        .trim()
        .take(120)
        .ifBlank { "Backup" }

    private fun containsDocument(root: DocNode, targetUri: Uri): Boolean {
        val queue = ArrayDeque<Pair<DocNode, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty()) {
            val (current, depth) = queue.removeFirst()
            if (sameDocument(current.uri, targetUri)) return true
            require(depth <= BackupManifestPolicy.MAX_DEPTH) {
                "Source folder nesting exceeds the backup safety limit."
            }
            if (!current.isDirectory) continue
            sourceChildren(current).forEach { child ->
                visited += 1
                require(visited <= BackupManifestPolicy.MAX_ENTRIES) {
                    "Source folder contains too many entries for one backup."
                }
                queue.add(child to depth + 1)
            }
        }
        return false
    }

    /**
     * A source folder's contents. One that cannot be read in full stops the backup, except the two
     * folders that Android closes to every app: those are left out and named in the result.
     */
    private fun sourceChildren(folder: DocNode, onClosed: () -> Unit = {}): List<DocNode> = try {
        folder.children(resolver)
    } catch (failure: FolderListingException) {
        val path = DeviceStorage.placeOf(folder.uri)?.path
        if (CLOSED_BY_ANDROID.none { it.equals(path, ignoreCase = true) }) throw failure
        onClosed()
        emptyList()
    }

    private fun sameDocument(first: Uri, second: Uri): Boolean {
        if (first == second) return true
        return documentIdentity(first)?.let { it == documentIdentity(second) } == true
    }

    private fun documentIdentity(uri: Uri): String? = runCatching {
        val authority = uri.authority ?: return@runCatching null
        // A folder inside a picked tree carries both ids; its own is the document one.
        val documentId = if (uri.pathSegments.contains("document")) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
        "$authority:$documentId"
    }.getOrNull()

    private fun encodeManifest(value: BackupManifest): String = JSONObject().apply {
        put("schemaVersion", value.schemaVersion)
        put("backupId", value.backupId)
        put("planId", value.planId)
        put("sourceTreeUri", value.sourceTreeUri)
        put("sourceDisplayName", value.sourceDisplayName)
        put("createdAtMillis", value.createdAtMillis)
        put("entries", JSONArray().apply {
            value.entries.forEach { entry ->
                put(JSONObject().apply {
                    put("relativePath", entry.relativePath)
                    put("directory", entry.directory)
                    put("mimeType", entry.mimeType ?: JSONObject.NULL)
                    put("sizeBytes", entry.sizeBytes)
                    put("sha256", entry.sha256 ?: JSONObject.NULL)
                    put("lastModifiedMillis", entry.lastModifiedMillis ?: JSONObject.NULL)
                })
            }
        })
    }.toString()

    private fun decodeManifest(value: String): BackupManifest? = runCatching {
        val root = JSONObject(value)
        val entries = root.getJSONArray("entries")
        BackupManifest(
            schemaVersion = root.getInt("schemaVersion"),
            backupId = root.getString("backupId"),
            planId = root.getString("planId"),
            sourceTreeUri = root.getString("sourceTreeUri"),
            sourceDisplayName = root.getString("sourceDisplayName"),
            createdAtMillis = root.getLong("createdAtMillis"),
            entries = List(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                BackupManifestEntry(
                    relativePath = entry.getString("relativePath"),
                    directory = entry.getBoolean("directory"),
                    mimeType = entry.optStringOrNull("mimeType"),
                    sizeBytes = entry.getLong("sizeBytes"),
                    sha256 = entry.optStringOrNull("sha256"),
                    lastModifiedMillis = entry.optLongOrNull("lastModifiedMillis"),
                )
            },
        )
    }.getOrNull()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else getString(key)

    private fun JSONObject.optLongOrNull(key: String): Long? =
        if (!has(key) || isNull(key)) null else getLong(key)

    private data class CopyResult(val bytes: Long, val sha256: String)

    private data class CopyState(
        val entries: MutableList<BackupManifestEntry> = mutableListOf(),
        val normalizedPaths: MutableSet<String> = mutableSetOf(),
        val closedFolders: MutableList<String> = mutableListOf(),
        var fileCount: Int = 0,
        var directoryCount: Int = 0,
        var totalBytes: Long = 0L,
    )

    private companion object {
        const val DIRECTORY = DocumentsContract.Document.MIME_TYPE_DIR

        val CLOSED_BY_ANDROID = listOf("Android/data", "Android/obb")

        /** Neutral on purpose: some providers add an extension to match a specific type. */
        const val FILE = "application/octet-stream"
    }
}
