package com.livetube.player.extractor

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/**
 * Caches resolved stream URLs, which take a second or more to look up and expire after a few hours
 * or as soon as the phone's IP address changes (for example when leaving Wi-Fi).
 */
class StreamResolver(
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val lookUp: (String) -> ResolvedVideo = Yt::resolveVideo,
) {
    private class Entry(val video: ResolvedVideo, val resolvedAt: Long)

    private val cache = ConcurrentHashMap<String, Entry>()
    private val locks = ConcurrentHashMap<String, Any>()

    /** Blocks; call it off the main thread. */
    fun resolve(videoId: String): ResolvedVideo = locked(videoId) {
        fresh(videoId) ?: lookUpAndStore(videoId)
    }

    /**
     * Replaces [stale] after the server rejected one of its URLs. When audio and video fail
     * together, only the first caller does a lookup and the second gets its result.
     */
    fun replace(stale: ResolvedVideo): ResolvedVideo = locked(stale.id) {
        fresh(stale.id)?.takeIf { it !== stale } ?: lookUpAndStore(stale.id)
    }

    fun invalidate(videoId: String) {
        cache.remove(videoId)
    }

    private inline fun <T> locked(videoId: String, block: () -> T): T =
        synchronized(locks.getOrPut(videoId) { Any() }, block)

    private fun fresh(videoId: String): ResolvedVideo? =
        cache[videoId]?.takeIf { now() - it.resolvedAt < MAX_AGE_MS }?.video

    private fun lookUpAndStore(videoId: String): ResolvedVideo {
        val video = lookUp(videoId)
        cache.entries.removeAll { now() - it.value.resolvedAt >= MAX_AGE_MS }
        cache[videoId] = Entry(video, now())
        return video
    }

    companion object {
        private const val MAX_AGE_MS = 3 * 60 * 60 * 1000L

        val shared = StreamResolver()
    }
}
