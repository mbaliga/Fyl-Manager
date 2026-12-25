package io.github.mbaliga.fylz.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.mbaliga.fylz.model.EntryKind
import io.github.mbaliga.fylz.model.FileEntry
import io.github.mbaliga.fylz.preview.FileFormatRegistry
import io.github.mbaliga.fylz.preview.PreviewFamily
import io.github.mbaliga.fylz.preview.resolvePreviewKind
import io.github.mbaliga.fylz.util.FileType

private val SEMANTIC_ZIP_DOCUMENTS = setOf(
    "docx", "docm", "dotx", "pptx", "pptm", "ppsx", "xlsx", "xlsm",
    "odt", "ods", "odp", "odg", "epub",
)
private val ZIP_CONTAINER_EXTENSIONS = setOf(
    "zip", "zipx", "apk", "aab", "apks", "xapk", "apkm", "jar", "war", "ear",
    "cbz", "3mf", "kmz", "usdz", "vsdx", "nupkg", "whl",
)

@Composable
fun PreviewPane(
    entry: FileEntry?,
    textContent: String?,
    textTruncated: Boolean,
    textEncodingOk: Boolean = true,
    loading: Boolean,
    editorValue: String,
    onEditorValueChange: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Embedded in the quick-preview card: the card owns the title and the actions, so this pane
     * draws no header of its own (the file's name used to appear twice) and lets pictures and
     * video run edge to edge. [editing] then comes from the card's own Edit button.
     */
    embedded: Boolean = false,
    editing: Boolean? = null,
    onPreviousMedia: (() -> Unit)? = null,
    onNextMedia: (() -> Unit)? = null,
) {
    var editingLocal by remember(entry?.uri) { mutableStateOf(false) }
    val editing = editing ?: editingLocal
    val context = LocalContext.current
    // Extension and MIME type alone can't tell TypeScript source from an MPEG transport stream:
    // both are `.ts`. Seeded from entry.kind so nothing flashes before this resolves, and it does no
    // I/O for any other extension.
    var resolvedKind by remember(entry?.uri) { mutableStateOf(entry?.kind) }
    LaunchedEffect(entry?.uri) {
        resolvedKind = entry?.let { resolvePreviewKind(it, context.contentResolver) }
    }

    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surface) {
        if (entry == null) {
            EmptyPreview()
            return@Surface
        }
        val kind = resolvedKind ?: entry.kind
        val descriptor = remember(entry.name, entry.mimeType, entry.kind) {
            FileFormatRegistry.describe(entry.name, entry.mimeType, entry.kind)
        }
        // A text file is editable only when it was read whole (not capped at 512 KiB) and decoded as
        // valid UTF-8. Otherwise a save would not reproduce the file, so editing is refused with a
        // visible reason rather than silently corrupting it.
        val editBlockedReason = when {
            !FileType.isEditable(kind) || loading -> null
            textTruncated -> "Too large to edit here (over 512 KiB)."
            !textEncodingOk -> "Not valid UTF-8 text, so it can't be edited here."
            else -> null
        }
        val canEdit = FileType.isEditable(kind) && !loading && editBlockedReason == null
        // Pictures and video fill the card; everything else sits below the card's title strip.
        val bleed = embedded && (
            descriptor.family == PreviewFamily.IMAGE || descriptor.family == PreviewFamily.VIDEO ||
                descriptor.family == PreviewFamily.AUDIO
            )
        Column(Modifier.fillMaxSize().padding(top = if (embedded && !bleed) 60.dp else 0.dp)) {
            if (!embedded) Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        descriptor.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canEdit) {
                    FilledTonalButton(onClick = { editingLocal = !editingLocal }) {
                        Icon(Icons.Outlined.Edit, contentDescription = null)
                        Text(if (editing) "Preview" else "Edit", Modifier.padding(start = 6.dp))
                    }
                    if (editing) {
                        Button(onClick = onSave) {
                            Icon(Icons.Outlined.Save, contentDescription = null)
                            Text("Save", Modifier.padding(start = 6.dp))
                        }
                    }
                } else if (editBlockedReason != null) {
                    Text(
                        editBlockedReason,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExternalOpenButton(entry)
            }
            if (!embedded) HorizontalDivider()
            // The card has no header here, so it says in the body why there is no Edit button.
            if (embedded && editBlockedReason != null) {
                Text(
                    editBlockedReason,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                editing && canEdit -> OutlinedTextField(
                    value = editorValue,
                    onValueChange = onEditorValueChange,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    label = { Text("UTF-8 text") },
                )
                kind == EntryKind.MARKDOWN && textContent != null -> Column(Modifier.fillMaxSize()) {
                    if (textTruncated) TruncationNotice()
                    MarkdownPreview(textContent, Modifier.fillMaxSize())
                }
                kind == EntryKind.TEXT && textContent != null -> Column(Modifier.fillMaxSize()) {
                    if (textTruncated) TruncationNotice()
                    MonospaceTextPreview(textContent, Modifier.fillMaxSize())
                }
                descriptor.family == PreviewFamily.IMAGE || descriptor.rendererId == "image" ->
                    RichImagePreview(entry, descriptor, Modifier.fillMaxSize(), contentPadding = if (embedded) 0.dp else 12.dp)
                descriptor.family == PreviewFamily.PDF -> PdfPagerPreview(entry, descriptor, Modifier.fillMaxSize())
                descriptor.family == PreviewFamily.AUDIO || descriptor.family == PreviewFamily.VIDEO ->
                    MediaFilePreview(entry, descriptor, Modifier.fillMaxSize(), embedded = embedded, onPrevious = onPreviousMedia, onNext = onNextMedia)
                descriptor.family == PreviewFamily.FONT -> FontFilePreview(entry, descriptor, Modifier.fillMaxSize())
                descriptor.extension in SEMANTIC_ZIP_DOCUMENTS ->
                    ZipDocumentPreview(entry, descriptor, Modifier.fillMaxSize())
                descriptor.extension in ZIP_CONTAINER_EXTENSIONS ->
                    ZipArchivePreview(entry, descriptor, Modifier.fillMaxSize())
                descriptor.rendererId == "mesh-wireframe" || descriptor.rendererId == "dxf" ->
                    GeometryFilePreview(entry, descriptor, Modifier.fillMaxSize())
                else -> UniversalInspectorPreview(entry, descriptor, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun EmptyPreview() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Outlined.Description,
                contentDescription = null,
                modifier = Modifier.size(38.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Select a file to preview",
                modifier = Modifier.padding(top = 10.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TruncationNotice() {
    Text(
        text = "Large file preview is limited to 512 KiB.",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    )
}
