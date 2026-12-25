package io.github.mbaliga.fylz.operations

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Implements non-destructive deletion for Storage Access Framework providers.
 *
 * Fylz never falls back to permanent deletion. An item on the same storage as its recycle root is
 * moved there by a rename, which needs no space. Any other is copied, verified in full and durably
 * recorded before the original is removed.
 */
class RecycleBinService(
    private val context: Context,
    private val store: RecycleBinStore = RecycleBinStore(context),
    private val journal: OperationJournal = OperationJournal(context),
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val copier get() = DocumentCopier(resolver)
    private val mover get() = DocumentMover(resolver)

    private data class RestorePlan(
        val requestedName: String,
        val stagingName: String,
        val existing: DocNode? = null,
    )

    /**
     * Finds `.fylz-trash` directly under the tree rooted at [rootTreeUri] by listing its children
     * (A1) -- never `DocumentFile.findFile`, which is a per-call linear provider query with its
     * own failure modes on some providers -- creating it if absent.
     */
    suspend fun recycleRootFor(rootTreeUri: Uri): DocNode = withContext(Dispatchers.IO) {
        val rootDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
            rootTreeUri,
            DocumentsContract.getTreeDocumentId(rootTreeUri),
        )
        val root = DocNode.load(resolver, rootDocumentUri) ?: error("Unable to open the selected root.")
        findRecycleRoot(root) ?: root.createChild(resolver, DocumentsContract.Document.MIME_TYPE_DIR, RECYCLE_DIRECTORY)
    }

    /** Finds `.fylz-trash` directly under [root]; never creates it. */
    private fun findRecycleRoot(root: DocNode): DocNode? =
        root.children(resolver).firstOrNull { it.isDirectory && it.name == RECYCLE_DIRECTORY }

    suspend fun recycle(
        sourceUri: Uri,
        originalParentUri: Uri?,
        recycleRootUri: Uri,
    ): RecycleRecord = withContext(Dispatchers.IO) {
        val source = DocNode.load(resolver, sourceUri) ?: error("Unable to open the selected item.")
        val recycleRoot = DocNode.load(resolver, recycleRootUri)
            ?: error("Unable to open the recycle location.")
        require(recycleRoot.isDirectory && recycleRoot.canWrite) {
            "The selected provider cannot write to its Fylz recycle location."
        }
        require(!source.isDirectory || !DeviceStorage.isSameOrInside(resolver, recycleRoot.uri, source.uri)) {
            "${source.name} holds the recycle bin, so it cannot be moved into it."
        }
        recycleNode(source, sourceUri, originalParentUri, recycleRoot, journaled = true)
    }

    /**
     * The core recycle transaction, shared by the public [recycle] (a user-initiated delete) and
     * [replaceWithRecycleFallback] (an item a Replace conflict is about to overwrite). Only the
     * user-initiated path is journaled as its own [FileOperation]: a replace-fallback recycle is a
     * sub-step of whatever copy, move or restore operation is already journaling itself.
     */
    private suspend fun recycleNode(
        source: DocNode,
        sourceUri: Uri,
        originalParentUri: Uri?,
        recycleRoot: DocNode,
        journaled: Boolean,
        displayName: String = source.name,
    ): RecycleRecord {
        val sourceSize = source.size
        var operation = FileOperation(
            type = FileOperationType.RECYCLE,
            items = listOf(
                OperationItem(
                    source = sourceUri,
                    destination = recycleRoot.uri,
                    displayName = displayName,
                    expectedBytes = sourceSize,
                    state = OperationState.PREFLIGHT,
                ),
            ),
            state = OperationState.PREFLIGHT,
        )
        if (journaled) journal.put(operation)

        try {
            if (journaled) {
                operation = operation.copy(
                    state = OperationState.RUNNING,
                    items = operation.items.map { it.copy(state = OperationState.RUNNING) },
                    updatedAtMillis = System.currentTimeMillis(),
                )
                journal.put(operation)
            }

            val itemId = UUID.randomUUID().toString()
            val container = recycleRoot.createChild(resolver, DocumentsContract.Document.MIME_TYPE_DIR, itemId)
            var recordStored = false
            // Once the original may be gone, wholly or in part, the copy in the bin is the only one
            // guaranteed complete. From then on nothing below may delete it.
            var keepCopy = false

            fun recordAt(recycledUri: Uri) = RecycleRecord(
                itemId = itemId,
                originalUri = sourceUri,
                recycledUri = recycledUri,
                originalParentUri = originalParentUri,
                originalDisplayName = displayName,
                providerAuthority = sourceUri.authority,
                sizeBytes = sourceSize,
                recycledAtMillis = System.currentTimeMillis(),
                containerUri = container.uri,
            )

            try {
                var record: RecycleRecord? = null
                if (mover.canMove(source, container)) {
                    // Recorded before the move, under the place it is about to have: if the app stops
                    // right after the rename, the bin still knows the item.
                    val expected = DocumentsContract.buildDocumentUriUsingTree(
                        container.uri,
                        "${container.documentId}/$displayName",
                    )
                    val planned = recordAt(expected)
                    store.put(planned)
                    recordStored = true
                    val moved = try {
                        mover.move(source, container, displayName)
                    } catch (failure: Throwable) {
                        // Unless the original is seen to be in place, the bin may hold the only one.
                        keepCopy = runCatching { source.refresh(resolver) }.getOrNull() == null
                        throw failure
                    }
                    if (moved != null) {
                        keepCopy = true
                        record = if (moved.uri == expected) planned else recordAt(moved.uri).also(store::put)
                    }
                }
                if (record == null) {
                    val copy = copier.copy(source, container, displayName)
                    copier.requireSourceUnchanged(copy)
                    record = recordAt(copy.node.uri)
                    store.put(record)
                    recordStored = true
                    if (!source.delete(resolver)) {
                        // A file that is still there is untouched, so its copy can go. A folder may have
                        // lost some of its contents before the refusal.
                        keepCopy = source.isDirectory ||
                            runCatching { source.refresh(resolver) }.getOrNull() == null
                        error("The item was copied to the recycle bin, but the provider refused to remove the original.")
                    }
                    keepCopy = true
                }

                if (journaled) {
                    operation = operation.copy(
                        state = OperationState.SUCCEEDED,
                        items = operation.items.map {
                            it.copy(
                                destination = record.recycledUri,
                                completedBytes = sourceSize ?: it.completedBytes,
                                state = OperationState.SUCCEEDED,
                            )
                        },
                        updatedAtMillis = System.currentTimeMillis(),
                    )
                    journal.put(operation)
                }
                return record
            } catch (failure: Throwable) {
                if (!keepCopy) {
                    if (recordStored) store.remove(itemId)
                    container.delete(resolver)
                }
                throw failure
            }
        } catch (cancelled: CancellationException) {
            if (journaled) {
                journal.put(
                    operation.copy(
                        state = OperationState.CANCELLED,
                        items = operation.items.map { it.copy(state = OperationState.CANCELLED) },
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
            throw cancelled
        } catch (failure: Throwable) {
            if (journaled) {
                journal.put(
                    operation.copy(
                        state = OperationState.FAILED,
                        items = operation.items.map {
                            if (it.state == OperationState.SUCCEEDED) it
                            else it.copy(state = OperationState.FAILED, errorCode = failure.errorCode())
                        },
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
            throw failure
        }
    }

    /** A folder the user picked: the picker returns a tree, which has to be opened as a document. */
    private fun loadRestoreFolder(treeUri: Uri): DocNode {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val folder = DocNode.load(resolver, documentUri) ?: error("Unable to open the restore destination.")
        require(folder.isDirectory && folder.canWrite) { "The restore destination is not writable." }
        return folder
    }

    /**
     * Puts an item back where it was recycled from. When that folder no longer exists this throws
     * [OriginalFolderGoneException] and the item stays in the bin; call again with
     * [fallbackDestinationTreeUri], a folder the user picked.
     */
    suspend fun restore(
        itemId: String,
        fallbackDestinationTreeUri: Uri? = null,
        conflictPolicy: ConflictPolicy = ConflictPolicy.ASK,
    ): Uri = withContext(Dispatchers.IO) {
        val record = store.find(itemId) ?: error("Recycle record not found.")
        val original = record.originalParentUri
            ?.let { uri -> runCatching { DocNode.load(resolver, uri) }.getOrNull() }
            ?.takeIf { it.isDirectory && it.canWrite }
        val destination = original
            ?: fallbackDestinationTreeUri?.let { loadRestoreFolder(it) }
            ?: throw OriginalFolderGoneException()
        val destinationUri = destination.uri
        var operation = FileOperation(
            type = FileOperationType.RESTORE,
            conflictPolicy = conflictPolicy,
            items = listOf(
                OperationItem(
                    source = record.recycledUri,
                    destination = destinationUri,
                    displayName = record.originalDisplayName,
                    expectedBytes = record.sizeBytes,
                    state = OperationState.PREFLIGHT,
                ),
            ),
            state = OperationState.PREFLIGHT,
        )
        journal.put(operation)

        try {
            val recycled = DocNode.load(resolver, record.recycledUri)
                ?: error("The recycled item no longer exists.")

            val plan = resolveRestorePlan(destination, record.originalDisplayName, conflictPolicy)
            if (plan == null) {
                journal.put(
                    operation.copy(
                        state = OperationState.SUCCEEDED,
                        items = operation.items.map { it.copy(state = OperationState.SUCCEEDED) },
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
                return@withContext record.recycledUri
            }

            operation = operation.copy(
                state = OperationState.RUNNING,
                items = operation.items.map { it.copy(state = OperationState.RUNNING) },
                updatedAtMillis = System.currentTimeMillis(),
            )
            journal.put(operation)

            val moved = moveOut(recycled, destination, plan)
            if (moved != null) {
                forgetRestored(record)
                journal.put(
                    operation.copy(
                        state = OperationState.SUCCEEDED,
                        items = operation.items.map {
                            it.copy(
                                destination = moved.uri,
                                completedBytes = record.sizeBytes ?: it.completedBytes,
                                state = OperationState.SUCCEEDED,
                            )
                        },
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
                return@withContext moved.uri
            }

            val copy = copier.copy(recycled, destination, plan.stagingName, plan.requestedName)
            val staged = copy.node
            var destinationFinalized = false
            try {
                copier.requireSourceUnchanged(copy)
                // On a failed finalize (rename/replace), the recycle record must stay exactly as
                // it was: the recycled copy is still there, still restorable, and this throws
                // rather than reporting success.
                val restored = finalizeRestore(destination, plan, staged, destinationUri)
                destinationFinalized = true
                check(recycled.delete(resolver)) {
                    "The item was restored, but the provider refused to remove the recycle copy."
                }
                forgetRestored(record)

                journal.put(
                    operation.copy(
                        state = OperationState.SUCCEEDED,
                        items = operation.items.map {
                            it.copy(
                                destination = restored.uri,
                                completedBytes = record.sizeBytes ?: it.completedBytes,
                                state = OperationState.SUCCEEDED,
                            )
                        },
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
                restored.uri
            } catch (failure: Throwable) {
                if (!destinationFinalized) staged.refresh(resolver)?.delete(resolver)
                throw failure
            }
        } catch (cancelled: CancellationException) {
            journal.put(
                operation.copy(
                    state = OperationState.CANCELLED,
                    items = operation.items.map { it.copy(state = OperationState.CANCELLED) },
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
            throw cancelled
        } catch (failure: Throwable) {
            journal.put(
                operation.copy(
                    state = OperationState.FAILED,
                    items = operation.items.map {
                        if (it.state == OperationState.SUCCEEDED) it
                        else it.copy(state = OperationState.FAILED, errorCode = failure.errorCode())
                    },
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
            throw failure
        }
    }

    /** Takes an item back out of the bin by a rename. Null means that it has to be copied instead. */
    private suspend fun moveOut(recycled: DocNode, destination: DocNode, plan: RestorePlan): DocNode? {
        val existing = plan.existing ?: return mover.move(recycled, destination, plan.requestedName)
        if (!mover.canMove(recycled, destination)) return null
        return replaceWithRecycleFallback(destination, existing, destination.uri) {
            mover.move(recycled, destination, plan.requestedName)
                ?: error("The provider refused to move ${recycled.name}.")
        }
    }

    /**
     * Drops a restored item's record and its `<uuid>` container, which `DocumentFile.fromSingleUri`'s
     * null `parentFile` used to leak (defect 1). The container goes only when it is seen to be empty.
     */
    private fun forgetRestored(record: RecycleRecord) {
        runCatching {
            record.containerUri
                ?.let { DocNode.load(resolver, it) }
                ?.takeIf { it.children(resolver).isEmpty() }
                ?.delete(resolver)
        }
        store.remove(record.itemId)
    }

    suspend fun permanentlyDelete(
        itemId: String,
        confirmed: Boolean,
    ) = withContext(Dispatchers.IO) {
        require(
            RecycleBinPolicy.allowPermanentDelete(
                invokedFromRecycleBin = true,
                explicitAdvancedAction = false,
                confirmed = confirmed,
            ),
        ) { "Permanent deletion requires explicit confirmation from the recycle bin." }

        val record = store.find(itemId) ?: error("Recycle record not found.")
        var operation = FileOperation(
            type = FileOperationType.PERMANENT_DELETE,
            items = listOf(
                OperationItem(
                    source = record.recycledUri,
                    displayName = record.originalDisplayName,
                    expectedBytes = record.sizeBytes,
                    state = OperationState.RUNNING,
                ),
            ),
            state = OperationState.RUNNING,
        )
        journal.put(operation)

        try {
            val recycled = DocNode.load(resolver, record.recycledUri)
            check(recycled == null || recycled.delete(resolver)) {
                "The provider refused permanent deletion."
            }
            record.containerUri?.let { DocNode.load(resolver, it)?.delete(resolver) }
            store.remove(itemId)
            operation = operation.copy(
                state = OperationState.SUCCEEDED,
                items = operation.items.map { it.copy(state = OperationState.SUCCEEDED) },
                updatedAtMillis = System.currentTimeMillis(),
            )
            journal.put(operation)
        } catch (failure: Throwable) {
            journal.put(
                operation.copy(
                    state = OperationState.FAILED,
                    items = operation.items.map {
                        it.copy(state = OperationState.FAILED, errorCode = failure.errorCode())
                    },
                    updatedAtMillis = System.currentTimeMillis(),
                ),
            )
            throw failure
        }
    }

    fun records(): List<RecycleRecord> = store.list()

    /** Live view of the recycle manifest (P0.8); see [RecycleBinStore.records]. */
    val records: StateFlow<List<RecycleRecord>> get() = store.records

    /**
     * Permanently deletes every current recycle record (contract §2.5-2.8's "Empty Recycle
     * Bin"), behind the exact same confirmation gate as a single permanent delete. Continues past
     * a single item's failure so one bad record can't block emptying the rest; the returned count
     * is how many actually succeeded.
     */
    suspend fun emptyBin(confirmed: Boolean): Int = withContext(Dispatchers.IO) {
        require(
            RecycleBinPolicy.allowPermanentDelete(
                invokedFromRecycleBin = true,
                explicitAdvancedAction = false,
                confirmed = confirmed,
            ),
        ) { "Permanent deletion requires explicit confirmation from the recycle bin." }

        var succeeded = 0
        store.list().forEach { record ->
            runCatching { permanentlyDelete(record.itemId, confirmed = true) }
                .onSuccess { succeeded++ }
        }
        succeeded
    }

    /**
     * `fylz-trash` or `fylz-trash (n)` folders directly under [rootTreeUri] (P0.3, defect 3):
     * bins created before this provider stopped stripping the leading dot from `.fylz-trash`, so
     * they landed on disk visible and un-findable by name. A name match alone never qualifies --
     * a user's own, unrelated folder that happens to share the name must never be touched -- so a
     * candidate only counts when an existing [RecycleRecord] still points inside it.
     */
    suspend fun legacyRecycleFolders(rootTreeUri: Uri): List<DocNode> = withContext(Dispatchers.IO) {
        val rootDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
            rootTreeUri,
            DocumentsContract.getTreeDocumentId(rootTreeUri),
        )
        val root = DocNode.load(resolver, rootDocumentUri) ?: return@withContext emptyList()
        val candidates = root.children(resolver).filter { it.isDirectory && LEGACY_BIN_NAME.matches(it.name) }
        if (candidates.isEmpty()) return@withContext emptyList()
        val records = store.list()
        candidates.filter { candidate ->
            records.any { record -> isInside(candidate.uri, record.recycledUri) }
        }
    }

    /** Names of [legacyRecycleFolders], for callers that only need to exclude them from a
     * listing or a search, not open them. */
    suspend fun legacyRecycleFolderNames(rootTreeUri: Uri): Set<String> =
        legacyRecycleFolders(rootTreeUri).mapTo(mutableSetOf(), DocNode::name)

    /**
     * Moves every recorded item out of [legacy] and into the real `.fylz-trash`, one at a time:
     * copy, verify, rewrite that item's record to point at the new location, then delete the old
     * copy -- only once that's confirmed does the next item start. [legacy] itself is removed
     * only if it ends up empty; any content in it that isn't backed by a [RecycleRecord] is left
     * alone rather than guessed at. Nothing here runs automatically (contract §2): this is called
     * only from an explicit "Tidy legacy recycle folders" action.
     */
    suspend fun tidyLegacyRecycleFolder(rootTreeUri: Uri, legacy: DocNode): Unit = withContext(Dispatchers.IO) {
        val recycleRoot = recycleRootFor(rootTreeUri)
        val records = store.list().filter { record -> isInside(legacy.uri, record.recycledUri) }
        for (record in records) {
            coroutineContext.ensureActive()
            val recycled = DocNode.load(resolver, record.recycledUri) ?: continue
            val newContainer = recycleRoot.createChild(resolver, DocumentsContract.Document.MIME_TYPE_DIR, record.itemId)
            var recordMoved = false
            try {
                val copy = copier.copy(recycled, newContainer, record.originalDisplayName)
                copier.requireSourceUnchanged(copy)
                store.put(record.copy(recycledUri = copy.node.uri, containerUri = newContainer.uri))
                // The record points at the new copy now, so a failure from here on must not remove it.
                recordMoved = true
                check(recycled.delete(resolver)) {
                    "Moved ${record.originalDisplayName} into .fylz-trash, but the provider refused to remove " +
                        "the old copy."
                }
                record.containerUri?.let { oldContainer -> DocNode.load(resolver, oldContainer)?.delete(resolver) }
            } catch (failure: Throwable) {
                if (!recordMoved) newContainer.delete(resolver)
                throw failure
            }
        }
        legacy.refresh(resolver)?.let { fresh -> if (fresh.children(resolver).isEmpty()) fresh.delete(resolver) }
    }

    /**
     * The Replace conflict policy, shared by [restore]'s [finalizeRestore] and
     * [FileOperationService]'s equivalent: the existing item is renamed aside, never deleted,
     * until the replacement has actually landed under the requested name. Today's code deleted
     * the existing item first, which left a window where a failed rename destroyed data with
     * nothing left to recover.
     *
     * 1. Rename the existing item aside to `.fylz-replaced-<uuid>-<name>`.
     * 2. Run [place], which puts the replacement under the requested name and returns it.
     * 3. Recycle the aside item into `destinationRoot`'s `.fylz-trash` if it has one (so the
     *    replaced version is still restorable), otherwise delete it -- the user explicitly chose
     *    Replace, so no recycle bin at that root is not itself a reason to refuse. An item that
     *    should have been recycled but could not be is kept next to its replacement instead.
     * 4. If step 2 fails, rename the aside item back and report the failure; nothing is lost.
     */
    suspend fun replaceWithRecycleFallback(
        destinationRoot: DocNode,
        existing: DocNode,
        originalParentUri: Uri?,
        place: suspend () -> DocNode,
    ): DocNode = withContext(Dispatchers.IO) {
        val aside = existing.rename(resolver, ".fylz-replaced-${UUID.randomUUID()}-${existing.name}")
        val finalNode = try {
            place()
        } catch (failure: Throwable) {
            val back = runCatching { aside.rename(resolver, existing.name) }.getOrNull()
            if (failure is CancellationException) throw failure
            throw IllegalStateException(
                if (back?.name == existing.name) {
                    "${existing.name} could not be replaced. Nothing was changed."
                } else {
                    "${existing.name} could not be replaced. It is kept in the same folder as ${(back ?: aside).name}."
                },
                failure,
            )
        }
        try {
            val recycleRoot = findRecycleRoot(destinationRoot)
            if (recycleRoot == null) {
                aside.delete(resolver)
            } else {
                recycleNode(aside, aside.uri, originalParentUri, recycleRoot, journaled = false, displayName = existing.name)
            }
        } catch (failure: Throwable) {
            runCatching { aside.refresh(resolver)?.rename(resolver, uniqueName(destinationRoot, existing.name)) }
            if (failure is CancellationException) throw failure
        }
        finalNode
    }

    private suspend fun finalizeRestore(
        destinationRoot: DocNode,
        plan: RestorePlan,
        staged: DocNode,
        destinationUri: Uri,
    ): DocNode {
        val existing = plan.existing ?: return staged
        return replaceWithRecycleFallback(destinationRoot, existing, destinationUri) {
            staged.rename(resolver, plan.requestedName)
        }
    }

    private fun resolveRestorePlan(
        destination: DocNode,
        requestedName: String,
        policy: ConflictPolicy,
    ): RestorePlan? {
        val existing = destination.findChild(resolver, requestedName)
            ?: return RestorePlan(requestedName, requestedName)
        return when (policy) {
            ConflictPolicy.ASK -> error("A file named $requestedName already exists.")
            ConflictPolicy.SKIP -> null
            ConflictPolicy.KEEP_BOTH -> {
                val unique = uniqueName(destination, requestedName)
                RestorePlan(unique, unique)
            }
            ConflictPolicy.REPLACE -> RestorePlan(
                requestedName = requestedName,
                stagingName = uniqueStagingName(destination, requestedName),
                existing = existing,
            )
        }
    }

    /** Whether [documentUri] is [parentUri] or lives somewhere underneath it. A record whose
     * document no longer exists (or any other provider error) safely counts as "no". */
    private fun isInside(parentUri: Uri, documentUri: Uri): Boolean = runCatching {
        documentUri == parentUri || DocumentsContract.isChildDocument(resolver, parentUri, documentUri)
    }.getOrDefault(false)

    private fun uniqueStagingName(destination: DocNode, requestedName: String): String {
        val safeName = requestedName.replace('/', '_')
        while (true) {
            val candidate = ".fylz-restore-${UUID.randomUUID()}-$safeName"
            if (destination.children(resolver).none { it.name == candidate }) return candidate
        }
    }

    private fun uniqueName(destination: DocNode, requestedName: String): String {
        val dot = requestedName.lastIndexOf('.')
        val base = if (dot > 0) requestedName.substring(0, dot) else requestedName
        val extension = if (dot > 0) requestedName.substring(dot) else ""
        val existingNames = destination.children(resolver).mapTo(mutableSetOf()) { it.name }
        var index = 2
        while (true) {
            val candidate = "$base ($index)$extension"
            if (candidate !in existingNames) return candidate
            index += 1
        }
    }

    private fun Throwable.errorCode(): String = when (this) {
        is SecurityException -> "PERMISSION_DENIED"
        is IllegalArgumentException -> "INVALID_REQUEST"
        is IllegalStateException -> "OPERATION_FAILED"
        else -> "UNEXPECTED_ERROR"
    }

    companion object {
        /** Must match [io.github.mbaliga.fylz.search.RecursiveSearchEngine.RECYCLE_DIRECTORY]. */
        const val RECYCLE_DIRECTORY: String = ".fylz-trash"

        /** A pre-P0.3 dot-stripped recycle bin: `fylz-trash`, `fylz-trash (2)`, and so on --
         * `FylzFilesDocumentsProvider.createDocument`'s own disambiguation shape for a repeated
         * name. See [legacyRecycleFolders]. */
        private val LEGACY_BIN_NAME = Regex("""fylz-trash( \(\d+\))?""")
    }
}

/** The folder an item was recycled from is gone or read-only, so it needs somewhere else to go. */
class OriginalFolderGoneException :
    IllegalStateException("The original folder is unavailable. Choose a restore destination.")
