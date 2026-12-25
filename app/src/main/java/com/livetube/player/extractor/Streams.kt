package com.livetube.player.extractor

/** One playable track. [key] identifies the same track across re-resolves. */
data class Track(
    val key: String,
    val url: String,
    /** True for MP4/M4A containers, which can be saved without converting. */
    val mp4: Boolean,
    val codec: String = "",
    val height: Int = 0,
    val bitrate: Int = 0,
)

/** Everything needed to play or download one video. The URLs in it expire. */
data class ResolvedVideo(
    val id: String,
    val title: String,
    val uploader: String?,
    val thumbnail: String?,
    val isLive: Boolean,
    val hlsUrl: String?,
    /** Original-language tracks only; AI dubs are dropped when this is built. */
    val audio: List<Track>,
    val video: List<Track>,
    /** Video and audio in a single file. YouTube often offers none of these. */
    val muxed: List<Track>,
) {
    fun bestAudio(mp4Only: Boolean = false): Track? =
        audio.filter { !mp4Only || it.mp4 }.maxByOrNull { it.bitrate }

    /**
     * The sharpest track no taller than [maxHeight], or the smallest one there is if they are all
     * taller. H.264 wins ties because every phone decodes it in hardware.
     */
    fun bestVideo(maxHeight: Int, h264Only: Boolean = false): Track? {
        val candidates = video.filter { !h264Only || it.isH264 }
        return candidates.filter { it.height <= maxHeight }
            .maxWithOrNull(compareBy<Track> { it.height }.thenBy { it.isH264 }.thenBy { it.bitrate })
            ?: candidates.minWithOrNull(compareBy<Track> { it.height }.thenBy { !it.isH264 })
    }

    fun bestMuxed(maxHeight: Int): Track? =
        muxed.filter { it.height <= maxHeight }.maxByOrNull { it.height }
            ?: muxed.minByOrNull { it.height }

    private val Track.isH264 get() = mp4 && codec.startsWith("avc")
}
