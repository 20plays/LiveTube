package com.livetube.player.util

import java.util.Locale

/** An error whose message is written for the user. */
class UserMessageException(message: String, cause: Throwable? = null) : Exception(message, cause)

fun formatDuration(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}

fun sanitizeFilename(title: String): String {
    val cleaned = title
        .map { if (it.isLetterOrDigit() || it in " ._()-[]") it else '_' }
        .joinToString("")
        .take(120)
        .trim(' ', '.')
    return if (cleaned.all { it == '_' }) "LiveTube" else cleaned
}
