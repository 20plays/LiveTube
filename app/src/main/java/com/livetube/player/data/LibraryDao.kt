package com.livetube.player.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query(
        """
        SELECT library_items.*,
            (SELECT MAX(uploadedAt) FROM cached_streams WHERE itemId = library_items.id)
                AS latestUpload
        FROM library_items ORDER BY addedAt DESC
        """,
    )
    fun observeLibrary(): Flow<List<LibraryRow>>

    @Query("SELECT * FROM library_items ORDER BY addedAt DESC")
    suspend fun allItems(): List<LibraryItemEntity>

    @Query("SELECT * FROM library_items WHERE id = :id")
    fun observeItem(id: String): Flow<LibraryItemEntity?>

    @Query("SELECT * FROM library_items WHERE id = :id")
    suspend fun itemById(id: String): LibraryItemEntity?

    @Query("SELECT * FROM cached_streams WHERE itemId = :itemId ORDER BY position")
    fun observeStreams(itemId: String): Flow<List<CachedStreamEntity>>

    @Query("SELECT * FROM cached_streams WHERE itemId = :itemId ORDER BY position")
    suspend fun streams(itemId: String): List<CachedStreamEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: LibraryItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStreams(streams: List<CachedStreamEntity>)

    @Query("DELETE FROM library_items WHERE id = :id")
    suspend fun deleteItem(id: String)

    @Query("DELETE FROM cached_streams WHERE itemId = :itemId")
    suspend fun clearStreams(itemId: String)

    @Transaction
    suspend fun replaceFeed(item: LibraryItemEntity, streams: List<CachedStreamEntity>) {
        upsertItem(item)
        clearStreams(item.id)
        insertStreams(streams)
    }

    @Transaction
    suspend fun appendToFeed(item: LibraryItemEntity, streams: List<CachedStreamEntity>) {
        upsertItem(item)
        insertStreams(streams)
    }

    @Transaction
    suspend fun deleteFeed(itemId: String) {
        clearStreams(itemId)
        deleteItem(itemId)
    }

    @Query("SELECT * FROM playback_progress")
    fun observeProgress(): Flow<List<PlaybackProgressEntity>>

    @Query("SELECT * FROM playback_progress WHERE videoKey = :videoKey")
    suspend fun progress(videoKey: String): PlaybackProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProgress(progress: PlaybackProgressEntity)
}
