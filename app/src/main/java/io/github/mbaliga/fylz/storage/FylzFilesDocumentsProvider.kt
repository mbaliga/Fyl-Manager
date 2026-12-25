package io.github.mbaliga.fylz.storage

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Point
import android.media.MediaMetadataRetriever
import android.os.Binder
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.annotation.VisibleForTesting
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

/**
 * A `java.io.File`-backed [DocumentsProvider]: Fylz's broad-access storage backend.
 *
 * ## Why a DocumentsProvider rather than a second `FileEntry` backend
 *
 * Every existing service in this app -- `FileOperationService`, `RecycleBinService`,
 * `ArchiveService`, `BackupService`, `FileHistoryStore`, `DocumentRepository` -- speaks
 * `DocumentsContract` / `ContentResolver` / `DocumentFile` against SAF tree URIs, and
 * `model.FileEntry` is keyed by `Uri`. Introducing a parallel `File` model would have meant
 * capability-branching all of them and reworking the LazyColumn keys.
 *
 * Exposing broad storage *as a document provider owned by this app* keeps a single code path:
 * the URIs handed to the rest of the app are ordinary `content://` document URIs, so copy, move,
 * rename, recycle, archive, backup and history all keep working byte-for-byte unchanged. The
 * `java.io.File` and `StorageManager.getStorageVolumes()` backend lives here, behind that
 * contract.
 *
 * Same-UID callers bypass the `MANAGE_DOCUMENTS` guard declared in the manifest, so Fylz can read
 * its own provider while other applications cannot.
 *
 * Broad access still requires `MANAGE_EXTERNAL_STORAGE`; see [FullAccessPermission]. Without it
 * this provider simply reports the directories the app can legitimately read.
 */
class FylzFilesDocumentsProvider : DocumentsProvider() {

    /**
     * Test seam (P0.0): when set, [volumeRoots] returns this list instead of asking
     * [StorageManager] for the device's real volumes, so tests can host this provider over a
     * temporary directory. Production code never sets this.
     */
    @VisibleForTesting
    internal var volumeOverride: List<VolumeDescriptor>? = null

    override fun onCreate(): Boolean = true

    // ---------------------------------------------------------------- roots

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        volumeRoots().forEach { root ->
            cursor.newRow().apply {
                add(DocumentsContract.Root.COLUMN_ROOT_ID, root.rootId)
                add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, documentIdFor(root.rootId, root.directory, root.directory))
                add(DocumentsContract.Root.COLUMN_TITLE, root.title)
                add(DocumentsContract.Root.COLUMN_SUMMARY, root.directory.absolutePath)
                add(
                    DocumentsContract.Root.COLUMN_FLAGS,
                    DocumentsContract.Root.FLAG_SUPPORTS_CREATE or
                        DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD or
                        DocumentsContract.Root.FLAG_LOCAL_ONLY,
                )
                add(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES, root.directory.usableSpace)
                add(DocumentsContract.Root.COLUMN_ICON, android.R.drawable.ic_menu_save)
            }
        }
        return cursor
    }

    // ------------------------------------------------------------ documents

    @Throws(FileNotFoundException::class)
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        addDocumentRow(cursor, documentId, resolveFile(documentId))
        return cursor
    }

    @Throws(FileNotFoundException::class)
    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val parent = resolveFile(parentDocumentId)
        if (!parent.isDirectory) throw FileNotFoundException("$parentDocumentId is not a directory")
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val rootId = rootIdOf(parentDocumentId)
        val children = parent.listFiles()
        if (children == null) {
            // An unreadable directory, not an empty one. The browser still gets a cursor without
            // rows; file operations see the error and stop (DocNode.children).
            cursor.extras = Bundle().apply {
                putString(DocumentsContract.EXTRA_ERROR, "This folder cannot be read.")
            }
            return cursor
        }
        children.forEach { child ->
            addDocumentRow(cursor, documentIdFor(rootId, rootDirectory(rootId), child), child)
        }
        return cursor
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        // Required for tree URIs: DocumentsContract validates every document reached through a
        // tree against this method before handing it to the caller.
        if (rootIdOf(parentDocumentId) != rootIdOf(documentId)) return false
        val parentPath = runCatching { resolveFile(parentDocumentId).canonicalPath }.getOrNull()
            ?: return false
        val childPath = runCatching { resolveFile(documentId).canonicalPath }.getOrNull()
            ?: return false
        return childPath.startsWith(parentPath.trimEnd(File.separatorChar) + File.separatorChar)
    }

    @Throws(FileNotFoundException::class)
    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        val file = resolveFile(documentId)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    @Throws(FileNotFoundException::class)
    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String,
    ): String {
        val parent = resolveFile(parentDocumentId)
        val safeName = sanitizeDisplayName(displayName)
        var candidate = File(parent, safeName)
        // The framework contract is "create something", not "fail on conflict" -- match
        // ExternalStorageProvider and disambiguate rather than overwriting a user's file.
        var attempt = 1
        while (candidate.exists()) {
            candidate = File(parent, disambiguate(safeName, attempt++))
        }
        val created = if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
            candidate.mkdir()
        } else {
            runCatching { candidate.createNewFile() }.getOrDefault(false)
        }
        if (!created) throw FileNotFoundException("Unable to create $displayName in $parentDocumentId")
        return documentIdFor(rootIdOf(parentDocumentId), rootDirectory(rootIdOf(parentDocumentId)), candidate)
    }

    @Throws(FileNotFoundException::class)
    override fun deleteDocument(documentId: String) {
        val file = resolveFile(documentId)
        if (!deleteRecursively(file)) {
            throw FileNotFoundException("Unable to delete $documentId")
        }
    }

    @Throws(FileNotFoundException::class)
    override fun renameDocument(documentId: String, displayName: String): String {
        val file = resolveFile(documentId)
        val target = File(file.parentFile, sanitizeDisplayName(displayName))
        if (target.exists()) throw FileNotFoundException("${target.name} already exists")
        if (!file.renameTo(target)) throw FileNotFoundException("Unable to rename $documentId")
        val rootId = rootIdOf(documentId)
        return documentIdFor(rootId, rootDirectory(rootId), target)
    }

    @Throws(FileNotFoundException::class)
    override fun moveDocument(
        sourceDocumentId: String,
        sourceParentDocumentId: String,
        targetParentDocumentId: String,
    ): String = moveFile(sourceDocumentId, targetParentDocumentId, name = null)

    /** One rename on disk: the item is either in its old place or whole in the new one. */
    @Throws(FileNotFoundException::class)
    private fun moveFile(sourceDocumentId: String, targetParentDocumentId: String, name: String?): String {
        val source = resolveFile(sourceDocumentId)
        val targetParent = resolveFile(targetParentDocumentId)
        val sourcePath = source.canonicalPath
        val targetParentPath = targetParent.canonicalPath
        if (targetParentPath == sourcePath || targetParentPath.startsWith(sourcePath + File.separatorChar)) {
            throw FileNotFoundException("A folder cannot be placed inside itself")
        }
        val target = File(targetParent, if (name == null) source.name else sanitizeDisplayName(name))
        if (target.exists()) throw FileNotFoundException("${target.name} already exists at the destination")
        // renameTo only succeeds within one filesystem; a cross-volume move is left to the
        // caller's verified copy-then-delete path (see docs/product/preview-and-recycle-bin-contract.md
        // section 3), which is why this reports failure instead of silently half-copying.
        if (!source.renameTo(target)) {
            throw FileNotFoundException("Unable to move $sourceDocumentId across storage volumes")
        }
        val rootId = rootIdOf(targetParentDocumentId)
        return documentIdFor(rootId, rootDirectory(rootId), target)
    }

    /**
     * Two things the documents contract has no call for: a move that also renames, so an item never
     * has to pass through a temporary name, and setting a file's date. Only Fylz itself may ask.
     */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val handled = super.call(method, arg, extras)
        if (method != METHOD_MOVE_AS && method != METHOD_SET_LAST_MODIFIED) return handled
        if (Binder.getCallingUid() != Process.myUid()) throw SecurityException("$method is not available")
        requireNotNull(arg) { "A document id is required." }
        requireNotNull(extras) { "$method needs its details." }
        return Bundle().apply {
            if (method == METHOD_MOVE_AS) {
                val targetParent = requireNotNull(extras.getString(EXTRA_TARGET_PARENT_ID))
                val name = requireNotNull(extras.getString(EXTRA_NAME))
                putString(EXTRA_DOCUMENT_ID, moveFile(arg, targetParent, name))
            } else {
                putBoolean(EXTRA_DONE, resolveFile(arg).setLastModified(extras.getLong(EXTRA_LAST_MODIFIED)))
            }
        }
    }

    override fun openDocumentThumbnail(
        documentId: String,
        sizeHint: Point,
        signal: CancellationSignal?,
    ): android.content.res.AssetFileDescriptor? {
        val file = runCatching { resolveFile(documentId) }.getOrNull() ?: return null
        val mime = mimeTypeOf(file)
        return when {
            mime.startsWith("image/") -> android.content.res.AssetFileDescriptor(
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
                0,
                android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH,
            )
            mime.startsWith("video/") -> videoThumbnail(file, sizeHint)
            else -> null
        }
    }

    /**
     * Extracts one frame from a video into the app cache and hands back a descriptor for it.
     * Bounded work: a single frame at the requested size, never the whole file.
     */
    private fun videoThumbnail(file: File, sizeHint: Point): android.content.res.AssetFileDescriptor? {
        val context = context ?: return null
        val cacheDir = File(context.cacheDir, THUMBNAIL_CACHE_DIR).apply { mkdirs() }
        val cached = File(cacheDir, "${file.absolutePath.hashCode()}_${file.lastModified()}.jpg")
        if (!cached.exists()) {
            val frame: Bitmap = runCatching {
                MediaMetadataRetriever().use { retriever ->
                    retriever.setDataSource(file.absolutePath)
                    retriever.getScaledFrameAtTime(
                        0,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        sizeHint.x.coerceIn(64, 512),
                        sizeHint.y.coerceIn(64, 512),
                    )
                }
            }.getOrNull() ?: return null
            runCatching {
                FileOutputStream(cached).use { out -> frame.compress(Bitmap.CompressFormat.JPEG, 80, out) }
            }.onFailure {
                Log.w(TAG, "Unable to cache video thumbnail")
                return null
            }
        }
        return android.content.res.AssetFileDescriptor(
            ParcelFileDescriptor.open(cached, ParcelFileDescriptor.MODE_READ_ONLY),
            0,
            android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH,
        )
    }

    // ----------------------------------------------------------- row helper

    private fun addDocumentRow(cursor: MatrixCursor, documentId: String, file: File) {
        val isDirectory = file.isDirectory
        var flags = 0
        if (file.canWrite()) {
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_DELETE or
                DocumentsContract.Document.FLAG_SUPPORTS_RENAME or
                DocumentsContract.Document.FLAG_SUPPORTS_MOVE
            if (isDirectory) flags = flags or DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
            if (!isDirectory) flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_WRITE
        }
        val mime = if (isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else mimeTypeOf(file)
        if (mime.startsWith("image/") || mime.startsWith("video/")) {
            flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL
        }
        cursor.newRow().apply {
            add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, documentId)
            add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, file.name)
            add(DocumentsContract.Document.COLUMN_MIME_TYPE, mime)
            add(DocumentsContract.Document.COLUMN_SIZE, if (isDirectory) null else file.length())
            add(DocumentsContract.Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(DocumentsContract.Document.COLUMN_FLAGS, flags)
        }
    }

    // ------------------------------------------------------- id <-> file

    /**
     * Document ids follow `ExternalStorageProvider`'s scheme: `<rootId>:<path relative to root>`.
     * The empty relative path denotes the root directory itself.
     */
    private fun documentIdFor(rootId: String, rootDirectory: File, file: File): String {
        val rootPath = rootDirectory.absolutePath.trimEnd(File.separatorChar)
        val path = file.absolutePath
        val relative = when {
            path == rootPath -> ""
            path.startsWith("$rootPath${File.separatorChar}") -> path.substring(rootPath.length + 1)
            else -> path.trimStart(File.separatorChar)
        }
        return "$rootId:$relative"
    }

    private fun rootIdOf(documentId: String): String = documentId.substringBefore(':')

    private fun rootDirectory(rootId: String): File =
        volumeRoots().firstOrNull { it.rootId == rootId }?.directory
            ?: Environment.getExternalStorageDirectory()

    /**
     * Resolves a document id to a real file, rejecting anything that escapes its root. Path
     * traversal is checked on the canonical path, so `..` segments and symlinks are both caught.
     */
    @Throws(FileNotFoundException::class)
    private fun resolveFile(documentId: String): File {
        val rootId = rootIdOf(documentId)
        val relative = documentId.substringAfter(':', "")
        val root = volumeRoots().firstOrNull { it.rootId == rootId }?.directory
            ?: throw FileNotFoundException("Unknown storage root in $documentId")
        val candidate = if (relative.isEmpty()) root else File(root, relative)
        val rootCanonical = runCatching { root.canonicalPath }.getOrNull()
            ?: throw FileNotFoundException("Unreadable storage root $rootId")
        val candidateCanonical = runCatching { candidate.canonicalPath }.getOrNull()
            ?: throw FileNotFoundException("Unreadable path in $documentId")
        if (candidateCanonical != rootCanonical &&
            !candidateCanonical.startsWith(rootCanonical.trimEnd(File.separatorChar) + File.separatorChar)
        ) {
            throw FileNotFoundException("$documentId escapes its storage root")
        }
        if (!candidate.exists()) throw FileNotFoundException("$documentId no longer exists")
        return candidate
    }

    // --------------------------------------------------------------- volumes

    private fun volumeRoots(): List<VolumeDescriptor> {
        volumeOverride?.let { return it }
        val context = context ?: return emptyList()
        return discoverVolumes(context)
    }

    private fun deleteRecursively(file: File): Boolean {
        if (file.isDirectory) {
            file.listFiles().orEmpty().forEach { child ->
                if (!deleteRecursively(child)) return false
            }
        }
        return file.delete()
    }

    /**
     * Validates and lightly cleans a requested display name (P0.3, defect 3).
     *
     * Rejects only names that cannot be a document name at all: empty or whitespace-only, the
     * reserved `.` and `..`, or containing a path separator or a NUL byte. Everything else --
     * including a leading dot -- is a legitimate name and survives untouched apart from having
     * other control characters replaced. This app grants full filesystem access, and its own
     * recycle bin (`.fylz-trash`) depends on being able to create a dot-prefixed name; this
     * method previously stripped every leading dot instead, so the directory landed on disk
     * without one and every later name-based lookup for it silently failed.
     */
    private fun sanitizeDisplayName(displayName: String): String {
        val trimmed = displayName.trim()
        require(trimmed.isNotBlank()) { "A name is required." }
        require(trimmed != "." && trimmed != "..") { "\"$trimmed\" is not a valid name." }
        require(!trimmed.contains('/') && !trimmed.contains('\u0000')) {
            "A name cannot contain \"/\" or a null character."
        }
        // Strip remaining control characters and backslash. Spaces, hyphens, dots and unicode
        // are legitimate in file names and must survive untouched.
        val cleaned = trimmed.map { char ->
            if (char == '\\' || char.code < 0x20 || char.code == 0x7F) '_' else char
        }.joinToString("")
        return cleaned.take(255)
    }

    private fun disambiguate(name: String, attempt: Int): String {
        val stem = name.substringBeforeLast('.', name)
        val extension = name.substringAfterLast('.', "")
        return if (extension.isEmpty()) "$stem ($attempt)" else "$stem ($attempt).$extension"
    }

    private fun mimeTypeOf(file: File): String {
        if (file.isDirectory) return DocumentsContract.Document.MIME_TYPE_DIR
        val extension = file.extension.lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
            ?: "application/octet-stream"
    }

    companion object {
        private const val TAG = "FylzFilesProvider"
        private const val THUMBNAIL_CACHE_DIR = "video-thumbnails"

        internal const val METHOD_MOVE_AS = "fylz:moveAs"
        internal const val METHOD_SET_LAST_MODIFIED = "fylz:setLastModified"
        private const val EXTRA_TARGET_PARENT_ID = "targetParentId"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_DOCUMENT_ID = "documentId"
        private const val EXTRA_LAST_MODIFIED = "lastModified"
        private const val EXTRA_DONE = "done"

        /** Must match the authority declared in `src/full/AndroidManifest.xml`. */
        const val AUTHORITY: String = "io.github.mbaliga.fylz.files"

        /** Root id of the primary shared volume, mirroring `ExternalStorageProvider`. */
        const val PRIMARY_ROOT_ID: String = "primary"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES,
            DocumentsContract.Root.COLUMN_ICON,
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
        )

        /**
         * The `java.io.File` + `StorageManager.getStorageVolumes()` backend, shared with
         * [FileStorageProvider] so the provider and the launch surface can never disagree about
         * which volumes exist or what their ids are.
         */
        internal fun discoverVolumes(context: Context): List<VolumeDescriptor> {
            val storageManager = context.getSystemService(StorageManager::class.java)
                ?: return listOfNotNull(primaryFallback())
            val volumes = runCatching { storageManager.storageVolumes }.getOrNull()
                ?: return listOfNotNull(primaryFallback())
            val discovered = volumes.mapNotNull { volume ->
                if (volume.state != Environment.MEDIA_MOUNTED &&
                    volume.state != Environment.MEDIA_MOUNTED_READ_ONLY
                ) {
                    return@mapNotNull null
                }
                val directory = runCatching { volume.directory }.getOrNull() ?: return@mapNotNull null
                VolumeDescriptor(
                    rootId = if (volume.isPrimary) PRIMARY_ROOT_ID else (volume.uuid ?: directory.name),
                    title = runCatching { volume.getDescription(context) }.getOrNull()
                        ?: if (volume.isPrimary) "Internal storage" else directory.name,
                    directory = directory,
                    primary = volume.isPrimary,
                    removable = volume.isRemovable,
                    readOnly = volume.state == Environment.MEDIA_MOUNTED_READ_ONLY,
                )
            }
            return discovered.ifEmpty { listOfNotNull(primaryFallback()) }
        }

        private fun primaryFallback(): VolumeDescriptor? {
            @Suppress("DEPRECATION")
            val directory = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
                ?: return null
            return VolumeDescriptor(
                rootId = PRIMARY_ROOT_ID,
                title = "Internal storage",
                directory = directory,
                primary = true,
                removable = false,
                readOnly = false,
            )
        }

        /**
         * Moves [source] into [targetParent] as [name] in one step. Both must be this provider's
         * uris. Throws when the item was not moved.
         */
        internal fun moveAs(
            resolver: ContentResolver,
            source: android.net.Uri,
            targetParent: android.net.Uri,
            name: String,
        ): android.net.Uri? {
            val extras = Bundle().apply {
                putString(EXTRA_TARGET_PARENT_ID, DocumentsContract.getDocumentId(targetParent))
                putString(EXTRA_NAME, name)
            }
            val documentId = resolver.call(AUTHORITY, METHOD_MOVE_AS, DocumentsContract.getDocumentId(source), extras)
                ?.getString(EXTRA_DOCUMENT_ID)
                ?: return null
            return DocumentsContract.buildDocumentUriUsingTree(targetParent, documentId)
        }

        /** Sets the modified date of [document], one of this provider's uris. False when Android refuses. */
        internal fun setLastModified(resolver: ContentResolver, document: android.net.Uri, millis: Long): Boolean {
            val extras = Bundle().apply { putLong(EXTRA_LAST_MODIFIED, millis) }
            return resolver.call(AUTHORITY, METHOD_SET_LAST_MODIFIED, DocumentsContract.getDocumentId(document), extras)
                ?.getBoolean(EXTRA_DONE, false) == true
        }

        /** Builds the tree URI this provider serves for a given root id. */
        fun treeUri(rootId: String, relativePath: String = ""): android.net.Uri =
            DocumentsContract.buildTreeDocumentUri(AUTHORITY, "$rootId:$relativePath")

        /**
         * The folder [uri] sits in, or null when the document id does not say (or [uri] is a root).
         * Fylz's provider and Android's own storage provider both use `<root>:<path>` ids; other
         * providers' ids are opaque.
         */
        fun parentDocumentUri(uri: android.net.Uri): android.net.Uri? {
            val ownDocument = uri.authority == AUTHORITY
            if (!ownDocument && uri.authority != SafStorageProvider.EXTERNAL_STORAGE_AUTHORITY) return null
            val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
            val path = documentId.substringAfter(':', "").trimEnd('/')
            if (path.isEmpty()) return null
            val rootId = documentId.substringBefore(':')
            val parentPath = path.substringBeforeLast('/', "")
            return if (ownDocument) {
                documentUri(rootId, parentPath)
            } else {
                runCatching { DocumentsContract.buildDocumentUriUsingTree(uri, "$rootId:$parentPath") }.getOrNull()
            }
        }

        /** Builds the document URI for a path inside a tree served by this provider. */
        fun documentUri(rootId: String, relativePath: String = ""): android.net.Uri =
            DocumentsContract.buildDocumentUriUsingTree(
                treeUri(rootId, relativePath),
                "$rootId:$relativePath",
            )
    }
}

/** Description of one mounted storage volume, shared by the provider and the launch surface. */
internal data class VolumeDescriptor(
    val rootId: String,
    val title: String,
    val directory: File,
    val primary: Boolean,
    val removable: Boolean,
    val readOnly: Boolean,
)

private fun MediaMetadataRetriever.use(block: (MediaMetadataRetriever) -> Bitmap?): Bitmap? =
    try {
        block(this)
    } catch (error: IOException) {
        null
    } catch (error: RuntimeException) {
        null
    } finally {
        runCatching { release() }
    }
