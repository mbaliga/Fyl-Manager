package io.github.mbaliga.fylz.operations

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import io.github.mbaliga.fylz.storage.FylzFilesDocumentsProvider
import io.github.mbaliga.fylz.storage.SafStorageProvider

/**
 * Tells where a document sits on the device's own storage.
 *
 * Fylz's provider and Android's storage provider both use `<root>:<path>` document ids for the same
 * files, so one folder can arrive under two different uris: browsed in Fylz, or picked in the system
 * folder picker. Anything that must know whether two uris are the same place asks here instead of
 * comparing uris. Every other provider's ids are opaque.
 */
internal object DeviceStorage {
    data class Place(val rootId: String, val path: String)

    fun placeOf(uri: Uri): Place? {
        val external = uri.authority == SafStorageProvider.EXTERNAL_STORAGE_AUTHORITY
        if (!external && uri.authority != FylzFilesDocumentsProvider.AUTHORITY) return null
        val documentId = documentIdOf(uri) ?: return null
        if (':' !in documentId) return null
        val rootId = documentId.substringBefore(':')
        val path = documentId.substringAfter(':').trim('/')
        if (path.isNotEmpty() && path.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        // Android's provider also lists the Documents folder as a root of its own.
        if (external && rootId == HOME_ROOT_ID) {
            return Place(
                FylzFilesDocumentsProvider.PRIMARY_ROOT_ID,
                if (path.isEmpty()) DOCUMENTS_FOLDER else "$DOCUMENTS_FOLDER/$path",
            )
        }
        return Place(rootId, path)
    }

    /** The same document through Fylz's own provider, or null when it is not on device storage. */
    fun ownUri(uri: Uri): Uri? =
        placeOf(uri)?.let { FylzFilesDocumentsProvider.documentUri(it.rootId, it.path) }

    fun isSame(first: Uri, second: Uri): Boolean {
        val firstPlace = placeOf(first)
        val secondPlace = placeOf(second)
        if (firstPlace != null && secondPlace != null) {
            return firstPlace.rootId.equals(secondPlace.rootId, ignoreCase = true) &&
                firstPlace.path.equals(secondPlace.path, ignoreCase = true)
        }
        return first == second ||
            (first.authority == second.authority && documentIdOf(first).let { it != null && it == documentIdOf(second) })
    }

    /**
     * Whether [document] is [folder] or sits anywhere inside it. A provider that cannot answer
     * counts as yes, because every caller uses this to refuse.
     */
    fun isSameOrInside(resolver: ContentResolver, document: Uri, folder: Uri): Boolean {
        if (isSame(document, folder)) return true
        val place = placeOf(document)
        val folderPlace = placeOf(folder)
        if (place != null && folderPlace != null) {
            return place.rootId.equals(folderPlace.rootId, ignoreCase = true) &&
                (folderPlace.path.isEmpty() || place.path.startsWith("${folderPlace.path}/", ignoreCase = true))
        }
        if (document.authority != folder.authority) return false
        return runCatching { DocumentsContract.isChildDocument(resolver, folder, document) }.getOrDefault(true)
    }

    /** Gives [node] the date of the file it was copied from. Only device storage can do this. */
    fun keepDate(resolver: ContentResolver, node: DocNode, lastModified: Long?) {
        if (lastModified == null || lastModified <= 0L) return
        val own = ownUri(node.uri) ?: return
        runCatching { FylzFilesDocumentsProvider.setLastModified(resolver, own, lastModified) }
    }

    private fun documentIdOf(uri: Uri): String? = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()

    private const val HOME_ROOT_ID = "home"
    private const val DOCUMENTS_FOLDER = "Documents"
}
