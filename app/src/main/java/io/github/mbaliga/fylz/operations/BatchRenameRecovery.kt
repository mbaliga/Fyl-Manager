package io.github.mbaliga.fylz.operations

import android.content.ContentResolver
import android.net.Uri

/**
 * Gives files that an interrupted batch rename left under a parked name a real name again.
 *
 * [FileTools.executeBatchRename] parks every file first and then names them, both in list order. So
 * the files still parked tell how far it got. If the first file is among them, no file had its new
 * name yet, and the old names come back. If it is not, naming had begun, and it is finished. With
 * none parked there is nothing to repair, and the record only says that it was interrupted.
 *
 * Only a file found under its recorded parked name is touched, and only when the name it should get
 * is free. Anything else stays recorded and is tried again at the next start.
 */
internal object BatchRenameRecovery {

    /** Whether to bring the old names back (true) or finish giving the new ones (false). */
    fun shouldRevert(parked: List<Boolean>, rollbackFailed: Boolean): Boolean =
        rollbackFailed || parked.none { it } || parked.first()

    fun recover(journal: OperationJournal, resolver: ContentResolver) {
        journal.list()
            .filter { operation ->
                operation.type == FileOperationType.RENAME &&
                    operation.state == OperationState.NEEDS_ATTENTION &&
                    operation.items.any { it.parkedName != null }
            }
            .forEach { operation ->
                // One folder that is out of reach, such as a removed card, must not stop the others.
                runCatching { recover(operation, resolver) }.getOrNull()?.let(journal::put)
            }
    }

    private fun recover(operation: FileOperation, resolver: ContentResolver): FileOperation? {
        val parentUri: Uri = operation.items.firstNotNullOfOrNull { it.destination } ?: return null
        val parent = DocNode.load(resolver, parentUri) ?: return null
        val children = parent.children(resolver)
        val taken = children.mapTo(mutableSetOf()) { it.name.lowercase() }
        val parked = operation.items.map { item -> children.firstOrNull { it.name == item.parkedName } }
        val revert = shouldRevert(
            parked = parked.map { it != null },
            rollbackFailed = operation.items.any { it.errorCode == ROLLBACK_INCOMPLETE },
        )

        val items = operation.items.zip(parked).map { (item, node) ->
            val settled = item.copy(
                state = if (revert) OperationState.INTERRUPTED else OperationState.SUCCEEDED,
                errorCode = null,
                displayName = if (revert) item.displayName else item.targetName ?: item.displayName,
                parkedName = null,
                targetName = null,
            )
            if (node == null) return@map settled
            val name = if (revert) item.displayName else item.targetName ?: item.displayName
            val renamed = if (name.lowercase() in taken) null else runCatching { node.rename(resolver, name) }.getOrNull()
            if (renamed == null) return@map item
            taken += renamed.name.lowercase()
            settled.copy(destination = renamed.uri)
        }
        val state = when {
            items.any { it.parkedName != null } -> OperationState.NEEDS_ATTENTION
            revert -> OperationState.INTERRUPTED
            else -> OperationState.SUCCEEDED
        }
        return operation.copy(items = items, state = state, updatedAtMillis = System.currentTimeMillis())
    }

    private const val ROLLBACK_INCOMPLETE = "ROLLBACK_INCOMPLETE"
}
