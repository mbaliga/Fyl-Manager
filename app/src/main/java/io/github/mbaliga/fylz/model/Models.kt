package io.github.mbaliga.fylz.model

import android.net.Uri
import java.util.UUID

enum class EntryKind {
    DIRECTORY,
    MARKDOWN,
    TEXT,
    IMAGE,
    PDF,
    ARCHIVE,
    AUDIO,
    VIDEO,
    OTHER,
}

data class FileEntry(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long?,
    val lastModifiedMillis: Long?,
    val flags: Int,
    val kind: EntryKind,
) {
    val isDirectory: Boolean get() = kind == EntryKind.DIRECTORY
}

data class FolderLocation(
    val uri: Uri,
    val name: String,
)

data class FolderTab(
    val id: String = UUID.randomUUID().toString(),
    val treeUri: Uri,
    val locations: List<FolderLocation>,
) {
    val current: FolderLocation get() = locations.last()
    val title: String get() = current.name
}

enum class ViewMode {
    LIST,
    /** Large icons. (Name kept: it is what older builds saved for a folder's view.) */
    GRID,
    DETAILS,
    /** Small icons: the densest rung of the pinch ladder. Appended so saved values keep their meaning. */
    SMALL_GRID,
}

enum class DensityMode {
    COMPACT,
    COMFORTABLE,
    DETAILED,
}

enum class ShellMode {
    TRADITIONAL,
    IMMERSIVE,
}

enum class PreviewMode {
    HIDDEN,
    DOCKED,
    FLOATING,
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AccentPreset {
    MOSS,
    INK,
    CLAY,
    ELECTRIC,
}
