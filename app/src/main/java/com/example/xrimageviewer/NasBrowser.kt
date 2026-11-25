package com.example.xrimageviewer

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.view.View
import android.webkit.MimeTypeMap
import java.util.Locale
import androidx.lifecycle.lifecycleScope
import androidx.media3.datasource.DataSource
import com.example.stereoviewer.StereoImages
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl

internal class NasBrowser(
    private val activity: MainActivity,
    private val openImage: (String, () -> Bitmap) -> Unit,
    private val openVideo: (String, Uri, DataSource.Factory, String?) -> Unit,
    private val report: (String) -> Unit,
) {
    private var connection: WebDav? = null
    private val folders = mutableListOf<HttpUrl>()

    fun open() {
        val server = connection
        if (server != null) {
            browse(server)
            return
        }
        val fields = activity.column().apply { setPadding(activity.dp(20), 0, activity.dp(20), 0) }
        val endpoint = EditText(activity).apply {
            hint = "https://…/photos/"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val username = EditText(activity).apply { hint = "사용자 이름"; isSingleLine = true }
        val password = EditText(activity).apply {
            hint = "비밀번호"
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        fields.addView(endpoint)
        fields.addView(username)
        fields.addView(password)
        AlertDialog.Builder(activity).setTitle("NAS · HTTPS WebDAV")
            .setView(fields).setNegativeButton("취소", null)
            .setPositiveButton("연결") { _, _ ->
                val next = try {
                    WebDav.connect(endpoint.text.toString(), username.text.toString(), password.text.toString())
                } catch (_: IllegalArgumentException) {
                    report("올바른 HTTPS WebDAV 주소와 사용자 이름을 입력하세요.")
                    return@setPositiveButton
                }
                password.text.clear()
                connection = next
                folders.clear()
                folders.add(next.root)
                browse(next)
            }.show()
    }

    private fun browse(server: WebDav) {
        val folder = folders.last()
        report("NAS 폴더 불러오는 중…")
        activity.lifecycleScope.launch {
            val entries = try {
                withContext(Dispatchers.IO) { server.list(folder) }
            } catch (_: IOException) {
                report("NAS를 열 수 없습니다. 연결, 계정, 폴더 공유를 확인하세요.")
                AlertDialog.Builder(activity).setTitle("NAS 폴더 열기 실패")
                    .setPositiveButton("연결 변경") { _, _ -> connection = null; open() }
                    .setNegativeButton("닫기", null).show()
                return@launch
            }
            val media = entries.mapNotNull { entry ->
                val declared = entry.mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
                val type = if (declared.isNullOrEmpty() || declared == "application/octet-stream") {
                    val extension = entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                } else declared
                entry.copy(mimeType = type).takeIf {
                    it.isDirectory || type?.startsWith("image/") == true || type?.startsWith("video/") == true
                }
            }
            report(if (media.isEmpty()) "이 폴더에 지원되는 파일이 없습니다." else "NAS 폴더")
            AlertDialog.Builder(activity).setTitle("NAS · 폴더 탐색")
                .setItems(media.map { if (it.isDirectory) "${it.name}/" else it.name }.toTypedArray()) { _, index ->
                    val entry = media[index]
                    if (entry.isDirectory) {
                        folders.add(entry.url)
                        browse(server)
                    } else if (entry.mimeType?.startsWith("video/") == true) {
                        openVideo(entry.name, Uri.parse(entry.url.toString()), server.dataSourceFactory, entry.mimeType)
                    } else {
                        openImage(entry.name) {
                            val file = File.createTempFile("nas-image-", ".tmp", activity.cacheDir)
                            try {
                                server.openImage(entry.url).use { response ->
                                    response.byteStream().use { input ->
                                        file.outputStream().use { output ->
                                            val buffer = ByteArray(8192)
                                            var total = 0L
                                            var count = input.read(buffer)
                                            while (count >= 0) {
                                                total += count
                                                if (total > 100L * 1024 * 1024) throw IOException("Image too large")
                                                output.write(buffer, 0, count)
                                                count = input.read(buffer)
                                            }
                                        }
                                    }
                                }
                                StereoImages.decode(ImageDecoder.createSource(file))
                            } finally {
                                file.delete()
                            }
                        }
                    }
                }
                .setPositiveButton("닫기", null)
                .setNeutralButton("연결 변경") { _, _ -> connection = null; open() }
                .apply {
                    if (folders.size > 1) setNegativeButton("상위 폴더") { _, _ ->
                        folders.removeAt(folders.lastIndex)
                        browse(server)
                    }
                }.show()
        }
    }
}
