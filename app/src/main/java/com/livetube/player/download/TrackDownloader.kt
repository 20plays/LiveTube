package com.livetube.player.download

import com.livetube.player.playback.LiveStatusChangedException
import com.livetube.player.playback.TrackSource
import com.livetube.player.playback.UnplayableException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/** Saves a track to a file in limited ranges, which YouTube serves at full speed. */
class TrackDownloader(
    private val client: OkHttpClient,
    private val chunkSize: Long = 8L * 1024 * 1024,
    private val retryDelayMs: Long = 2_000,
) {
    /** Calls [onProgress] with the bytes saved so far and the total. */
    suspend fun download(
        track: TrackSource,
        file: File,
        onProgress: suspend (Long, Long) -> Unit,
    ) {
        var saved = 0L
        var total = Long.MAX_VALUE
        var failures = 0
        FileOutputStream(file).use { out ->
            while (saved < total) {
                val before = saved
                try {
                    val url = if (failures == 0) track.url() else track.refreshedUrl()
                    fetchChunk(url, saved, out) { count, size ->
                        saved += count
                        total = size
                        onProgress(saved, total)
                    }
                    failures = 0
                } catch (e: UnplayableException) {
                    throw e
                } catch (e: LiveStatusChangedException) {
                    throw e
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    failures = if (saved > before) 1 else failures + 1
                    if (failures > MAX_FAILURES) throw e
                    delay(retryDelayMs * failures)
                }
            }
        }
    }

    /** Appends one range to [out], reporting each read and the size of the whole track. */
    private suspend fun fetchChunk(
        url: String,
        from: Long,
        out: OutputStream,
        onBytes: suspend (Int, Long) -> Unit,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=$from-${from + chunkSize - 1}")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code != 206) throw IOException("HTTP ${response.code}")
            val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: throw IOException("Missing size")
            val input = response.body!!.byteStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count == -1) break
                out.write(buffer, 0, count)
                onBytes(count, total)
            }
        }
    }

    private companion object {
        const val MAX_FAILURES = 5
    }
}
