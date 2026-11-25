package com.example.xrimageviewer

import com.hierynomus.security.bc.BCSecurityProvider
import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkShareTest {
    private val endpoint = dlnaDescriptionUrl("http://192.168.1.9:8200/upnp/device.xml")
    private val directoryType = "urn:schemas-upnp-org:service:ContentDirectory:1"

    @Test fun dlnaAllowsOnlyTheUserSelectedPrivateHttpOrigin() {
        listOf(
            "http://localhost:8200/", "http://127.0.0.1/", "http://8.8.8.8/",
            "http://192.168.1.9.example/", "http://me@192.168.1.9/", "https://192.168.1.9/",
            "http://[::ffff:127.0.0.1]/", "http://192.168.1.9/#fragment",
        ).forEach { assertThrows(IllegalArgumentException::class.java) { dlnaDescriptionUrl(it) } }
        assertEquals("fd00::1", dlnaDescriptionUrl("http://[fd00::1]:8200/device.xml").host)
        assertEquals("169.254.2.5", dlnaDescriptionUrl("http://169.254.2.5/device.xml").host)
        assertTrue(isDlnaOrigin(endpoint, endpoint.resolve("/assets/photo.jpg?asset=5")!!))
        assertFalse(isDlnaOrigin(endpoint, "http://192.168.1.8:8200/assets/photo.jpg".toHttpUrl()))
        assertFalse(isDlnaOrigin(endpoint, "http://192.168.1.9:9000/assets/photo.jpg".toHttpUrl()))
    }

    @Test fun dlnaDescriptionUsesTheNamespacedContentDirectoryAndSafeBase() {
        val parsed = parseContentDirectory(endpoint, description("http://192.168.1.9:8200/services/", "control"))
        assertEquals("http://192.168.1.9:8200/services/control", parsed.controlUrl.toString())
        assertEquals(directoryType, parsed.type)

        listOf(
            description("http://192.168.1.9:9000/", "control"),
            description("", "//192.168.1.8:8200/control"),
            description("", "/control", "urn:example:wrong"),
            "<!DOCTYPE root SYSTEM 'file:///local-dlna-fixture'>\n".encodeToByteArray() + description("", "/control"),
        ).forEach { xml ->
            assertThrows(IOException::class.java) { parseContentDirectory(endpoint, xml) }
        }
        assertThrows(IOException::class.java) { parseContentDirectory(endpoint, ByteArray(2_097_153)) }
    }

    @Test fun dlnaBrowseReadsEscapedDidlAndFiltersUnsafeOrNonMediaResources() {
        val service = parseContentDirectory(endpoint, description("", "/upnp/control"))
        val didl = """
            <x:DIDL-Lite xmlns:x="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
              xmlns:dc="http://purl.org/dc/elements/1.1/">
                <x:container id="folder&amp;42"><dc:title>Pictures</dc:title></x:container>
                <x:item><dc:title>Clip</dc:title>
                    <x:res protocolInfo="http-get:*:video/mp4:*">http://192.168.1.8:8200/clip.mp4</x:res>
                    <x:res protocolInfo="http-get:*:video/mp4:*">../media/clip.mp4</x:res>
                </x:item>
                <x:item><dc:title>Data</dc:title><x:res protocolInfo="http-get:*:text/plain:*">/text</x:res></x:item>
            </x:DIDL-Lite>
        """.trimIndent()
        val page = parseBrowsePage(service, browseResponse(didl, 3, 204))
        assertEquals(3, page.returned)
        assertEquals(204, page.total)
        assertEquals(NetworkEntry("folder&42", "Pictures", true), page.entries[0])
        assertEquals(NetworkEntry("http://192.168.1.9:8200/media/clip.mp4", "Clip", false, "video/mp4"), page.entries[1])
        assertEquals(2, page.entries.size)
        assertTrue(browseRequest(directoryType, "<folder&42>", 3).contains("<ObjectID>&lt;folder&amp;42&gt;</ObjectID>"))
        assertTrue(browseRequest(directoryType, "0", 3).contains("<StartingIndex>3</StartingIndex>"))
        assertThrows(IOException::class.java) { parseBrowsePage(service, browseResponse(didl, 2, 204)) }
        assertThrows(IOException::class.java) {
            parseBrowsePage(service, browseResponse("<!DOCTYPE payload [<!ENTITY item SYSTEM 'file:///local-dlna-fixture'>]><payload>&item;</payload>", 1, 1))
        }
    }

    @Test fun smbReadOnlyPathsAndPatchedCryptoPrimitives() {
        assertTrue(isSmbPathSegment("wide photo.jpg"))
        listOf("", ".", "..", "folder/file", "folder\\file", "file.exe:stream", "line\nbreak")
            .forEach { assertFalse(isSmbPathSegment(it)) }
        val provider = BCSecurityProvider()
        val digest = provider.getDigest("MD4").digest()
        val md4OfEmpty = "31d6cfe0d16ae931b73c59d7e0c089c0"
        assertArrayEquals(md4OfEmpty.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), digest)
        val cmac = provider.getMac("AesCmac")
        cmac.init(ByteArray(16))
        assertEquals(16, cmac.doFinal().size)
    }

    private fun description(base: String, control: String, namespace: String = "urn:schemas-upnp-org:device-1-0") =
        """
            <root xmlns="$namespace">
                <URLBase>$base</URLBase>
                <device><deviceList><device><serviceList><service>
                    <serviceType>$directoryType</serviceType><controlURL>$control</controlURL>
                </service></serviceList></device></deviceList></device>
            </root>
        """.trimIndent().encodeToByteArray()

    private fun browseResponse(didl: String, returned: Int, total: Int): ByteArray {
        val encoded = didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                <s:Body><u:BrowseResponse xmlns:u="$directoryType">
                    <Result>$encoded</Result><NumberReturned>$returned</NumberReturned><TotalMatches>$total</TotalMatches>
                </u:BrowseResponse></s:Body>
            </s:Envelope>
        """.trimIndent().encodeToByteArray()
    }
}
