package com.livetube.player.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import androidx.media3.datasource.TransferListener
import java.io.EOFException

/**
 * Reads a track as a series of limited range requests.
 *
 * YouTube slows open-ended requests to roughly playback speed but serves limited ranges at full
 * speed. When it rejects a URL, this asks [track] for a new one and carries on from the same byte,
 * so an expired link or a switch from Wi-Fi to mobile data doesn't interrupt playback.
 */
@UnstableApi
class ChunkedDataSource(
    private val http: HttpDataSource,
    private val track: TrackSource,
    private val chunkSize: Long = CHUNK_SIZE,
) : DataSource {

    class Factory(
        private val http: HttpDataSource.Factory,
        private val track: TrackSource,
    ) : DataSource.Factory {
        override fun createDataSource() = ChunkedDataSource(http.createDataSource(), track)
    }

    private var position = 0L
    private var end = C.LENGTH_UNSET.toLong()
    private var chunkEnd = 0L

    override fun addTransferListener(transferListener: TransferListener) =
        http.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        position = dataSpec.position
        end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            C.LENGTH_UNSET.toLong()
        } else {
            dataSpec.position + dataSpec.length
        }
        openChunk()
        return if (end == C.LENGTH_UNSET.toLong()) end else end - position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (end != C.LENGTH_UNSET.toLong() && position >= end) return C.RESULT_END_OF_INPUT
        if (position >= chunkEnd) {
            http.close()
            openChunk()
        }
        val read = http.read(buffer, offset, length)
        if (read == C.RESULT_END_OF_INPUT) {
            // Ending early is a dropped connection, not the end of the file; the player retries.
            if (end != C.LENGTH_UNSET.toLong()) throw EOFException()
            end = position
            return C.RESULT_END_OF_INPUT
        }
        position += read
        return read
    }

    private fun openChunk() {
        try {
            openChunk(track.url())
        } catch (e: InvalidResponseCodeException) {
            if (e.responseCode != 403 && e.responseCode != 410) throw e
            http.close()
            openChunk(track.refreshedUrl())
        }
    }

    private fun openChunk(url: String) {
        val length = if (end == C.LENGTH_UNSET.toLong()) chunkSize else minOf(chunkSize, end - position)
        http.open(
            DataSpec.Builder()
                .setUri(url)
                .setPosition(position)
                .setLength(length)
                .build(),
        )
        chunkEnd = position + length
        if (end == C.LENGTH_UNSET.toLong()) {
            totalSize()?.let { end = it }
        }
        if (end != C.LENGTH_UNSET.toLong()) chunkEnd = minOf(chunkEnd, end)
    }

    /** The file size from a "Content-Range: bytes 0-99/1234" header. */
    private fun totalSize(): Long? =
        http.responseHeaders.entries
            .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
            ?.value?.firstOrNull()
            ?.substringAfterLast('/')
            ?.toLongOrNull()

    override fun getUri(): Uri? = http.uri

    override fun getResponseHeaders(): Map<String, List<String>> = http.responseHeaders

    override fun close() = http.close()

    companion object {
        const val CHUNK_SIZE = 8L * 1024 * 1024
    }
}
