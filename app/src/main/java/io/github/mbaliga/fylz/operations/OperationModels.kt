package io.github.mbaliga.fylz.operations

import android.net.Uri
import java.util.UUID

enum class FileOperationType {
    COPY,
    MOVE,
    RECYCLE,
    RESTORE,
    PERMANENT_DELETE,
    RENAME,
    CREATE_DIRECTORY,
    CREATE_FILE,
    ARCHIVE,
    EXTRACT,
    PDF,
}

enum class OperationState {
    QUEUED,
    PREFLIGHT,
    RUNNING,
    PAUSED,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    NEEDS_ATTENTION,
    /** A dead process left this item mid-copy (P0.6); its staged partial write, if any, was
     * deleted by [OperationRunner.recover] and it is safely retryable from scratch. */
    INTERRUPTED,
}

enum class ConflictPolicy {
    ASK,
    KEEP_BOTH,
    REPLACE,
    SKIP,
}

data class OperationItem(
    val id: String = UUID.randomUUID().toString(),
    val source: Uri,
    val destination: Uri? = null,
    val displayName: String,
    val expectedBytes: Long? = null,
    val completedBytes: Long = 0,
    val state: OperationState = OperationState.QUEUED,
    val errorCode: String? = null,
    /** The `.fylz-part-*` document this item is (or was) writing to before verification and the
     * final rename (P0.6). Recorded before the first byte is written, so [OperationRunner.recover]
     * can delete exactly this document -- and nothing else -- for an item a dead process left
     * mid-copy. Cleared once the item reaches a terminal state. */
    val stagingUri: Uri? = null,
    /** While a batch rename runs: the name this item is parked under and the name it is to get.
     * Recorded before the first rename, so [OperationRunner.recover] can give a file that a dead
     * process left under its parked name a real one again. Cleared once it has one. */
    val parkedName: String? = null,
    val targetName: String? = null,
)

data class FileOperation(
    val id: String = UUID.randomUUID().toString(),
    val type: FileOperationType,
    val items: List<OperationItem>,
    val conflictPolicy: ConflictPolicy = ConflictPolicy.ASK,
    val state: OperationState = OperationState.QUEUED,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = createdAtMillis,
) {
    val totalBytes: Long? = items.mapNotNull { it.expectedBytes }.takeIf { it.size == items.size }?.sum()
    val completedBytes: Long = items.sumOf { it.completedBytes }
    val progress: Float? = totalBytes?.takeIf { it > 0 }?.let {
        (completedBytes.toFloat() / it.toFloat()).coerceIn(0f, 1f)
    }
}

/** Pure state rules shared by the Android journal and JVM tests. */
object OperationRecoveryPolicy {
    private val interruptedStates = setOf(
        OperationState.PREFLIGHT,
        OperationState.RUNNING,
        OperationState.PAUSED,
    )

    fun recoverAfterProcessDeath(
        operation: FileOperation,
        recoveredAtMillis: Long,
    ): FileOperation {
        if (operation.state !in interruptedStates) return operation
        return operation.copy(
            state = OperationState.NEEDS_ATTENTION,
            items = operation.items.map { item ->
                if (item.state in interruptedStates) {
                    item.copy(state = OperationState.NEEDS_ATTENTION, errorCode = "PROCESS_INTERRUPTED")
                } else {
                    item
                }
            },
            updatedAtMillis = recoveredAtMillis,
        )
    }

    fun isTerminal(state: OperationState): Boolean = state in setOf(
        OperationState.SUCCEEDED,
        OperationState.FAILED,
        OperationState.CANCELLED,
        OperationState.NEEDS_ATTENTION,
        OperationState.INTERRUPTED,
    )
}
