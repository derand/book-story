/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.model.file

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.anggrayudi.storage.file.DocumentFileCompat
import com.anggrayudi.storage.file.getAbsolutePath
import ua.acclorite.book_story.core.log.logE
import ua.acclorite.book_story.core.log.messageForLog
import ua.acclorite.book_story.core.log.timed
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

private const val TAG = "CachedFile"

/**
 * A file or directory behind a document URI, or a file the app owns.
 *
 * Faster than [androidx.documentfile.provider.DocumentFile]: what a listing
 * already said ([CachedFileBuilder]) is not asked again, and the rest is asked
 * once, on first use, and kept for this instance — so an instance describes the
 * file as it was then, not as it is now.
 */
class CachedFile(
    private val context: Context,
    val uri: Uri,
    private val builder: CachedFileBuilder? = null,
    /**
     * The file itself, when the app owns it rather than reaching it through a
     * provider — a book copied into the app's own storage because the app that
     * handed it over exposed no location for it.
     *
     * Everything a provider would be asked for is read straight off the file
     * instead, and [rawFile] hands it over as it is: there is nothing to copy,
     * the copy is what this is.
     */
    private val localFile: File? = null
) {
    private data class QueryParams(
        val name: String,
        /**
         * Null where the provider did not say. `COLUMN_SIZE` and
         * `COLUMN_LAST_MODIFIED` are required columns whose *value* may be null,
         * documented as "if unknown", and unknown is not zero: a 100 KB book
         * dated 1970 is a provider that will not answer, not a file from 1970.
         */
        val size: Long?,
        val lastModified: Long?,
        val isDirectory: Boolean
    )

    private val queryParams by lazy {
        getFileQueryParams()
    }
    val path: String by lazy { builder?.path ?: getFilePath() }

    /**
     * What identifies this file to the parse cache.
     *
     * Normally the path. A provider that exposes no location leaves it empty,
     * and an empty path is not an identity: two such books whose size and
     * modification time also went unreported would share one cache entry, and
     * the second would open showing the first one's text. The URI is unique per
     * document, which is exactly what is needed until the book is kept and
     * gains a real path of its own.
     */
    val cacheKey: String
        get() = documentId?.let { "${uri.authority}|$it" } ?: path.ifBlank { uri.toString() }

    /**
     * What [cacheKey] was before a document id was stored, so an entry
     * written under the old identity can be moved to the new one instead of the
     * book being parsed again to produce the very same text.
     */
    val legacyCacheKey: String get() = path.ifBlank { uri.toString() }

    /**
     * Whether the source says enough about itself to be cached against.
     *
     * The parse cache keys on the identity plus size and modification time, and
     * the last two exist to notice the file changing underneath it. A provider
     * that reports neither leaves an entry that can never go stale and can never
     * be invalidated — so nothing is written, and nothing is read.
     */
    val hasKnownMetadata: Boolean
        get() = builder?.size != null && builder.lastModified != null ||
                queryParams.size != null && queryParams.lastModified != null

    /**
     * Who holds this document and what that provider calls it, or null when there
     * is no provider behind it — a file the app owns, or a URI another app handed
     * over that is not a document URI at all, such as one from MediaStore.
     *
     * This is what SAF promises and a path is not: unique within the provider and
     * durable, since the long-term permission grants are issued against it. It
     * costs nothing to read — the id is already in the URI.
     */
    val documentAuthority: String? by lazy {
        if (documentId == null) null else uri.authority
    }
    val documentId: String? by lazy {
        if (localFile != null) return@lazy null
        try {
            if (!DocumentsContract.isDocumentUri(context, uri)) null
            else DocumentsContract.getDocumentId(uri)
        } catch (e: Exception) {
            null
        }
    }
    private val rawFileCopy = lazy { storeInCache() }

    /**
     * The book as a real file, for parsers that need a path. Behind a provider
     * this is a copy of the whole book, made on first read and kept until
     * [releaseRawFile].
     */
    val rawFile: File? by rawFileCopy

    /**
     * Deletes the copy [rawFile] made, if it made one. For whoever is done with
     * this file: nothing else deletes a copy before the app is left. Makes no
     * copy, and never touches a file the app owns. A [rawFile] read afterwards
     * returns the deleted path, which the parsers treat as unreadable.
     */
    fun releaseRawFile() {
        if (localFile != null || !rawFileCopy.isInitialized()) return
        rawFileCopy.value
            ?.takeIf { it.parentFile?.name == COPIES_DIR_NAME }
            ?.delete()
    }

    val name: String get() = builder?.name ?: queryParams.name
    val size: Long get() = builder?.size ?: queryParams.size ?: 0
    val lastModified: Long get() = builder?.lastModified ?: queryParams.lastModified ?: 0
    val isDirectory: Boolean get() = builder?.isDirectory ?: queryParams.isDirectory

    fun canAccess(): Boolean {
        localFile?.let { return it.exists() && it.canRead() }

        return try {
            context.contentResolver.query(uri, null, null, null, null)
                ?.use { true } ?: false
        } catch (e: Exception) {
            false
        }
    }

    fun openInputStream(): InputStream? {
        localFile?.let {
            return try {
                it.inputStream()
            } catch (e: Exception) {
                logE(TAG, e.messageForLog())
                null
            }
        }

        return try {
            context.contentResolver.openInputStream(uri)
                ?: throw Exception("Failed to open InputStream for URI: $uri")
        } catch (e: Exception) {
            logE(TAG, e.messageForLog())
            null
        }
    }

    fun listFiles(forEach: ((CachedFile) -> Unit)? = null): List<CachedFile> {
        if (!isDirectory || !canAccess()) return emptyList()

        val cachedFiles = mutableListOf<CachedFile>()

        val nameColumn = DocumentsContract.Document.COLUMN_DISPLAY_NAME
        val uriColumn = DocumentsContract.Document.COLUMN_DOCUMENT_ID
        val sizeColumn = DocumentsContract.Document.COLUMN_SIZE
        val lastModifiedColumn = DocumentsContract.Document.COLUMN_LAST_MODIFIED
        val isDirectoryColumn = DocumentsContract.Document.COLUMN_MIME_TYPE

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            uri,
            DocumentsContract.getDocumentId(uri)
        )

        context.contentResolver.query(
            childrenUri,
            arrayOf(
                nameColumn,
                uriColumn,
                sizeColumn,
                lastModifiedColumn,
                isDirectoryColumn
            ),
            null, null, null
        )?.use { cursor ->
            if (cursor.count == 0) {
                return emptyList()
            }

            try {
                val nameIndex = cursor.getColumnIndexOrThrow(nameColumn)
                val uriIndex = cursor.getColumnIndexOrThrow(uriColumn)
                val sizeIndex = cursor.getColumnIndexOrThrow(sizeColumn)
                val lastModifiedIndex = cursor.getColumnIndexOrThrow(lastModifiedColumn)
                val isDirectoryIndex = cursor.getColumnIndexOrThrow(isDirectoryColumn)

                while (cursor.moveToNext()) {
                    val nameQuery = cursor.getString(nameIndex)
                    val pathQuery = "$path/$nameQuery"
                    val uriQuery = DocumentsContract.buildDocumentUriUsingTree(
                        uri,
                        cursor.getString(uriIndex)
                    )
                    // Null rather than zero where the provider says nothing: a
                    // child arrives with its metadata already filled in, and the
                    // parse cache has to be able to tell unknown from empty.
                    val sizeQuery = if (cursor.isNull(sizeIndex)) null
                    else cursor.getLong(sizeIndex)
                    val lastModifiedQuery = if (cursor.isNull(lastModifiedIndex)) null
                    else cursor.getLong(lastModifiedIndex)
                    val isDirectoryQuery = cursor.getString(isDirectoryIndex) ==
                            DocumentsContract.Document.MIME_TYPE_DIR

                    val queryFile = CachedFileCompat.fromUri(
                        context = context,
                        uri = uriQuery,
                        builder = CachedFileCompat.build(
                            name = nameQuery,
                            path = pathQuery,
                            size = sizeQuery,
                            lastModified = lastModifiedQuery,
                            isDirectory = isDirectoryQuery
                        )
                    )

                    forEach?.invoke(queryFile)
                    cachedFiles.add(queryFile)
                }
            } catch (e: CancellationException) {
                // A walk stopped from inside [forEach]: it has to reach the
                // caller, not end this one directory's listing as a failure.
                throw e
            } catch (e: Exception) {
                // What was read so far is still returned, so the caller sees a
                // partial listing; the log says how partial.
                logE(
                    TAG,
                    "Listing stopped after ${cachedFiles.size} of ${cursor.count}: " +
                        e.messageForLog()
                )
            }
        }

        return cachedFiles
    }

    /**
     * Every file under this directory, one query per directory.
     *
     * [checkCancelled] runs before each of those queries and stops the walk by
     * throwing. A walk is blocking I/O, so cancelling the coroutine it runs in
     * does not reach it otherwise — and over a cloud provider a whole tree is
     * minutes of round trips nobody is waiting for any more.
     */
    fun walk(
        includeDirectories: Boolean = false,
        checkCancelled: () -> Unit = {},
        forEach: ((CachedFile) -> Unit)? = null
    ): List<CachedFile> {
        checkCancelled()
        val cachedFiles = mutableListOf<CachedFile>()

        listFiles {
            when (it.isDirectory) {
                false -> {
                    forEach?.invoke(it)
                    cachedFiles.add(it)
                }

                true -> {
                    if (includeDirectories) cachedFiles.add(it)
                    cachedFiles.addAll(it.walk(includeDirectories, checkCancelled, forEach))
                }
            }
        }

        return cachedFiles
    }

    /**
     * Copies the file into [copiesDir] and provides [File]. A copy is the only way
     * to hand the file to something that needs a real path rather than a stream —
     * `ZipFile`, and so every EPUB parser — since the book itself lives behind a
     * document URI.
     *
     * @return null if the file is directory or failed
     */
    private fun storeInCache(): File? = localFile ?: timed(
        "    copy book",
        describe = { file -> "${(file?.length() ?: 0) / 1024} KB" }
    ) {
        if (isDirectory) return@timed null
        val dir = copiesDir(context)
        if (!dir.exists() && !dir.mkdirs()) return@timed null
        val cacheFile = File(dir, UUID.randomUUID().toString())

        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                BufferedOutputStream(FileOutputStream(cacheFile)).use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("Failed to open InputStream.")
        } catch (e: Exception) {
            logE(TAG, e.messageForLog())
            return@timed null
        }

        cacheFile
    }

    private fun getFileQueryParams(): QueryParams {
        localFile?.let {
            return QueryParams(
                name = it.name,
                size = it.length(),
                lastModified = it.lastModified(),
                isDirectory = it.isDirectory
            )
        }

        val nameColumn = DocumentsContract.Document.COLUMN_DISPLAY_NAME
        val sizeColumn = DocumentsContract.Document.COLUMN_SIZE
        val lastModifiedColumn = DocumentsContract.Document.COLUMN_LAST_MODIFIED
        val mimeTypeColumn = DocumentsContract.Document.COLUMN_MIME_TYPE

        if (
            builder?.name != null &&
            builder.size != null &&
            builder.lastModified != null &&
            builder.isDirectory != null
        ) {
            return QueryParams(
                name = builder.name,
                size = builder.size,
                lastModified = builder.lastModified,
                isDirectory = builder.isDirectory
            )
        }

        // A null projection, and every column read by name and tolerated when
        // absent, rather than asking for the four DocumentsContract columns.
        // Those names belong to a documents provider, and a URI arriving from
        // another app need not come from one: MediaStore — what a chat app or a
        // mail client shares — rejects the query outright with "Invalid column
        // last_modified", so a book that opens everywhere else would not open
        // when it arrived that way.
        context.contentResolver.query(
            uri,
            null, null, null, null
        )?.use { cursor ->
            try {
                if (cursor.moveToFirst()) {
                    fun stringOf(column: String): String? = cursor
                        .getColumnIndex(column)
                        .takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { cursor.getString(it) }

                    fun longOf(column: String): Long? = cursor
                        .getColumnIndex(column)
                        .takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { cursor.getLong(it) }

                    val name = builder?.name ?: stringOf(nameColumn)
                    val mimeType = stringOf(mimeTypeColumn)

                    if (name != null) {
                        return QueryParams(
                            name = name,
                            size = builder?.size ?: longOf(sizeColumn),
                            lastModified = builder?.lastModified
                                ?: longOf(lastModifiedColumn)
                                ?: longOf(MEDIA_STORE_DATE_MODIFIED)?.times(1000),
                            isDirectory = when (mimeType) {
                                null -> builder?.isDirectory ?: false
                                else -> mimeType == DocumentsContract.Document.MIME_TYPE_DIR
                            }
                        )
                    }
                }
            } catch (e: Exception) {
                logE(TAG, e.messageForLog())
            }
        }

        return QueryParams(
            name = "unknown_${UUID.randomUUID()}",
            size = null,
            lastModified = null,
            isDirectory = false
        )
    }

    private fun getFilePath(): String {
        localFile?.let { return it.absolutePath }

        val tempFile = DocumentFileCompat.fromUri(context, uri)
        return tempFile?.getAbsolutePath(context)?.trimEnd('/') ?: ""
    }

    companion object {

        /**
         * Where [rawFile] puts its copies — a directory of their own inside the
         * cache rather than the cache itself, so that dropping them cannot take
         * anything else with it. The cache also holds the parse cache and the
         * reader's image files, which are meant to outlive a book being closed,
         * and the image loader's own store.
         */
        private const val COPIES_DIR_NAME = "raw_copies"

        /** MediaStore's own spelling of the modification time, in seconds. */
        private const val MEDIA_STORE_DATE_MODIFIED = "date_modified"

        private fun copiesDir(context: Context): File =
            File(context.cacheDir, COPIES_DIR_NAME)

        /** What [retireCopies] renames [COPIES_DIR_NAME] to, plus a unique suffix. */
        private const val RETIRED_COPIES_PREFIX = "$COPIES_DIR_NAME.old-"

        /**
         * Drops every copy [rawFile] has made — the ones still not released,
         * such as the last book opened. For the way out of the app, when nothing
         * is reading a copy any more.
         */
        fun clearCopies(context: Context) {
            copiesDir(context).deleteRecursively()
        }

        /**
         * Moves the copies of earlier runs out of the way, for [deleteRetiredCopies]
         * to delete later. A single rename, cheap enough for the main thread: call
         * it at app start, before anything can make a copy, and a copy made after
         * it lands in a fresh directory that the deletion never touches.
         *
         * Deleting in place instead raced the first open of a cold start ("Open
         * with", or a back stack restored into the reader): the deletion ran in the
         * background and could take the copy that open had just made.
         */
        fun retireCopies(context: Context) {
            val dir = copiesDir(context)
            if (!dir.exists()) return
            val retired = File(context.cacheDir, RETIRED_COPIES_PREFIX + System.nanoTime())
            // Left in place when the rename fails: the next start tries again, and
            // deleting it here would bring the race back.
            if (!dir.renameTo(retired)) logE(TAG, "Could not retire the old book copies.")
        }

        /** Deletes what [retireCopies] moved aside. Slow; off the main thread. */
        fun deleteRetiredCopies(context: Context) {
            context.cacheDir
                .listFiles { file -> file.name.startsWith(RETIRED_COPIES_PREFIX) }
                ?.forEach { it.deleteRecursively() }
        }
    }
}