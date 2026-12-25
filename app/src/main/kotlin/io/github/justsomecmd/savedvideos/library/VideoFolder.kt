package io.github.justsomecmd.savedvideos.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream

/**
 * The export's folder, on the phone or a USB drive, by the address Android's folder picker gave.
 * Files in it are reached by their path, without listing folders, which is slow with thousands of
 * videos.
 */
class VideoFolder private constructor(
    private val context: Context,
    val tree: Uri,
    private val rootId: String,
) {
    fun uri(path: String): Uri =
        DocumentsContract.buildDocumentUriUsingTree(tree, childId(rootId, path))

    /** Throws an [IOException] when the file isn't there, or the drive isn't. */
    fun open(path: String): InputStream =
        try {
            context.contentResolver.openInputStream(uri(path))
                ?: throw IOException("$path can't be opened")
        } catch (e: SecurityException) {
            throw IOException(e)
        } catch (e: IllegalArgumentException) {
            throw IOException(e)
        }

    fun openOrNull(path: String): InputStream? =
        try {
            open(path)
        } catch (_: IOException) {
            null
        }

    /** What a small file says, or null when it isn't there. */
    fun readText(path: String): String? =
        try {
            open(path).use { it.readBytes().decodeToString() }
        } catch (_: IOException) {
            null
        }

    /**
     * Writes the file [name] in the export's own folder. It's written next to the one that's there
     * first, so a drive taken out halfway leaves that one whole.
     */
    fun writeText(name: String, text: String) {
        val resolver = context.contentResolver
        val part = "$name.part"
        try {
            val new =
                if (exists(part)) uri(part)
                else
                    DocumentsContract.createDocument(
                        resolver,
                        DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
                        "application/octet-stream",
                        part,
                    ) ?: throw IOException("$part can't be made")
            (resolver.openOutputStream(new, "wt") ?: throw IOException("$part can't be opened"))
                .use { it.write(text.toByteArray()) }
            if (exists(name)) DocumentsContract.deleteDocument(resolver, uri(name))
            DocumentsContract.renameDocument(resolver, new, name)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            // Whatever the storage says when it's gone, or can't be written to
            throw IOException(e)
        }
    }

    private fun exists(path: String): Boolean = openOrNull(path)?.use { true } ?: false

    /** The names of the folders in the folder [path]. */
    fun folders(path: String): List<String> =
        folderIds(context, tree, childId(rootId, path)).map { it.second }

    companion object {
        private const val INDEX = "index.json"

        /** The name Tubedroid gives the folder. */
        private const val USUAL_NAME = "TubeArchivist export"

        /**
         * The export in the folder that was picked: that folder itself, or one right in it. Null
         * when there's none, or the drive it was on isn't plugged in.
         */
        fun find(context: Context, tree: Uri): VideoFolder? {
            val picked =
                try {
                    DocumentsContract.getTreeDocumentId(tree)
                } catch (_: IllegalArgumentException) {
                    return null
                }
            fun at(id: String) =
                VideoFolder(context, tree, id).takeIf { folder ->
                    folder.openOrNull(INDEX)?.use { true } ?: false
                }
            return at(picked)
                ?: at(childId(picked, USUAL_NAME))
                ?: folderIds(context, tree, picked).firstNotNullOfOrNull { at(it.first) }
        }

        // Files on the phone and on drives have their path in their ID
        private fun childId(parent: String, path: String): String =
            if (parent.endsWith(':') || parent.endsWith('/')) parent + path else "$parent/$path"

        private fun folderIds(
            context: Context,
            tree: Uri,
            parent: String,
        ): List<Pair<String, String>> =
            try {
                context.contentResolver
                    .query(
                        DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent),
                        arrayOf(
                            Document.COLUMN_DOCUMENT_ID,
                            Document.COLUMN_DISPLAY_NAME,
                            Document.COLUMN_MIME_TYPE,
                        ),
                        null,
                        null,
                        null,
                    )
                    ?.use { cursor ->
                        buildList {
                            while (cursor.moveToNext()) {
                                if (cursor.getString(2) == Document.MIME_TYPE_DIR) {
                                    add(cursor.getString(0) to cursor.getString(1).orEmpty())
                                }
                            }
                        }
                    }
                    .orEmpty()
            } catch (_: Exception) {
                // Whatever the storage says when it's gone
                emptyList()
            }
    }
}
