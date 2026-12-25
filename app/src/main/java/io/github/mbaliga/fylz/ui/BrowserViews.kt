package io.github.mbaliga.fylz.ui

import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.mbaliga.fylz.browse.ItemGesture
import io.github.mbaliga.fylz.browse.stepPinch
import io.github.mbaliga.fylz.model.EntryKind
import io.github.mbaliga.fylz.model.FileEntry
import io.github.mbaliga.fylz.ui.components.EntryThumbnail
import io.github.mbaliga.fylz.ui.places.RecentFile
import io.github.mbaliga.fylz.ui.places.StorageCategory
import io.github.mbaliga.fylz.ui.places.StorageClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.hypot

private const val CUT_FADE = 0.45f

// ---------------------------------------------------------------------------------------------
// What a folder holds: the few newest files drawn on its icon, and a count.
// ---------------------------------------------------------------------------------------------

/** A folder's look-inside: up to three of its newest files as icon cards, and how many items it holds. */
internal data class FolderPreview(val cards: List<FolderCardContent>, val itemCount: Int)

/** Loads a folder's preview. Supplied by the workspace, which knows the tree the folder lives in. */
internal typealias FolderPreviewLoader = suspend (FileEntry) -> FolderPreview

internal fun previewFrom(children: List<FileEntry>): FolderPreview {
    val cards = children
        .filterNot(FileEntry::isDirectory)
        .sortedByDescending { it.lastModifiedMillis ?: 0L }
        .take(3)
        .map { child ->
            val category = StorageClassifier.classify(child.mimeType, child.name) ?: StorageCategory.DOCUMENTS
            FolderCardContent.Recent(RecentFile(child.uri, child.name, child.mimeType, null, child.lastModifiedMillis), category)
        }
    return FolderPreview(cards, children.size)
}

private object FolderPreviews {
    private val cache = LruCache<String, FolderPreview>(300)
    /** A folder listing is a provider round trip; a handful at a time keeps scrolling smooth. */
    val gate = Semaphore(3)
    private fun key(entry: FileEntry) = "${entry.uri}|${entry.lastModifiedMillis}"
    fun get(entry: FileEntry): FolderPreview? = cache.get(key(entry))
    fun put(entry: FileEntry, preview: FolderPreview) { cache.put(key(entry), preview) }
}

/** The preview for [entry], loaded off the main thread once it scrolls into view and remembered after. */
@Composable
internal fun rememberFolderPreview(entry: FileEntry, load: FolderPreviewLoader?): State<FolderPreview?> =
    produceState<FolderPreview?>(initialValue = FolderPreviews.get(entry), entry.uri, entry.lastModifiedMillis, load) {
        if (!entry.isDirectory || load == null || value != null) return@produceState
        value = FolderPreviews.gate.withPermit {
            withContext(Dispatchers.IO) { runCatching { load(entry) }.getOrNull() }
        }?.also { FolderPreviews.put(entry, it) }
    }

// ---------------------------------------------------------------------------------------------
// Thumbnails
// ---------------------------------------------------------------------------------------------

/**
 * A file's own picture at [size]: the photo itself, a video frame, a PDF's first page, an app's
 * icon, album art — and for anything with no picture, a labelled page that says what it is. Plain
 * type icons are kept only for folders and files nothing can picture.
 */
@Composable
internal fun RichThumb(entry: FileEntry, size: Dp, modifier: Modifier = Modifier, height: Dp = size) {
    val corner = minOf(size, height) * 0.1f
    val scheme = MaterialTheme.colorScheme
    // A page-shaped card with a hairline edge, as in the system file apps: pictures and documents
    // read as objects, not as loose rectangles.
    val frame = modifier
        .size(size, height)
        .clip(RoundedCornerShape(corner))
        .background(scheme.surfaceContainerHigh)
        .border(0.75.dp, scheme.outlineVariant, RoundedCornerShape(corner))
    when {
        entry.isDirectory -> EntryThumbnail(entry, size, modifier)
        entry.kind == EntryKind.IMAGE -> AsyncImage(
            model = entry.uri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = frame,
        )
        else -> {
            val category = remember(entry.mimeType, entry.name) { StorageClassifier.classify(entry.mimeType, entry.name) }
            if (category == null) {
                Box(frame, contentAlignment = Alignment.Center) { EntryThumbnail(entry, minOf(size, height) * 0.7f) }
            } else {
                val file = remember(entry.uri) { RecentFile(entry.uri, entry.name, entry.mimeType) }
                Box(frame) {
                    // The page is laid out in a 112-unit-wide card; this is that unit at [size].
                    RecentFace(FolderCardContent.Recent(file, category), size / 112f)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Items for the four levels of detail
// ---------------------------------------------------------------------------------------------

private val DETAIL_DATE = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun kindLabel(entry: FileEntry): String = when {
    entry.isDirectory -> "Folder"
    else -> entry.name.substringAfterLast('.', "").uppercase().takeIf { it.isNotEmpty() && it.length <= 6 }?.let { "$it file" }
        ?: entry.kind.name.lowercase().replaceFirstChar(Char::uppercase)
}

/**
 * Level 1, the most said about each item: a large picture of the file and, beside it, its name,
 * kind, size, when it changed and — for a folder — how many items it holds.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileDetailsRow(
    entry: FileEntry,
    selecting: Boolean,
    selected: Boolean,
    onGesture: (ItemGesture) -> Unit,
    loadFolder: FolderPreviewLoader?,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val scheme = MaterialTheme.colorScheme
    val label = if (entry.isDirectory) "Folder ${entry.name}" else entry.name
    val preview by rememberFolderPreview(entry, loadFolder)
    Row(
        modifier = modifier
            .alpha(if (dimmed) CUT_FADE else 1f)
            .fillMaxWidth()
            .heightIn(min = 92.dp)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .combinedClickable(
                onClick = { onGesture(ItemGesture.TAP) },
                onLongClick = { onGesture(ItemGesture.LONG_PRESS) },
                role = Role.Button,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                semanticsSelected = selected
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = selecting,
            enter = expandHorizontally() + fadeIn(),
            exit = shrinkHorizontally() + fadeOut(),
        ) {
            Row {
                SelectionMark(selected)
                Spacer(Modifier.width(12.dp))
            }
        }
        if (entry.isDirectory) {
            FolderIcon(cards = preview?.cards.orEmpty(), fanned = false, modifier = Modifier.width(84.dp))
        } else {
            RichThumb(entry, size = 62.dp, height = 78.dp)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            )
            val facts = buildList {
                add(kindLabel(entry))
                if (entry.isDirectory) preview?.let { add(if (it.itemCount == 1) "1 item" else "${it.itemCount} items") }
                else entry.sizeBytes?.let { add(formatStorageBytes(it)) }
            }.joinToString(" · ")
            Text(facts, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            entry.lastModifiedMillis?.takeIf { it > 0L }?.let {
                Text(
                    "Modified " + DETAIL_DATE.withZone(zone).format(Instant.ofEpochMilli(it)),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** How big an icon cell is: the two grid rungs of the ladder. */
internal enum class IconSize(val cell: Dp, val pictureW: Dp, val pictureH: Dp, val nameLines: Int, val showCaption: Boolean) {
    LARGE(cell = 112.dp, pictureW = 80.dp, pictureH = 104.dp, nameLines = 2, showCaption = true),
    SMALL(cell = 76.dp, pictureW = 46.dp, pictureH = 56.dp, nameLines = 1, showCaption = false),
}

private fun entryDate(entry: FileEntry, zone: ZoneId = ZoneId.systemDefault()): String? =
    entry.lastModifiedMillis?.takeIf { it > 0L }?.let {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withZone(zone).format(Instant.ofEpochMilli(it))
    }

/**
 * One cell of the icon levels. A file is its own picture; a folder is the layered folder icon
 * with its newest files showing, and pressing it fans them out. Selection is a round ring on the
 * picture's corner, and a selected name sits in a filled pill.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileIconCell(
    entry: FileEntry,
    size: IconSize,
    selecting: Boolean,
    selected: Boolean,
    onGesture: (ItemGesture) -> Unit,
    loadFolder: FolderPreviewLoader?,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val label = if (entry.isDirectory) "Folder ${entry.name}" else entry.name
    val preview by rememberFolderPreview(entry, loadFolder)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    Column(
        modifier
            .alpha(if (dimmed) CUT_FADE else 1f)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                interactionSource = interactions,
                indication = LocalIndication.current,
                onClick = { onGesture(ItemGesture.TAP) },
                onLongClick = { onGesture(ItemGesture.LONG_PRESS) },
                role = Role.Button,
            )
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                semanticsSelected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size.cell - 8.dp, size.pictureH + 6.dp), contentAlignment = Alignment.Center) {
            if (entry.isDirectory) {
                FolderIcon(cards = preview?.cards.orEmpty(), fanned = pressed, modifier = Modifier.width(size.pictureW + 14.dp))
            } else {
                RichThumb(entry, size = size.pictureW, height = size.pictureH)
            }
            if (selecting) {
                SelectionMark(
                    selected,
                    Modifier.align(Alignment.BottomStart).background(scheme.surface.copy(alpha = 0.55f), CircleShape),
                )
            }
        }
        Spacer(Modifier.size(4.dp))
        Text(
            entry.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = size.nameLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) scheme.primary else Color.Transparent)
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
        if (size.showCaption) {
            // Date on one line, size (or how many items a folder holds) on the next: quiet, aligned.
            val second = if (entry.isDirectory) {
                preview?.let { if (it.itemCount == 1) "1 item" else "${it.itemCount} items" }
            } else {
                entry.sizeBytes?.let(::formatStorageBytes)
            }
            listOfNotNull(entryDate(entry), second).forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The pinch
// ---------------------------------------------------------------------------------------------

/** Two fingers must be at least this far apart before their spread is trusted as a zoom signal. */
private const val MIN_SPREAD_PX = 24f

/**
 * Pinch on the browse surface, reported as whole rungs of the detail ladder: positive is pinch IN
 * (fewer details, more items), negative is pinch OUT. It watches on the Initial pass and consumes
 * nothing, so scrolling and each item's tap and long press behave exactly as before; it only wakes
 * when a second finger lands, and re-arms when fewer than two are down.
 */
@Composable
internal fun Modifier.pinchToChangeDetail(onRungs: (Int) -> Unit): Modifier {
    val latest by rememberUpdatedState(onRungs)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var residual = 0f
            var lastSpread = 0f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val down = event.changes.filter { it.pressed }
                if (down.size >= 2) {
                    val spread = hypot(
                        down[0].position.x - down[1].position.x,
                        down[0].position.y - down[1].position.y,
                    )
                    if (lastSpread >= MIN_SPREAD_PX && spread >= MIN_SPREAD_PX) {
                        val step = stepPinch(residual, spread / lastSpread)
                        residual = step.residual
                        // Spreading (positive steps) asks for more detail, which is up the ladder.
                        if (step.steps != 0) latest(-step.steps)
                    }
                    lastSpread = spread
                } else {
                    lastSpread = 0f
                    residual = 0f
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

/** "47 items" at the foot of a listing, quiet and centred. */
@Composable
internal fun ItemCountFooter(count: Int, modifier: Modifier = Modifier) {
    Text(
        if (count == 1) "1 item" else "$count items",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(vertical = 18.dp),
    )
}

/**
 * What a folder looks like inside the quick-preview card: how much it holds and, below that, its
 * contents as pictures. Tapping an item there previews that item.
 */
@Composable
internal fun FolderPreviewBody(
    entry: FileEntry,
    loadChildren: (suspend (FileEntry) -> List<FileEntry>)?,
    onPreview: (FileEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val children by produceState<List<FileEntry>?>(initialValue = null, entry.uri) {
        value = if (loadChildren == null) emptyList()
        else withContext(Dispatchers.IO) { runCatching { loadChildren(entry) }.getOrDefault(emptyList()) }
    }
    val kids = children
    Column(modifier.fillMaxSize().padding(top = 60.dp)) {
        if (kids == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator()
            }
            return@Column
        }
        val folders = kids.count { it.isDirectory }
        val files = kids.size - folders
        val bytes = kids.filterNot { it.isDirectory }.sumOf { it.sizeBytes ?: 0L }
        Text(
            when {
                kids.isEmpty() -> "Empty folder"
                else -> listOfNotNull(
                    if (files > 0) (if (files == 1) "1 file" else "$files files") else null,
                    if (folders > 0) (if (folders == 1) "1 folder" else "$folders folders") else null,
                    if (bytes > 0) formatStorageBytes(bytes) else null,
                ).joinToString(" · ")
            },
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(88.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(kids.take(120), key = { it.uri.toString() }) { child ->
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = { onPreview(child) }, role = Role.Button)
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                        .semantics(mergeDescendants = true) { contentDescription = if (child.isDirectory) "Folder ${child.name}" else child.name },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (child.isDirectory) FolderIcon(cards = emptyList(), fanned = false, modifier = Modifier.width(66.dp))
                    else RichThumb(child, size = 60.dp, height = 74.dp)
                    Text(
                        child.name,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (kids.size > 120) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("+ ${kids.size - 120} more — open the folder to see everything", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
            }
        }
    }
}
