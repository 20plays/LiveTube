package com.livetube.player.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Combines downloaded tracks into one ordinary MP4/M4A file. The audio and video data is copied as
 * is, so this is quick and doesn't lose quality.
 */
object Muxer {

    private class Input(val extractor: MediaExtractor, val outputTrack: Int)

    fun mux(tracks: List<File>, output: File, isCancelled: () -> Boolean) {
        val extractors = tracks.map { file -> MediaExtractor().apply { setDataSource(file.path) } }
        val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            var bufferSize = 1024 * 1024
            val inputs = extractors.map { extractor ->
                extractor.selectTrack(0)
                val format = extractor.getTrackFormat(0)
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    bufferSize = maxOf(bufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
                Input(extractor, muxer.addTrack(format))
            }
            muxer.start()
            copySamples(inputs, muxer, ByteBuffer.allocateDirect(bufferSize), isCancelled)
            muxer.stop()
        } finally {
            muxer.release()
            extractors.forEach { it.release() }
        }
    }

    /** Writes the tracks interleaved by time, so players don't have to jump around the file. */
    private fun copySamples(
        inputs: List<Input>,
        muxer: MediaMuxer,
        buffer: ByteBuffer,
        isCancelled: () -> Boolean,
    ) {
        val info = MediaCodec.BufferInfo()
        while (!isCancelled()) {
            // sampleTime is -1 once a track has run out.
            val next = inputs.filter { it.extractor.sampleTime >= 0 }
                .minByOrNull { it.extractor.sampleTime } ?: return
            val size = next.extractor.readSampleData(buffer, 0)
            val isKeyFrame = next.extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            info.set(
                0,
                size,
                next.extractor.sampleTime,
                if (isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0,
            )
            muxer.writeSampleData(next.outputTrack, buffer, info)
            next.extractor.advance()
        }
    }
}
