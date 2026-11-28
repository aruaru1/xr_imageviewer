package com.example.xrimageviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GooglePhotosUrlsTest {
    @Test
    fun addsTheMediaParameterToGoogleContentPaths() {
        val base = "https://lh3.googleusercontent.com/p/photo%3Fid"
        assertEquals("$base=d", GooglePhotosUrls.photo(base).toString())
    }

    @Test
    fun rejectsUnexpectedNetworkOriginsAndAmbiguousMediaUrls() {
        for (url in listOf(
            "http://lh3.googleusercontent.com/p/a",
            "https://lh3.googleusercontent.com.attacker.example/p/a",
            "https://unrelated.googleusercontent.com/p/a",
            "https://name@lh3.googleusercontent.com/p/a",
            "https://lh3.googleusercontent.com:8443/p/a",
            "https://lh3.googleusercontent.com/p/a?format=other",
            "https://lh3.googleusercontent.com/p/a#fragment",
        )) {
            assertNull(url, GooglePhotosUrls.photo(url))
        }
    }

    @Test
    fun onlyOpensSecureLinksToGooglePhotos() {
        val link = "https://photos.google.com/lr/picker/abc"
        assertEquals(link, GooglePhotosUrls.picker(link).toString())
        assertNull(GooglePhotosUrls.picker("https://photos.google.com.attacker.example/lr/picker/abc"))
        assertNull(GooglePhotosUrls.picker("https://other@photos.google.com/lr/picker/abc"))
    }

    @Test
    fun pickerClosesItselfAfterDone() {
        val link = GooglePhotosUrls.picker("https://photos.google.com/lr/picker/abc")!!
        assertEquals("https://photos.google.com/lr/picker/abc/autoclose", GooglePhotosUrls.autoclose(link).toString())
    }

    @Test
    fun downloadedNamesAreSafeAndTyped() {
        assertEquals("01-IMG_1234.jpg", GooglePhotosUrls.safeFileName("IMG_1234.JPG", "image/jpeg", 0))
        assertEquals("12-passwd.heic", GooglePhotosUrls.safeFileName("../etc/passwd", "image/heic", 11))
        assertEquals("03-photo.png", GooglePhotosUrls.safeFileName("", "image/png", 2))
    }
}
