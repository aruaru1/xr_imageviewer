package com.example.xrimageviewer

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.SAXException

class WebDavTest {
    private val root = "https://nas.example/photos/".toHttpUrl()

    @Test
    fun requestScopeIncludesOnlyHttpsResourcesInsideTheConfiguredCollection() {
        assertTrue(isWebDavPath(root, root))
        assertTrue(isWebDavPath(root, "https://nas.example/photos/2026/eye%20left.jpg".toHttpUrl()))
        for (url in listOf(
            "http://nas.example/photos/left.jpg",
            "https://other.example/photos/left.jpg",
            "https://nas.example:8443/photos/left.jpg",
            "https://nas.example/photos-backup/left.jpg",
            "https://nas.example/photos/%2e%2e/left.jpg",
            "https://nas.example/photos/child%2Fleft.jpg",
            "https://nas.example/photos/left.jpg?redirect=/",
            "https://user@nas.example/photos/left.jpg",
        )) {
            assertFalse(url, isWebDavPath(root, url.toHttpUrl()))
        }
    }

    @Test
    fun listsImmediateChildrenAndOnlyReadsSuccessfulDavProperties() {
        val items = parseWebDavListing(
            root,
            root,
            """
            <d:multistatus xmlns:d="DAV:" xmlns:f="urn:foreign">
              <d:response><d:href>/photos/</d:href>$folderProperties</d:response>
              <d:response><d:href>/photos/2026</d:href>$folderProperties</d:response>
              <d:response><d:href>left%20eye.jpg</d:href>
                <d:propstat><d:prop><d:getcontenttype>image/jpeg; charset=utf-8</d:getcontenttype></d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop>
                  <d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
              </d:response>
              <d:response><d:href>https://external.example/photos/a.jpg</d:href>$folderProperties</d:response>
              <d:response><d:href>/photos/2026/file.jpg</d:href>$folderProperties</d:response>
              <d:response><d:href>/elsewhere/</d:href>$folderProperties</d:response>
              <d:response><d:href>/photos/folder%2Ffile.jpg</d:href>$folderProperties</d:response>
              <d:response><f:href>/photos/foreign.jpg</f:href>$folderProperties</d:response>
            </d:multistatus>
            """.trimIndent().byteInputStream(),
        )

        assertEquals(listOf("2026", "left eye.jpg"), items.map { it.name })
        assertEquals("https://nas.example/photos/2026/", items[0].url.toString())
        assertTrue(items[0].isDirectory)
        assertFalse(items[1].isDirectory)
        assertEquals("image/jpeg", items[1].mimeType)
    }

    @Test(expected = SAXException::class)
    fun rejectsDavDocumentsContainingEntityDeclarations() {
        parseWebDavListing(
            root,
            root,
            """<!DOCTYPE multistatus [<!ENTITY filename "picture.jpg">]>
              <multistatus xmlns="DAV:"><response><href>&filename;</href></response></multistatus>"""
                .byteInputStream(),
        )
    }

    private val folderProperties = """
        <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop>
          <d:status>HTTP/1.1 200 OK</d:status></d:propstat>
    """.trimIndent()
}
