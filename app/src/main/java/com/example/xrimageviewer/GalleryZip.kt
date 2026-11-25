package com.example.xrimageviewer

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class GalleryImportException(message: String) : IOException(message)

private val archiveMediaExtensions = setOf(
    "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "mpo", "jps",
    "mp4", "m4v", "mov", "mkv", "webm", "avi", "3gp", "ts", "mpeg", "mpg",
)
private const val MAX_ARCHIVE_BYTES = 256L * 1024 * 1024
private const val MAX_ENTRY_BYTES = 128L * 1024 * 1024
private const val MAX_ARCHIVE_ENTRIES = 500

internal suspend fun importGalleryZip(resolver: ContentResolver, uri: Uri, root: File): File {
    val identifier = UUID.randomUUID().toString()
    val temporary = File(root, ".import-" + identifier)
    val completed = File(root, identifier)
    if (!temporary.mkdirs()) throw IOException("Import folder unavailable")
    try {
        val input = resolver.openInputStream(uri) ?: throw IOException("No archive stream")
        if (extractGalleryArchive(input, temporary) == 0) {
            throw GalleryImportException("ZIP에 지원되는 사진이나 영상이 없습니다.")
        }
        currentCoroutineContext().ensureActive()
        if (!temporary.renameTo(completed)) throw IOException("Cannot save gallery")
        return completed
    } finally {
        if (temporary.exists()) temporary.deleteRecursively()
    }
}

internal suspend fun extractGalleryArchive(input: InputStream, folder: File): Int {
    val root = folder.canonicalFile
    val buffer = ByteArray(64 * 1024)
    var inflated = 0L
    var count = 0
    var mediaCount = 0
    val context = currentCoroutineContext()
    ZipInputStream(input.buffered()).use { zip ->
        while (true) {
            context.ensureActive()
            val entry = zip.nextEntry ?: break
            if (++count > MAX_ARCHIVE_ENTRIES) {
                throw GalleryImportException("ZIP 내 파일 수가 500개를 초과합니다.")
            }
            val name = entry.name.removeSuffix("/")
            if (name.isBlank() || '\\' in name || name.split('/').any { it.isBlank() || it == "." || it == ".." }) {
                throw GalleryImportException("ZIP에 올바르지 않은 파일 경로가 있습니다.")
            }
            val target = File(root, name).canonicalFile
            if (!target.path.startsWith(root.path + File.separator)) {
                throw GalleryImportException("ZIP에 올바르지 않은 파일 경로가 있습니다.")
            }
            val isMedia = !entry.isDirectory && name.substringAfterLast('.', "").lowercase() in archiveMediaExtensions
            if (isMedia) {
                val parent = requireNotNull(target.parentFile)
                if (target.exists() || (!parent.isDirectory && !parent.mkdirs())) {
                    throw GalleryImportException("ZIP에 중복된 파일 경로가 있습니다.")
                }
            }
            var entryBytes = 0L
            (if (isMedia) target.outputStream().buffered() else null).use { output ->
                while (true) {
                    context.ensureActive()
                    val read = zip.read(buffer)
                    if (read < 0) break
                    inflated += read
                    entryBytes += read
                    if (inflated > MAX_ARCHIVE_BYTES || entryBytes > MAX_ENTRY_BYTES) {
                        throw GalleryImportException("ZIP 갤러리 크기 한도를 초과합니다.")
                    }
                    output?.write(buffer, 0, read)
                }
            }
            if (entryBytes > 8 * 1024 * 1024 && entry.compressedSize > 0 && entryBytes / entry.compressedSize > 200) {
                throw GalleryImportException("비정상 압축률의 파일이 있어 가져오기를 중단했습니다.")
            }
            if (isMedia) mediaCount++
            zip.closeEntry()
        }
    }
    return mediaCount
}
