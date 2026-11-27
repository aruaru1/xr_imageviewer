package com.example.xrimageviewer

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.text.InputType
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.EditText
import androidx.lifecycle.lifecycleScope
import androidx.media3.datasource.DataSource
import com.example.stereoviewer.StereoImages
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class NetworkBrowser(
    private val activity: MainActivity,
    private val openImage: (String, () -> Bitmap) -> Unit,
    private val openVideo: (String, Uri, DataSource.Factory, String?) -> Unit,
    private val report: (String) -> Unit,
) {
    private var server: NetworkShare? = null
    private val folders = mutableListOf<NetworkEntry>()
    private var browsing: Job? = null

    fun open() {
        val connected = server
        if (connected != null) {
            browse(connected)
            return
        }
        Sheet.show(activity, (activity as? SheetHost)?.sheetPalette ?: Palette.viewer(activity), "NAS 연결", listOf(SheetSection(null, listOf(
            SheetItem("SMB 2 / 3", R.drawable.ic_lan, "서명된 연결로 공유 폴더 읽기", opensMore = true) { connect(true) },
            SheetItem("DLNA · 수동 주소", R.drawable.ic_dns, "미디어 서버의 장치 설명 주소", opensMore = true) { connect(false) },
        ))))
    }

    private fun connect(smb: Boolean) {
        val fields = activity.column().apply { setPadding(activity.dp(20), 0, activity.dp(20), 0) }
        fun field(label: String, variation: Int = InputType.TYPE_TEXT_VARIATION_NORMAL) =
            EditText(activity).apply {
                hint = label
                isSingleLine = true
                isSaveEnabled = false
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                inputType = InputType.TYPE_CLASS_TEXT or variation
                fields.addView(this)
            }
        val endpoint = field(
            if (smb) "호스트 또는 IP 주소" else "http://192.168.1.10:8200/description.xml",
            InputType.TYPE_TEXT_VARIATION_URI,
        )
        val share = if (smb) field("공유 폴더 이름") else null
        val username = if (smb) field("사용자 이름") else null
        val domain = if (smb) field("도메인 (선택)") else null
        val password = if (smb) field("비밀번호", InputType.TYPE_TEXT_VARIATION_PASSWORD) else null
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (smb) "NAS · SMB 2 / 3" else "NAS · DLNA")
            .setMessage(if (smb) "서명된 연결을 사용합니다." else "서버의 사설 IP와 장치 설명 XML 주소를 입력하세요. HTTP 연결은 암호화되지 않습니다.")
            .setView(fields).setNegativeButton("취소", null).setPositiveButton("연결", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val connection = try {
                    if (share != null && username != null && domain != null && password != null) {
                        val secret = CharArray(password.length()) { password.text[it] }
                        try {
                            SmbNetworkShare(
                                endpoint.text.toString(), share.text.toString(), username.text.toString(),
                                domain.text.toString(), secret,
                            )
                        } finally {
                            secret.fill('\u0000')
                        }
                    } else {
                        DlnaNetworkShare(endpoint.text.toString())
                    }
                } catch (error: IllegalArgumentException) {
                    endpoint.error = error.message
                    return@setOnClickListener
                }
                server = connection
                folders.clear()
                folders.add(NetworkEntry(connection.rootId, connection.label, true))
                dialog.dismiss()
                browse(connection)
            }
        }
        dialog.setOnDismissListener { password?.text?.clear() }
        dialog.show()
    }

    private fun browse(connection: NetworkShare) {
        if (browsing?.isActive == true) return
        val folder = folders.last()
        report("NAS 폴더 불러오는 중…")
        browsing = activity.lifecycleScope.launch {
            val entries = try {
                withContext(Dispatchers.IO) {
                    connection.list(folder.id).sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
                }
            } catch (_: IOException) {
                report("NAS를 열 수 없습니다. 주소, 계정 및 읽기 권한을 확인하세요.")
                AlertDialog.Builder(activity).setTitle("NAS 폴더 열기 실패")
                    .setPositiveButton("연결 변경") { _, _ -> disconnect(); open() }
                    .setNegativeButton("닫기", null).show()
                return@launch
            }
            report(if (entries.isEmpty()) "이 폴더에 지원되는 파일이 없습니다." else "NAS 폴더")
            AlertDialog.Builder(activity).setTitle(folder.name)
                .setItems(entries.map { if (it.isDirectory) "${it.name}/" else it.name }.toTypedArray()) { _, index ->
                    val entry = entries[index]
                    when {
                        entry.isDirectory -> {
                            folders.add(entry)
                            browse(connection)
                        }
                        entry.mimeType?.startsWith("video/") == true -> {
                            val (uri, factory) = connection.video(entry.id)
                            openVideo(entry.name, uri, factory, entry.mimeType)
                        }
                        else -> openImage(entry.name) {
                            val file = File.createTempFile("nas-image-", ".tmp", activity.cacheDir)
                            try {
                                connection.withImage(entry.id) { input ->
                                    file.outputStream().use { output ->
                                        val buffer = ByteArray(8192)
                                        var total = 0L
                                        while (true) {
                                            val count = input.read(buffer)
                                            if (count == -1) break
                                            total += count
                                            if (total > 100L * 1024 * 1024) throw IOException("Image too large")
                                            output.write(buffer, 0, count)
                                        }
                                    }
                                }
                                StereoImages.decode(ImageDecoder.createSource(file))
                            } finally {
                                file.delete()
                            }
                        }
                    }
                }.setPositiveButton("닫기", null)
                .setNeutralButton("연결 변경") { _, _ -> disconnect(); open() }
                .apply {
                    if (folders.size > 1) setNegativeButton("상위 폴더") { _, _ ->
                        folders.removeAt(folders.lastIndex)
                        browse(connection)
                    }
                }.show()
        }
    }

    private fun disconnect() {
        // Media3 keeps its current source until playback is replaced or the Activity is destroyed.
        server = null
        folders.clear()
    }
}

internal data class NetworkEntry(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val mimeType: String? = null,
)

internal interface NetworkShare {
    val label: String
    val rootId: String
    fun list(folder: String): List<NetworkEntry>
    fun withImage(id: String, read: (InputStream) -> Unit)
    fun video(id: String): Pair<Uri, DataSource.Factory>
}

internal fun networkMediaType(name: String): String? {
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    return type?.takeIf { it.startsWith("image/") || it.startsWith("video/") }
}
