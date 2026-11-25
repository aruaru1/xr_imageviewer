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

    private fun https(value: String): HttpUrl? = value.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() && it.fragment == null
    }
}
