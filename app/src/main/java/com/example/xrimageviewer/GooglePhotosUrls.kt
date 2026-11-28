package com.example.xrimageviewer

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object GooglePhotosUrls {
    fun picker(value: String): HttpUrl? = https(value)?.takeIf { it.host == "photos.google.com" }

    fun photo(value: String): HttpUrl? {
        val base = https(value) ?: return null
        if (base.host != "lh3.googleusercontent.com" || base.query != null) return null
        return base.newBuilder().encodedPath(base.encodedPath + "=d").build()
    }

    /** Asks the picker page to close itself after "완료", so the user lands back in this app. */
    fun autoclose(picker: HttpUrl): HttpUrl = picker.newBuilder().addPathSegment("autoclose").build()

    /** A file name for a downloaded copy: only safe characters, with an extension matching the type. */
    fun safeFileName(original: String, mimeType: String, index: Int): String {
        val extension = when (mimeType.lowercase()) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/heic", "image/heif" -> "heic"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/avif" -> "avif"
            else -> "img"
        }
        val stem = original.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9가-힣_-]"), "_").take(60)
            .ifBlank { "photo" }
        return "%02d-%s.%s".format(java.util.Locale.ROOT, index + 1, stem, extension)
    }

    private fun https(value: String): HttpUrl? = value.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() && it.fragment == null
    }
}
