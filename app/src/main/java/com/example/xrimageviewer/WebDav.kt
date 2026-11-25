package com.example.xrimageviewer

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Credentials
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
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.xml.parsers.SAXParserFactory

@androidx.annotation.OptIn(UnstableApi::class)
internal class WebDav private constructor(val root: HttpUrl, authorization: String?) {
    data class Entry(
        val url: HttpUrl,
        val name: String,
        val isDirectory: Boolean,
        val mimeType: String?,
    )

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            if (!isWebDavPath(root, request.url)) throw IOException("NAS 연결 범위를 벗어난 주소입니다.")
            val authorized = request.newBuilder().removeHeader("Authorization")
            if (authorization != null) authorized.header("Authorization", authorization)
            chain.proceed(authorized.build())
        }
        .build()

    val dataSourceFactory: DataSource.Factory = OkHttpDataSource.Factory(client)

    fun list(folder: HttpUrl): List<Entry> {
        val request = Request.Builder()
            .url(folder)
            .header("Depth", "1")
            .method(
                "PROPFIND",
                """<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontenttype/></d:prop></d:propfind>"""
                    .toRequestBody("application/xml; charset=utf-8".toMediaType()),
            )
            .build()
        return client.newCall(request).execute().use { response ->
            if (response.code != 207) throw davStatusError(response.code)
            val body = response.body ?: throw IOException("NAS 폴더 응답이 비어 있습니다.")
            try {
                parseWebDavListing(root, folder, body.byteStream())
            } catch (error: SAXException) {
                throw IOException("NAS 폴더 응답을 읽을 수 없습니다.", error)
            }
        }
    }

    fun openImage(file: HttpUrl): ResponseBody {
        val response = client.newCall(Request.Builder().url(file).build()).execute()
        val body = response.body
        if (!response.isSuccessful || body == null) {
            response.close()
            throw davStatusError(response.code)
        }
        return body
    }

    companion object {
        fun connect(endpoint: String, username: String, password: String): WebDav {
            val url = endpoint.trim().toHttpUrlOrNull()
            require(url != null && url.isHttps && isWebDavPath(url, url)) {
                "사용자 정보나 쿼리가 없는 HTTPS 폴더 주소를 입력하세요."
            }
            require(':' !in username && (username.isNotBlank() || password.isEmpty())) {
                "NAS 사용자 이름을 확인하세요."
            }
            val root = if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
            val authorization = username.takeIf(String::isNotBlank)?.let {
                Credentials.basic(it, password, Charsets.UTF_8)
            }
            return WebDav(root, authorization)
        }
    }
}

private fun davStatusError(code: Int): IOException = IOException(
    when (code) {
        401, 403 -> "NAS 계정 또는 읽기 권한을 확인하세요."
        404 -> "NAS 폴더 또는 파일을 찾을 수 없습니다."
        in 300..399 -> "리디렉션 없이 열리는 NAS 폴더 주소를 입력하세요."
        else -> "NAS 요청에 실패했습니다 (HTTP $code)."
    },
)

private fun HttpUrl.resourceSegments(): List<String> =
    if (pathSegments.last().isEmpty()) pathSegments.dropLast(1) else pathSegments

internal fun isWebDavPath(root: HttpUrl, url: HttpUrl): Boolean {
    if (!url.isHttps || root.host != url.host || root.port != url.port ||
        url.username.isNotEmpty() || url.password.isNotEmpty() ||
        url.query != null || url.fragment != null
    ) return false
    val base = root.resourceSegments()
    val path = url.resourceSegments()
    return path.take(base.size) == base && path.none { '/' in it || '\\' in it }
}

internal fun parseWebDavListing(root: HttpUrl, folder: HttpUrl, stream: InputStream): List<WebDav.Entry> {
    val entries = mutableListOf<WebDav.Entry>()
    val folderDepth = folder.resourceSegments().size
    val reader = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().xmlReader
    val handler = object : DefaultHandler2() {
        private val path = mutableListOf<String>()
        private val text = StringBuilder()
        private var href: String? = null
        private var status: String? = null
        private var candidateType: String? = null
        private var candidateDirectory = false
        private var successfulProperties = false
        private var mimeType: String? = null
        private var isDirectory = false

        override fun startDTD(name: String, publicId: String?, systemId: String?) {
            throw SAXException("WebDAV response must not include a DTD")
        }

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            path.add(if (uri == "DAV:") localName else "")
            if (path.size == 1 && path[0] != "multistatus") throw SAXException("Expected DAV multistatus")
            when (path) {
                listOf("multistatus", "response") -> {
                    href = null
                    mimeType = null
                    isDirectory = false
                    successfulProperties = false
                }
                listOf("multistatus", "response", "propstat") -> {
                    status = null
                    candidateType = null
                    candidateDirectory = false
                }
                listOf("multistatus", "response", "propstat", "prop", "resourcetype", "collection") ->
                    candidateDirectory = true
            }
            text.clear()
        }

        override fun characters(characters: CharArray, start: Int, length: Int) {
            text.append(characters, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            when (path) {
                listOf("multistatus", "response", "href") -> href = text.toString().trim()
                listOf("multistatus", "response", "propstat", "status") -> status = text.toString().trim()
                listOf("multistatus", "response", "propstat", "prop", "getcontenttype") ->
                    candidateType = text.toString().trim().substringBefore(';').ifBlank { null }
                listOf("multistatus", "response", "propstat") -> {
                    if (status?.split(' ', limit = 3)?.getOrNull(1) == "200") {
                        successfulProperties = true
                        isDirectory = isDirectory || candidateDirectory
                        mimeType = candidateType ?: mimeType
                    }
                }
                listOf("multistatus", "response") -> {
                    val url = href?.let(folder::resolve)
                    if (successfulProperties && url != null && isWebDavPath(root, url) &&
                        isWebDavPath(folder, url) && url.resourceSegments().size == folderDepth + 1
                    ) {
                        val directoryUrl = if (isDirectory && !url.encodedPath.endsWith('/')) {
                            url.newBuilder().addPathSegment("").build()
                        } else url
                        entries.add(WebDav.Entry(directoryUrl, url.resourceSegments().last(), isDirectory, mimeType))
                    }
                }
            }
            path.removeAt(path.lastIndex)
            text.clear()
        }
    }
    reader.contentHandler = handler
    reader.entityResolver = handler
    reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
    reader.parse(InputSource(stream))
    return entries.distinctBy { it.url }.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
}
