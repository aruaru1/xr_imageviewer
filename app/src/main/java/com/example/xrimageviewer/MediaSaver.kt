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
    val uri = try {
        resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    } catch (failure: IllegalArgumentException) {
        throw IOException("MediaStore rejected the file", failure)
    } catch (failure: IllegalStateException) {
        throw IOException("MediaStore unavailable", failure)
    } ?: throw IOException("MediaStore insert failed")
    publishPending(
        write = {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("Output unavailable")
        },
        publish = { resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) },
        discard = { resolver.delete(uri, null, null) },
    )
    return uri
}

/**
 * Writes a pending MediaStore row and makes it visible. Only exactly one published row counts as saved; after
 * any failure the row is discarded and the first error is the one reported.
 */
@Throws(IOException::class)
internal fun publishPending(write: () -> Unit, publish: () -> Int, discard: () -> Unit) {
    var saved = false
    try {
        write()
        if (publish() != 1) throw IOException("MediaStore did not publish the file")
        saved = true
    } catch (failure: IllegalArgumentException) {
        throw IOException("MediaStore rejected the file", failure)
    } catch (failure: IllegalStateException) {
        throw IOException("MediaStore unavailable", failure)
    } finally {
        if (!saved) try {
            discard()
        } catch (_: RuntimeException) {
            // The system removes abandoned pending rows later; keep the original error.
        }
    }
}
