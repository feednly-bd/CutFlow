package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import com.example.model.PreviewFrameGrid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Preview frames for the timeline, generated ONCE per source media and then only ever read.
 *
 * Ownership: a frame set belongs to the SOURCE (identity = original uri + source duration, see
 * [PreviewFrameGrid.sourceIdentity]) at canonical absolute source timestamps (multiples of
 * [PreviewFrameGrid.INTERVAL_MS] from 0). It is never keyed by clip id, timeline position,
 * trim/split segment, zoom or scroll position - so Split, Trim, duplicate, move, scroll and
 * zoom are pure re-slicing of stored frames and can never trigger generation. The proxy uri is
 * only a faster file to decode FROM; frames are stored under the original source identity, so a
 * proxy arriving later does not regenerate anything either.
 *
 * Generation: [ensure] is called when a clip is added (and is a no-op for every source already
 * known). A new source is generated immediately, sequentially from start to end with one
 * retriever, frames appearing progressively via [revisions]. The job lives in this object's own
 * scope: recomposition, scrolling, selection, split/trim, zoom and play/pause can neither
 * cancel nor restart it. Already generated frames are never decoded again - an interrupted
 * generation resumes by skipping every frame already on disk.
 *
 * Storage: thumbnail-sized JPEGs in cacheDir (survive app restarts; validated by a completion
 * marker) plus a bounded in-memory LRU. Display code only reads ([peek] / [loadStored]);
 * [loadStored] reads the stored JPEG and never touches a video decoder, so scrolling can never
 * start frame generation.
 *
 * Exactness: frames are extracted with OPTION_CLOSEST (the frame closest to the exact grid
 * timestamp), not OPTION_CLOSEST_SYNC (nearest keyframe, which can be seconds away and made
 * neighbouring tiles repeat the same picture). CLOSEST_SYNC remains only as a last resort when
 * the exact frame cannot be decoded at all.
 */
object FilmstripCache {

    /** Canonical frame height; every strip (main, overlay, Precut/Cover) shares the same frames. */
    private const val FRAME_HEIGHT_PX = 160
    private const val MAX_FRAME_WIDTH_PX = 640
    private const val DISK_CAP_BYTES = 512L * 1024 * 1024

    /** One thumbnail decoder at a time: the preview player keeps the other hardware decoders. */
    private val decodeSlots = Semaphore(1)

    /** Quick first pictures: how many per source, and how many sources may make them at once. */
    private const val PREVIEW_COUNT = 12
    /** A sequentially decoded frame further than this from its grid time is not used. */
    private const val MAX_DRIFT_US = 100_000L
    private val previewSlots = Semaphore(2)

    /** identity -> grid time -> quick key-frame picture, held only until the exact frames are there. */
    private val previews = HashMap<String, java.util.TreeMap<Long, Bitmap>>()

    /** Generation scope: independent of composition and of any ViewModel lifecycle. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cache = object : LruCache<String, Bitmap>(
        minOf(48L * 1024 * 1024, maxOf(24L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8)).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Per-source revision, bumped as frames land so strips showing that source refresh. */
    private val _revisions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val revisions: StateFlow<Map<String, Int>> = _revisions.asStateFlow()

    private val lock = Any()
    /** identity -> decode uri of the running generation. */
    private val jobs = HashMap<String, Job>()
    /** identity -> decode uri it was completed (or failed) with; known sources never regenerate. */
    private val finished = HashMap<String, String>()

    fun identity(uri: String, durationMs: Long): String {
        val raw = PreviewFrameGrid.sourceIdentity(uri, durationMs)
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun memKey(identity: String, gridMs: Long) = "$identity@$gridMs"

    /** identity -> media width/height, learned from the first frame seen. Tiny, kept across
     *  memory-pressure clears so a remounted strip (split's second half, scroll back) sizes its
     *  tiles correctly on its very first frame instead of guessing 16:9 and then shifting. */
    private val ratios = HashMap<String, Float>()

    private fun recordRatio(id: String, bmp: Bitmap) {
        if (bmp.height > 0) synchronized(lock) { ratios[id] = bmp.width.toFloat() / bmp.height }
    }

    /** Known media ratio for this source (0 = not learned yet). Synchronous, composition-safe. */
    fun ratioFor(uri: String, durationMs: Long): Float =
        synchronized(lock) { ratios[identity(uri, durationMs)] } ?: 0f

    /** Memory-only lookup for composition. Never decodes, never generates. */
    fun peek(uri: String, durationMs: Long, gridMs: Long): Bitmap? {
        val id = identity(uri, durationMs)
        return cache.get(memKey(id, gridMs))?.also { recordRatio(id, it) }
    }

    /** Stand-in for a frame that is still being generated: the nearest quick picture, if any. */
    fun preview(uri: String, durationMs: Long, gridMs: Long): Bitmap? {
        val id = identity(uri, durationMs)
        return synchronized(lock) {
            val set = previews[id] ?: return@synchronized null
            val before = set.floorEntry(gridMs)
            val after = set.ceilingEntry(gridMs)
            when {
                before == null -> after?.value
                after == null -> before.value
                gridMs - before.key <= after.key - gridMs -> before.value
                else -> after.value
            }
        }
    }

    /** Suspends while this source's frames are being generated, so heavy codec work can wait its turn. */
    suspend fun awaitGeneration(uri: String, durationMs: Long) {
        val id = identity(uri, durationMs)
        synchronized(lock) { jobs[id] }?.join()
    }

    /**
     * Reads one already generated frame (memory, else the stored JPEG on disk). This is the
     * only loading display code may do: it never opens the video, so scroll/zoom/split can
     * never start generation through it.
     */
    suspend fun loadStored(context: Context, uri: String, durationMs: Long, gridMs: Long): Bitmap? {
        val id = identity(uri, durationMs)
        cache.get(memKey(id, gridMs))?.let { return it }
        return withContext(Dispatchers.IO) {
            val file = frameFile(context, id, gridMs)
            if (!file.isFile || file.length() == 0L) return@withContext null
            val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                ?: return@withContext null
            cache.put(memKey(id, gridMs), bmp)
            recordRatio(id, bmp)
            bmp
        }
    }

    /**
     * Makes sure [uri]'s frames exist, generating them start-to-end if this source is new.
     * Cheap and idempotent: for a known source (generating, completed, or already stored on
     * disk from an earlier session) it does nothing, which is why split/trim/scroll/zoom -
     * none of which create a new source - can never regenerate frames through here.
     * [decodeUri] is the file to read frames from (the proxy when one exists); frames are
     * always stored under [uri], the original source.
     */
    fun ensure(context: Context, uri: String, decodeUri: String, durationMs: Long) {
        if (durationMs <= 0L || uri.isBlank()) return
        val id = identity(uri, durationMs)
        synchronized(lock) {
            if (jobs.containsKey(id)) return
            val doneWith = finished[id]
            if (doneWith != null && doneWith == decodeUri) return
            // A different decode file for a finished source (proxy arrived, media relinked):
            // the stored frames are the same pictures at the same times, still no generation.
            if (doneWith != null) return
            val appContext = context.applicationContext
            jobs[id] = scope.launch {
                try {
                    // Key frames only, spread over the whole length: the strip is filled almost at once,
                    // without waiting for any other source. The exact frames then replace them.
                    if (!isStoredComplete(appContext, id, durationMs)) makePreviews(appContext, id, decodeUri, durationMs)
                    generate(appContext, id, decodeUri, durationMs)
                    synchronized(lock) { finished[id] = decodeUri }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Unreadable source: remember the failure so edits do not retry it forever.
                    synchronized(lock) { finished[id] = decodeUri }
                } finally {
                    synchronized(lock) { jobs.remove(id); previews.remove(id) }
                    bump(id)
                }
            }
        }
    }

    /** Drops in-memory frames under memory pressure; stored frames on disk are kept and re-read. */
    fun clear() {
        cache.evictAll()
        synchronized(lock) { previews.clear() }
        // Forget completion too: the next ensure (every commit calls it) then re-reads the stored
        // frames into memory in the background, so a later split still draws synchronously from
        // memory instead of flashing placeholders while JPEGs re-load. Nothing regenerates -
        // the stored set is complete and is only read back.
        synchronized(lock) {
            finished.clear()
            _revisions.value.keys.forEach { bumpLocked(it) }
        }
    }

    private fun bump(id: String) = synchronized(lock) { bumpLocked(id) }

    private fun bumpLocked(id: String) {
        val current = _revisions.value
        _revisions.value = current + (id to ((current[id] ?: 0) + 1))
    }

    private fun sourceDir(context: Context, id: String): File =
        File(File(context.cacheDir, "filmstrip_v2"), id)

    private fun frameFile(context: Context, id: String, gridMs: Long): File =
        File(sourceDir(context, id), "$gridMs.jpg")

    private fun markerFile(context: Context, id: String): File =
        File(sourceDir(context, id), "complete.txt")

    /** True when a previous session already generated every frame of this source. */
    private fun isStoredComplete(context: Context, id: String, durationMs: Long): Boolean {
        val marker = markerFile(context, id)
        if (!marker.isFile) return false
        val expected = "v2|${PreviewFrameGrid.INTERVAL_MS}|$durationMs|${PreviewFrameGrid.gridTimes(durationMs).size}"
        return runCatching { marker.readText().trim() == expected }.getOrDefault(false)
    }

    private suspend fun makePreviews(context: Context, id: String, decodeUri: String, durationMs: Long) {
        previewSlots.withPermit {
            val retriever = MediaMetadataRetriever()
            val extractor = android.media.MediaExtractor()
            try {
                setSource(context, retriever, decodeUri)
                val parsed = Uri.parse(decodeUri)
                if (parsed.scheme == "file" && parsed.path != null) extractor.setDataSource(parsed.path!!)
                else extractor.setDataSource(context, parsed, null)
                extractor.selectTrack((0 until extractor.trackCount).first {
                    extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true
                })
                val grid = PreviewFrameGrid.gridTimes(durationMs)
                val step = (grid.size / PREVIEW_COUNT).coerceAtLeast(1)
                for (i in grid.indices step step) {
                    coroutineContext.ensureActive()
                    // A key frame can be seconds away from the asked time, so ask where it really is.
                    extractor.seekTo(grid[i] * 1000L, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    val keyMs = extractor.sampleTime / 1000L
                    if (keyMs < 0L) continue
                    val gridMs = PreviewFrameGrid.gridTimeFor(keyMs)
                    if (synchronized(lock) { previews[id]?.containsKey(gridMs) } == true) continue
                    val frame = extractAt(retriever, keyMs, durationMs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: continue
                    val scaled = scaleToCanonical(frame)
                    if (scaled !== frame) frame.recycle()
                    synchronized(lock) { previews.getOrPut(id) { java.util.TreeMap() }[gridMs] = scaled }
                    recordRatio(id, scaled)
                    bump(id)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Only a stand-in: the exact pass still runs.
            } finally {
                runCatching { retriever.release() }
                extractor.release()
            }
        }
    }

    private fun setSource(context: Context, retriever: MediaMetadataRetriever, decodeUri: String) {
        val parsed = Uri.parse(decodeUri)
        if (parsed.scheme == "file" && parsed.path != null) retriever.setDataSource(parsed.path)
        else retriever.setDataSource(context, parsed)
    }

    /** A reader that decodes the file once, front to back, sized for thumbnails. Null = use the retriever. */
    private fun openReader(context: Context, decodeUri: String): SequentialFrameReader? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            setSource(context, r, decodeUri)
            fun meta(key: Int) = r.extractMetadata(key)?.toIntOrNull() ?: 0
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            var w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            var h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (rotation == 90 || rotation == 270) w = h.also { h = w }
            val maxSide = if (w > 0 && h > 0) {
                (FRAME_HEIGHT_PX * maxOf(w, h) + h - 1) / h
            } else MAX_FRAME_WIDTH_PX
            SequentialFrameReader(context, Uri.parse(decodeUri), rotation, maxSide.coerceAtMost(MAX_FRAME_WIDTH_PX))
        } finally {
            runCatching { r.release() }
        }
    }.getOrNull()

    private suspend fun generate(context: Context, id: String, decodeUri: String, durationMs: Long) {
        if (isStoredComplete(context, id, durationMs)) {
            // Stored in an earlier session (or memory was cleared): read the frames back into
            // memory now, in the background, so display - and a split a moment later - draws
            // synchronously from memory. Without this every tile peek missed after a restart
            // and only filled in asynchronously from disk: frames disappearing/reappearing.
            // Reading stored JPEGs only; no video decoding, no regeneration.
            for (gridMs in PreviewFrameGrid.gridTimes(durationMs)) {
                coroutineContext.ensureActive()
                if (cache.get(memKey(id, gridMs)) != null) continue
                val file = frameFile(context, id, gridMs)
                if (!file.isFile || file.length() == 0L) continue
                val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                    ?: continue
                cache.put(memKey(id, gridMs), bmp)
                recordRatio(id, bmp)
            }
            bump(id)
            return
        }
        val grid = PreviewFrameGrid.gridTimes(durationMs)
        val dir = sourceDir(context, id).apply { mkdirs() }
        // One decoder runs once through the file and converts only the grid frames. (Asking the retriever
        // for each exact frame decodes again from the previous key frame every time: many times slower.)
        // The retriever remains the fallback for files the reader cannot handle.
        decodeSlots.withPermit {
            var reader: SequentialFrameReader? = null
            var readerTried = false
            var retriever: MediaMetadataRetriever? = null
            var missing = 0
            var sinceBump = 0
            try {
                for (gridMs in grid) {
                    coroutineContext.ensureActive()
                    val file = frameFile(context, id, gridMs)
                    if (file.isFile && file.length() > 0L) continue // generated earlier: never again
                    if (!readerTried) {
                        readerTried = true
                        reader = openReader(context, decodeUri)
                    }
                    val tUs = gridMs.coerceAtMost((durationMs - 1L).coerceAtLeast(0L)) * 1000L
                    // The reader owns the bitmap it returns, so that one is never recycled here.
                    var frame: Bitmap? = reader?.let { r ->
                        runCatching {
                            // Gaps in the video (variable frame rate) or an early end can put the decoded
                            // frame far from the asked time: the retriever then picks the closest one.
                            r.frameAt(tUs)?.takeIf { kotlin.math.abs(r.frameTimeUs - tUs) <= MAX_DRIFT_US }
                        }.getOrElse { r.close(); reader = null; null }
                    }
                    val fromReader = frame != null
                    if (frame == null) {
                        val r = retriever ?: MediaMetadataRetriever().also {
                            retriever = it
                            setSource(context, it, decodeUri)
                        }
                        frame = extractExact(r, gridMs, durationMs)
                    }
                    if (frame == null) {
                        missing++
                        continue
                    }
                    val scaled = scaleToCanonical(frame)
                    if (scaled !== frame && !fromReader) frame.recycle()
                    writeJpeg(scaled, file)
                    cache.put(memKey(id, gridMs), scaled)
                    recordRatio(id, scaled)
                    if (++sinceBump >= 4) {
                        sinceBump = 0
                        bump(id)
                    }
                }
            } finally {
                reader?.close()
                runCatching { retriever?.release() }
            }
            if (missing == 0) {
                // Only a complete set is marked stored; a partial set resumes next session by
                // skipping the frames already on disk, without regenerating any of them.
                runCatching {
                    markerFile(context, id).writeText(
                        "v2|${PreviewFrameGrid.INTERVAL_MS}|$durationMs|${grid.size}"
                    )
                }
            }
            bump(id)
            pruneDisk(context, keepId = id)
        }
    }

    /** The frame at the exact grid timestamp (OPTION_CLOSEST), never the nearest keyframe. */
    private fun extractExact(retriever: MediaMetadataRetriever, gridMs: Long, durationMs: Long): Bitmap? =
        extractAt(retriever, gridMs, durationMs, MediaMetadataRetriever.OPTION_CLOSEST)

    private fun extractAt(retriever: MediaMetadataRetriever, gridMs: Long, durationMs: Long, option: Int): Bitmap? {
        // The last grid point can sit on the very end; read the final real frame instead.
        val tUs = gridMs.coerceAtMost((durationMs - 1L).coerceAtLeast(0L)) * 1000L
        val scaled = if (android.os.Build.VERSION.SDK_INT >= 27) {
            runCatching {
                retriever.getScaledFrameAtTime(
                    tUs, option, MAX_FRAME_WIDTH_PX, FRAME_HEIGHT_PX
                )
            }.getOrNull()
        } else null
        return scaled
            ?: runCatching { retriever.getFrameAtTime(tUs, option) }.getOrNull()
            ?: runCatching {
                retriever.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull()
    }

    /** Canonical thumbnail size, original aspect ratio kept (width follows the frame's ratio). */
    private fun scaleToCanonical(frame: Bitmap): Bitmap {
        if (frame.height == FRAME_HEIGHT_PX && frame.width <= MAX_FRAME_WIDTH_PX) return frame
        var w = (frame.width * FRAME_HEIGHT_PX.toFloat() / frame.height.coerceAtLeast(1)).toInt()
            .coerceAtLeast(1)
        var h = FRAME_HEIGHT_PX
        if (w > MAX_FRAME_WIDTH_PX) {
            h = (h * MAX_FRAME_WIDTH_PX.toFloat() / w).toInt().coerceAtLeast(1)
            w = MAX_FRAME_WIDTH_PX
        }
        return Bitmap.createScaledBitmap(frame, w, h, true)
    }

    private fun writeJpeg(bitmap: Bitmap, file: File) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        runCatching {
            FileOutputStream(tmp).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    /**
     * Bounds the disk cache: oldest source sets are dropped first, never the one just
     * generated or one still generating. A dropped source simply regenerates if it is ever
     * added again; sources on the timeline keep their frames.
     */
    private fun pruneDisk(context: Context, keepId: String) {
        runCatching {
            val root = File(context.cacheDir, "filmstrip_v2")
            val dirs = root.listFiles()?.filter { it.isDirectory } ?: return
            fun sizeOf(dir: File): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L
            var total = dirs.sumOf { sizeOf(it) }
            if (total <= DISK_CAP_BYTES) return
            val active = synchronized(lock) { jobs.keys.toSet() }
            for (dir in dirs.sortedBy { it.lastModified() }) {
                if (total <= DISK_CAP_BYTES) break
                if (dir.name == keepId || dir.name in active) continue
                total -= sizeOf(dir)
                dir.deleteRecursively()
                synchronized(lock) { finished.remove(dir.name) }
            }
        }
    }
}
