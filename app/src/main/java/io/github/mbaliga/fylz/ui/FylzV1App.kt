package io.github.mbaliga.fylz.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import io.github.mbaliga.fylz.ai.AiClient
import io.github.mbaliga.fylz.ai.AiProviderConfig
import io.github.mbaliga.fylz.IndexManagerActivity
import io.github.mbaliga.fylz.PostV1ToolsActivity
import io.github.mbaliga.fylz.R
import io.github.mbaliga.fylz.ai.ApiKeyVault
import io.github.mbaliga.fylz.browse.OpenTabsStore
import io.github.mbaliga.fylz.browse.SortDirection
import io.github.mbaliga.fylz.browse.SortField
import io.github.mbaliga.fylz.browse.SortSpec
import io.github.mbaliga.fylz.browse.sortEntries
import io.github.mbaliga.fylz.data.ArchiveService
import io.github.mbaliga.fylz.data.DocumentRepository
import io.github.mbaliga.fylz.data.SaveResult
import io.github.mbaliga.fylz.library.LibraryStore
import io.github.mbaliga.fylz.library.SavedSearch
import io.github.mbaliga.fylz.model.AccentPreset
import io.github.mbaliga.fylz.model.DensityMode
import io.github.mbaliga.fylz.model.EntryKind
import io.github.mbaliga.fylz.model.FileEntry
import io.github.mbaliga.fylz.model.FolderLocation
import io.github.mbaliga.fylz.model.FolderTab
import io.github.mbaliga.fylz.model.PreviewMode
import io.github.mbaliga.fylz.model.ThemeMode
import io.github.mbaliga.fylz.model.ViewMode
import io.github.mbaliga.fylz.network.RemoteConnectionStore
import io.github.mbaliga.fylz.FylzApplication
import io.github.mbaliga.fylz.operations.ClipItem
import io.github.mbaliga.fylz.operations.ClipboardMode
import io.github.mbaliga.fylz.operations.ClipboardPolicy
import io.github.mbaliga.fylz.operations.ConflictPolicy
import io.github.mbaliga.fylz.operations.FileClipboard
import io.github.mbaliga.fylz.operations.PdfOutputNames
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.ui.draw.alpha
import io.github.mbaliga.fylz.operations.FileOperationService
import io.github.mbaliga.fylz.operations.FileOperationType
import io.github.mbaliga.fylz.operations.FileTools
import io.github.mbaliga.fylz.operations.OperationProgress
import io.github.mbaliga.fylz.operations.OriginalFolderGoneException
import io.github.mbaliga.fylz.operations.RecycleBinService
import io.github.mbaliga.fylz.operations.RunningOperation
import io.github.mbaliga.fylz.operations.isStagingName
import io.github.mbaliga.fylz.pdf.PdfPageRef
import io.github.mbaliga.fylz.pdf.PdfToolService
import io.github.mbaliga.fylz.preview.FileFormatRegistry
import io.github.mbaliga.fylz.preview.resolvePreviewKind
import io.github.mbaliga.fylz.search.RecursiveSearchEngine
import io.github.mbaliga.fylz.search.SearchHit
import io.github.mbaliga.fylz.search.SearchMatchSource
import io.github.mbaliga.fylz.search.SearchProgress
import io.github.mbaliga.fylz.search.SearchQuery
import io.github.mbaliga.fylz.storage.FullAccessPermission
import io.github.mbaliga.fylz.storage.FylzFilesDocumentsProvider
import io.github.mbaliga.fylz.ui.components.MarkdownPreview
import io.github.mbaliga.fylz.storage.SafStorageProvider
import io.github.mbaliga.fylz.storage.StorageAccess
import io.github.mbaliga.fylz.storage.StorageRoot
import io.github.mbaliga.fylz.ui.components.EntryThumbnail
import io.github.mbaliga.fylz.ui.components.QuickPreviewCard
import io.github.mbaliga.fylz.ui.components.PermanentDeleteConfirmationDialog
import io.github.mbaliga.fylz.ui.components.PreviewPane
import io.github.mbaliga.fylz.ui.components.totalKnownBytes
import io.github.mbaliga.fylz.ui.theme.FylzTheme
import io.github.mbaliga.fylz.ui.theme.ThemeFile
import io.github.mbaliga.fylz.util.FileType
import io.github.mbaliga.fylz.widget.WidgetDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import androidx.activity.compose.BackHandler
import io.github.mbaliga.fylz.browse.BrowserPrefs
import io.github.mbaliga.fylz.browse.DetailLadder
import io.github.mbaliga.fylz.browse.FolderView
import io.github.mbaliga.fylz.browse.ItemAction
import io.github.mbaliga.fylz.browse.ItemGesture
import io.github.mbaliga.fylz.browse.TapPolicy
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Switch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.outlined.Close
import io.github.mbaliga.fylz.browse.entryStops
import androidx.compose.runtime.produceState
import androidx.compose.material.icons.outlined.Menu
import com.asystemofcells.cellshell.OpenPark
import com.asystemofcells.cellshell.RoomEdge
import com.asystemofcells.cellshell.openParkDistance
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import io.github.mbaliga.fylz.library.RecentFolder
import io.github.mbaliga.fylz.library.RecentFoldersStore
import io.github.mbaliga.fylz.ui.places.LauncherCategory
import io.github.mbaliga.fylz.ui.places.LauncherModel
import io.github.mbaliga.fylz.ui.tree.FolderFacts
import io.github.mbaliga.fylz.storage.StorageRootGroup
import io.github.mbaliga.fylz.ui.places.CommonPlace
import io.github.mbaliga.fylz.ui.places.CommonPlaces
import io.github.mbaliga.fylz.ui.places.PlaceKind
import io.github.mbaliga.fylz.ui.tree.FileTreeRoom
import com.asystemofcells.cellshell.EdgeTimelineScrubber
import com.asystemofcells.cellshell.ShakeToRefresh
import com.asystemofcells.cellshell.SpatialShell
import com.asystemofcells.cellshell.WheelItem
import com.asystemofcells.cellshell.WordWheelRail
import com.asystemofcells.cellshell.rememberSpatialController
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

enum class PendingDestinationAction { COPY, MOVE, EXTRACT }

/**
 * How the places list parks the content card: the reference's numbers (47% of the window kept,
 * scaled to 80%, 28dp corners), which are the shell's own defaults for exactly this layout.
 */
private val LEFT_PARK = OpenPark()

/** The gap between stacked cards, as a fraction of the window's height. */
private const val PEEK_GAP_FRACTION = 0.02f

/** How long the pane takes to slide when the wheel moves onto another row. */
private const val PANE_SLIDE_MS = 320

/** How faint a cut item is drawn while it waits to be pasted. */
private const val CUT_ITEM_ALPHA = 0.45f

/** How many files a collection gathers: all of one kind on the device, far past a typed search. */
private const val COLLECTION_MAX_RESULTS = 20_000

/** Extensions [io.github.mbaliga.fylz.data.ArchiveService.extractZip] can really extract: it reads
 * ZIP, so offering Extract for `.7z`, `.rar` or `.tar` would fail every time, although
 * [io.github.mbaliga.fylz.model.EntryKind.ARCHIVE] covers all of them. */
private val ZIP_FAMILY_EXTENSIONS = setOf("zip", "zipx", "jar", "apk", "cbz")

internal fun isZipFamilyArchive(name: String): Boolean =
    FileFormatRegistry.compoundExtension(name) in ZIP_FAMILY_EXTENSIONS

/** Selected entries in the order the user selected them. [selectedUris] keeps insertion order (it is
 * only ever built with `Set.plus`/`minus`), while filtering the listing would give the folder's
 * order and break the promise the PDF merge dialog makes. */
internal fun orderedBySelection(entries: List<FileEntry>, selectedUris: Set<Uri>): List<FileEntry> {
    val byUri = entries.associateBy { it.uri }
    return selectedUris.mapNotNull(byUri::get)
}

/** A permanent delete (one recycle bin item, or Empty Recycle Bin) waiting on the high-friction
 * [io.github.mbaliga.fylz.ui.components.PermanentDeleteConfirmationDialog] (P0.8, contract
 * §2.5-2.8) before [onConfirmed] actually runs it. */
private data class PermanentDeleteRequest(
    val itemCount: Int,
    val totalBytes: Long?,
    val itemName: String? = null,
    val onConfirmed: () -> Unit,
)

/** How many previously granted SAF subtrees are restored as tabs on launch. */
private const val MAX_RESTORED_TABS = 8

/**
 * The app, and the owner of its theme.
 *
 * [recoveryRoom] and [overlays] are composed *inside* [FylzTheme] on purpose. Recovery used to
 * be a sibling screen under a bare `MaterialTheme`, which is why it — like the Tools and Index
 * activities — arrived light inside an otherwise dark app. Content that belongs to Fylz is
 * rendered by Fylz's theme; there is no second place for that decision to be made.
 *
 * @param recoveryRoom the storage-and-recovery surface, shown in the pane when its row of the places list is focused.
 * @param overlays dialogs the caller owns and needs drawn over everything.
 * @param widgetDestination where a home-screen widget tap asked to land (already validated by
 *   MainActivity); acted on once, then [onWidgetDestinationHandled] clears it.
 */
@Composable
fun FylzV1App(
    recoveryRoom: @Composable () -> Unit = {},
    widgetDestination: WidgetDestination? = null,
    onWidgetDestinationHandled: () -> Unit = {},
    overlays: @Composable () -> Unit = {},
) {
    val appContext = LocalContext.current.applicationContext
    val prefs = remember { BrowserPrefs(appContext) }
    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var themeFile by remember { mutableStateOf(prefs.themeFile) }
    FylzTheme(
        themeMode = themeMode,
        accentPreset = AccentPreset.MOSS,
        dynamicColor = true,
        themeFile = themeFile,
    ) {
        FylzV1Workspace(
            themeMode = themeMode,
            onThemeModeChange = { themeMode = it; prefs.themeMode = it },
            themeFile = themeFile,
            onThemeFileChange = { prefs.themeJson = it; themeFile = prefs.themeFile },
            recoveryRoom = recoveryRoom,
            widgetDestination = widgetDestination,
            onWidgetDestinationHandled = onWidgetDestinationHandled,
        )
        overlays()
    }
}

@Composable
private fun FylzV1Workspace(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    themeFile: ThemeFile?,
    onThemeFileChange: (json: String?) -> Unit,
    recoveryRoom: @Composable () -> Unit,
    widgetDestination: WidgetDestination?,
    onWidgetDestinationHandled: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val repository = remember { DocumentRepository(context.applicationContext) }
    val openTabsStore = remember { OpenTabsStore(context.applicationContext) }
    val fileOperations = remember { FileOperationService(context.applicationContext) }
    val recycleBin = remember { RecycleBinService(context.applicationContext) }
    val archiveService = remember { ArchiveService(context.applicationContext) }
    val fileTools = remember { FileTools(context.applicationContext) }
    val library = remember { LibraryStore(context.applicationContext) }
    val aiVault = remember { ApiKeyVault(context.applicationContext) }
    val aiClient = remember { AiClient(aiVault) }
    val pdfTools = remember { PdfToolService(context.applicationContext) }
    val remoteStore = remember { RemoteConnectionStore(context.applicationContext) }
    val searchEngine = remember { RecursiveSearchEngine(context.applicationContext) }
    val operationRunner = remember {
        (context.applicationContext as FylzApplication).operationRunner
    }
    val runningOperations by operationRunner.operations.collectAsState()
    val recycleRecords by recycleBin.records.collectAsState()

    val tabs = remember { mutableStateListOf<FolderTab>() }
    var activeTabId by remember { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var legacyBinNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    var focusedEntry by remember { mutableStateOf<FileEntry?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var viewMode by remember { mutableStateOf(ViewMode.LIST) }
    val browserPrefs = remember { BrowserPrefs(context.applicationContext) }
    // Tap opens the quick preview instead of the file (Settings); off by default.
    var tapToPreview by remember { mutableStateOf(browserPrefs.tapToPreview) }
    // Which side the floating search button is on (Settings).
    var searchOnLeft by remember { mutableStateOf(browserPrefs.searchOnLeft) }
    // Remember list/grid and sort per folder (Settings); on by default.
    var perFolderView by remember { mutableStateOf(browserPrefs.perFolderView) }
    // Selecting is a mode, not a side effect of looking: nothing shows selection controls until
    // the user starts it (the menu's Select, or a long press), and Done ends it.
    var selecting by remember { mutableStateOf(false) }
    // The collection (Documents, Images...) being shown as itself, or null. It is gathered by a
    // search that runs underneath; nothing of that search is shown.
    var collection by remember { mutableStateOf<LauncherCategory?>(null) }
    var previewMode by remember { mutableStateOf(PreviewMode.DOCKED) }
    var previewText by remember { mutableStateOf<String?>(null) }
    var previewTruncated by remember { mutableStateOf(false) }
    var previewEncodingOk by remember { mutableStateOf(true) }
    var previewHasBom by remember { mutableStateOf(false) }
    var editorValue by remember { mutableStateOf("") }
    // What the focused file turned out to be, once looked into; null until then.
    var previewKind by remember { mutableStateOf<EntryKind?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    // What to do once the user agrees to throw away unsaved text; null when nothing is being asked.
    var discardEdits by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingDestinationAction by remember { mutableStateOf<PendingDestinationAction?>(null) }
    var pendingArchiveUri by remember { mutableStateOf<Uri?>(null) }
    var extractPasswordDialog by remember { mutableStateOf(false) }
    var extractPassword by remember { mutableStateOf("") }
    var createDialog by remember { mutableStateOf<String?>(null) }
    var renameDialog by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var batchRenameDialog by remember { mutableStateOf(false) }
    var permanentDeleteRequest by remember { mutableStateOf<PermanentDeleteRequest?>(null) }
    var moreExpanded by remember { mutableStateOf(false) }
    var aiDialog by remember { mutableStateOf(false) }
    var remoteDialog by remember { mutableStateOf(false) }
    var pdfDialog by remember { mutableStateOf(false) }
    var pendingPdfPages by remember { mutableStateOf<List<PdfPageRef>>(emptyList()) }
    var pendingPdfOcr by remember { mutableStateOf(false) }
    var pendingPdfMerge by remember { mutableStateOf(false) }
    var pendingRestoreId by remember { mutableStateOf<String?>(null) }
    /** A finding to read, as its title and text. Nothing has been changed when one shows. */
    var resultDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var sortSpec by remember { mutableStateOf(SortSpec.Default) }
    var searchRecursive by remember { mutableStateOf(false) }
    var searchProgress by remember { mutableStateOf<SearchProgress?>(null) }
    var homeRefreshKey by remember { mutableIntStateOf(0) }
    // The clipboard lives here, above the tabs, so it survives switching folders and tabs —
    // that is the whole point of cut/copy/paste. It is in-memory only: a cut that outlived the
    // process would be a pending move nobody can see.
    var clipboard by remember { mutableStateOf<FileClipboard?>(null) }
    // Which of the app's own surfaces fills the pane instead of the file view: the recycle bin,
    // storage & recovery, or settings. They are rows in the places list like any folder, so
    // moving the wheel onto one shows it here. Null means the file view (or the launcher).
    var pane by remember { mutableStateOf<PlaceKind?>(null) }
    // True while Shred all runs, so a second tap cannot start a second pass over the same records.
    var shredding by remember { mutableStateOf(false) }
    val recentStore = remember { RecentFoldersStore(context.applicationContext) }
    var recentFolders by remember { mutableStateOf(recentStore.list()) }

    // Four rooms: common places LEFT, tools and settings RIGHT, recovery BOTTOM, and the file
    // tree TOP — pulled down over the file pane, which shrinks into its folder on the tree.
    // Nothing else may claim the pull-down space.
    val shell = rememberSpatialController()

    // Hoisted so the edge scrubber can read where the list is and jump it. Both are needed
    // because the browser switches between a column and a grid, and a scrubber that only worked
    // in one of them would be an affordance that silently stops meaning anything.
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    val activeTab = tabs.firstOrNull { it.id == activeTabId }
    // One level up inside the current tab; false when already at the tab's top.
    fun navigateUp(): Boolean {
        val tab = activeTab ?: return false
        val index = tabs.indexOfFirst { it.id == tab.id }
        if (index < 0 || tab.locations.size <= 1) return false
        tabs[index] = tab.copy(locations = tab.locations.dropLast(1))
        return true
    }
    // How a folder shows what is inside it (its newest files and a count), for the icon and details
    // levels. Remembered per tree so recomposition does not restart every folder's load.
    val activeTreeUri = activeTab?.treeUri
    val folderChildrenLoader: (suspend (FileEntry) -> List<FileEntry>)? = remember(activeTreeUri) {
        activeTreeUri?.let { tree ->
            val load: suspend (FileEntry) -> List<FileEntry> = { entry -> repository.listChildren(tree, entry.uri) }
            load
        }
    }
    val folderPreviewLoader: FolderPreviewLoader? = remember(folderChildrenLoader) {
        folderChildrenLoader?.let { children ->
            val load: FolderPreviewLoader = { entry -> previewFrom(children(entry)) }
            load
        }
    }
    val folderKey = activeTab?.current?.uri?.toString()

    fun clearSelection() {
        selectedUris = emptySet()
        selecting = false
    }

    // A change of view or sort is remembered for this folder (or for every folder, when the
    // per-folder setting is off), so a folder opens the way it was left.
    fun changeView(mode: ViewMode = viewMode, sort: SortSpec = sortSpec) {
        viewMode = mode
        sortSpec = sort
        browserPrefs.save(folderKey, FolderView(mode, sort))
    }

    LaunchedEffect(folderKey, perFolderView) {
        if (folderKey != null) {
            val saved = browserPrefs.viewFor(folderKey)
            viewMode = saved.viewMode
            sortSpec = saved.sort
        }
    }

    // Sorting is applied after filtering so the two controls compose: the user's chosen order
    // holds for the current folder, a folder filter, and recursive search results alike.
    val visibleEntries = remember(entries, query, searchRecursive, sortSpec) {
        val filtered = if (query.isBlank() || searchRecursive) {
            entries
        } else {
            val parsed = SearchQuery.parse(query)
            entries.filter { parsed.matchesMetadata(it) && parsed.matchesName(it.name) }
        }
        sortEntries(filtered, sortSpec)
    }

    val searchHits = remember(searchProgress, sortSpec) {
        val hits = searchProgress?.hits.orEmpty()
        val ordered = sortEntries(hits.map(SearchHit::entry), sortSpec)
        val byUri = hits.associateBy { it.entry.uri }
        ordered.mapNotNull { byUri[it.uri] }
    }

    // What can be selected: the folder's files, or the matches when the screen is showing search
    // results or a collection. Selecting a match used to resolve against the folder alone, so a
    // selection made in results silently selected nothing.
    val selectableEntries = remember(entries, visibleEntries, searchHits, searchRecursive, query, collection) {
        if (collection != null || (searchRecursive && query.isNotBlank())) {
            searchHits.map(SearchHit::entry)
        } else {
            visibleEntries
        }
    }
    val selectedEntries = remember(entries, searchHits, selectedUris) {
        orderedBySelection(entries + searchHits.map(SearchHit::entry), selectedUris)
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun refresh() {
        refreshKey += 1
    }

    fun openTabAt(treeUri: Uri, location: FolderLocation) {
        val existing = tabs.indexOfFirst { it.treeUri == treeUri }
        if (existing >= 0) {
            tabs[existing] = tabs[existing].copy(locations = listOf(location))
            activeTabId = tabs[existing].id
            return
        }
        val tab = FolderTab(treeUri = treeUri, locations = listOf(location))
        tabs += tab
        activeTabId = tab.id
        // Only a folder the user opened is remembered for next time. A copy destination, backup
        // folder or index folder keeps its own grant without ever coming through here.
        openTabsStore.record(treeUri)
    }

    /**
     * Opens a launch-surface row directly. In the full flavor this is the whole storage story:
     * no picker, no grant round-trip, the tab just opens.
     */
    fun openStorageRoot(root: StorageRoot) {
        val treeUri = root.treeUri ?: return
        val documentUri = root.documentUri ?: return
        openTabAt(treeUri, FolderLocation(documentUri, root.title))
    }

    // A home-screen widget tap (docs/widgets.md). Folders and volumes open directly only with All
    // files access, which is what their tree URIs need; without it the tap lands on the storage
    // home, where the access card and the picker rows are.
    LaunchedEffect(widgetDestination) {
        val destination = widgetDestination ?: return@LaunchedEffect
        // Whatever was on screen before (another pane, a collection, a search) belongs to the last
        // visit, not to this tap.
        pane = null
        collection = null
        query = ""
        searchRecursive = false
        clearSelection()
        fun showHome() {
            activeTabId = null
            homeRefreshKey += 1
            shell.closeAll()
        }
        when (destination) {
            WidgetDestination.Home -> showHome()
            // Recovery and the recycle bin are rows of the places list now, shown in the pane.
            WidgetDestination.Recovery -> {
                pane = PlaceKind.RECOVERY
                shell.closeAll()
            }
            WidgetDestination.RecycleBin -> {
                pane = PlaceKind.RECYCLE_BIN
                shell.closeAll()
            }
            is WidgetDestination.Folder -> {
                val label = SafStorageProvider.STANDARD_DIRECTORIES
                    .firstOrNull { it.second == destination.directory }?.first
                if (label != null && FullAccessPermission.isGranted()) {
                    val rootId = FylzFilesDocumentsProvider.PRIMARY_ROOT_ID
                    openTabAt(
                        FylzFilesDocumentsProvider.treeUri(rootId, destination.directory),
                        FolderLocation(FylzFilesDocumentsProvider.documentUri(rootId, destination.directory), label),
                    )
                    shell.closeAll()
                } else {
                    showHome()
                }
            }
            is WidgetDestination.Volume -> {
                val volume = withContext(Dispatchers.IO) {
                    FylzFilesDocumentsProvider.discoverVolumes(context.applicationContext)
                        .firstOrNull { it.rootId == destination.rootId }
                }
                if (volume != null && FullAccessPermission.isGranted()) {
                    openTabAt(
                        FylzFilesDocumentsProvider.treeUri(volume.rootId),
                        FolderLocation(FylzFilesDocumentsProvider.documentUri(volume.rootId), volume.title),
                    )
                    shell.closeAll()
                } else {
                    showHome()
                }
            }
        }
        onWidgetDestinationHandled()
    }

    val rootPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            repository.persistTreePermission(uri)
            scope.launch {
                runCatching { repository.rootLocation(uri) }
                    .onSuccess { root ->
                        openTabAt(uri, root)
                        homeRefreshKey += 1
                    }
                    .onFailure { toast(it.message ?: "Unable to open folder") }
            }
        }
    }

    val restoreFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        val itemId = pendingRestoreId
        pendingRestoreId = null
        if (folder == null || itemId == null) return@rememberLauncherForActivityResult
        repository.persistTreePermission(folder)
        scope.launch {
            runCatching {
                operationRunner.run(FileOperationType.RESTORE, "Restoring") {
                    recycleBin.restore(itemId, folder, ConflictPolicy.KEEP_BOTH)
                }.await()
            }.onSuccess { refresh() }.onFailure { toast(it.message ?: "Restore failed") }
        }
    }

    val destinationPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { destination ->
        val action = pendingDestinationAction
        pendingDestinationAction = null
        if (destination == null || action == null) return@rememberLauncherForActivityResult
        repository.persistTreePermission(destination)
        val sources = selectedEntries.map { it.uri }
        val archiveUri = pendingArchiveUri
        val archivePassword = extractPassword.takeIf { it.isNotEmpty() }?.toCharArray()
        // Runs on the app-scoped OperationRunner (P0.5, A3): this launch only awaits the result
        // to update UI state on completion, so rotating away mid-copy never cancels the copy.
        scope.launch {
            runCatching {
                when (action) {
                    PendingDestinationAction.COPY -> operationRunner.run(FileOperationType.COPY, "Copying") { report ->
                        fileOperations.copy(sources, destination, ConflictPolicy.KEEP_BOTH) { progress ->
                            report(progress.toOperationProgress("Copying"))
                        }
                    }
                    PendingDestinationAction.MOVE -> operationRunner.run(FileOperationType.MOVE, "Moving") { report ->
                        fileOperations.move(sources, destination, ConflictPolicy.KEEP_BOTH) { progress ->
                            report(progress.toOperationProgress("Moving"))
                        }
                    }
                    PendingDestinationAction.EXTRACT -> operationRunner.run(FileOperationType.EXTRACT, "Extracting") {
                        archiveService.extractZip(
                            archiveUri = archiveUri ?: error("Choose an archive."),
                            destinationTreeUri = destination,
                            password = archivePassword,
                        )
                    }
                }.await()
            }.onSuccess {
                toast(
                    when (action) {
                        PendingDestinationAction.COPY -> "Copied"
                        PendingDestinationAction.MOVE -> "Moved"
                        PendingDestinationAction.EXTRACT -> "Extracted"
                    },
                )
                clearSelection()
                pendingArchiveUri = null
                extractPassword = ""
                refresh()
            }.onFailure { toast(it.message ?: "Operation failed") }
        }
    }

    val archiveCreator = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { destination ->
        if (destination != null && selectedEntries.isNotEmpty()) {
            val sources = selectedEntries.map { it.uri }
            scope.launch {
                runCatching {
                    operationRunner.run(FileOperationType.ARCHIVE, "Creating archive") {
                        archiveService.createZip(sources, destination)
                    }.await()
                }.onSuccess {
                    toast("Archive created")
                    clearSelection()
                    refresh()
                }.onFailure { toast(it.message ?: "Unable to create archive") }
            }
        }
    }

    // Destination for PDF page extraction / merge. Kept separate from archiveCreator so the two
    // flows cannot ever write into each other's target.
    val pdfOutputCreator = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { destination ->
        val pages = pendingPdfPages
        val mergeSources = selectedEntries.filter { it.kind == EntryKind.PDF }.map { it.uri }
        val merge = pendingPdfMerge
        val ocr = pendingPdfOcr
        pendingPdfPages = emptyList()
        pendingPdfMerge = false
        if (destination == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                operationRunner.run(FileOperationType.PDF, if (merge) "Merging PDF" else "Writing PDF") { report ->
                    if (merge) {
                        pdfTools.merge(
                            sources = mergeSources,
                            outputUri = destination,
                            searchableOcr = ocr,
                        ) { done, total ->
                            report(OperationProgress(label = "Merging page $done of $total", itemIndex = done, itemCount = total))
                        }
                    } else {
                        pdfTools.exportPages(
                            pages = pages,
                            outputUri = destination,
                            searchableOcr = ocr,
                        ) { done, total ->
                            report(OperationProgress(label = "Writing page $done of $total", itemIndex = done, itemCount = total))
                        }
                    }
                }.await()
            }.onSuccess {
                toast("PDF written")
                refresh()
            }.onFailure { toast(it.message ?: "The PDF operation failed") }
        }
    }

    val scannerOptions = remember {
        GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(100)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
            )
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
    }
    val scanner = remember { GmsDocumentScanning.getClient(scannerOptions) }
    val scannerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
        val pdfUri = scan?.pdf?.uri ?: return@rememberLauncherForActivityResult
        val folder = activeTab?.current ?: return@rememberLauncherForActivityResult
        scope.launch {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            runCatching {
                val destination = repository.createFile(folder.uri, "Scan-$stamp.pdf", "application/pdf")
                repository.copyStream(pdfUri, destination)
            }.onSuccess {
                toast("Scan saved")
                refresh()
            }.onFailure { toast(it.message ?: "Unable to save scan") }
        }
    }

    fun startScan() {
        val host = activity ?: run {
            toast("Scanner requires an Android activity")
            return
        }
        scanner.getStartScanIntent(host)
            .addOnSuccessListener { sender ->
                scannerLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
            .addOnFailureListener { toast(it.message ?: "Scanner is unavailable") }
    }

    // Restore previously OPENED subtrees as tabs (P0.10) -- not every persisted grant, since a
    // one-off copy/move/extract destination, backup folder or index folder also persists a grant
    // without ever being something the user meant to browse. openTabsStore only ever gains an
    // entry through openTabAt, so this is exactly the set of tabs the user actually opened; a
    // grant the OS has since revoked is still filtered out here rather than restored broken.
    LaunchedEffect(Unit) {
        val livePermissions = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .mapTo(mutableSetOf()) { it.uri }
        openTabsStore.list()
            .filter { it in livePermissions }
            .take(MAX_RESTORED_TABS)
            .forEach { uri ->
                runCatching { repository.rootLocation(uri) }.getOrNull()?.let { root ->
                    val tab = FolderTab(treeUri = uri, locations = listOf(root))
                    tabs += tab
                }
            }
    }

    // Older recycle bins (made before Fylz kept a leading dot in a folder name) for the active tree, if any -- excluded from
    // browsing and search exactly like .fylz-trash, until tidied with the action in the recycle
    // bin pane. Nothing about them happens automatically.
    LaunchedEffect(activeTab?.treeUri, refreshKey) {
        val tab = activeTab
        legacyBinNames = if (tab == null) {
            emptySet()
        } else {
            runCatching { recycleBin.legacyRecycleFolderNames(tab.treeUri) }.getOrDefault(emptySet())
        }
    }

    // Recursive search. Cancelled and restarted whenever the query, scope or folder changes --
    // LaunchedEffect's own cancellation is what makes an in-flight walk stop, and the engine
    // checks for it at every folder and every entry.
    LaunchedEffect(query, searchRecursive, activeTab?.current?.uri, refreshKey, legacyBinNames) {
        val tab = activeTab
        if (!searchRecursive || query.isBlank() || tab == null) {
            searchProgress = null
            return@LaunchedEffect
        }
        val parsed = SearchQuery.parse(query)
        if (parsed.isEmpty) {
            searchProgress = null
            return@LaunchedEffect
        }
        searchProgress = SearchProgress(emptyList(), 0, 0, complete = false)
        searchEngine
            .search(
                tab.treeUri, tab.current.uri, tab.current.name, parsed,
                // A collection is the whole of one kind on the device, so it gets a far deeper
                // cap than a typed search, which is a list of matches to skim.
                maxResults = if (collection != null) COLLECTION_MAX_RESULTS else RecursiveSearchEngine.DEFAULT_MAX_RESULTS,
                excludedDirectoryNames = legacyBinNames,
            )
            .collectLatest { searchProgress = it }
    }

    LaunchedEffect(activeTab?.current?.uri, refreshKey, legacyBinNames) {
        clearSelection()
        // A copy finishing in the background refreshes the folder; that must not close an editor
        // with unsaved text in it.
        val unsaved = previewText?.let { it != editorValue } == true && previewEncodingOk && !previewTruncated
        if (!unsaved) {
            focusedEntry = null
            previewText = null
        }
        if (activeTab == null) {
            entries = emptyList()
            return@LaunchedEffect
        }
        loading = true
        runCatching { repository.listChildren(activeTab.treeUri, activeTab.current.uri) }
            .onSuccess {
                entries = it.filterNot { item ->
                    item.name == ".fylz-trash" || item.name in legacyBinNames || isStagingName(item.name)
                }
            }
            .onFailure { toast(it.message ?: "Unable to read folder") }
        loading = false
    }

    LaunchedEffect(focusedEntry?.uri) {
        previewText = null
        previewTruncated = false
        previewEncodingOk = true
        previewHasBom = false
        previewKind = null
        editorValue = ""
        val entry = focusedEntry ?: return@LaunchedEffect
        // `.ts` is TypeScript source or an MPEG transport stream depending on what is in it;
        // resolvePreviewKind looks inside rather than trusting the extension.
        val kind = resolvePreviewKind(entry, context.contentResolver)
        previewKind = kind
        if (!FileType.isTextPreviewable(kind)) return@LaunchedEffect
        previewLoading = true
        runCatching { repository.readText(entry.uri) }
            .onSuccess {
                previewText = it.value
                previewTruncated = it.truncated
                previewEncodingOk = it.encodingOk
                previewHasBom = it.hasBom
                editorValue = it.value
            }
            .onFailure {
                previewText = it.message ?: "Unable to preview"
                // What is on screen is an error message, not the file: it must never be saved back.
                previewEncodingOk = false
            }
        previewLoading = false
    }

    fun openExternal(entry: FileEntry) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(entry.uri, entry.mimeType)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        }.onFailure { toast("No app can open this file") }
    }

    // Text typed into the editor that is not in the file yet.
    val editorDirty = previewKind?.let(FileType::isEditable) == true &&
        !previewLoading && !previewTruncated && previewEncodingOk &&
        previewText != null && editorValue != previewText

    /** Runs [action] at once, or after the user agrees to lose the text they have not saved. */
    fun leavingEditor(action: () -> Unit) {
        if (editorDirty) discardEdits = action else action()
    }

    /** Saves the editor's text. [onSaved] runs only once the write has been read back and verified. */
    fun saveEditorText(onSaved: () -> Unit = {}) {
        val entry = focusedEntry ?: return
        val text = editorValue
        scope.launch {
            when (val result = repository.writeText(entry.uri, text, hasBom = previewHasBom)) {
                is SaveResult.Success -> {
                    if (focusedEntry?.uri == entry.uri) previewText = text
                    toast("Saved")
                    onSaved()
                }
                is SaveResult.Failed -> toast(result.message)
            }
        }
    }

    // Opening a folder goes into it; opening a file hands it to the app that handles it. It no
    // longer previews and selects as a side effect: that is what made a plain tap feel wrong.
    fun openEntry(entry: FileEntry) {
        if (entry.isDirectory) {
            val tab = activeTab ?: return
            val index = tabs.indexOfFirst { it.id == tab.id }
            if (index >= 0) {
                tabs[index] = tab.copy(locations = tab.locations + FolderLocation(entry.uri, entry.name))
            }
        } else {
            openExternal(entry)
        }
    }

    fun toggleSelected(entry: FileEntry) {
        selectedUris = if (entry.uri in selectedUris) selectedUris - entry.uri else selectedUris + entry.uri
    }

    // The quick-preview card. [select] also adds the file to the selection and starts selecting.
    fun peek(entry: FileEntry, select: Boolean) {
        focusedEntry = entry
        if (select) {
            selecting = true
            selectedUris = selectedUris + entry.uri
        }
    }

    fun onItemGesture(entry: FileEntry, gesture: ItemGesture) {
        when (TapPolicy.actionFor(gesture, selecting, tapToPreview, entry.isDirectory)) {
            ItemAction.OPEN -> if (entry.isDirectory) leavingEditor { openEntry(entry) } else openEntry(entry)
            ItemAction.QUICK_PREVIEW -> leavingEditor { peek(entry, select = false) }
            ItemAction.PREVIEW_AND_SELECT -> leavingEditor { peek(entry, select = true) }
            ItemAction.TOGGLE_SELECT -> toggleSelected(entry)
            ItemAction.BEGIN_SELECTION -> {
                selecting = true
                selectedUris = selectedUris + entry.uri
            }
        }
    }

    fun copyToClipboard(mode: ClipboardMode) {
        val tab = activeTab ?: return
        if (selectedEntries.isEmpty()) return
        // A recursive-search hit lives in some folder other than the one on screen, so only
        // claim a source folder when the listing really is this folder's own.
        val folderOnScreen = tab.current.uri
            .takeUnless { searchRecursive && query.isNotBlank() }
            ?.let { runCatching { DocumentsContract.getDocumentId(it) }.getOrNull() }
        val items = selectedEntries.mapNotNull { entry ->
            val id = runCatching { DocumentsContract.getDocumentId(entry.uri) }.getOrNull() ?: return@mapNotNull null
            ClipItem(entry.uri, entry.name, entry.isDirectory, id, folderOnScreen)
        }
        if (items.isEmpty()) {
            toast("Those items cannot be put on the clipboard")
            return
        }
        clipboard = FileClipboard(mode, items)
        clearSelection()
        toast(if (mode == ClipboardMode.CUT) "Cut ${clipboard?.label}" else "Copied ${clipboard?.label}")
    }

    fun paste() {
        val tab = activeTab ?: run { toast("Open a folder to paste into"); return }
        val clip = clipboard ?: return
        val destinationId = runCatching { DocumentsContract.getDocumentId(tab.current.uri) }.getOrNull()
            ?: run { toast("This folder cannot be pasted into"); return }
        val plan = ClipboardPolicy.plan(clip, destinationId)
        if (plan.isEmpty) {
            toast(plan.blocked.firstOrNull()?.second ?: "Already in this folder")
            return
        }
        val sources = plan.transfer.map { it.uri }
        val destination = tab.current.uri
        scope.launch {
            runCatching {
                // Keep-both: pasting never overwrites. Copying into the folder it came from
                // therefore yields "name (2)", which is how a file is duplicated.
                if (clip.mode == ClipboardMode.CUT) {
                    operationRunner.run(FileOperationType.MOVE, "Moving") { report ->
                        fileOperations.move(sources, destination, ConflictPolicy.KEEP_BOTH) { progress ->
                            report(progress.toOperationProgress("Moving"))
                        }
                    }
                } else {
                    operationRunner.run(FileOperationType.COPY, "Copying") { report ->
                        fileOperations.copy(sources, destination, ConflictPolicy.KEEP_BOTH) { progress ->
                            report(progress.toOperationProgress("Copying"))
                        }
                    }
                }.await()
            }.onSuccess {
                val note = if (plan.blocked.isEmpty()) "" else "; ${plan.blocked.size} folder(s) cannot go into themselves"
                toast(ClipboardPolicy.resultMessage(clip.mode, plan.transfer.size, plan.alreadyHere.size) + note)
                // A cut is spent once it lands; a copy stays so it can be pasted again.
                if (clip.mode == ClipboardMode.CUT) clipboard = null
            }.onFailure { toast(it.message ?: "Paste failed") }
            refresh()
        }
    }

    fun recycleSelection() {
        val tab = activeTab ?: return
        val selection = selectedEntries
        if (selection.isEmpty()) return
        scope.launch {
            runCatching {
                operationRunner.run(FileOperationType.RECYCLE, "Moving to Recycle Bin") { report ->
                    val recycleRoot = recycleBin.recycleRootFor(tab.treeUri)
                    selection.forEachIndexed { index, entry ->
                        report(
                            OperationProgress(
                                label = "Moving ${entry.name} to Recycle Bin",
                                itemIndex = index + 1,
                                itemCount = selection.size,
                            ),
                        )
                        // A search result is rarely in the folder on screen, so its own parent is recorded
                        // where the document id tells; that is where Restore puts it back.
                        val parent = FylzFilesDocumentsProvider.parentDocumentUri(entry.uri)
                            ?: tab.current.uri.takeUnless { searchRecursive }
                        recycleBin.recycle(entry.uri, parent, recycleRoot.uri)
                    }
                }.await()
            }.onSuccess {
                toast("Moved to Recycle Bin")
                clearSelection()
                refresh()
            }.onFailure { toast(it.message ?: "Unable to recycle selection") }
        }
    }

    // The left rail's contents. Loaded the way the storage home surface loads them, so the rail
    // and the home screen can never disagree about what a "Downloads" is.
    val rootGroups by produceState(
        initialValue = emptyList<StorageRootGroup>(),
        key1 = homeRefreshKey,
    ) {
        value = runCatching {
            StorageAccess.available(context).flatMap { it.rootGroups(context) }
        }.getOrDefault(emptyList())
    }
    val places = remember(rootGroups) { CommonPlaces.build(rootGroups) }
    val largeFilesActive = searchRecursive && query == CommonPlaces.LARGE_FILES_QUERY
    // Large files or one of the landing screen's category searches.
    val launcherSearchActive = searchRecursive &&
        (query == CommonPlaces.LARGE_FILES_QUERY || LauncherCategory.entries.any { it.query == query })
    val railSelectedId = CommonPlaces.selectedId(
        places = places,
        activeTreeUri = activeTab?.treeUri?.toString(),
        largeFilesActive = largeFilesActive,
        activePaneId = pane?.let(CommonPlaces::paneId),
    )
    val folderFacts = remember(entries) { FolderFacts.from(entries) }
    val volumeLine = remember(activeTab?.treeUri, rootGroups) {
        LauncherModel.volumeFor(activeTab?.treeUri, rootGroups)?.let { volume ->
            val free = volume.availableBytes
            val total = volume.totalBytes
            if (free != null && total != null && total > 0) {
                "${formatStorageBytes(free)} free of ${formatStorageBytes(total)}"
            } else {
                null
            }
        }
    }

    // A recursive search over the device volume: "Large files" in the list, and the Documents /
    // Images / Videos / APKs tiles on the landing screen, are all this with a different query.
    fun openDeviceSearch(searchQuery: String, forCollection: LauncherCategory? = null) {
        val volume = CommonPlaces.largeFilesRoot(rootGroups)
        if (volume == null) {
            // Searching the whole device needs All files access; say so instead of doing nothing.
            toast("Allow All files access to search the whole device")
            return
        }
        pane = null
        openStorageRoot(volume)
        query = searchQuery
        searchRecursive = true
        collection = forCollection
    }

    fun openLargeFiles() = openDeviceSearch(CommonPlaces.LARGE_FILES_QUERY)

    fun openCollection(category: LauncherCategory) = openDeviceSearch(category.query, category)

    // Leaving a collection returns to the landing screen it was opened from.
    fun closeCollection() {
        collection = null
        query = ""
        searchRecursive = false
        activeTabId = null
        homeRefreshKey += 1
    }

    // Choosing a row of the places list. Turning the wheel onto a row IS choosing it (the rail
    // reports a settle as a selection), and the pane to the right follows: that is the point
    // of the list, so nothing here closes the room. The room is left the way it was entered.
    fun selectPlace(place: CommonPlace) {
        // Large files is a search, so leaving it must also clear the search — otherwise Downloads
        // would open filtered to files over 100 MB.
        if (place.kind != PlaceKind.LARGE_FILES && launcherSearchActive) {
            collection = null
            query = ""
            searchRecursive = false
        }
        when (place.kind) {
            PlaceKind.HOME -> {
                pane = null
                activeTabId = null
                homeRefreshKey += 1
            }
            PlaceKind.FOLDER -> {
                pane = null
                place.root?.let(::openStorageRoot)
            }
            PlaceKind.LARGE_FILES -> openLargeFiles()
            PlaceKind.RECYCLE_BIN, PlaceKind.RECOVERY, PlaceKind.SETTINGS -> pane = place.kind
        }
    }

    // Opening a folder puts it at the front of the launcher's Recent row.
    LaunchedEffect(activeTab?.id, activeTab?.current?.uri) {
        val tab = activeTab ?: return@LaunchedEffect
        recentFolders = recentStore.record(
            RecentFolder(tab.treeUri.toString(), tab.current.uri.toString(), tab.current.name),
        )
    }

    // Back closes an open room before it does anything else: a room is not a back-stack entry,
    // but Back is the gesture people reach for to leave one.
    // Back goes up a folder before it leaves the app. Registered first, so every handler below (the
    // places list, a pane, selecting, a collection, the preview card) still gets Back before it.
    BackHandler(enabled = (activeTab?.locations?.size ?: 0) > 1 && collection == null) { navigateUp() }
    BackHandler(enabled = !shell.atHome) { shell.closeAll() }
    // With the room closed, Back leaves a pane for the file view before it leaves the app.
    BackHandler(enabled = pane != null && shell.atHome) { pane = null }
    // Back ends selecting before anything else, the way Done does.
    BackHandler(enabled = selecting && pane == null) { clearSelection() }
    BackHandler(enabled = collection != null && !selecting && pane == null) { closeCollection() }

    Box(Modifier.fillMaxSize()) {
    SpatialShell(
        controller = shell,
        accentColor = MaterialTheme.colorScheme.primary,
        scrimColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        cardColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
        // The places list opens the reference's way: the content stays a large, lit, rounded
        // card on the right half of the window instead of shrinking to a band behind a scrim,
        // so moving the wheel visibly moves the pane that follows it.
        leftPark = LEFT_PARK,
        // The pane stays live while the places list is open: it scrolls, swipes and takes taps.
        // Its leading edge is the way back (as are Back and the menu glyph).
        leftParkInteractive = true,
        left = {
            PlacesRoom(
                places = places,
                selectedId = railSelectedId,
                onSelect = ::selectPlace,
                onMenu = { shell.closeAll() },
            )
        },
        // TOP = where you are in the folder tree, pulled DOWN over the file pane. The pane
        // shrinks into its own node on the tree (see FolderMorph). vProgress runs POSITIVE for
        // a TOP room, which is what the morph's stagger expects.
        top = {
            FileTreeRoom(
                trail = activeTab?.locations.orEmpty(),
                childFolders = entries.filter(FileEntry::isDirectory),
                facts = folderFacts,
                volumeLine = volumeLine,
                reveal = { shell.vProgress },
                onOpenAncestor = { index ->
                    val tab = activeTab
                    val at = tabs.indexOfFirst { it.id == tab?.id }
                    if (tab != null && at >= 0) {
                        tabs[at] = tab.copy(locations = tab.locations.take(index + 1))
                    }
                    shell.closeAll()
                },
                onOpenChild = { entry ->
                    openEntry(entry)
                    shell.closeAll()
                },
                onClose = { shell.closeAll() },
            )
        },
    ) {
    // Refresh is a shake, everywhere in the constellation. The pull-down space at the top of a
    // room belongs to the top-room reveal and no other gesture may claim it, so refresh moves
    // off the touch plane entirely — a deliberate shake needs no affordance, no instructional
    // copy, and competes with no scroll. The toolbar button stays for anyone who would rather
    // tap than shake.
    ShakeToRefresh(onShake = { refresh() })

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 900.dp
        // The pane to the right of the places list. It is keyed on the focused row, so moving the
        // wheel from Downloads to Pictures moves the pane too: it slides in the direction the
        // wheel turned and the old one fades away behind it.
        AnimatedContent(
            targetState = railSelectedId,
            transitionSpec = {
                val from = places.indexOfFirst { it.id == initialState }
                val to = places.indexOfFirst { it.id == targetState }
                val down = to >= from
                (
                    slideInVertically(tween(PANE_SLIDE_MS)) { height -> if (down) height / 6 else -height / 6 } +
                        fadeIn(tween(PANE_SLIDE_MS * 3 / 4))
                    ) togetherWith (
                    slideOutVertically(tween(PANE_SLIDE_MS)) { height -> if (down) -height / 6 else height / 6 } +
                        fadeOut(tween(PANE_SLIDE_MS / 2))
                    )
            },
            label = "pane",
        ) { shownId ->
        // Which pane this content is for comes from the row it animates to, not from the live
        // state: while the old pane slides out it must keep showing itself, not flip to the
        // content that is arriving.
        val shownPane = places.firstOrNull { it.id == shownId }?.kind
            ?.takeIf { it == PlaceKind.RECYCLE_BIN || it == PlaceKind.RECOVERY || it == PlaceKind.SETTINGS }
        if (shownPane != null) {
            PaneScaffold(onMenu = { shell.open(RoomEdge.LEFT) }) {
                when (shownPane) {
                    PlaceKind.RECYCLE_BIN -> RecycleBinPane(
                        legacyBinCount = legacyBinNames.size,
                        onTidyLegacyBins = {
                            val tab = activeTab
                            if (tab != null) scope.launch {
                                runCatching {
                                    recycleBin.legacyRecycleFolders(tab.treeUri).forEach { legacy ->
                                        recycleBin.tidyLegacyRecycleFolder(tab.treeUri, legacy)
                                    }
                                }
                                    .onSuccess { toast("Older recycle folders tidied"); refresh() }
                                    .onFailure { toast(it.message ?: "Unable to tidy the older recycle folders") }
                            }
                        },
                        records = recycleRecords,
                        onRestore = { id ->
                            scope.launch {
                                runCatching {
                                    operationRunner.run(FileOperationType.RESTORE, "Restoring") {
                                        recycleBin.restore(id, conflictPolicy = ConflictPolicy.KEEP_BOTH)
                                    }.await()
                                }
                                    .onSuccess { refresh() }
                                    .onFailure { failure ->
                                        if (failure is OriginalFolderGoneException) {
                                            toast("Its folder is gone. Choose where to put it.")
                                            pendingRestoreId = id
                                            restoreFolderPicker.launch(null)
                                        } else {
                                            toast(failure.message ?: "Restore failed")
                                        }
                                    }
                            }
                        },
                        onDelete = { record ->
                            permanentDeleteRequest = PermanentDeleteRequest(
                                itemCount = 1,
                                totalBytes = record.sizeBytes,
                                itemName = record.originalDisplayName,
                                onConfirmed = {
                                    scope.launch {
                                        runCatching { recycleBin.permanentlyDelete(record.itemId, confirmed = true) }
                                            .onFailure { toast(it.message ?: "Permanent deletion failed") }
                                    }
                                },
                            )
                        },
                        onEmptyBin = { records ->
                            permanentDeleteRequest = PermanentDeleteRequest(
                                itemCount = records.size,
                                totalBytes = totalKnownBytes(records.map { it.sizeBytes }),
                                onConfirmed = {
                                    scope.launch {
                                        val before = records.size
                                        runCatching { recycleBin.emptyBin(confirmed = true) }
                                            .onSuccess { deleted ->
                                                toast(
                                                    if (deleted < before) "${before - deleted} items could not be deleted"
                                                    else "Recycle bin emptied",
                                                )
                                            }
                                            .onFailure { toast(it.message ?: "Unable to empty the recycle bin") }
                                    }
                                },
                            )
                        },
                    )
                    PlaceKind.RECOVERY -> recoveryRoom()
                    PlaceKind.SETTINGS -> SettingsPane(
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        themeFile = themeFile,
                        onThemeFileChange = onThemeFileChange,
                        tapToPreview = tapToPreview,
                        onTapToPreviewChange = { tapToPreview = it; browserPrefs.tapToPreview = it },
                        perFolderView = perFolderView,
                        onPerFolderViewChange = { perFolderView = it; browserPrefs.perFolderView = it },
                        searchOnLeft = searchOnLeft,
                        onSearchOnLeftChange = { searchOnLeft = it; browserPrefs.searchOnLeft = it },
                        onAction = { action ->
                            when (action) {
                                ToolsAction.REMOTES -> remoteDialog = true
                                ToolsAction.TOOLS -> runCatching {
                                    context.startActivity(Intent(context, PostV1ToolsActivity::class.java))
                                }.onFailure { toast("Tools are unavailable on this build") }
                                ToolsAction.INDEX -> runCatching {
                                    context.startActivity(Intent(context, IndexManagerActivity::class.java))
                                }.onFailure { toast("The index manager is unavailable") }
                            }
                        },
                    )
                    else -> Unit
                }
            }
        } else Scaffold(
            topBar = {
                // The launcher has no title bar: just the glyph that opens the places list.
                if (activeTab == null) {
                    AppHeader(onMenu = { shell.open(RoomEdge.LEFT) })
                } else if (selecting) {
                    // Selecting replaces the title bar: Select All, how many, and Done.
                    SelectionTopBar(
                        count = selectedEntries.size,
                        allSelected = selectableEntries.isNotEmpty() && selectedEntries.size == selectableEntries.size,
                        onSelectAll = {
                            selectedUris = if (selectedEntries.size == selectableEntries.size) {
                                emptySet()
                            } else {
                                selectableEntries.map { it.uri }.toSet()
                            }
                        },
                        onDone = { clearSelection() },
                    )
                } else {
                    TopAppBar(
                        title = { Text(collection?.label ?: activeTab?.current?.name ?: "Fylz") },
                        // The reference's header glyph. It opens the places rail, the same room an
                        // edge swipe opens, and is the only chrome the rail has.
                        navigationIcon = {
                            IconButton(onClick = { shell.open(RoomEdge.LEFT) }) {
                                Icon(Icons.Outlined.Menu, contentDescription = "Places")
                            }
                        },
                        // One menu holds everything that acts on this folder or changes how it is
                        // shown, grouped: what to do, how to view, how to order, then extras. The
                        // bar used to carry a view toggle, a refresh and a sort button as well,
                        // which left three loose icons and a menu that did not say where
                        // anything lived.
                        actions = {
                            Box {
                                IconButton(onClick = { moreExpanded = true }) {
                                    Icon(Icons.Outlined.MoreVert, contentDescription = "Menu")
                                }
                                DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Select") },
                                        leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) },
                                        enabled = entries.isNotEmpty() || collection != null,
                                        onClick = { moreExpanded = false; selecting = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("New folder") },
                                        leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) },
                                        onClick = { moreExpanded = false; createDialog = "folder" },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("New text file") },
                                        leadingIcon = { Icon(Icons.Outlined.TextSnippet, null) },
                                        onClick = { moreExpanded = false; createDialog = "file" },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(clipboard?.let { "Paste ${it.label}" } ?: "Paste") },
                                        leadingIcon = { Icon(Icons.Outlined.ContentPaste, null) },
                                        enabled = clipboard != null && !loading && runningOperations.isEmpty(),
                                        onClick = { moreExpanded = false; paste() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Scan to PDF") },
                                        leadingIcon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                                        onClick = { moreExpanded = false; startScan() },
                                    )
                                    HorizontalDivider()
                                    DetailLadder.rungs.map { it to DetailLadder.label(it) }.forEach { (mode, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            leadingIcon = {
                                                if (viewMode == mode) Icon(Icons.Outlined.Check, null)
                                                else Spacer(Modifier.size(24.dp))
                                            },
                                            onClick = { moreExpanded = false; changeView(mode = mode) },
                                        )
                                    }
                                    HorizontalDivider()
                                    SortField.entries.forEach { field ->
                                        val active = sortSpec.field == field
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(field.label)
                                                    // Direction is spelled out: colour or a lone tick
                                                    // must not be the only carrier of state.
                                                    if (active) {
                                                        Text(
                                                            sortSpec.direction.label,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            },
                                            leadingIcon = {
                                                if (active) Icon(Icons.Outlined.Check, null)
                                                else Spacer(Modifier.size(24.dp))
                                            },
                                            onClick = { moreExpanded = false; changeView(sort = sortSpec.withField(field)) },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.browser_sort_folders_first)) },
                                        leadingIcon = {
                                            if (sortSpec.foldersFirst) Icon(Icons.Outlined.Check, null)
                                            else Spacer(Modifier.size(24.dp))
                                        },
                                        onClick = { moreExpanded = false; changeView(sort = sortSpec.copy(foldersFirst = !sortSpec.foldersFirst)) },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Remember view for each folder") },
                                        leadingIcon = {
                                            if (perFolderView) Icon(Icons.Outlined.Check, null)
                                            else Spacer(Modifier.size(24.dp))
                                        },
                                        onClick = {
                                            moreExpanded = false
                                            perFolderView = !perFolderView
                                            browserPrefs.perFolderView = perFolderView
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Refresh") },
                                        leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                                        onClick = { moreExpanded = false; refresh() },
                                    )
                                    // Recycle Bin, Remotes, WebDAV, Tools, the index manager and the
                                    // theme toggle live in the right room: they are the app's own
                                    // tools, not actions on this folder.
                                DropdownMenuItem(
                                    text = { Text("Find duplicates") },
                                    enabled = entries.count { !it.isDirectory } > 1,
                                    onClick = {
                                        moreExpanded = false
                                        scope.launch {
                                            loading = true
                                            runCatching { fileTools.findDuplicates(entries.filterNot { it.isDirectory }.map { it.uri }) }
                                                .onSuccess { groups ->
                                                    val names = entries.associate { it.uri to it.name }
                                                    resultDialog = "Duplicate files" to if (groups.isEmpty()) {
                                                        "No duplicate files found in this folder."
                                                    } else {
                                                        groups.joinToString("\n\n") { group ->
                                                            "${group.items.size} files · ${formatBytes(group.sizeBytes)}\n${group.items.joinToString("\n") { names[it] ?: it.toString() }}"
                                                        }
                                                    }
                                                }
                                                .onFailure { toast(it.message ?: "Duplicate scan failed") }
                                            loading = false
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("AI organize proposal") },
                                    enabled = focusedEntry != null,
                                    onClick = { moreExpanded = false; aiDialog = true },
                                )
                                }
                            }
                        },
                    )
                }
            },
            bottomBar = {
                val held = clipboard
                if (selectedEntries.isEmpty() && held != null && activeTab != null) {
                    PasteBar(
                        clipboard = held,
                        busy = loading || runningOperations.any { it.type == FileOperationType.COPY || it.type == FileOperationType.MOVE },
                        onPaste = ::paste,
                        onClear = { clipboard = null },
                    )
                }
                if (selectedEntries.isNotEmpty()) {
                    SelectionActionBar(
                        count = selectedEntries.size,
                        onClipCut = { copyToClipboard(ClipboardMode.CUT) },
                        onClipCopy = { copyToClipboard(ClipboardMode.COPY) },
                        canRename = selectedEntries.size == 1,
                        // Search results and collections come from many folders; a numbered rename
                        // checks for clashes in one, so it is offered only inside a folder.
                        canBatchRename = collection == null && !(searchRecursive && query.isNotBlank()),
                        canExtract = selectedEntries.size == 1 &&
                            selectedEntries.first().kind == EntryKind.ARCHIVE &&
                            isZipFamilyArchive(selectedEntries.first().name),
                        canPdfTools = selectedEntries.isNotEmpty() &&
                            selectedEntries.all { it.kind == EntryKind.PDF },
                        onPdfTools = { pdfDialog = true },
                        onCopy = { pendingDestinationAction = PendingDestinationAction.COPY; destinationPicker.launch(null) },
                        onMove = { pendingDestinationAction = PendingDestinationAction.MOVE; destinationPicker.launch(null) },
                        onRecycle = ::recycleSelection,
                        onRename = { renameDialog = true },
                        onTags = { tagDialog = true },
                        onArchive = { archiveCreator.launch("Fylz-${System.currentTimeMillis()}.zip") },
                        onExtract = {
                            val archiveUri = selectedEntries.first().uri
                            pendingArchiveUri = archiveUri
                            extractPassword = ""
                            scope.launch {
                                val encrypted = runCatching { archiveService.inspectZip(archiveUri).encrypted }
                                    .getOrDefault(false)
                                if (encrypted) {
                                    extractPasswordDialog = true
                                } else {
                                    pendingDestinationAction = PendingDestinationAction.EXTRACT
                                    destinationPicker.launch(null)
                                }
                            }
                        },
                        onBatchRename = { batchRenameDialog = true },
                        onShare = {
                            val uris = ArrayList(selectedEntries.map { it.uri })
                            val intent = if (uris.size == 1) {
                                Intent(Intent.ACTION_SEND)
                                    .setType(selectedEntries.first().mimeType)
                                    .putExtra(Intent.EXTRA_STREAM, uris.first())
                            } else {
                                Intent(Intent.ACTION_SEND_MULTIPLE)
                                    .setType("*/*")
                                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                            }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            runCatching { context.startActivity(Intent.createChooser(intent, "Share files")) }
                        },
                        onClear = { clearSelection() },
                    )
                }
            },
        ) { padding ->
            // The numbered workspace chips are gone. They were a second navigation surface
            // stacked above the first, they floated out of alignment on device, and every open
            // location they listed is now a row in the left room — where switching between them
            // is the same gesture as everything else in the app.
            Column(Modifier.fillMaxSize().padding(padding)) {
                Row(Modifier.weight(1f)) {
                    if (wide) {
                        LibraryRail(
                            activeTab = activeTab,
                            favorites = library.favorites(),
                            onOpenFavorite = { favorite ->
                                val tree = runCatching {
                                    DocumentsContract.buildTreeDocumentUri(
                                        favorite.uri.authority,
                                        DocumentsContract.getTreeDocumentId(favorite.uri),
                                    )
                                }.getOrNull()
                                if (tree != null) openTabAt(tree, FolderLocation(favorite.uri, favorite.name))
                            },
                            onToggleFavorite = {
                                activeTab?.let { tab ->
                                    library.toggleFavorite(tab.current.uri, tab.current.name)
                                    refresh()
                                }
                            },
                            onOpenRoot = {
                                // Same as choosing Home in the places list: a launcher search must not
                                // follow the user into the next folder they open.
                                if (launcherSearchActive) {
                                    collection = null
                                    query = ""
                                    searchRecursive = false
                                }
                                pane = null
                                activeTabId = null
                                homeRefreshKey += 1
                            },
                            onRecycle = { pane = PlaceKind.RECYCLE_BIN },
                            modifier = Modifier.width(210.dp).fillMaxHeight(),
                        )
                        HorizontalDivider(Modifier.width(1.dp).fillMaxHeight())
                    }
                    FileBrowser(
                        activeTab = activeTab,
                        entries = visibleEntries,
                        searchHits = searchHits,
                        searchProgress = searchProgress,
                        searchRecursive = searchRecursive,
                        onSearchRecursiveChange = { searchRecursive = it },
                        sortSpec = sortSpec,
                        selecting = selecting,
                        selectedUris = selectedUris,
                        focusedEntry = focusedEntry,
                        query = query,
                        viewMode = viewMode,
                        onDetailRungs = { rungs -> changeView(mode = DetailLadder.stepped(viewMode, rungs)) },
                        loadFolderPreview = folderPreviewLoader,
                        loading = loading,
                        runningOperations = runningOperations,
                        onCancelOperation = operationRunner::cancel,
                        onOpenStorageRoot = ::openStorageRoot,
                        onPickFolder = { root -> rootPicker.launch(root?.initialUri) },
                        onOpenRemotes = { remoteDialog = true },
                        homeRefreshKey = homeRefreshKey,
                        recents = recentFolders,
                        onOpenRecent = { recent ->
                            openTabAt(
                                Uri.parse(recent.treeUri),
                                FolderLocation(Uri.parse(recent.folderUri), recent.name),
                            )
                        },
                        onOpenCollection = ::openCollection,
                        collection = collection,
                        onOpenStorageManagement = { pane = PlaceKind.RECOVERY },
                        onOpenRecycleBin = { pane = PlaceKind.RECYCLE_BIN },
                        recycleCount = recycleRecords.size,
                        shredding = shredding,
                        onShredAll = {
                            if (!shredding) {
                                shredding = true
                                scope.launch {
                                    // The caller has already asked the user to confirm. One failure
                                    // does not stop the rest; the failures are counted and reported.
                                    var failed = 0
                                    try {
                                        recycleBin.records().forEach { record ->
                                            try {
                                                recycleBin.permanentlyDelete(record.itemId, confirmed = true)
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                failed += 1
                                            }
                                        }
                                        if (failed > 0) toast("$failed items could not be deleted")
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        // Reading the bin itself failed; nothing was shredded.
                                        toast(e.message ?: "Could not read the recycle bin")
                                    } finally {
                                        shredding = false
                                    }
                                }
                            }
                        },
                        onQueryChange = { query = it },
                        onNavigateUp = { navigateUp() },
                        searchOnLeft = searchOnLeft,
                        onSearchSideChange = { searchOnLeft = it; browserPrefs.searchOnLeft = it },
                        onItemGesture = ::onItemGesture,
                        cutUris = clipboard?.takeIf { it.mode == ClipboardMode.CUT }
                            ?.items?.map { it.uri }?.toSet().orEmpty(),
                        listState = listState,
                        gridState = gridState,
                        modifier = Modifier.weight(1f),
                    )
                    if (wide && previewMode == PreviewMode.DOCKED) {
                        HorizontalDivider(Modifier.width(1.dp).fillMaxHeight())
                        Column(Modifier.width(380.dp).fillMaxHeight()) {
                        focusedEntry?.let { entry ->
                            QuickPreviewBar(
                                entry = entry,
                                selected = entry.uri in selectedUris,
                                onOpen = { openExternal(entry) },
                                onToggleSelect = { selecting = true; toggleSelected(entry) },
                                onClose = { focusedEntry = null },
                            )
                        }
                        PreviewPane(
                            entry = focusedEntry,
                            textContent = previewText,
                            textTruncated = previewTruncated,
                            textEncodingOk = previewEncodingOk,
                            loading = previewLoading,
                            editorValue = editorValue,
                            onEditorValueChange = { editorValue = it },
                            onSave = { saveEditorText() },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        }
                    }
                }
            }
        }
        }

        if (!wide && previewMode != PreviewMode.HIDDEN) {
            focusedEntry?.let { entry ->
                var editingPreview by remember(entry.uri) { mutableStateOf(false) }
                // Skip in the media controls: the neighbouring video or track of the same kind in this folder.
                val siblings = remember(entry.uri, visibleEntries) {
                    if (entry.kind == EntryKind.VIDEO || entry.kind == EntryKind.AUDIO) visibleEntries.filter { it.kind == entry.kind } else emptyList()
                }
                val at = siblings.indexOfFirst { it.uri == entry.uri }
                QuickPreviewCard(
                    entry = entry,
                    selected = entry.uri in selectedUris,
                    // Only what was read whole and decoded cleanly can be saved without losing data.
                    editable = previewKind?.let(FileType::isEditable) == true && !previewLoading && !previewTruncated && previewEncodingOk,
                    editing = editingPreview,
                    isFolder = entry.isDirectory,
                    onToggleEdit = { editingPreview = !editingPreview },
                    onSave = { saveEditorText() },
                    onOpen = { if (entry.isDirectory) { focusedEntry = null; openEntry(entry) } else openExternal(entry) },
                    onToggleSelect = { selecting = true; toggleSelected(entry) },
                    onClose = { leavingEditor { focusedEntry = null } },
                ) {
                    if (entry.isDirectory) {
                        FolderPreviewBody(entry, folderChildrenLoader, onPreview = { peek(it, select = false) })
                    } else {
                        PreviewPane(
                            entry = entry,
                            textContent = previewText,
                            textTruncated = previewTruncated,
                            textEncodingOk = previewEncodingOk,
                            loading = previewLoading,
                            editorValue = editorValue,
                            onEditorValueChange = { editorValue = it },
                            onSave = { saveEditorText() },
                            modifier = Modifier.fillMaxSize(),
                            embedded = true,
                            editing = editingPreview,
                            onPreviousMedia = siblings.getOrNull(at - 1)?.takeIf { at > 0 }?.let { prev -> { peek(prev, select = false) } },
                            onNextMedia = siblings.getOrNull(at + 1)?.takeIf { at >= 0 }?.let { next -> { peek(next, select = false) } },
                        )
                    }
                }
            }
        }
    }
    }
    // The cards before and after the focused one, peeking above and below the parked card and
    // sliding with the wheel. They live above the shell because the shell leaves no room for
    // them: its left room is narrowed to the part of the window the card leaves.
    PeekCards(
        count = places.size,
        focusedIndex = places.indexOfFirst { it.id == railSelectedId }.coerceAtLeast(0),
        openness = { shell.hProgress },
    )
    }

    createDialog?.let { kind ->
        NameDialog(
            title = if (kind == "folder") "New folder" else "New text file",
            initial = if (kind == "folder") "New folder" else "Untitled.txt",
            onDismiss = { createDialog = null },
            onConfirm = { name ->
                createDialog = null
                activeTab?.current?.uri?.let { parent ->
                    scope.launch {
                        runCatching {
                            if (kind == "folder") repository.createDirectory(parent, name)
                            else repository.createFile(parent, name, "text/plain")
                        }.onSuccess { refresh() }.onFailure { toast(it.message ?: "Unable to create item") }
                    }
                }
            },
        )
    }

    if (renameDialog) {
        NameDialog(
            title = "Rename",
            initial = selectedEntries.singleOrNull()?.name.orEmpty(),
            onDismiss = { renameDialog = false },
            onConfirm = { name ->
                renameDialog = false
                selectedEntries.singleOrNull()?.let { entry ->
                    scope.launch {
                        runCatching { repository.rename(entry.uri, name) }
                            .onSuccess { clearSelection(); refresh() }
                            .onFailure { toast(it.message ?: "Unable to rename") }
                    }
                }
            },
        )
    }

    if (tagDialog) {
        TagDialog(
            initial = selectedEntries.firstOrNull()?.let { library.tags(it.uri).joinToString(", ") }.orEmpty(),
            onDismiss = { tagDialog = false },
            onConfirm = { tags ->
                selectedEntries.forEach { library.setTags(it.uri, tags.split(',')) }
                tagDialog = false
                toast("Tags saved")
            },
        )
    }

    if (batchRenameDialog) {
        // Numbered in the order the folder shows them, whatever order they were ticked in.
        val renameSelection = visibleEntries.filter { it.uri in selectedUris }.map { it.uri to it.name }
        BatchRenameDialog(
            selection = renameSelection,
            planPreview = { prefix -> fileTools.planBatchRename(renameSelection, prefix) },
            onDismiss = { batchRenameDialog = false },
            onConfirm = { prefix ->
                batchRenameDialog = false
                val tab = activeTab
                if (tab == null) {
                    toast("No folder is open")
                } else {
                    scope.launch {
                        runCatching {
                            val plans = fileTools.planBatchRename(renameSelection, prefix)
                            fileTools.executeBatchRename(tab.current.uri, plans)
                        }
                            .onSuccess { clearSelection(); refresh() }
                            .onFailure { toast(it.message ?: "Batch rename failed") }
                    }
                }
            },
        )
    }

    discardEdits?.let { proceed ->
        AlertDialog(
            onDismissRequest = { discardEdits = null },
            title = { Text("Discard your changes?") },
            text = { Text("${focusedEntry?.name.orEmpty()} has changes that are not saved.") },
            confirmButton = {
                TextButton(onClick = { discardEdits = null; proceed() }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { discardEdits = null }) { Text("Keep editing") } },
        )
    }

    permanentDeleteRequest?.let { request ->
        PermanentDeleteConfirmationDialog(
            itemCount = request.itemCount,
            totalBytes = request.totalBytes,
            itemName = request.itemName,
            onDismiss = { permanentDeleteRequest = null },
            onConfirm = {
                permanentDeleteRequest = null
                request.onConfirmed()
            },
        )
    }

    resultDialog?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { resultDialog = null },
            title = { Text(title) },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { resultDialog = null }) { Text("Done") } },
        )
    }

    if (extractPasswordDialog) {
        AlertDialog(
            onDismissRequest = { extractPasswordDialog = false; pendingArchiveUri = null },
            title = { Text("Archive password") },
            text = {
                PasswordField(
                    value = extractPassword,
                    onValueChange = { extractPassword = it },
                    label = "Password",
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        extractPasswordDialog = false
                        pendingDestinationAction = PendingDestinationAction.EXTRACT
                        destinationPicker.launch(null)
                    },
                    enabled = extractPassword.isNotEmpty(),
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { extractPasswordDialog = false; pendingArchiveUri = null }) { Text("Cancel") }
            },
        )
    }

    if (aiDialog) {
        AiDialog(
            entry = focusedEntry,
            onDismiss = { aiDialog = false },
            onRun = { endpoint, model, key, approved ->
                val entry = focusedEntry ?: return@AiDialog
                aiDialog = false
                scope.launch {
                    runCatching {
                        aiVault.save("custom", key.toCharArray())
                        val text = if (FileType.isTextPreviewable(entry.kind)) previewText else null
                        aiClient.proposeOrganization(
                            config = AiProviderConfig("custom", "Custom provider", endpoint, model),
                            fileName = entry.name,
                            mimeType = entry.mimeType,
                            boundedText = text,
                            userApprovedTransmission = approved,
                        )
                    }.onSuccess { proposal ->
                        resultDialog = "AI organization proposal" to buildString {
                            append(proposal.summary)
                            proposal.suggestedFolder?.let { append("\n\nFolder: ").append(it) }
                            proposal.suggestedName?.let { append("\nName: ").append(it) }
                            if (proposal.suggestedTags.isNotEmpty()) append("\nTags: ").append(proposal.suggestedTags.joinToString())
                            append("\n\nNo changes were applied.")
                        }
                    }.onFailure { toast(it.message ?: "AI proposal failed") }
                    // The dialog asks for the key each time, so there is no reason to keep it.
                    aiVault.remove("custom")
                }
            },
        )
    }

    if (pdfDialog) {
        PdfToolsDialog(
            // Merge order follows selection order, not the folder listing's order.
            sources = selectedEntries.filter { it.kind == EntryKind.PDF }.map { it.uri },
            service = pdfTools,
            onDismiss = { pdfDialog = false },
            onExport = { pages, ocr ->
                pdfDialog = false
                pendingPdfPages = pages
                pendingPdfOcr = ocr
                pendingPdfMerge = false
                pdfOutputCreator.launch(PdfOutputNames.pages(System.currentTimeMillis()))
            },
            onMerge = { ocr ->
                pdfDialog = false
                pendingPdfPages = emptyList()
                pendingPdfOcr = ocr
                pendingPdfMerge = true
                pdfOutputCreator.launch(PdfOutputNames.merged(System.currentTimeMillis()))
            },
            onError = ::toast,
        )
    }

    if (remoteDialog) {
        RemoteConnectionsDialog(
            store = remoteStore,
            onDismiss = { remoteDialog = false },
            onMessage = ::toast,
        )
    }
}

@Composable
private fun LibraryRail(
    activeTab: FolderTab?,
    favorites: List<io.github.mbaliga.fylz.library.FavoriteLocation>,
    onOpenFavorite: (io.github.mbaliga.fylz.library.FavoriteLocation) -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenRoot: () -> Unit,
    onRecycle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Workspace", style = MaterialTheme.typography.titleMedium)
            FilledTonalButton(onClick = onOpenRoot, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.FolderOpen, null)
                Text("Home", Modifier.padding(start = 8.dp))
            }
            OutlinedButton(onClick = onToggleFavorite, enabled = activeTab != null, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    if (activeTab?.current?.uri in favorites.map { it.uri }) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    null,
                )
                Text("Favourite", Modifier.padding(start = 8.dp))
            }
            OutlinedButton(onClick = onRecycle, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.RestoreFromTrash, null)
                Text("Recycle Bin", Modifier.padding(start = 8.dp))
            }
            if (favorites.isNotEmpty()) {
                HorizontalDivider()
                Text("FAVOURITES", style = MaterialTheme.typography.labelSmall)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    favorites.forEach { favorite ->
                        Text(
                            favorite.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenFavorite(favorite) }
                                .padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileBrowser(
    activeTab: FolderTab?,
    entries: List<FileEntry>,
    searchHits: List<SearchHit>,
    searchProgress: SearchProgress?,
    searchRecursive: Boolean,
    onSearchRecursiveChange: (Boolean) -> Unit,
    sortSpec: SortSpec,
    selecting: Boolean,
    selectedUris: Set<Uri>,
    focusedEntry: FileEntry?,
    query: String,
    viewMode: ViewMode,
    onDetailRungs: (Int) -> Unit,
    loadFolderPreview: FolderPreviewLoader?,
    loading: Boolean,
    runningOperations: List<RunningOperation>,
    onCancelOperation: (String) -> Unit,
    onOpenStorageRoot: (StorageRoot) -> Unit,
    onPickFolder: (StorageRoot?) -> Unit,
    onOpenRemotes: () -> Unit,
    homeRefreshKey: Int,
    recents: List<RecentFolder>,
    onOpenRecent: (RecentFolder) -> Unit,
    onOpenCollection: (LauncherCategory) -> Unit,
    collection: LauncherCategory?,
    onOpenStorageManagement: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    recycleCount: Int,
    shredding: Boolean,
    onShredAll: () -> Unit,
    onQueryChange: (String) -> Unit,
    onNavigateUp: () -> Unit,
    searchOnLeft: Boolean,
    onSearchSideChange: (Boolean) -> Unit,
    onItemGesture: (FileEntry, ItemGesture) -> Unit,
    cutUris: Set<Uri>,
    listState: LazyListState,
    gridState: LazyGridState,
    modifier: Modifier = Modifier,
) {
    // With no tab open the browser shows the storage home surface, not an empty label. This is
    // the single change that answers "the app doesn't show any folders on launch".
    if (activeTab == null) {
        StorageHomeScreen(
            onOpenRoot = onOpenStorageRoot,
            onPickFolder = onPickFolder,
            onOpenRemotes = onOpenRemotes,
            refreshKey = homeRefreshKey,
            recents = recents,
            onOpenRecent = onOpenRecent,
            onOpenCollection = onOpenCollection,
            onOpenStorageManagement = onOpenStorageManagement,
            onOpenRecycleBin = onOpenRecycleBin,
            recycleCount = recycleCount,
            shredding = shredding,
            onShredAll = onShredAll,
            modifier = modifier,
        )
        return
    }

    if (collection != null) {
        CollectionScreen(
            category = collection,
            hits = searchHits,
            progress = searchProgress,
            selecting = selecting,
            selectedUris = selectedUris,
            cutUris = cutUris,
            onItemGesture = onItemGesture,
            modifier = modifier,
        )
        return
    }

    // Search is a floating button, not a field that is always there: it opens the field on demand.
    var searchOpen by remember { mutableStateOf(false) }
    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(searchOpen) { if (searchOpen) runCatching { searchFocus.requestFocus() } }
    val searching = searchOpen || query.isNotBlank()
    Box(modifier) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onNavigateUp,
                enabled = activeTab.locations.size > 1,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Outlined.ArrowBack, stringResource(R.string.browser_parent_folder))
            }
            if (searching) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    trailingIcon = {
                        IconButton(onClick = { onQueryChange(""); searchOpen = false }) {
                            Icon(Icons.Outlined.Close, "Close search")
                        }
                    },
                    placeholder = { Text(stringResource(R.string.browser_search_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                )
            } else {
                Text(
                    activeTab.current.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
            }
        }

        if (query.isNotBlank()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The old placeholder honestly read "Filter this folder" because that is all it
                // did. Recursive search is now a real, selectable scope.
                FilterChip(
                    selected = !searchRecursive,
                    onClick = { onSearchRecursiveChange(false) },
                    label = { Text("This folder") },
                )
                FilterChip(
                    selected = searchRecursive,
                    onClick = { onSearchRecursiveChange(true) },
                    label = { Text("Everything below") },
                )
                if (searchRecursive && searchProgress?.complete == false) {
                    CircularProgressIndicator(Modifier.size(18.dp))
                }
            }
            Text(
                stringResource(R.string.browser_search_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        Text(
            activeTab.locations.joinToString(" / ") { it.name },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        HorizontalDivider()

        if (runningOperations.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                runningOperations.forEach { operation ->
                    OperationProgressRow(operation, onCancel = { onCancelOperation(operation.id) })
                }
            }
            HorizontalDivider()
        }

        if (searchRecursive && query.isNotBlank()) {
            SearchResults(
                progress = searchProgress,
                hits = searchHits,
                selecting = selecting,
                selectedUris = selectedUris,
                onItemGesture = onItemGesture,
            )
            return@Column
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Working…")
            }
        } else if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (query.isBlank()) {
                        stringResource(R.string.browser_empty_folder)
                    } else {
                        stringResource(R.string.browser_search_none)
                    },
                )
            }
        } else {
            // The listing and its scrollbar share one box, so the scrollbar covers only the
            // list: not the title bar above it, whose menu it used to sit on top of.
            val grid = viewMode == ViewMode.GRID || viewMode == ViewMode.SMALL_GRID
            val stops = remember(entries, sortSpec) { entryStops(entries, sortSpec) }
            // The listing and the pinch share one box: pinching anywhere on the listing steps the
            // level of detail (details, list, large icons, small icons) without touching scrolling.
            Box(Modifier.weight(1f).fillMaxWidth().pinchToChangeDetail(onDetailRungs)) {
                if (grid) {
                    val iconSize = if (viewMode == ViewMode.SMALL_GRID) IconSize.SMALL else IconSize.LARGE
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(iconSize.cell),
                        state = gridState,
                        contentPadding = PaddingValues(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(entries, key = { it.uri.toString() }) { entry ->
                            FileIconCell(
                                entry = entry,
                                size = iconSize,
                                selecting = selecting,
                                selected = entry.uri in selectedUris,
                                onGesture = { onItemGesture(entry, it) },
                                loadFolder = loadFolderPreview,
                                dimmed = entry.uri in cutUris,
                            )
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) { ItemCountFooter(entries.size) }
                    }
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(entries, key = { it.uri.toString() }) { entry ->
                            if (viewMode == ViewMode.DETAILS) {
                                FileDetailsRow(
                                    entry = entry,
                                    selecting = selecting,
                                    selected = entry.uri in selectedUris,
                                    onGesture = { onItemGesture(entry, it) },
                                    loadFolder = loadFolderPreview,
                                    dimmed = entry.uri in cutUris,
                                )
                            } else {
                                FileListRow(
                                    entry = entry,
                                    selecting = selecting,
                                    selected = entry.uri in selectedUris,
                                    onGesture = { onItemGesture(entry, it) },
                                    dimmed = entry.uri in cutUris,
                                )
                            }
                        }
                        item { ItemCountFooter(entries.size) }
                    }
                }
                val scope = rememberCoroutineScope()
                BrowserScrollbar(
                    stops = stops,
                    itemCount = entries.size,
                    firstVisibleIndex = if (grid) gridState.firstVisibleItemIndex else listState.firstVisibleItemIndex,
                    scrolling = if (grid) gridState.isScrollInProgress else listState.isScrollInProgress,
                    // scrollToItem, not the animated variant: the finger is already moving and the
                    // list must track it rather than chase it.
                    onScrubTo = { index ->
                        scope.launch {
                            if (grid) gridState.scrollToItem(index) else listState.scrollToItem(index)
                        }
                    },
                )
            }
        }
    }
    if (!selecting && !searching) {
        SearchFab(
            onLeft = searchOnLeft,
            onSearch = { searchOpen = true; onSearchRecursiveChange(false) },
            onSearchBelow = { searchOpen = true; onSearchRecursiveChange(true) },
            onCollection = onOpenCollection,
            onSwapSide = { onSearchSideChange(!searchOnLeft) },
            modifier = Modifier.align(if (searchOnLeft) Alignment.BottomStart else Alignment.BottomEnd),
        )
    }
    }
}

/**
 * The floating search button. A tap starts a search in this folder; a long press opens the other
 * ways to search (below this folder, by kind) and the switch to move the button to the other side.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchFab(
    onLeft: Boolean,
    onSearch: () -> Unit,
    onSearchBelow: () -> Unit,
    onCollection: (LauncherCategory) -> Unit,
    onSwapSide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier.navigationBarsPadding().padding(20.dp)) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shadowElevation = 6.dp,
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(18.dp))
                .combinedClickable(onClick = onSearch, onLongClick = { menu = true }, role = Role.Button, onClickLabel = "Search", onLongClickLabel = "More search options")
                .semantics { contentDescription = "Search" },
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(26.dp)) }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Search this folder") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, onClick = { menu = false; onSearch() })
            DropdownMenuItem(text = { Text("Search everything below") }, leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) }, onClick = { menu = false; onSearchBelow() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text("All images") }, leadingIcon = { Icon(Icons.Outlined.Image, null) }, onClick = { menu = false; onCollection(LauncherCategory.IMAGES) })
            DropdownMenuItem(text = { Text("All videos") }, leadingIcon = { Icon(Icons.Outlined.VideoFile, null) }, onClick = { menu = false; onCollection(LauncherCategory.VIDEOS) })
            DropdownMenuItem(text = { Text("All documents") }, leadingIcon = { Icon(Icons.Outlined.Description, null) }, onClick = { menu = false; onCollection(LauncherCategory.DOCUMENTS) })
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(if (onLeft) "Move button to the right" else "Move button to the left") },
                leadingIcon = { Icon(Icons.Outlined.SwapHoriz, null) },
                onClick = { menu = false; onSwapSide() },
            )
        }
    }
}

/** One row of an in-flight operation (P0.5): its label, a determinate progress bar when bytes or
 * item counts are known and an indeterminate one otherwise, and a Cancel button. */
@Composable
private fun OperationProgressRow(operation: RunningOperation, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(operation.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                operationProgressDetail(operation)?.let { detail ->
                    Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Outlined.Close, "Cancel ${operation.label}")
            }
        }
        val fraction = operationProgressFraction(operation)
        if (fraction != null) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun operationProgressFraction(operation: RunningOperation): Float? {
    val totalBytes = operation.totalBytes
    return when {
        totalBytes != null && totalBytes > 0 ->
            (operation.completedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        operation.itemCount > 0 ->
            (operation.itemIndex.toFloat() / operation.itemCount.toFloat()).coerceIn(0f, 1f)
        else -> null
    }
}

private fun operationProgressDetail(operation: RunningOperation): String? {
    val totalBytes = operation.totalBytes
    return when {
        totalBytes != null && totalBytes > 0 ->
            "${formatBytes(operation.completedBytes)} of ${formatBytes(totalBytes)}"
        operation.itemCount > 0 -> "Item ${operation.itemIndex} of ${operation.itemCount}"
        else -> null
    }
}

@Composable
private fun SearchResults(
    progress: SearchProgress?,
    hits: List<SearchHit>,
    selecting: Boolean,
    selectedUris: Set<Uri>,
    onItemGesture: (FileEntry, ItemGesture) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Text(
            when {
                progress == null -> stringResource(R.string.browser_search_none)
                !progress.complete -> stringResource(R.string.browser_searching, progress.foldersScanned)
                else -> stringResource(R.string.browser_search_results, hits.size)
            },
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        if (progress?.limitReached == true) {
            Text(
                stringResource(R.string.browser_search_limit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        HorizontalDivider()
        if (hits.isEmpty() && progress?.complete == true) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.browser_search_none))
            }
            return@Column
        }
        LazyColumn {
            items(hits, key = { it.entry.uri.toString() }) { hit ->
                FileListRow(
                    entry = hit.entry,
                    selecting = selecting,
                    selected = hit.entry.uri in selectedUris,
                    onGesture = { onItemGesture(hit.entry, it) },
                    // Where the file lives, plus the matched line for a content hit -- a result
                    // list without a path is unusable once the search leaves one folder.
                    overline = hit.relativePath,
                    detail = hit.snippet?.let { "\u201c$it\u201d" }
                        ?: if (hit.source == SearchMatchSource.CONTENT) "Matched file contents" else null,
                )
            }
        }
    }
}


@Composable
private fun SelectionActionBar(
    count: Int,
    canRename: Boolean,
    canBatchRename: Boolean,
    canExtract: Boolean,
    canPdfTools: Boolean,
    onPdfTools: () -> Unit,
    onClipCut: () -> Unit,
    onClipCopy: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRecycle: () -> Unit,
    onRename: () -> Unit,
    onTags: () -> Unit,
    onArchive: () -> Unit,
    onExtract: () -> Unit,
    onBatchRename: () -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(tonalElevation = 8.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("$count selected", modifier = Modifier.padding(horizontal = 10.dp))
            // Clipboard first: cut/copy then paste into any folder, in any tab.
            ActionButton(Icons.Outlined.ContentCut, "Cut", onClipCut)
            ActionButton(Icons.Outlined.ContentCopy, "Copy", onClipCopy)
            // The picker-based transfers stay, named for what they do.
            ActionButton(Icons.Outlined.ContentCopy, "Copy to…", onCopy)
            ActionButton(Icons.Outlined.DriveFileMove, "Move to…", onMove)
            ActionButton(Icons.Outlined.Delete, "Recycle", onRecycle)
            ActionButton(Icons.Outlined.Edit, "Rename", onRename, canRename)
            ActionButton(Icons.Outlined.Tag, "Tags", onTags)
            ActionButton(Icons.Outlined.Archive, "Archive", onArchive)
            ActionButton(Icons.Outlined.FolderOpen, "Extract", onExtract, canExtract)
            ActionButton(Icons.Outlined.TextSnippet, "Batch rename", onBatchRename, canBatchRename)
            ActionButton(Icons.Outlined.PictureAsPdf, "PDF tools", onPdfTools, canPdfTools)
            ActionButton(Icons.Outlined.Share, "Share", onShare)
            TextButton(onClick = onClear) { Text("Clear") }
        }
    }
}

/**
 * What is on the clipboard and where it can go. It shows only while nothing is selected, so it
 * never competes with the selection bar, and it is the same height so the bottom edge does not
 * jump between the two.
 */
@Composable
private fun PasteBar(
    clipboard: FileClipboard,
    busy: Boolean,
    onPaste: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(tonalElevation = 8.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                (if (clipboard.mode == ClipboardMode.CUT) "Cut: " else "Copied: ") + clipboard.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            ActionButton(Icons.Outlined.ContentPaste, "Paste here", onPaste, enabled = !busy)
            TextButton(onClick = onClear) { Text("Clear") }
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled) {
        Icon(icon, null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 5.dp))
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value, { value = it }, singleLine = true) },
        confirmButton = { Button(onClick = { onConfirm(value) }, enabled = value.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TagDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tags") },
        text = { OutlinedTextField(value, { value = it }, label = { Text("Comma-separated tags") }) },
        confirmButton = { Button(onClick = { onConfirm(value) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BatchRenameDialog(
    selection: List<Pair<Uri, String>>,
    planPreview: (String) -> List<io.github.mbaliga.fylz.operations.BatchRenamePlan>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var prefix by remember { mutableStateOf("File-") }
    // planBatchRename is pure (no I/O) but throws on a prefix it can't turn into legal names
    // (P0.4) -- runCatching turns that into an inline error instead of crashing the dialog.
    val preview = remember(prefix, selection) { runCatching { planPreview(prefix) } }
    val error = preview.exceptionOrNull()?.message
    val plans = preview.getOrNull().orEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Batch rename ${selection.size} items") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    prefix,
                    { prefix = it },
                    label = { Text("Prefix") },
                    isError = error != null,
                    supportingText = { if (error != null) Text(error) },
                    singleLine = true,
                )
                if (plans.isNotEmpty()) {
                    LazyColumn(Modifier.height(240.dp)) {
                        items(plans, key = { it.source.toString() }) { plan ->
                            Text(
                                "${plan.oldName} → ${plan.newName}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(prefix) }, enabled = error == null && plans.isNotEmpty()) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A masked secret field with a show/hide toggle (P0.10) -- used for anything that shoulder-surfing
 * shouldn't reveal: an AI provider API key, a WebDAV password, an archive password. */
@Composable
private fun PasswordField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = modifier,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "Hide $label" else "Show $label",
                )
            }
        },
    )
}

@Composable
private fun AiDialog(entry: FileEntry?, onDismiss: () -> Unit, onRun: (String, String, String, Boolean) -> Unit) {
    var endpoint by remember { mutableStateOf("https://api.openai.com/v1") }
    var model by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var approved by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AI organization proposal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Sends the name and type of ${entry?.name.orEmpty()}, and up to 24,000 characters of its text if it is a " +
                        "text file, to the endpoint below. Nothing else is sent, no change is made to your files, and the key is " +
                        "not kept.",
                )
                OutlinedTextField(endpoint, { endpoint = it }, label = { Text("OpenAI-compatible endpoint") })
                OutlinedTextField(model, { model = it }, label = { Text("Model") })
                PasswordField(key, { key = it }, label = "API key")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(approved, { approved = it })
                    Text("I approve this transmission")
                }
            }
        },
        confirmButton = {
            Button(onClick = { onRun(endpoint, model, key, approved) }, enabled = approved && model.isNotBlank() && key.isNotBlank()) {
                Text("Get proposal")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun FileOperationService.Progress.toOperationProgress(verb: String): OperationProgress = OperationProgress(
    label = "$verb $displayName",
    // The service counts items from zero; people do not.
    itemIndex = itemIndex + 1,
    itemCount = itemCount,
    completedBytes = completedBytes,
    totalBytes = totalBytes,
)

private fun fileIcon(kind: EntryKind) = when (kind) {
    EntryKind.ARCHIVE -> Icons.Outlined.Archive
    EntryKind.PDF -> Icons.Outlined.PictureAsPdf
    EntryKind.TEXT, EntryKind.MARKDOWN -> Icons.Outlined.TextSnippet
    else -> Icons.Outlined.ViewSidebar
}

private fun libraryKind(kind: EntryKind): String = kind.name.lowercase().replaceFirstChar(Char::uppercase)

private fun formatBytes(bytes: Long): String {
    if (bytes < 1_024) return "$bytes B"
    val units = arrayOf("KiB", "MiB", "GiB", "TiB")
    var value = bytes.toDouble()
    var unit = -1
    do {
        value /= 1_024.0
        unit += 1
    } while (value >= 1_024 && unit < units.lastIndex)
    return "%.1f %s".format(value, units[unit])
}

/**
 * The left room: the common places, and a few select smart entries — nothing else.
 *
 * It used to list every open tab, so it grew with wherever the user had wandered and stopped
 * being a map of the app. Where you are now is the file tree's job (the top room); this is the
 * short, stable list people start from: Home, the standard folders, Large files, and the picker.
 *
 * The rail is a word wheel, as in the reference: plain words, the focused one darkest and the
 * rest fading with distance. No icons, no selection box.
 */
@Composable
private fun PlacesRoom(
    places: List<CommonPlace>,
    selectedId: String,
    onSelect: (CommonPlace) -> Unit,
    onMenu: () -> Unit,
) {
    val items = remember(places) { places.map { WheelItem(it.id, it.label) } }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(start = 24.dp, end = 16.dp, top = 32.dp, bottom = 32.dp),
        ) {
            WordWheelRail(
                items = items,
                selectedId = selectedId,
                onSelect = { id -> places.firstOrNull { it.id == id }?.let(onSelect) },
                inkColor = MaterialTheme.colorScheme.onSurface,
                accentColor = MaterialTheme.colorScheme.primary,
                // A round dot, not the shell's default rounded square.
                marker = { Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) },
                modifier = Modifier.weight(1f),
            )
        }
        // The reference's header glyph stays top-left when the list is open; here it closes it.
        IconButton(
            onClick = onMenu,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(4.dp),
        ) {
            Icon(Icons.Outlined.Menu, contentDescription = "Close places")
        }
    }
}

/**
 * The stack of cards from the reference, outside the focused one.
 *
 * The parked card is the focused destination's real pane. Above and below it, the neighbouring
 * destinations' cards show as slivers, and as the wheel turns the whole stack slides by one
 * card, so the list on the left and the cards on the right read as one carousel. The geometry is
 * the shell's own ([LEFT_PARK], [openParkDistance]) so the slivers meet the card exactly.
 *
 * Nothing is drawn inside the parked card's own rectangle (that is the live pane), nothing
 * answers touches, and with the list closed ([openness] 0) nothing is drawn at all.
 */
@Composable
private fun PeekCards(count: Int, focusedIndex: Int, openness: () -> Float) {
    if (count < 2) return
    val position by animateFloatAsState(
        targetValue = focusedIndex.toFloat(),
        animationSpec = tween(PANE_SLIDE_MS, easing = FastOutSlowInEasing),
        label = "peek-position",
    )
    val scheme = MaterialTheme.colorScheme
    val tints = remember(scheme) {
        listOf(
            scheme.primaryContainer to scheme.tertiaryContainer,
            scheme.secondaryContainer to scheme.primaryContainer,
            scheme.tertiaryContainer to scheme.secondaryContainer,
        )
    }
    Canvas(Modifier.fillMaxSize()) {
        val open = openness().coerceIn(0f, 1f)
        if (open <= 0.001f) return@Canvas
        val scale = 1f - (1f - LEFT_PARK.scale) * open
        val cardH = size.height * scale
        val cardTop = (size.height - cardH) / 2f
        val cardLeft = size.width * (1f - scale) / 2f + open * openParkDistance(size.width, LEFT_PARK)
        val gap = size.height * PEEK_GAP_FRACTION * open
        val pitch = cardH + gap
        val corner = CornerRadius(LEFT_PARK.cornerDp.dp.toPx() * open)
        val width = size.width - cardLeft + 2f * corner.x

        fun drawStack(clipTop: Float, clipBottom: Float) {
            clipRect(left = cardLeft, top = clipTop, right = size.width, bottom = clipBottom) {
                for (i in 0 until count) {
                    val top = cardTop + (i - position) * pitch
                    if (top > clipBottom || top + cardH < clipTop) continue
                    val (a, b) = tints[i % tints.size]
                    drawRoundRect(
                        brush = androidx.compose.ui.graphics.Brush.linearGradient(
                            colors = listOf(a.copy(alpha = open), b.copy(alpha = open)),
                            start = Offset(cardLeft, top),
                            end = Offset(cardLeft + width, top + cardH),
                        ),
                        topLeft = Offset(cardLeft, top),
                        size = Size(width, cardH),
                        cornerRadius = corner,
                    )
                }
            }
        }
        // Above the card and below it: the two margins the card's scale leaves.
        drawStack(clipTop = 0f, clipBottom = (cardTop - gap).coerceAtLeast(0f))
        drawStack(clipTop = (cardTop + cardH + gap).coerceAtMost(size.height), clipBottom = size.height)
    }
}

/** What a row in the tools room does. */
private enum class ToolsAction { REMOTES, TOOLS, INDEX }

/**
 * Settings: the app's own tools and appearance, shown in the pane when Settings is the focused
 * row of the places list.
 *
 * These were all buried in the file browser's overflow menu, which had eleven items and no
 * shape because it mixed "make a folder here" with "open the index manager". They are not
 * actions on the folder you are looking at; they are the app, and they get a surface.
 *
 * It renders in Fylz's theme like everything else here. That is the fix for the light-coloured
 * Tools screen inside a dark app: the destination activities were painting under a bare
 * `MaterialTheme`, and so was this menu's host.
 */
@Composable
private fun SettingsPane(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    themeFile: ThemeFile?,
    onThemeFileChange: (json: String?) -> Unit,
    tapToPreview: Boolean,
    onTapToPreviewChange: (Boolean) -> Unit,
    perFolderView: Boolean,
    onPerFolderViewChange: (Boolean) -> Unit,
    searchOnLeft: Boolean,
    onSearchOnLeftChange: (Boolean) -> Unit,
    onAction: (ToolsAction) -> Unit,
) {
    val context = LocalContext.current
    var showPrivacy by remember { mutableStateOf(false) }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
    if (showPrivacy) PrivacyPolicyDialog(onDismiss = { showPrivacy = false })
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 12.dp))
        RoomHeading("Locations")
        ToolsRow(stringResource(R.string.remotes_title)) { onAction(ToolsAction.REMOTES) }

        Spacer(Modifier.size(16.dp))
        RoomHeading("Tools")
        ToolsRow(stringResource(R.string.tools_title)) { onAction(ToolsAction.TOOLS) }
        ToolsRow(stringResource(R.string.tools_index)) { onAction(ToolsAction.INDEX) }

        Spacer(Modifier.size(16.dp))
        RoomHeading("Files")
        SettingSwitch(
            title = "Tap to preview",
            detail = "Tapping a file opens its quick preview instead of the file. A long press shows the preview either way.",
            checked = tapToPreview,
            onCheckedChange = onTapToPreviewChange,
        )
        SettingSwitch(
            title = "Remember view for each folder",
            detail = "Each folder keeps its own list or grid and sort order. Off uses one view everywhere.",
            checked = perFolderView,
            onCheckedChange = onPerFolderViewChange,
        )
        SettingSwitch(
            title = "Search button on the left",
            detail = "The floating search button sits at the bottom right by default. Long press it for more options.",
            checked = searchOnLeft,
            onCheckedChange = onSearchOnLeftChange,
        )

        Spacer(Modifier.size(16.dp))
        RoomHeading("Appearance")
        ThemeMode.entries.forEach { mode ->
            val selected = mode == themeMode
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onThemeModeChange(mode) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A filled dot for the chosen mode rather than a RadioButton: the same round
                // marker the rail uses, so the two read as one app.
                Box(Modifier.size(width = 20.dp, height = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (selected) {
                        Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    }
                }
                Text(
                    mode.readableLabel(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (selected) 1f else 0.6f),
                )
            }
        }

        ThemeFileSetting(active = themeFile, onUse = onThemeFileChange, onRemove = { onThemeFileChange(null) })

        Spacer(Modifier.size(16.dp))
        RoomHeading("About")
        ToolsRow("Privacy policy") { showPrivacy = true }
        Text(
            "Fylz $version",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
}

/** The privacy policy that ships with this version, so it can be read offline and before any grant. */
@Composable
private fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val policy = remember {
        context.resources.openRawResource(R.raw.privacy_policy).bufferedReader().use { it.readText() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { MarkdownPreview(policy, Modifier.heightIn(max = 520.dp)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** The recycle bin as a pane: what was recycled, and what can come back. */
@Composable
private fun RecycleBinPane(
    records: List<io.github.mbaliga.fylz.operations.RecycleRecord>,
    onRestore: (String) -> Unit,
    onDelete: (io.github.mbaliga.fylz.operations.RecycleRecord) -> Unit,
    onEmptyBin: (List<io.github.mbaliga.fylz.operations.RecycleRecord>) -> Unit,
    legacyBinCount: Int,
    onTidyLegacyBins: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Text("Recycle bin", style = MaterialTheme.typography.headlineMedium)
        if (legacyBinCount > 0) {
            Text(
                "This storage has $legacyBinCount recycle folder${if (legacyBinCount == 1) "" else "s"} from an older " +
                    "version of Fylz. Their items are listed below and are safe where they are.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onTidyLegacyBins) { Text("Move them into the recycle bin") }
        }
        Text(
            if (records.isEmpty()) "Nothing here. Items are never removed automatically."
            else "${records.size} item${if (records.size == 1) "" else "s"}. Nothing is removed automatically.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        if (records.isNotEmpty()) {
            TextButton(onClick = { onEmptyBin(records) }) { Text("Empty recycle bin") }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(records, key = { it.itemId }) { record ->
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(record.originalDisplayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row {
                        TextButton(onClick = { onRestore(record.itemId) }) { Text("Restore") }
                        TextButton(onClick = { onDelete(record) }) { Text("Delete permanently") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

/**
 * The one piece of chrome the launcher and the panes have: the glyph that opens the places list
 * (the reference's header glyph). It is the same room an edge swipe opens.
 */
@Composable
private fun AppHeader(onMenu: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp)) {
        IconButton(onClick = onMenu) {
            Icon(Icons.Outlined.Menu, contentDescription = "Places")
        }
    }
}

/** A pane under the glyph header. */
@Composable
private fun PaneScaffold(onMenu: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        AppHeader(onMenu)
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun SettingSwitch(title: String, detail: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = androidx.compose.ui.semantics.Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun RoomHeading(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun ToolsRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

/** Sentence-case names for the theme modes; the enum's own names are shouting. */
private fun ThemeMode.readableLabel(): String = when (this) {
    ThemeMode.SYSTEM -> "Follow the system"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}


