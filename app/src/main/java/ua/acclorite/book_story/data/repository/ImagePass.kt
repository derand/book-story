/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.repository

import ua.acclorite.book_story.core.log.BOOK_TIMING
import ua.acclorite.book_story.core.log.bookTimingNote
import ua.acclorite.book_story.core.log.timed
import ua.acclorite.book_story.data.cache.ImageMemoryBudget
import ua.acclorite.book_story.data.cache.ParseCache
import ua.acclorite.book_story.data.cache.ReaderImageFiles
import ua.acclorite.book_story.data.model.file.CachedFile
import ua.acclorite.book_story.data.parser.image.BookImageLoader
import ua.acclorite.book_story.domain.model.reader.BookImage
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The reader's image pass: resolves a book's image srcs, reporting each as soon
 * as it is available, cheapest source first:
 *
 * 1. cached blobs — already on disk, so nothing is read or written;
 * 2. session files an earlier open of this book left behind — likewise;
 * 3. parsed bytes a fresh parse just produced;
 * 4. a scan of the source book file for whatever is left.
 *
 * Bytes from 3 and 4 have to be put somewhere: a parse-cache blob whenever
 * this book has a cache entry to hold one (so the next open lands in 1),
 * otherwise memory while the budget lasts and a session file after that (so
 * the next open in this process lands in 2).
 *
 * Plain blocking I/O; the caller picks the dispatcher and resolves the file.
 */
@Singleton
class ImagePass @Inject constructor(
    private val parseCache: ParseCache,
    private val readerImageFiles: ReaderImageFiles,
    private val bookImageLoader: BookImageLoader
) {

    /**
     * Runs one pass over [srcs] of the book [bookId], read from [file].
     *
     * [capMb] is the parse-cache cap, 0 when the cache is off. [startedAt] is the
     * [System.nanoTime] the caller started at, so the timing note covers
     * resolving the file too. The source scan is plain blocking I/O with nowhere
     * to observe cancellation, so it runs on after the pass is cancelled;
     * [isActive] is what stops it publishing — else it would keep writing files
     * into a directory the closing reader has just deleted.
     */
    fun run(
        bookId: Int,
        file: CachedFile,
        srcs: Set<String>,
        parsed: Map<String, ByteArray>,
        capMb: Int,
        startedAt: Long,
        isActive: () -> Boolean,
        onImage: (src: String, image: BookImage.Ready) -> Unit,
        budget: ImageMemoryBudget = ImageMemoryBudget()
    ) {
        Run(bookId, file, srcs, capMb, startedAt, isActive, onImage, budget).run(parsed)
    }

    /** One pass, with what it counts on the way. */
    private inner class Run(
        private val bookId: Int,
        private val file: CachedFile,
        private val srcs: Set<String>,
        capMb: Int,
        private val startedAt: Long,
        private val isActive: () -> Boolean,
        private val onImage: (src: String, image: BookImage.Ready) -> Unit,
        private val budget: ImageMemoryBudget
    ) {
        private val maxBytes = capMb.toLong() * 1024 * 1024

        // The same condition the text obeys: an entry can only be kept against
        // a source that says how big it is and when it changed, and a blob lives
        // inside the text's entry.
        private val cachingEnabled = capMb > 0 && file.hasKnownMetadata

        // The pass runs off the critical path, so what a reader notices is not
        // its total but when the *first* image lands.
        private var firstImageMs = -1L
        private var delivered = 0
        private var wroteBlob = false

        // Where the bytes this pass produced ended up, in KB — the three are
        // exclusive, so they say what the pass cost the disk and what it cost
        // memory.
        private var blobKb = 0L
        private var sessionKb = 0L
        private var memoryKb = 0L

        fun run(parsed: Map<String, ByteArray>) {
            val fromBlobs = timed(
                "  images: blobs",
                describe = { "${it.size} of ${srcs.size}" }
            ) { blobs() }
            fromBlobs.forEach { (src, file) -> deliver(src, BookImage.Ready.InFile(file)) }

            // Written while this book was open earlier in the session and kept on
            // purpose; re-extracting them would only overwrite identical files.
            val fromSession = timed(
                "  images: session files",
                describe = { "${it.size} of ${srcs.size - fromBlobs.size}" }
            ) {
                readerImageFiles.existing(bookId, srcs - fromBlobs.keys)
            }
            fromSession.forEach { (src, file) -> deliver(src, BookImage.Ready.InFile(file)) }

            var stillMissing = srcs - fromBlobs.keys - fromSession.keys
            val fromParsed = stillMissing.count { parsed.containsKey(it) }
            // A fresh parse already read these; handing them over now is what
            // lets the reader drop them from the text.
            stillMissing.forEach { src -> parsed[src]?.let { publish(src, it) } }

            stillMissing = stillMissing - parsed.keys
            val scanned = stillMissing.size
            if (stillMissing.isNotEmpty()) {
                // The only source that reads the book file — a disk read locally,
                // a network read from a cloud provider. Includes writing each
                // image out, since the scan publishes as it goes.
                timed("  images: scan source", describe = { "$scanned asked for" }) {
                    bookImageLoader.loadImages(
                        file, stillMissing, isActive = isActive, onImage = ::publish
                    )
                }
            }

            // One cap check for the whole pass, rather than one per image.
            if (wroteBlob && isActive()) timed("  images: cap") {
                parseCache.trimToSizeKeeping(
                    file.cacheKey, file.size, file.lastModified, maxBytes
                )
            }

            bookTimingNote {
                val ms = (System.nanoTime() - startedAt) / 1_000_000
                "images: $delivered of ${srcs.size} in $ms ms, first at " +
                    "$firstImageMs ms — ${fromBlobs.size} blob, " +
                    "${fromSession.size} session, $fromParsed parsed, " +
                    "$scanned scanned; wrote $blobKb KB blob, " +
                    "$sessionKb KB session, $memoryKb KB memory" +
                    if (isActive()) "" else " (cancelled)"
            }
        }

        private fun blobs(): Map<String, File> =
            if (cachingEnabled) parseCache.imageBlobFiles(
                file.cacheKey, file.size, file.lastModified, srcs
            ) else emptyMap()

        private fun deliver(src: String, image: BookImage.Ready) {
            delivered++
            if (BOOK_TIMING && firstImageMs < 0) {
                firstImageMs = (System.nanoTime() - startedAt) / 1_000_000
            }
            onImage(src, image)
        }

        private fun publish(src: String, bytes: ByteArray) {
            if (!isActive()) return
            val blob = if (cachingEnabled) parseCache.writeImageBlob(
                file.cacheKey, file.size, file.lastModified, src, bytes
            ) else null
            wroteBlob = wroteBlob || blob != null
            when {
                // A blob is written for the sake of the *next* session, so the
                // budget has nothing to save here.
                blob != null -> {
                    blobKb += bytes.size / 1024
                    deliver(src, BookImage.Ready.InFile(blob))
                }
                budget.claim(bytes.size) -> {
                    memoryKb += bytes.size / 1024
                    deliver(src, BookImage.Ready.InMemory(bytes))
                }
                else -> readerImageFiles.write(bookId, src, bytes)
                    ?.let {
                        sessionKb += bytes.size / 1024
                        deliver(src, BookImage.Ready.InFile(it))
                    }
            }
        }
    }
}
