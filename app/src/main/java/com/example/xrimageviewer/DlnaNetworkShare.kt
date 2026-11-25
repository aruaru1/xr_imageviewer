package com.example.xrimageviewer

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.IOException
import java.io.InputStream
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

@androidx.annotation.OptIn(UnstableApi::class)
internal class DlnaNetworkShare(description: String) : NetworkShare {
    private val endpoint = dlnaDescriptionUrl(description)
    private val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            if (!isDlnaOrigin(endpoint, request.url)) throw IOException("DLNA request outside selected origin")
            chain.proceed(request)
        }
        .build()
    private val directory by lazy {
        fetch(Request.Builder().url(endpoint).build()) { parseContentDirectory(endpoint, it.boundedXml()) }
    }

    override val rootId = "0"
    override val label = "DLNA · ${endpoint.host}"

    override fun list(folder: String): List<NetworkEntry> {
        val service = directory
        val entries = mutableListOf<NetworkEntry>()
        var start = 0
        repeat(MAX_DLNA_PAGES) {
            val request = Request.Builder().url(service.controlUrl)
                .header("SOAPAction", "\"${service.type}#Browse\"")
                .post(browseRequest(service.type, folder, start).toRequestBody("text/xml; charset=utf-8".toMediaType()))
                .build()
            val page = fetch(request) { parseBrowsePage(service, it.boundedXml()) }
            if (page.total > MAX_DLNA_PAGES * DLNA_PAGE_SIZE) throw IOException("Too many DLNA directory entries")
            entries.addAll(page.entries)
            start += page.returned
            if (start >= page.total) return entries.distinctBy { it.isDirectory to it.id }
            if (page.returned == 0) throw IOException("DLNA pagination stopped before the last page")
        }
        throw IOException("Too many DLNA directory entries")
    }

    override fun withImage(id: String, read: (InputStream) -> Unit) =
        fetch(Request.Builder().url(id).build()) { body -> body.byteStream().use(read) }

    override fun video(id: String): Pair<Uri, DataSource.Factory> =
        Uri.parse(id) to OkHttpDataSource.Factory(client)

    private fun <T> fetch(request: Request, read: (ResponseBody) -> T): T =
        client.newCall(request).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful || body == null) throw IOException("DLNA request failed (HTTP ${response.code})")
            read(body)
        }
}

private const val DEVICE_NS = "urn:schemas-upnp-org:device-1-0"
private const val SOAP_NS = "http://schemas.xmlsoap.org/soap/envelope/"
private const val DIDL_NS = "urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
private const val DC_NS = "http://purl.org/dc/elements/1.1/"
private const val MAX_DLNA_XML_BYTES = 2_097_152L
private const val DLNA_PAGE_SIZE = 200
private const val MAX_DLNA_PAGES = 25
private val contentDirectoryType = Regex("urn:schemas-upnp-org:service:ContentDirectory:[1-9][0-9]{0,2}")
private val literalHttpOrigin = Regex("^http://(?:[0-9]+(?:\\.[0-9]+){3}|\\[[A-Fa-f0-9:]+])(?::[0-9]+)?(?:/|\\?|$)", RegexOption.IGNORE_CASE)

internal fun dlnaDescriptionUrl(input: String): HttpUrl {
    val address = input.trim()
    val url = address.toHttpUrlOrNull()
    require(literalHttpOrigin.containsMatchIn(address) && url != null && isDlnaOrigin(url, url)) {
        "사설 IP가 포함된 HTTP 장치 설명 주소를 입력하세요."
    }
    return url
}

internal fun isDlnaOrigin(origin: HttpUrl, candidate: HttpUrl): Boolean {
    if (candidate.scheme != "http" || candidate.host != origin.host || candidate.port != origin.port ||
        candidate.username.isNotEmpty() || candidate.password.isNotEmpty() || candidate.fragment != null
    ) return false

    val host = candidate.host
    if (':' in host) {
        val prefix = host.substringBefore(':').toIntOrNull(16)
        return prefix != null && (prefix in 0xfc00..0xfdff || prefix in 0xfe80..0xfebf)
    }

    val octets = host.split('.').mapNotNull { it.toIntOrNull() }
    return octets.size == 4 && octets.all { it in 0..255 } && when (octets[0]) {
        10 -> true
        172 -> octets[1] in 16..31
        192 -> octets[1] == 168
        169 -> octets[1] == 254
        else -> false
    }
}

internal data class ContentDirectory(val type: String, val baseUrl: HttpUrl, val controlUrl: HttpUrl)

internal fun parseContentDirectory(endpoint: HttpUrl, xml: ByteArray): ContentDirectory {
    val root = parseDlnaXml(xml)
    if (root.namespace != DEVICE_NS || root.name != "root") throw IOException("Invalid DLNA device description")
    val base = root.child(DEVICE_NS, "URLBase")?.text()?.takeIf { it.isNotEmpty() }?.let { raw ->
        endpoint.resolve(raw)?.takeIf { isDlnaOrigin(endpoint, it) }
            ?: throw IOException("DLNA URL base outside selected origin")
    } ?: endpoint
    fun devices(device: XmlElement): Sequence<XmlElement> = sequence {
        yield(device)
        device.child(DEVICE_NS, "deviceList")?.children(DEVICE_NS, "device")?.forEach { yieldAll(devices(it)) }
    }
    val device = root.child(DEVICE_NS, "device") ?: throw IOException("DLNA device missing")
    for (server in devices(device)) {
        for (service in server.child(DEVICE_NS, "serviceList")?.children(DEVICE_NS, "service").orEmpty()) {
            val type = service.child(DEVICE_NS, "serviceType")?.text() ?: continue
            if (!contentDirectoryType.matches(type)) continue
            val url = service.child(DEVICE_NS, "controlURL")?.text()?.takeIf { it.isNotEmpty() }
                ?.let(base::resolve)?.takeIf { isDlnaOrigin(endpoint, it) } ?: continue
            return ContentDirectory(type, base, url)
        }
    }
    throw IOException("DLNA ContentDirectory not available at selected origin")
}

internal fun browseRequest(serviceType: String, folderId: String, start: Int): String {
    val objectId = folderId.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return """
        <s:Envelope xmlns:s="$SOAP_NS" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
        <s:Body><u:Browse xmlns:u="$serviceType">
        <ObjectID>$objectId</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
        <Filter>*</Filter><StartingIndex>$start</StartingIndex><RequestedCount>$DLNA_PAGE_SIZE</RequestedCount>
        <SortCriteria></SortCriteria></u:Browse></s:Body></s:Envelope>
    """.trimIndent()
}

internal data class BrowsePage(val returned: Int, val total: Int, val entries: List<NetworkEntry>)

internal fun parseBrowsePage(service: ContentDirectory, xml: ByteArray): BrowsePage {
    val envelope = parseDlnaXml(xml)
    val response = envelope.takeIf { it.namespace == SOAP_NS && it.name == "Envelope" }
        ?.child(SOAP_NS, "Body")?.child(service.type, "BrowseResponse")
        ?: throw IOException("Invalid DLNA Browse response")

    fun argument(name: String) = response.child("", name) ?: response.child(service.type, name)
    val returned = argument("NumberReturned")?.text()?.toIntOrNull()?.takeIf { it in 0..DLNA_PAGE_SIZE }
        ?: throw IOException("Invalid DLNA NumberReturned")
    val total = argument("TotalMatches")?.text()?.toIntOrNull()?.takeIf { it >= returned }
        ?: throw IOException("Invalid DLNA TotalMatches")
    val result = argument("Result") ?: throw IOException("Missing DLNA Browse result")
    val didl = result.child(DIDL_NS, "DIDL-Lite") ?: result.text().takeIf { it.isNotEmpty() }
        ?.let { parseDlnaXml(it.toByteArray(Charsets.UTF_8)) }
    if (didl == null && returned == 0) return BrowsePage(0, total, emptyList())
    if (didl?.namespace != DIDL_NS || didl.name != "DIDL-Lite") throw IOException("Invalid DLNA DIDL-Lite")
    val records = didl.children(DIDL_NS, "container") + didl.children(DIDL_NS, "item")
    if (records.size != returned) throw IOException("DLNA Browse count does not match the returned records")
    val entries = records.mapNotNull { entry ->
        val title = entry.child(DC_NS, "title")?.text()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        if (entry.name == "container") {
            val id = entry.id?.takeIf { it.isNotEmpty() && it.length <= 4096 } ?: return@mapNotNull null
            NetworkEntry(id, title, true)
        } else {
            entry.children(DIDL_NS, "res").firstNotNullOfOrNull { resource ->
                val mime = resource.mediaType ?: return@firstNotNullOfOrNull null
                val url = resource.text().takeIf { it.isNotEmpty() }?.let(service.baseUrl::resolve)
                    ?.takeIf { isDlnaOrigin(service.controlUrl, it) } ?: return@firstNotNullOfOrNull null
                NetworkEntry(url.toString(), title, false, mime)
            }
        }
    }
    return BrowsePage(returned, total, entries)
}

private fun ResponseBody.boundedXml(): ByteArray {
    val source = source()
    if (source.request(MAX_DLNA_XML_BYTES + 1)) throw IOException("DLNA XML response too large")
    return source.readByteArray()
}

private class XmlElement(val namespace: String, val name: String, attributes: Attributes) {
    val id: String? = attributes.getValue("", "id")
    val mediaType: String? = attributes.getValue("", "protocolInfo")?.split(':', limit = 4)?.let { protocol ->
        if (protocol.first() != "http-get") null
        else protocol.getOrNull(2)?.substringBefore(';')?.lowercase(Locale.ROOT)
            ?.takeIf { it.startsWith("image/") || it.startsWith("video/") }
    }
    val children = mutableListOf<XmlElement>()
    val characters = StringBuilder()
    fun child(namespace: String, name: String) = children.firstOrNull { it.namespace == namespace && it.name == name }
    fun children(namespace: String, name: String) = children.filter { it.namespace == namespace && it.name == name }
    fun text() = characters.toString().trim()
}

private fun parseDlnaXml(bytes: ByteArray): XmlElement {
    if (bytes.size > MAX_DLNA_XML_BYTES) throw IOException("DLNA XML response too large")
    var document: XmlElement? = null
    val handler = object : DefaultHandler2() {
        val elements = mutableListOf<XmlElement>()
        var nodes = 0

        override fun startDTD(name: String, publicId: String?, systemId: String?) {
            throw SAXException("DLNA XML must not contain a DTD")
        }

        override fun resolveEntity(name: String?, publicId: String?, baseURI: String?, systemId: String?): InputSource {
            throw SAXException("DLNA XML must not resolve external entities")
        }

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            if (elements.size >= 64 || ++nodes > 16_384) throw SAXException("DLNA XML structure too large")
            val element = XmlElement(uri, localName, attributes)
            val parent = elements.lastOrNull()
            if (parent == null) document = element else parent.children.add(element)
            elements.add(element)
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            elements.lastOrNull()?.characters?.append(ch, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            elements.removeAt(elements.lastIndex)
        }
    }
    try {
        val reader = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.entityResolver = handler
        reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        reader.parse(InputSource(bytes.inputStream()))
    } catch (error: SAXException) {
        throw IOException("Invalid DLNA XML response", error)
    } catch (error: ParserConfigurationException) {
        throw IOException("DLNA XML parser unavailable", error)
    }
    return document ?: throw IOException("Empty DLNA XML response")
}
