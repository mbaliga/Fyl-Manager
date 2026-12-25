package io.github.mbaliga.fylz.operations

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * The one verified copy behind copy, move, recycle and restore.
 *
 * Every file at every depth is compared with what was read, and a folder that cannot be listed in
 * full stops the copy. A failure at any depth deletes exactly the nodes this call created and
 * rethrows, so an original is only ever deleted after its whole copy has checked out.
 */
internal class DocumentCopier(private val resolver: ContentResolver) {

    /** A finished copy, with what the original looked like when it was read. */
    class CopiedDocument internal constructor(
        val node: DocNode,
        internal val seen: List<Seen>,
    )

    internal data class Seen(val source: DocNode, val prints: Set<Print>)

    internal data class Print(val documentId: String, val isDirectory: Boolean, val size: Long?, val lastModified: Long?)

    /**
     * Copies [source] (a file or a whole tree) under [destinationDirectory] as [requestedName].
     * [onStaged] gets the top item's uri before its first byte is written; [onBytes] gets the name
     * and the bytes written so far of the file being copied.
     */
    suspend fun copy(
        source: DocNode,
        destinationDirectory: DocNode,
        requestedName: String,
        displayName: String = requestedName,
        onStaged: (Uri) -> Unit = {},
        onBytes: (String, Long) -> Unit = { _, _ -> },
    ): CopiedDocument {
        check(!source.isDirectory || !DeviceStorage.isSameOrInside(resolver, destinationDirectory.uri, source.uri)) {
            FOLDER_INSIDE_ITSELF
        }
        val seen = mutableListOf<Seen>()
        if (!source.isDirectory) seen += Seen(source, setOf(source.print()))
        val node = copyNode(source, destinationDirectory, requestedName, displayName, seen, onStaged, onBytes)
        return CopiedDocument(node, seen)
    }

    /**
     * Call right before deleting the original of [copy]. Throws when anything in it was added,
     * removed or changed since it was read, because the copy does not hold that.
     */
    fun requireSourceUnchanged(copy: CopiedDocument) {
        copy.seen.forEach { seen ->
            val now = if (seen.source.isDirectory) {
                seen.source.children(resolver)
            } else {
                listOfNotNull(seen.source.refresh(resolver))
            }
            check(now.mapTo(mutableSetOf()) { it.print() } == seen.prints) {
                "${seen.source.name} changed while it was being copied. The original was kept."
            }
        }
    }

    /**
     * Whether [copy] holds all of [source], for a move that is finished later. A file counts only
     * with the same size, and only if it was not changed after [copiedAtMillis].
     */
    suspend fun holdsEverything(source: DocNode, copy: DocNode, copiedAtMillis: Long): Boolean {
        coroutineContext.ensureActive()
        if (source.isDirectory != copy.isDirectory) return false
        if (!source.isDirectory) {
            val modified = source.lastModified
            return source.size != null && source.size == copy.size &&
                (modified == null || modified <= copiedAtMillis || modified == copy.lastModified)
        }
        val copies = copy.children(resolver).associateBy(DocNode::name)
        for (child in source.children(resolver)) {
            val match = copies[child.name] ?: return false
            if (!holdsEverything(child, match, copiedAtMillis)) return false
        }
        return true
    }

    private suspend fun copyNode(
        source: DocNode,
        destinationDirectory: DocNode,
        requestedName: String,
        displayName: String,
        seen: MutableList<Seen>,
        onStaged: (Uri) -> Unit,
        onBytes: (String, Long) -> Unit,
    ): DocNode {
        coroutineContext.ensureActive()
        if (source.isDirectory) {
            val directory = destinationDirectory.createChild(
                resolver,
                DocumentsContract.Document.MIME_TYPE_DIR,
                requestedName,
            )
            try {
                onStaged(directory.uri)
                val children = source.children(resolver)
                seen += Seen(source, children.mapTo(mutableSetOf()) { it.print() })
                children.forEach { child ->
                    // Nested items live under a parent that is still staged; only the top one's uri
                    // matters for cleaning up after an interruption.
                    copyNode(child, directory, child.name, child.name, seen, {}, onBytes)
                }
                DeviceStorage.keepDate(resolver, directory, source.lastModified)
                return directory
            } catch (failure: Throwable) {
                directory.delete(resolver)
                throw failure
            }
        }

        val target = destinationDirectory.createChild(resolver, source.mimeType, requestedName)
        try {
            onStaged(target.uri)
            val input = resolver.openInputStream(source.uri) ?: error("Unable to read $displayName.")
            var completed = 0L
            input.use { sourceStream ->
                val output = resolver.openOutputStream(target.uri, "w") ?: error("Unable to write $displayName.")
                output.use { targetStream ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = sourceStream.read(buffer)
                        if (count < 0) break
                        targetStream.write(buffer, 0, count)
                        completed += count
                        onBytes(displayName, completed)
                    }
                    targetStream.flush()
                }
            }
            DeviceStorage.keepDate(resolver, target, source.lastModified)
            val written = target.refresh(resolver) ?: error("$displayName was written but has already vanished.")
            verify(source, written, completed)
            return written
        } catch (failure: Throwable) {
            target.delete(resolver)
            throw failure
        }
    }

    /** A size that a provider does not report is counted instead of being taken on trust. */
    private suspend fun verify(source: DocNode, written: DocNode, completed: Long) {
        val expected = source.size ?: completed
        val actual = written.size ?: countBytes(written)
        check(expected == completed && actual == completed) {
            "Copy verification failed for ${source.name}: expected $expected bytes, read $completed, wrote $actual."
        }
    }

    private suspend fun countBytes(node: DocNode): Long {
        val input = resolver.openInputStream(node.uri) ?: error("Unable to read ${node.name} back.")
        var total = 0L
        input.use { stream ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                coroutineContext.ensureActive()
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
            }
        }
        return total
    }

    private fun DocNode.print(): Print =
        if (isDirectory) Print(documentId, true, null, null) else Print(documentId, false, size, lastModified)
}

internal const val FOLDER_INSIDE_ITSELF = "A folder cannot be placed inside itself."
