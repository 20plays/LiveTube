package com.livetube.player

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.livetube.player.data.AppDatabase
import com.livetube.player.data.CachedStreamEntity
import com.livetube.player.data.PlaybackProgressEntity
import com.livetube.player.data.mergeFeed
import com.livetube.player.util.formatDuration
import com.livetube.player.util.sanitizeFilename
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class DataTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    /** Builds the database exactly as LiveTube 1.1 left it on people's phones. */
    private fun createVersion1Database() {
        val file = context.getDatabasePath(AppDatabase.NAME).apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE `library_items` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `url` TEXT NOT NULL, `name` TEXT NOT NULL, `thumbnail` TEXT, `pageBlob` TEXT, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            db.execSQL("CREATE TABLE `cached_streams` (`itemId` TEXT NOT NULL, `position` INTEGER NOT NULL, `title` TEXT NOT NULL, `videoUrl` TEXT NOT NULL, `thumbnail` TEXT, `durationSec` INTEGER NOT NULL, `isLive` INTEGER NOT NULL, PRIMARY KEY(`itemId`, `position`))")
            db.execSQL("INSERT INTO library_items VALUES ('UC1','channel','https://www.youtube.com/@a/videos','A',NULL,'blob',5)")
            db.execSQL("INSERT INTO cached_streams VALUES ('UC1',0,'Episode','https://www.youtube.com/watch?v=abcdefghijk',NULL,60,0)")
            db.version = 1
        }
    }

    @Test
    fun `updating from 1_1 keeps the library`() = runBlocking {
        createVersion1Database()
        val db = AppDatabase.open(context)
        val row = db.dao().observeLibrary().first().single()
        assertEquals("A", row.item.name)
        assertNull(row.latestUpload)
        assertEquals("Episode", db.dao().streams("UC1").single().title)
        db.dao().saveProgress(PlaybackProgressEntity("abcdefghijk", 1, 2, 3))
        assertEquals(1L, db.dao().progress("abcdefghijk")?.positionMs)
        db.close()
    }

    private fun feed(vararg names: String) = names.mapIndexed { index, name ->
        CachedStreamEntity("UC1", index, name, name, null, 0, false)
    }

    private fun List<CachedStreamEntity>?.names() = this?.map { it.title }

    @Test
    fun `refreshing keeps older pages below the new uploads`() {
        val merged = mergeFeed(feed("new", "a", "b"), feed("a", "b", "c", "d"))
        assertEquals(listOf("new", "a", "b", "c", "d"), merged.names())
        assertEquals(listOf(0, 1, 2, 3, 4), merged!!.map { it.position })
    }

    @Test
    fun `refreshing drops videos that were deleted`() =
        assertEquals(listOf("a", "c", "d"), mergeFeed(feed("a", "c"), feed("a", "b", "c", "d")).names())

    @Test
    fun `refreshing after a long time starts over`() =
        assertNull(mergeFeed(feed("x", "y"), feed("a", "b")))

    @Test
    fun `finished means all but the end card`() {
        fun at(seconds: Long) = PlaybackProgressEntity("a", seconds * 1000, 3_600_000, 0)
        assertFalse(at(3_000).finished)
        assertTrue(at(3_550).finished)
        assertEquals(0.5f, at(1_800).fraction)
    }

    @Test
    fun `durations and file names`() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("1:05", formatDuration(65))
        assertEquals("2:33:49", formatDuration(9_229))
        assertEquals("AI_ Now _ Then", sanitizeFilename("AI: Now / Then."))
        assertEquals("LiveTube", sanitizeFilename("???"))
    }
}
