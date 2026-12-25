package com.livetube.player.data

import android.content.Context
import android.util.Base64
import com.livetube.player.extractor.Links
import com.livetube.player.extractor.Yt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.schabi.newpipe.extractor.Page
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream

object Repo {

    private lateinit var dao: LibraryDao

    /** Outlives any screen, so a position is still saved while the player shuts down. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Feed updates read, fetch, then write; running two at once would mix up their rows. */
    private val feedLock = Mutex()

    fun init(context: Context) {
        dao = AppDatabase.open(context).dao()
    }

    // --- Library ---

    fun observeLibrary(): Flow<List<LibraryRow>> = dao.observeLibrary()

    fun observeItem(id: String): Flow<LibraryItemEntity?> = dao.observeItem(id)

    fun observeStreams(id: String): Flow<List<CachedStreamEntity>> = dao.observeStreams(id)

    suspend fun add(kind: String, url: String): LibraryItemEntity {
        val feed = Yt.fetchFeed(kind, url)
        val item = LibraryItemEntity(
            id = feed.id,
            kind = feed.kind,
            url = feed.url,
            name = feed.name,
            thumbnail = feed.thumbnail,
            pageBlob = serializePage(feed.nextPage),
            addedAt = dao.itemById(feed.id)?.addedAt ?: System.currentTimeMillis(),
        )
        feedLock.withLock { dao.replaceFeed(item, feed.rows.toEntities(item.id)) }
        return item
    }

    suspend fun refresh(id: String): Unit = feedLock.withLock { refreshLocked(id) }

    private suspend fun refreshLocked(id: String, startOver: Boolean = false) {
        val item = dao.itemById(id) ?: return
        val feed = Yt.fetchFeed(item.kind, item.url)
        val updated = item.copy(
            name = feed.name.ifBlank { item.name },
            thumbnail = feed.thumbnail ?: item.thumbnail,
        )
        val fresh = feed.rows.toEntities(id)
        // New uploads go on top of a channel, so pages loaded earlier can stay. Playlists can be
        // reordered anywhere, so they start over.
        val canMerge = item.kind == Yt.KIND_CHANNEL && !startOver
        val merged = if (canMerge) mergeFeed(fresh, dao.streams(id)) else null
        if (merged != null) {
            dao.replaceFeed(updated, merged)
        } else {
            dao.replaceFeed(updated.copy(pageBlob = serializePage(feed.nextPage)), fresh)
        }
    }

    /** Refreshes everything and returns the names of the items that failed. */
    suspend fun refreshAll(): List<String> {
        val failed = mutableListOf<String>()
        dao.allItems().forEachIndexed { index, item ->
            if (index > 0) delay(400) // Go easy on YouTube, which blocks bursts of requests.
            try {
                refresh(item.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed += item.name
            }
        }
        return failed
    }

    /** Fetches the next page and returns how many videos it added; 0 means the end. */
    suspend fun loadMore(id: String): Int = feedLock.withLock {
        val item = dao.itemById(id) ?: return 0
        val blob = item.pageBlob ?: return 0
        val page = deserializePage(blob)
        if (page == null) {
            // Saved by an older version of the extractor. Starting over gives a usable one.
            refreshLocked(id, startOver = true)
            return dao.streams(id).size
        }
        val next = Yt.fetchNext(item.kind, item.id, item.url, page)
        val start = (dao.streams(id).lastOrNull()?.position ?: -1) + 1
        val nextPage = next.page.takeIf { next.rows.isNotEmpty() }
        dao.appendToFeed(
            item.copy(pageBlob = serializePage(nextPage)),
            next.rows.toEntities(id, start),
        )
        next.rows.size
    }

    suspend fun loadAll(id: String) {
        while (loadMore(id) > 0) delay(200)
    }

    suspend fun delete(id: String) = feedLock.withLock { dao.deleteFeed(id) }

    // --- Playback positions ---

    /** Watched fraction by video ID. */
    fun observeProgress(): Flow<Map<String, Float>> =
        dao.observeProgress().map { all -> all.associate { it.videoKey to it.fraction } }

    fun saveProgress(url: String, positionMs: Long, durationMs: Long) {
        scope.launch {
            dao.saveProgress(
                PlaybackProgressEntity(
                    progressKey(url),
                    positionMs,
                    durationMs,
                    System.currentTimeMillis(),
                ),
            )
        }
    }

    /** Where to resume; 0 when the video is new or was finished. */
    suspend fun resumePosition(url: String): Long =
        dao.progress(progressKey(url))?.takeUnless { it.finished }?.positionMs ?: 0L

    /** The same video can be reached through several addresses. */
    fun progressKey(url: String): String = Links.videoId(url) ?: url

    // --- Helpers ---

    private fun List<Yt.StreamRow>.toEntities(itemId: String, start: Int = 0) =
        mapIndexed { index, row ->
            CachedStreamEntity(
                itemId = itemId,
                position = start + index,
                title = row.title,
                videoUrl = row.videoUrl,
                thumbnail = row.thumb,
                durationSec = row.durationSec,
                isLive = row.isLive,
                uploader = row.uploader,
                uploadedAt = row.uploadedAt,
            )
        }

    private fun serializePage(page: Page?): String? {
        if (page == null) return null
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(page) }
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    private fun deserializePage(blob: String): Page? =
        try {
            val bytes = ByteArrayInputStream(Base64.decode(blob, Base64.NO_WRAP))
            ObjectInputStream(bytes).use { it.readObject() as? Page }
        } catch (_: Exception) {
            null
        }
}

/**
 * Puts a freshly fetched first page on top of the [cached] list, or returns null when the two don't
 * overlap and joining them would leave a gap.
 */
internal fun mergeFeed(
    fresh: List<CachedStreamEntity>,
    cached: List<CachedStreamEntity>,
): List<CachedStreamEntity>? {
    val freshUrls = fresh.mapTo(HashSet()) { it.videoUrl }
    val lastShared = cached.indexOfLast { it.videoUrl in freshUrls }
    if (lastShared == -1) return null
    return (fresh + cached.drop(lastShared + 1))
        .mapIndexed { index, stream -> stream.copy(position = index) }
}
