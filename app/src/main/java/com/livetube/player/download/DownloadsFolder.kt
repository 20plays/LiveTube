package com.livetube.player.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Puts finished files in the phone's shared Downloads folder. */
object DownloadsFolder {

    /** Returns an address other apps can open, or null on versions that don't provide one. */
    fun save(context: Context, file: File, name: String, mimeType: String): Uri? =
        if (Build.VERSION.SDK_INT >= 29) {
            saveToMediaStore(context, file, name, mimeType)
        } else {
            saveToPublicFolder(context, file, name, mimeType)
            null
        }

    @androidx.annotation.RequiresApi(29)
    private fun saveToMediaStore(context: Context, file: File, name: String, mimeType: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Couldn't create the file in Downloads")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("Couldn't open $uri")
            output.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null,
            )
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    @Suppress("DEPRECATION")
    private fun saveToPublicFolder(context: Context, file: File, name: String, mimeType: String) {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        folder.mkdirs()
        val base = name.substringBeforeLast('.')
        val extension = name.substringAfterLast('.')
        val target = generateSequence(0) { it + 1 }
            .map { File(folder, if (it == 0) name else "$base ($it).$extension") }
            .first { !it.exists() }
        file.copyTo(target)
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mimeType), null)
    }
}
