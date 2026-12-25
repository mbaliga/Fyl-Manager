package io.github.mbaliga.fylz.operations

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Provider-neutral, cancellable copy and move for SAF documents. A move inside one storage is a
 * rename ([DocumentMover]); every other transfer is a verified copy ([DocumentCopier]), and a move
 * deletes its original only after the whole copy has checked out.
 */
class FileOperationService(
    private val context: Context,
    private val journal: OperationJournal = OperationJournal(context),
    private val recycleBin: RecycleBinService = RecycleBinService(context),
) {
    private val resolver: ContentResolver get() = context.contentResolver
    private val copier get() = DocumentCopier(resolver)
    private val mover get() = DocumentMover(resolver)

    data class Progress(
        val itemIndex: Int,
        val itemCount: Int,
        val displayName: String,
        val completedBytes: Long,
        val totalBytes: Long?,
    )

    private data class TargetPlan(
        val requestedName: String,
        val existing: DocNode? = null,
    )

    suspend fun copy(
        sourceUris: List<Uri>,
        destinationTreeUri: Uri,
        conflictPolicy: ConflictPolicy = ConflictPolicy.ASK,
        onProgress: (Progress) -> Unit = {},
    ): List<Uri> = transfer(sourceUris, destinationTreeUri, false, conflictPolicy, onProgress)

    suspend fun move(
        sourceUris: List<Uri>,
        destinationTreeUri: Uri,
        conflictPolicy: ConflictPolicy = ConflictPolicy.ASK,
        onProgress: (Progress) -> Unit = {},
    ): List<Uri> = transfer(sourceUris, destinationTreeUri, true, conflictPolicy, onProgress)

    fun operations(): List<FileOperation> = journal.list()

    /**
     * Completes a move whose verified destination was committed but whose original could not be
     * removed. This never copies again, so retry cannot create another destination duplicate.
     *
     * The original goes only while the copy still holds everything in it, compared item by item
     * ([DocumentCopier.holdsEverything]).
     */
    suspend fun finishMoveCleanup(operationId: String): FileOperation = withContext(Dispatchers.IO) {
        val operation = journal.find(operationId) ?: error("Move operation not found.")
        require(operation.type == FileOperationType.MOVE) { "Only move operations support source cleanup." }
        var changed = false
        val items = operation.items.map { item ->
            if (item.errorCode != MOVE_SOURCE_DELETE_PENDING) return@map item
            coroutineContext.ensureActive()
            val destinationUri = item.destination
                ?: return@map item.copy(state = OperationState.NEEDS_ATTENTION, errorCode = MOVE_DESTINATION_MISSING)
            val destination = DocNode.load(resolver, destinationUri)
            if (destination == null) {
                return@map item.copy(state = OperationState.NEEDS_ATTENTION, errorCode = MOVE_DESTINATION_MISSING)
            }
            val source = DocNode.load(resolver, item.source)
            if (source == null) {
                changed = true
                return@map item.copy(state = OperationState.SUCCEEDED, errorCode = null)
            }
            // Time has passed since the copy: either side may have changed. Anything the copy does
            // not hold keeps the original where it is.
            if (!copier.holdsEverything(source, destination, operation.updatedAtMillis)) {
                return@map item.copy(state = OperationState.NEEDS_ATTENTION, errorCode = MOVE_DESTINATION_UNVERIFIED)
            }
            if (source.delete(resolver)) {
                changed = true
                item.copy(state = OperationState.SUCCEEDED, errorCode = null)
            } else {
                item.copy(state = OperationState.NEEDS_ATTENTION, errorCode = MOVE_SOURCE_DELETE_PENDING)
            }
        }
        val state = if (items.all { it.state == OperationState.SUCCEEDED }) {
            OperationState.SUCCEEDED
        } else {
            OperationState.NEEDS_ATTENTION
        }
        val updated = operation.copy(
            items = items,
            state = state,
            updatedAtMillis = if (changed) System.currentTimeMillis() else operation.updatedAtMillis,
        )
        journal.put(updated)
        updated
    }

    private suspend fun transfer(
        sourceUris: List<Uri>,
        destinationTreeUri: Uri,
        move: Boolean,
        conflictPolicy: ConflictPolicy,
        onProgress: (Progress) -> Unit,
    ): List<Uri> = withContext(Dispatchers.IO) {
        require(sourceUris.isNotEmpty()) { "Choose at least one item." }
        val destination = DocNode.load(resolver, destinationDocumentUri(destinationTreeUri))
            ?: error("Unable to open the destination folder.")
        require(destination.isDirectory && destination.canWrite) {
            "The destination folder is not writable."
        }
        val sources = sourceUris.map { uri -> uri to DocNode.load(resolver, uri) }
        // Checked for every item before the first one starts, so a refusal changes nothing.
        require(sources.none { (uri, node) ->
            node?.isDirectory == true && DeviceStorage.isSameOrInside(resolver, destination.uri, uri)
        }) { FOLDER_INSIDE_ITSELF }

        val operation = FileOperation(
            type = if (move) FileOperationType.MOVE else FileOperationType.COPY,
            items = sources.map { (uri, source) ->
                OperationItem(
                    source = uri,
                    destination = destinationTreeUri,
                    displayName = source?.name ?: "untitled",
                    expectedBytes = source?.size?.takeIf { source.isDirectory.not() },
                    state = OperationState.QUEUED,
                )
            },
            conflictPolicy = conflictPolicy,
            state = OperationState.PREFLIGHT,
        )
        journal.put(operation)
        var current = operation.copy(
            state = OperationState.RUNNING,
            items = operation.items.map { it.copy(state = OperationState.RUNNING) },
            updatedAtMillis = System.currentTimeMillis(),
        )
        journal.put(current)
        var lastJournalNanos: Long? = null
        var lastReportNanos: Long? = null

        try {
            val result = buildList {
                sourceUris.forEachIndexed { index, sourceUri ->
                    coroutineContext.ensureActive()
                    val source = DocNode.load(resolver, sourceUri)
                        ?: error("Unable to open a selected item.")
                    val sourceName = source.name
                    val plan = resolveTargetPlan(destination, source, sourceName, conflictPolicy, move)
                    if (plan == null) {
                        current = updateItem(current, index) {
                            it.copy(state = OperationState.SUCCEEDED, errorCode = "SKIPPED_CONFLICT")
                        }
                        journal.put(current)
                        return@forEachIndexed
                    }

                    val total = source.size.takeIf { !source.isDirectory }
                    val moved = if (move) moveInPlace(destination, plan, source) else null
                    if (moved != null) {
                        val bytes = total ?: 0L
                        current = updateItem(current, index) { item ->
                            item.copy(
                                destination = moved.uri,
                                completedBytes = bytes,
                                state = OperationState.SUCCEEDED,
                                errorCode = null,
                            )
                        }
                        journal.put(current)
                        onProgress(Progress(index, sourceUris.size, plan.requestedName, bytes, total))
                        add(moved.uri)
                        return@forEachIndexed
                    }

                    val copy = copier.copy(
                        source = source,
                        destinationDirectory = destination,
                        requestedName = stagingName(current.id, index, plan.requestedName),
                        displayName = plan.requestedName,
                        onStaged = { uri ->
                            // Recorded before the first byte is written (P0.6): OperationRunner.recover
                            // can find and delete exactly this document if the process dies mid-copy.
                            current = updateItem(current, index) { it.copy(stagingUri = uri) }
                            journal.put(current)
                        },
                    ) { name, completed ->
                        val progress = Progress(index, sourceUris.size, name, completed, total)
                        current = updateItem(current, index) { item ->
                            item.copy(
                                completedBytes = progress.completedBytes,
                                expectedBytes = progress.totalBytes ?: item.expectedBytes,
                                state = OperationState.RUNNING,
                            )
                        }
                        // Progress arrives once per buffer. The journal rewrites its whole record on
                        // every put, so it hears about progress a few times a second, not
                        // thousands; every state change is still written at once.
                        val now = System.nanoTime()
                        val finishedFile = progress.completedBytes == progress.totalBytes
                        if (lastJournalNanos == null || now - lastJournalNanos!! >= JOURNAL_PROGRESS_NANOS) {
                            lastJournalNanos = now
                            journal.put(current)
                        }
                        if (finishedFile || lastReportNanos == null || now - lastReportNanos!! >= UI_PROGRESS_NANOS) {
                            lastReportNanos = now
                            onProgress(progress)
                        }
                    }
                    val copied = try {
                        if (move) copier.requireSourceUnchanged(copy)
                        finalizeTarget(destination, plan, copy.node)
                    } catch (failure: Throwable) {
                        removeStaged(copy.node)
                        throw failure
                    }

                    if (move && !source.delete(resolver)) {
                        current = updateItem(current, index) { item ->
                            item.copy(
                                destination = copied.uri,
                                completedBytes = item.expectedBytes ?: item.completedBytes,
                                state = OperationState.NEEDS_ATTENTION,
                                errorCode = MOVE_SOURCE_DELETE_PENDING,
                                stagingUri = null,
                            )
                        }
                        journal.put(current)
                        add(copied.uri)
                        return@forEachIndexed
                    }

                    current = updateItem(current, index) { item ->
                        item.copy(
                            destination = copied.uri,
                            completedBytes = item.expectedBytes ?: item.completedBytes,
                            state = OperationState.SUCCEEDED,
                            errorCode = null,
                            stagingUri = null,
                        )
                    }
                    journal.put(current)
                    add(copied.uri)
                }
            }
            val finalState = if (current.items.any { it.state == OperationState.NEEDS_ATTENTION }) {
                OperationState.NEEDS_ATTENTION
            } else {
                OperationState.SUCCEEDED
            }
            current = current.copy(state = finalState, updatedAtMillis = System.currentTimeMillis())
            journal.put(current)
            result
        } catch (cancelled: CancellationException) {
            current = current.copy(
                state = OperationState.CANCELLED,
                items = current.items.map {
                    if (it.state == OperationState.RUNNING || it.state == OperationState.QUEUED) {
                        it.copy(state = OperationState.CANCELLED, errorCode = "USER_CANCELLED")
                    } else it
                },
                updatedAtMillis = System.currentTimeMillis(),
            )
            journal.put(current)
            throw cancelled
        } catch (failure: Throwable) {
            current = current.copy(
                state = if (current.items.any { it.state == OperationState.NEEDS_ATTENTION }) {
                    OperationState.NEEDS_ATTENTION
                } else {
                    OperationState.FAILED
                },
                items = current.items.map {
                    if (it.state == OperationState.RUNNING || it.state == OperationState.QUEUED) {
                        it.copy(state = OperationState.FAILED, errorCode = failure::class.java.simpleName)
                    } else it
                },
                updatedAtMillis = System.currentTimeMillis(),
            )
            journal.put(current)
            throw failure
        }
    }

    private fun updateItem(
        operation: FileOperation,
        index: Int,
        transform: (OperationItem) -> OperationItem,
    ): FileOperation = operation.copy(
        items = operation.items.mapIndexed { itemIndex, item ->
            if (itemIndex == index) transform(item) else item
        },
        updatedAtMillis = System.currentTimeMillis(),
    )

    /**
     * [staged] is always still under its `.fylz-part-*` staging name at this point (P0.6): every
     * copy writes there first, regardless of conflict policy, and only reaches its real name here,
     * after verification. On a plain create or Keep-both (no [TargetPlan.existing]), that's a
     * direct rename. A Replace conflict goes through [RecycleBinService]'s shared policy (also used
     * by its own restore): the existing item is renamed aside and recycled -- into [destination]'s
     * `.fylz-trash` if it has one -- only after the replacement has actually landed under the
     * requested name, never before.
     */
    private suspend fun finalizeTarget(destination: DocNode, plan: TargetPlan, staged: DocNode): DocNode {
        val existing = plan.existing
        if (existing == null) {
            return if (staged.name == plan.requestedName) staged else staged.rename(resolver, plan.requestedName)
        }
        return recycleBin.replaceWithRecycleFallback(
            destinationRoot = destination,
            existing = existing,
            originalParentUri = destination.uri,
        ) { staged.rename(resolver, plan.requestedName) }
    }

    /**
     * The move itself, when [source] and [destination] are on one storage. Null means that nothing
     * happened and the item has to be copied instead.
     */
    private suspend fun moveInPlace(destination: DocNode, plan: TargetPlan, source: DocNode): DocNode? {
        val existing = plan.existing ?: return mover.move(source, destination, plan.requestedName)
        if (!mover.canMove(source, destination)) return null
        return recycleBin.replaceWithRecycleFallback(
            destinationRoot = destination,
            existing = existing,
            originalParentUri = destination.uri,
        ) { mover.move(source, destination, plan.requestedName) ?: error("The provider refused to move ${source.name}.") }
    }

    /** Removes a copy that never got its final name. Its original is still in place. */
    private fun removeStaged(staged: DocNode) {
        runCatching {
            staged.refresh(resolver)?.takeIf { isStagingName(it.name) }?.delete(resolver)
        }
    }

    private fun resolveTargetPlan(
        destination: DocNode,
        source: DocNode,
        requestedName: String,
        policy: ConflictPolicy,
        move: Boolean,
    ): TargetPlan? {
        val existing = destination.findChild(resolver, requestedName)
            ?: return TargetPlan(requestedName = requestedName)
        // The item is already here: there is nothing to move, and nothing to replace it with.
        if (DeviceStorage.isSame(existing.uri, source.uri) && (move || policy == ConflictPolicy.REPLACE)) return null
        require(
            policy != ConflictPolicy.REPLACE || !existing.isDirectory ||
                !DeviceStorage.isSameOrInside(resolver, source.uri, existing.uri),
        ) { "$requestedName cannot replace the folder it is in." }
        return when (policy) {
            ConflictPolicy.ASK -> error("A file named $requestedName already exists.")
            ConflictPolicy.SKIP -> null
            ConflictPolicy.KEEP_BOTH -> TargetPlan(requestedName = uniqueName(destination, requestedName))
            ConflictPolicy.REPLACE -> TargetPlan(requestedName = requestedName, existing = existing)
        }
    }

    private fun uniqueName(destination: DocNode, requestedName: String): String {
        val dot = requestedName.lastIndexOf('.')
        val base = if (dot > 0) requestedName.substring(0, dot) else requestedName
        val extension = if (dot > 0) requestedName.substring(dot) else ""
        var index = 2
        while (true) {
            val candidate = "$base ($index)$extension"
            if (destination.findChild(resolver, candidate) == null) return candidate
            index += 1
        }
    }

    private companion object {
        const val MOVE_SOURCE_DELETE_PENDING = "MOVE_SOURCE_DELETE_PENDING"
        const val MOVE_DESTINATION_MISSING = "MOVE_DESTINATION_MISSING"
        const val MOVE_DESTINATION_UNVERIFIED = "MOVE_DESTINATION_UNVERIFIED"
        const val JOURNAL_PROGRESS_NANOS = 1_000_000_000L
        const val UI_PROGRESS_NANOS = 100_000_000L
    }
}

/** Large enough that copying a video is not dominated by provider round trips. */
internal const val COPY_BUFFER_BYTES = 128 * 1024

/**
 * The folder a copy or move should land in, for either kind of URI a caller has: a bare tree from
 * the system folder picker (its root is the destination), or a folder inside a tree, which is what
 * Paste passes for the folder on screen. Reading only the tree id of the second kind put pasted
 * files at the top of the storage instead of in the open folder.
 */
internal fun destinationDocumentUri(destination: Uri): Uri {
    val segments = destination.pathSegments
    val insideTree = segments.size >= 4 && segments[0] == "tree" && segments[2] == "document"
    return if (insideTree) {
        destination
    } else {
        DocumentsContract.buildDocumentUriUsingTree(destination, DocumentsContract.getTreeDocumentId(destination))
    }
}

/** Recognizes a staged write's name, wherever a caller (P0.6) needs to hide one from a listing or
 * a search -- must match what [stagingName] produces. */
internal const val STAGING_NAME_PREFIX = ".fylz-part-"

/**
 * Every file (or top-level folder) copy writes under this name first, regardless of conflict
 * policy, and reaches [requestedName] only after verification (P0.6, defect 5): a process that
 * dies mid-write leaves a `.fylz-part-*` orphan, never a half-written file under the name the user
 * would actually see. [operationId] and [itemIndex] make the name unique across concurrent and
 * historical operations without needing a provider round trip to check for collisions, and let
 * [OperationRunner.recover] identify which operation and item an orphan belongs to purely from its
 * name if the journal record itself is ever unreadable. Truncated to 255 UTF-8 bytes -- the limit
 * most filesystems this app's providers sit on enforce -- without splitting a multi-byte character.
 */
internal fun stagingName(operationId: String, itemIndex: Int, requestedName: String): String {
    val safeName = requestedName.replace('/', '_')
    return "$STAGING_NAME_PREFIX$operationId-$itemIndex-$safeName".truncateUtf8Bytes(255)
}

/** True for any name [stagingName] could have produced -- a caller hiding staged writes from a
 * listing or a search only needs to check this, not reconstruct the exact name. */
internal fun isStagingName(name: String): Boolean = name.startsWith(STAGING_NAME_PREFIX)

private fun String.truncateUtf8Bytes(maxBytes: Int): String {
    val bytes = toByteArray(Charsets.UTF_8)
    if (bytes.size <= maxBytes) return this
    var end = maxBytes
    // Back off until not mid-way through a multi-byte UTF-8 sequence: a continuation byte's two
    // high bits are `10`, so anywhere else is a safe place to cut.
    while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
    return String(bytes, 0, end, Charsets.UTF_8)
}
