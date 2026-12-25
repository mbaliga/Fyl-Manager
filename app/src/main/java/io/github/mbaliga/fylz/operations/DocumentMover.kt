package io.github.mbaliga.fylz.operations

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import io.github.mbaliga.fylz.storage.FylzFilesDocumentsProvider
import io.github.mbaliga.fylz.storage.SafStorageProvider

/**
 * Moves an item inside one storage by renaming it: nothing is rewritten, no space is needed and the
 * item keeps its dates. Anything else is left to the caller's verified copy.
 */
internal class DocumentMover(private val resolver: ContentResolver) {

    private data class Route(val source: DocNode, val sourceParent: Uri, val target: DocNode)

    /** Whether [source] and [destinationDirectory] are on one storage that can move between them. */
    fun canMove(source: DocNode, destinationDirectory: DocNode): Boolean = route(source, destinationDirectory) != null

    /**
     * Moves [source] into [destinationDirectory] as [name]. Null means that nothing happened and the
     * original is where it was. Throws when the outcome cannot be confirmed: the caller must then
     * neither copy nor delete anything.
     */
    fun move(source: DocNode, destinationDirectory: DocNode, name: String): DocNode? {
        val route = route(source, destinationDirectory) ?: return null
        val sameName = name == route.source.name
        // Android's provider has no single step for a move under another name.
        if (!sameName && route.source.uri.authority != FylzFilesDocumentsProvider.AUTHORITY) return null
        if (route.target.findChild(resolver, name) != null) return null

        val movedUri = try {
            if (sameName) {
                DocumentsContract.moveDocument(resolver, route.source.uri, route.sourceParent, route.target.uri)
            } else {
                FylzFilesDocumentsProvider.moveAs(resolver, route.source.uri, route.target.uri, name)
            }
        } catch (_: Exception) {
            null
        }
        if (movedUri != null) {
            // The provider answers inside the source's tree, which need not reach the new place.
            val uri = DocumentsContract.buildDocumentUriUsingTree(
                route.target.uri,
                DocumentsContract.getDocumentId(movedUri),
            )
            return DocNode.load(resolver, uri) ?: unconfirmed(source.name)
        }
        if (route.source.refresh(resolver) != null) return null
        return route.target.findChild(resolver, name) ?: unconfirmed(source.name)
    }

    private fun unconfirmed(name: String): Nothing =
        error("The move of $name could not be confirmed. Nothing was deleted. Check both folders.")

    private fun route(source: DocNode, destinationDirectory: DocNode): Route? {
        val from = DeviceStorage.placeOf(source.uri) ?: return null
        val to = DeviceStorage.placeOf(destinationDirectory.uri) ?: return null
        if (from.path.isEmpty() || !from.rootId.equals(to.rootId, ignoreCase = true)) return null
        if (DeviceStorage.isSameOrInside(resolver, destinationDirectory.uri, source.uri)) return null

        val ownSource = throughFylz(source)
        val ownTarget = throughFylz(destinationDirectory)
        if (ownSource != null && ownTarget != null) return routeOf(ownSource, ownTarget)

        val external = SafStorageProvider.EXTERNAL_STORAGE_AUTHORITY
        if (source.uri.authority != external || destinationDirectory.uri.authority != external) return null
        return routeOf(source, destinationDirectory)
    }

    private fun routeOf(source: DocNode, target: DocNode): Route? {
        if (source.flags and DocumentsContract.Document.FLAG_SUPPORTS_MOVE == 0 || !target.canWrite) return null
        val parent = FylzFilesDocumentsProvider.parentDocumentUri(source.uri) ?: return null
        return Route(source, parent, target)
    }

    /** [node] through Fylz's own provider, when that provider can reach and change it. */
    private fun throughFylz(node: DocNode): DocNode? {
        if (node.uri.authority == FylzFilesDocumentsProvider.AUTHORITY) return node
        val own = DeviceStorage.ownUri(node.uri) ?: return null
        return runCatching { DocNode.load(resolver, own) }.getOrNull()
            ?.takeIf { it.canWrite && it.isDirectory == node.isDirectory && it.size == node.size }
    }
}
