package com.livetube.player.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "library_items")
data class LibraryItemEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val url: String,
    val name: String,
    val thumbnail: String?,
    /** Serialized NewPipe page that continues the cached list; null at the end of it. */
    val pageBlob: String?,
    val addedAt: Long,
)

@Entity(tableName = "cached_streams", primaryKeys = ["itemId", "position"])
data class CachedStreamEntity(
    val itemId: String,
    val position: Int,
    val title: String,
    val videoUrl: String,
    val thumbnail: String?,
    val durationSec: Long,
    val isLive: Boolean,
    val uploader: String? = null,
    val uploadedAt: Long? = null,
)

/** How far the user got in a video, so it can pick up from there. */
@Entity(tableName = "playback_progress")
data class PlaybackProgressEntity(
    /** The YouTube video ID, or the full address of a direct link. */
    @PrimaryKey val videoKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    /** The last few seconds are usually an end card, so they count as finished. */
    val finished: Boolean get() = positionMs >= durationMs - maxOf(10_000L, durationMs / 50)

    val fraction: Float
        get() = if (finished) 1f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

data class LibraryRow(
    @Embedded val item: LibraryItemEntity,
    val latestUpload: Long?,
)
