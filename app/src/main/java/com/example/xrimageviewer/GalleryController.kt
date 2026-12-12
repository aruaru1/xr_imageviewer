package com.example.xrimageviewer

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ThumbnailUtils
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.TextUtils
import android.util.LruCache
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.GridView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts as Contracts
import androidx.lifecycle.lifecycleScope
import com.example.stereoviewer.MediaPresentation
import com.example.stereoviewer.Projection
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class GalleryEntry(
    val uri: Uri,
    val name: String,
    val mimeType: String?,
    val modified: Long = 0,
    val grantUri: Uri? = null,
) {
    val isVideo: Boolean get() = mimeType?.startsWith("video/") == true
}

internal class GalleryController(
    private val activity: ComponentActivity,
    private val open: (GalleryEntry) -> Unit,
    private val report: (String) -> Unit,
) {
    private val resolver = activity.contentResolver
    private val settings = activity.getSharedPreferences("gallery", 0)
    private val importedRoot = File(activity.filesDir, "imported-galleries")
    private val thumbnails = LruCache<Uri, Bitmap>(40)
    private val thumbnailSlots = Semaphore(2)
    private val music = GalleryMusic(activity, report)
    private val palette get() = (activity as? SheetHost)?.sheetPalette ?: Palette.viewer(activity)
    private val favorites = readEntries("favorites").toMutableList()
    private val recents = readEntries("recents").toMutableList()
    private var queue = emptyList<GalleryEntry>()
    private var position = -1
    private var timer: Job? = null
    private var listing: Job? = null
    private var slideshow = false
    private var active = false
    private var editing = false
    private val running get() = active && !editing
    private var readyUri: Uri? = null
    private var slideSeconds = settings.getInt("interval", 5)
    private var sort = settings.getInt("sort", 0)

    private val folderPicker = activity.registerForActivityResult(Contracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            if (persist(tree)) settings.edit().putString("folder", tree.toString()).apply()
            showFolder(tree, listOf(DocumentsContract.getTreeDocumentId(tree)))
        }
    }
    private val photoPicker = activity.registerForActivityResult(Contracts.PickMultipleVisualMedia(30)) { uris ->
        select(uris, false)
    }
    private val filesPicker = activity.registerForActivityResult(Contracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) openFiles(uris.distinct())
    }

    /** Opens every chosen file in one list; ZIPs are unpacked in their place among the photos and videos. */
    private fun openFiles(uris: List<Uri>) {
        load("선택한 항목 읽는 중…") {
            var zips = 0
            val opened = openAll(uris, ::isZip, { describe(it, if (persist(it)) it else null) }) { uri ->
                zips++
                withContext(Dispatchers.Main) { report("ZIP 가져오는 중…") }
                importedEntries(importGalleryZip(resolver, uri, importedRoot))
            }
            // Nothing to show: report why, the same way as for a single file.
            if (opened.entries.isEmpty()) opened.failures.firstOrNull()?.let { throw it }
            val failed = if (opened.failures.isEmpty()) "" else " · ZIP ${opened.failures.size}개는 열지 못함"
            withContext(Dispatchers.Main) {
                val onlyZip = zips == uris.size && zips == 1
                showEntries((if (onlyZip) "가져온 갤러리" else "선택한 미디어") + failed, opened.entries, keepOrder = !onlyZip)
            }
        }
    }

    private fun isZip(uri: Uri): Boolean {
        val type = resolver.getType(uri)
        if (type == "application/zip" || type == "application/x-zip-compressed") return true
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return name?.endsWith(".zip", ignoreCase = true) == true
    }

    private fun importZip(uri: Uri) {
        load("ZIP 가져오는 중…") {
            val folder = importGalleryZip(resolver, uri, importedRoot)
            val entries = importedEntries(folder)
            withContext(Dispatchers.Main) { showEntries("가져온 갤러리", entries) }
        }
    }
    private val zipPicker = activity.registerForActivityResult(Contracts.OpenDocument()) { uri ->
        if (uri != null) importZip(uri)
    }
    private val audioPicker = activity.registerForActivityResult(Contracts.OpenDocument()) { uri ->
        if (uri != null) {
            music.select(uri)
            report("슬라이드쇼 배경 음악을 선택했습니다.")
            if (slideshow && readyUri != null && running) music.play()
        }
    }

    /** Reopens the app's "열기" menu, so lists opened from it can return there. */
    var openMenu: () -> Unit = {}

    /** Opening items for the "이 기기" section of the "열기" menu: several photos or files at once, folders. */
    fun openItems(): List<SheetItem> {
        val folder = settings.getString("folder", null)?.let(Uri::parse)
        return buildList {
            val mediaOnly = settings.getBoolean(MEDIA_ONLY_KEY, true)
            add(SheetItem("기기에서 열기", R.drawable.ic_folder_open,
                if (mediaOnly) "파일 앱 · 사진·영상·ZIP · 여러 개 선택 가능" else "파일 앱 · 모든 파일 · 여러 개 선택 가능") {
                filesPicker.launch(deviceOpenTypes(mediaOnly))
            })
            add(SheetItem("미디어만 보기", R.drawable.ic_tune, "기기에서 열기에서 사진·영상·ZIP만 표시",
                trailing = if (mediaOnly) "켜짐" else "꺼짐") {
                settings.edit().putBoolean(MEDIA_ONLY_KEY, !mediaOnly).apply()
                openMenu()
            })
            add(SheetItem("폴더 열기", R.drawable.ic_folder_open, "폴더를 기억해 다음에 바로 열기") {
                folderPicker.launch(folder)
            })
            if (folder != null) add(SheetItem("마지막 폴더 열기", R.drawable.ic_folder, opensMore = true) {
                showFolder(folder, listOf(DocumentsContract.getTreeDocumentId(folder)))
            })
        }
    }

    /** The recently viewed list, for the home screen shortcut. */
    fun showRecents() = showEntries("최근 본 항목", recents.filter(::stillAccessible), keepOrder = true)

    fun collectionItems(): List<SheetItem> = listOf(
        SheetItem("즐겨찾기", R.drawable.ic_star, opensMore = true) { showEntries("즐겨찾기", favorites.filter(::stillAccessible)) },
        SheetItem("최근 본 항목", R.drawable.ic_history, opensMore = true) {
            showEntries("최근 본 항목", recents.filter(::stillAccessible), keepOrder = true)
        },
        SheetItem("현재 재생 순서", R.drawable.ic_playlist_play, trailing = queue.size.takeIf { it > 0 }?.let { "${it}개" },
            opensMore = true) { showEntries("현재 재생 순서", queue, keepOrder = true) },
    )

    fun slideshowItems(): List<SheetItem> = buildList {
        add(slideshowToggle())
        add(SheetItem("사진 표시 시간", R.drawable.ic_timer, trailing = "${slideSeconds}초") { chooseInterval() })
        add(SheetItem("배경 음악 선택", R.drawable.ic_music_note) { audioPicker.launch(arrayOf("audio/*")) })
        if (music.hasSelection) add(SheetItem("배경 음악 끄기", R.drawable.ic_music_off) {
            music.select(null)
            report("배경 음악을 껐습니다.")
        })
    }

    fun slideshowToggle() = SheetItem(if (slideshow) "슬라이드쇼 종료" else "슬라이드쇼 시작", R.drawable.ic_slideshow) {
        if (slideshow) stopSlideshow() else if (queue.isNotEmpty()) playAt(position.coerceAtLeast(0), true)
        else report("슬라이드쇼에 사용할 항목을 먼저 여세요.")
    }

    fun archiveItems(): List<SheetItem> = listOf(
        SheetItem("ZIP 갤러리 가져오기", R.drawable.ic_folder_zip) {
            zipPicker.launch(arrayOf("application/zip", "application/octet-stream"))
        },
        SheetItem("가져온 갤러리", R.drawable.ic_inventory_2, opensMore = true) {
            load("가져온 파일 확인 중…") {
                val entries = importedEntries(importedRoot)
                withContext(Dispatchers.Main) { showEntries("가져온 갤러리", entries) }
            }
        },
    )

    fun adoptSingle(uri: Uri, durable: Boolean = false) {
        load("파일 확인 중…") {
            val entry = describe(uri, if (durable && persist(uri)) uri else null)
            withContext(Dispatchers.Main) { start(listOf(entry), 0, false) }
        }
    }

    fun adoptShared(uris: List<Uri>) {
        load("공유된 항목 확인 중…") {
            val entries = uris.map { describe(it, null) }.filter { it.mimeType != null }
            if (entries.isEmpty()) throw IOException("No supported media")
            withContext(Dispatchers.Main) {
                if (entries.size == 1) start(entries, 0, false)
                else showEntries("공유된 미디어", entries, keepOrder = true)
            }
        }
    }

    fun clearCurrent() {
        listing?.cancel()
        stopSlideshow(false)
        queue = emptyList()
        position = -1
        readyUri = null
    }

    fun step(offset: Int) {
        val next = position + offset
        if (next !in queue.indices) {
            report(if (offset < 0) "이전 항목이 없습니다." else "다음 항목이 없습니다.")
            return
        }
        playAt(next, slideshow)
    }

    /** True while the list being viewed still shows files from [folder]. */
    fun isViewing(folder: File): Boolean = queue.any { it.uri.localFile()?.isInside(folder) == true }

    fun favorite() {
        val entry = queue.getOrNull(position)
        if (entry == null) {
            report("즐겨찾기에 추가할 항목을 먼저 여세요.")
            return
        }
        if (isTemporary(entry)) {
            report("Google 포토에서 가져온 사본은 임시 파일입니다. 기기에 저장한 뒤 그 파일을 열어 추가하세요.")
            return
        }
        if (!stillAccessible(entry)) {
            report("나중에도 열 수 있도록 폴더나 파일 선택기에서 이 항목을 열어 주세요.")
            return
        }
        val removed = favorites.removeAll { it.uri == entry.uri }
        if (!removed) favorites.add(0, entry)
        writeEntries("favorites", favorites)
        report(if (removed) "즐겨찾기에서 뺐습니다." else "즐겨찾기에 추가했습니다.")
    }

    fun imageReady(uri: Uri?) {
        if (uri == null || uri != queue.getOrNull(position)?.uri) return
        readyUri = uri
        startTimer()
    }

    fun videoEnded(uri: Uri?) {
        if (running && slideshow && uri != null && uri == queue.getOrNull(position)?.uri) advance()
    }

    fun mediaFailed(uri: Uri?) {
        if (slideshow && uri != null && uri == queue.getOrNull(position)?.uri) stopSlideshow(false)
    }

    fun isSlideshowActive(): Boolean = slideshow

    fun navigation(): Navigation = queueNavigation(position, queue.size)

    fun suspend() {
        active = false
        pauseSlideshow()
    }

    fun resume() {
        active = true
        startTimer()
    }

    /** Pauses the slideshow timer and music while the SBS pair editor is open. */
    fun holdForEditor() {
        editing = true
        pauseSlideshow()
    }

    fun releaseEditor() {
        editing = false
        startTimer()
    }

    private fun pauseSlideshow() {
        timer?.cancel()
        timer = null
        music.pause()
    }

    fun close() {
        suspend()
        listing?.cancel()
        music.close()
    }

    private fun chooseInterval() {
        val durations = listOf(3, 5, 10, 20, 30)
        activity.alertBuilder().setTitle("사진 표시 시간")
            .setSingleChoiceItems(durations.map { "$it 초" }.toTypedArray(), durations.indexOf(slideSeconds)) { dialog, index ->
                slideSeconds = durations[index]
                settings.edit().putInt("interval", slideSeconds).apply()
                startTimer()
                dialog.dismiss()
            }.setNegativeButton("닫기", null).show()
    }

    private fun select(uris: List<Uri>, durable: Boolean) {
        if (uris.isEmpty()) return
        load("선택한 항목 읽는 중…") {
            val entries = uris.distinct().map { describe(it, if (durable && persist(it)) it else null) }
            withContext(Dispatchers.Main) { showEntries("선택한 미디어", entries, keepOrder = true) }
        }
    }

    private fun start(entries: List<GalleryEntry>, index: Int, autoAdvance: Boolean) {
        queue = entries
        if (entries.isNotEmpty()) playAt(index, autoAdvance)
    }

    private fun playAt(index: Int, autoAdvance: Boolean) {
        position = index
        slideshow = autoAdvance
        readyUri = null
        timer?.cancel()
        music.pause()
        val entry = queue[index]
        if (stillAccessible(entry)) {
            recents.removeAll { it.uri == entry.uri }
            recents.add(0, entry)
            if (recents.size > 40) recents.removeAt(recents.lastIndex)
            writeEntries("recents", recents)
        }
        open(entry)
    }

    private fun startTimer() {
        timer?.cancel()
        if (!slideshow || !running || readyUri == null) return
        music.play()
        timer = activity.lifecycleScope.launch {
            delay(slideSeconds * 1_000L)
            advance()
        }
    }

    private fun advance() {
        if (position + 1 < queue.size) playAt(position + 1, true) else stopSlideshow()
    }

    private fun stopSlideshow(announce: Boolean = true) {
        slideshow = false
        timer?.cancel()
        timer = null
        music.pause()
        if (announce) report("슬라이드쇼를 마쳤습니다.")
    }

    private fun showFolder(tree: Uri, route: List<String>) {
        load("폴더 읽는 중…") {
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, route.last())
            val cursor = resolver.query(uri, projection, null, null, null) ?: throw IOException("Folder unavailable")
            val folders = mutableListOf<Pair<String, String>>()
            val entries = mutableListOf<GalleryEntry>()
            cursor.use {
                while (it.moveToNext()) {
                    val document = it.getString(0)
                    val name = it.getString(1) ?: document
                    val providerMime = it.getString(2)
                    if (providerMime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (document !in route) folders.add(name to document)
                    } else {
                        val mime = mediaMime(name, providerMime) ?: continue
                        val child = DocumentsContract.buildDocumentUriUsingTree(tree, document)
                        entries.add(GalleryEntry(child, name, mime, it.getLong(3), tree))
                    }
                }
            }
            withContext(Dispatchers.Main) {
                showEntries("폴더 갤러리", entries,
                    folders.sortedBy { it.first.lowercase() }.map { (name, id) -> name to { showFolder(tree, route + id) } },
                    if (route.size > 1) ({ showFolder(tree, route.dropLast(1)) }) else null)
            }
        }
    }

    private fun showEntries(
        title: String,
        items: List<GalleryEntry>,
        folders: List<Pair<String, () -> Unit>> = emptyList(),
        up: (() -> Unit)? = null,
        keepOrder: Boolean = false,
    ) {
        report("")
        val entries = if (keepOrder) items else when (sort) {
            1 -> items.sortedByDescending { it.name.lowercase() }
            2 -> items.sortedWith(compareByDescending<GalleryEntry> { it.modified }.thenBy { it.name.lowercase() })
            else -> items.sortedBy { it.name.lowercase() }
        }
        val dialogBuilder = activity.alertBuilder().setTitle(title).setPositiveButton("닫기", null)
        val list = GridView(activity).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = activity.dp(132)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = activity.dp(8)
            verticalSpacing = activity.dp(12)
            setPadding(activity.dp(12), activity.dp(8), activity.dp(12), activity.dp(8))
        }
        var sortButton: View? = null
        val pending = mutableMapOf<ImageView, Job>()
        list.adapter = object : BaseAdapter() {
            override fun getCount() = folders.size + entries.size
            override fun getItem(index: Int) = index
            override fun getItemId(index: Int) = index.toLong()
            override fun getView(index: Int, reusable: View?, parent: ViewGroup): View {
                val row = reusable as? ViewGroup ?: activity.column().apply {
                    setPadding(activity.dp(4), activity.dp(4), activity.dp(4), activity.dp(8))
                    addView(ImageView(activity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = activity.roundRect(palette.fill, activity.dp(14).toFloat())
                        clipToOutline = true
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, -1, activity.dp(92))
                    addView(activity.text("", R.dimen.text_footnote, palette.label).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.MIDDLE
                        setPadding(activity.dp(2), activity.dp(8), activity.dp(2), 0)
                    })
                    addView(activity.text("", R.dimen.text_caption, palette.secondary).apply {
                        maxLines = 1
                        setPadding(activity.dp(2), activity.dp(3), activity.dp(2), 0)
                    })
                }
                val icon = row.getChildAt(0) as ImageView
                val label = row.getChildAt(1) as TextView
                val info = row.getChildAt(2) as TextView
                pending.remove(icon)?.cancel()
                val entry = entries.getOrNull(index - folders.size)
                label.text = entry?.name ?: folders[index].first
                val current = entry != null && queue.getOrNull(position)?.uri == entry.uri
                icon.foreground = if (current) activity.roundRect(Color.TRANSPARENT, activity.dp(14).toFloat(),
                    palette.accent, activity.dp(3)) else null
                info.setTextColor(if (current) palette.accent else palette.secondary)
                info.text = if (entry == null) "폴더" else {
                    val hint = MediaPresentation.fromFilename(entry.name)
                    val format = when {
                        hint.projection == Projection.VR180 -> "VR180"
                        hint.projection == Projection.VR360 -> "VR360"
                        hint.layout.horizontal -> "SBS"
                        hint.layout.vertical -> "상하 3D"
                        else -> null
                    }
                    listOfNotNull(if (entry.isVideo) "영상" else "사진", format, "현재 항목".takeIf { current })
                        .joinToString(" · ")
                }
                icon.setImageDrawable(activity.icon(when {
                    entry == null -> R.drawable.ic_folder
                    entry.isVideo -> R.drawable.ic_play_arrow
                    else -> R.drawable.ic_image
                }, palette.tertiary))
                icon.scaleType = ImageView.ScaleType.CENTER
                if (entry != null) {
                    val cached = thumbnails.get(entry.uri)
                    if (cached != null) { icon.scaleType = ImageView.ScaleType.CENTER_CROP; icon.setImageBitmap(cached) }
                    else pending[icon] = activity.lifecycleScope.launch {
                        val bitmap = thumbnailSlots.withPermit {
                            withContext(Dispatchers.IO) { loadThumbnail(entry) }
                        }
                        if (bitmap != null) {
                            thumbnails.put(entry.uri, bitmap)
                            icon.scaleType = ImageView.ScaleType.CENTER_CROP
                            icon.setImageBitmap(bitmap)
                        }
                        pending.remove(icon)
                    }
                }
                return row
            }
        }
        if (entries.isEmpty() && folders.isEmpty()) {
            dialogBuilder.setMessage("열 수 있는 미디어가 없습니다.")
        } else {
            dialogBuilder.setView(activity.column().apply {
                if (!keepOrder && entries.size > 1) {
                    sortButton = activity.capsule("정렬", palette, Emphasis.PLAIN, R.drawable.ic_tune) { }.also {
                        addView(it, android.widget.LinearLayout.LayoutParams(-2, -2).apply {
                            marginStart = activity.dp(16)
                            bottomMargin = activity.dp(4)
                        })
                    }
                }
                val gridWidth = minOf(activity.resources.configuration.screenWidthDp, 920) - 24
                val columns = maxOf(1, (gridWidth - 24) / 140)
                val rows = (entries.size + folders.size + columns - 1) / columns
                val height = minOf(rows * 148 + 16, activity.resources.configuration.screenHeightDp / 2)
                addView(list, android.widget.LinearLayout.LayoutParams(-1, activity.dp(height)))
            })
        }
        if (entries.isNotEmpty()) dialogBuilder.setNeutralButton("슬라이드쇼") { _, _ -> start(entries, 0, true) }
        if (up != null) dialogBuilder.setNegativeButton("상위 폴더") { _, _ -> up() }
        else dialogBuilder.setNegativeButton("‹ 열기") { _, _ -> openMenu() }
        val dialog = dialogBuilder.create()
        list.setOnItemClickListener { _, _, index, _ ->
            dialog.dismiss()
            if (index < folders.size) folders[index].second() else start(entries, index - folders.size, false)
        }
        sortButton?.setOnClickListener {
            val names = arrayOf("이름 오름차순", "이름 내림차순", "최근 수정순")
            activity.alertBuilder().setTitle("정렬")
                .setSingleChoiceItems(names, sort) { orderDialog, order ->
                    sort = order
                    settings.edit().putInt("sort", sort).apply()
                    orderDialog.dismiss()
                    dialog.dismiss()
                    showEntries(title, items, folders, up)
                }.show()
        }
        dialog.setOnDismissListener { pending.values.forEach(Job::cancel); pending.clear() }
        dialog.show()
        val width = minOf(activity.resources.configuration.screenWidthDp - 24, 920)
        dialog.window?.setLayout(activity.dp(width), -2)
    }

    private fun loadThumbnail(entry: GalleryEntry): Bitmap? = try {
        val size = Size(288, 180)
        if (entry.uri.scheme == "file") {
            val file = File(requireNotNull(entry.uri.path))
            if (entry.isVideo) ThumbnailUtils.createVideoThumbnail(file, size, null)
            else ThumbnailUtils.createImageThumbnail(file, size, null)
        } else resolver.loadThumbnail(entry.uri, size, null)
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }

    private fun describe(uri: Uri, grant: Uri?): GalleryEntry {
        val displayName = if (uri.scheme == "file") null else resolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
        val name = displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "미디어"
        return GalleryEntry(uri, name, mediaMime(name, resolver.getType(uri)), grantUri = grant)
    }

    private fun persist(uri: Uri): Boolean = try {
        resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (_: SecurityException) {
        false
    }

    private fun stillAccessible(entry: GalleryEntry): Boolean {
        if (entry.uri.scheme == "file") {
            return entry.uri.path?.let { File(it).isFile } == true
        }
        val grant = entry.grantUri ?: return false
        return resolver.persistedUriPermissions.any { it.uri == grant && it.isReadPermission }
    }

    /** Google Photos copies are deleted on the next app start, so they are never remembered across runs. */
    private fun isTemporary(entry: GalleryEntry) = entry.uri.localFile()?.isInside(activity.googlePhotosRoot) == true

    private fun readEntries(key: String): List<GalleryEntry> {
        val raw = settings.getString(key, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                GalleryEntry(Uri.parse(item.getString("uri")), item.getString("name"),
                    item.optString("mime").ifBlank { null }, item.optLong("time"),
                    item.optString("grant").ifBlank { null }?.let(Uri::parse))
            }.filterNot(::isTemporary)
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun writeEntries(key: String, entries: List<GalleryEntry>) {
        val array = JSONArray()
        entries.filterNot(::isTemporary).forEach { entry ->
            array.put(JSONObject().put("uri", entry.uri.toString()).put("name", entry.name)
                .put("mime", entry.mimeType.orEmpty()).put("time", entry.modified)
                .put("grant", entry.grantUri?.toString().orEmpty()))
        }
        settings.edit().putString(key, array.toString()).apply()
    }

    private fun importedEntries(folder: File): List<GalleryEntry> = folder.walkTopDown().filter { it.isFile }.mapNotNull {
        mediaMime(it.name, null)?.let { mime -> GalleryEntry(Uri.fromFile(it), it.name, mime, it.lastModified()) }
    }.toList()

    private fun load(message: String, block: suspend () -> Unit) {
        listing?.cancel()
        report(message)
        listing = activity.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (failure: GalleryImportException) {
                report(failure.message.orEmpty())
            } catch (_: IOException) {
                report("목록이나 파일을 열 수 없습니다.")
            } catch (_: SecurityException) {
                report("접근 권한이 만료되었습니다. 폴더나 파일을 다시 선택하세요.")
            } catch (_: IllegalArgumentException) {
                report("이 기기에서 읽을 수 있는 폴더나 파일을 선택하세요.")
            }
        }
    }
}

internal class OpenedFiles<E>(val entries: List<E>, val failures: List<Exception>)

/** Describes plain files and unpacks archives in the chosen order. One bad archive does not lose the rest. */
internal suspend fun <S, E> openAll(
    sources: List<S>,
    isArchive: (S) -> Boolean,
    describe: (S) -> E,
    unpack: suspend (S) -> List<E>,
): OpenedFiles<E> {
    val entries = mutableListOf<E>()
    val failures = mutableListOf<Exception>()
    for (source in sources) {
        if (!isArchive(source)) {
            entries += describe(source)
            continue
        }
        try {
            entries += unpack(source)
        } catch (failure: IOException) {
            failures += failure
        } catch (failure: SecurityException) {
            failures += failure
        } catch (failure: IllegalArgumentException) {
            failures += failure
        }
    }
    return OpenedFiles(entries, failures)
}

internal fun mediaMime(name: String, supplied: String?): String? {
    val normalized = supplied?.substringBefore(';')?.trim()?.lowercase()
    if (normalized?.startsWith("image/") == true || normalized?.startsWith("video/") == true) return normalized
    return when (val extension = name.substringAfterLast('.', "").lowercase()) {
        "jps", "mpo" -> "image/jpeg"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)?.takeIf {
            it.startsWith("image/") || it.startsWith("video/")
        }
    }
}

private const val MEDIA_ONLY_KEY = "device_open_media_only"

/** MIME filter for "기기에서 열기": photos, videos and ZIP galleries, or every file. */
internal fun deviceOpenTypes(mediaOnly: Boolean): Array<String> =
    if (mediaOnly) arrayOf("image/*", "video/*", "application/zip", "application/x-zip-compressed")
    else arrayOf("*/*")
