package com.example.xrimageviewer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Folder under Pictures where copies the user chose to keep are saved. */
internal const val SAVED_PHOTOS_FOLDER = "XR Image Viewer"

/** MIME type for a saved copy, from the file name the importer gave it. */
internal fun savedImageMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "heic", "heif" -> "image/heic"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "avif" -> "image/avif"
    else -> "image/*"
}

/**
 * Copies [file] into the shared Pictures/XR Image Viewer folder through MediaStore, so it stays on the device
 * after the app's temporary copy is deleted. Needs no storage permission on Android 10 and later.
 */
@Throws(IOException::class)
internal fun Context.savePhotoCopy(file: File): Uri {
    val resolver = contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Images.Media.MIME_TYPE, savedImageMime(file.name))
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$SAVED_PHOTOS_FOLDER")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("MediaStore insert failed")
    try {
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            ?: throw IOException("Output unavailable")
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        return uri
    } catch (failure: IOException) {
        resolver.delete(uri, null, null)
        throw failure
    }
}
