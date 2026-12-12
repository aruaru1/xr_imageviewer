package com.example.xrimageviewer

import android.annotation.SuppressLint
import android.text.util.Linkify
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.BadParcelableException
import android.os.Bundle
import android.os.Process
import android.provider.MediaStore
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts as Contracts
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.xr.arcore.ArDevice
import androidx.xr.runtime.Config
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Scene
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SpatialCapability
import com.example.stereoviewer.MediaPresentation
import com.example.stereoviewer.Projection
import com.example.stereoviewer.StereoImages
import com.example.stereoviewer.StereoLayout
import com.example.stereoviewer.StereoPresenter
import java.io.IOException
import java.util.function.Consumer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(UnstableApi::class)
@SuppressLint("RestrictedApi")
internal class MainActivity : ComponentActivity(), SheetHost {
    private lateinit var chrome: ViewerChrome
    private lateinit var output: ViewerOutput
    private lateinit var mode: Segmented
    private lateinit var projection: Segmented
    private lateinit var gallery: GalleryController
    private val darkPalette by lazy { Palette.viewer(this) }
    /** The resolved theme: light, dark or glass (never SYSTEM). */
    private var theme = AppTheme.DARK
    private val viewerPalette: Palette get() = Palette.forTheme(this, theme)
    override val sheetPalette: Palette get() = viewerPalette
    override val dialogContext: Context
        get() = ContextThemeWrapper(this,
            if (theme.isLight) R.style.Theme_XrImageViewer_Dialog_Light else R.style.Theme_XrImageViewer_Dialog)
    override val sheetBackdrop: Backdrop?
        get() = editor?.backdrop?.takeIf { editorDialog?.isShowing == true } ?: chrome.sheetBackdrop

    private var media: ViewerMedia? = null
    private val player get() = (media as? ViewerMedia.Video)?.player
    private var loading: Job? = null
    private var layout = StereoLayout.MONO
    private var projectionMode = Projection.FLAT
    private var automaticLayout = StereoLayout.MONO
    private var automaticProjection = Projection.FLAT
    /** Flat picture size in Full Space as a multiple of the default; see [SpaceLayout]. */
    private var spaceScale = SpaceLayout.DEFAULT_SCALE

    /** Metres from the viewer chosen on the dock; null keeps the default (panel plane or follow distance). */
    private var spaceDistance: Float? = null
    /** What is on screen now. The pair preview ignores the viewing settings of the last opened file. */
    private val presentation get() = shownPresentation(pairPreviewDialog != null, layout, projectionMode)
    private var localVideoUri: Uri? = null
    private var xrSession: Session? = null
    private var panoramaPose: Pose? = null
    private val videoPreferences by lazy { getSharedPreferences("video", MODE_PRIVATE) }
    private var reversed = false
    private var wantsSpatial = false
    private var spaceRequest: Job? = null
    private var spatialCapability = false
    private var scene: Scene? = null
    private var editor: PairEditor? = null
    private var editorDialog: Dialog? = null
    private var pairPreviewDialog: Dialog? = null
    private val holds = PlaybackHolds()
    private var modeIndex = 0
    private var projectionIndex = 0
    /** Presentation for the current item only; never written to the viewing settings. */
    private var forcedPresentation: MediaPresentation? = null
    /** A JPEG the pair editor just saved; it opens as SBS Full, flat, without changing the user's mode. */
    private var savedPairUri: Uri? = null
    private val capabilitiesChanged = Consumer<Set<SpatialCapability>> { capabilities ->
        val available = SpatialCapability.SPATIAL_3D_CONTENT in capabilities
        if (available) spaceRequest?.cancel()
        if (wantsSpatial && spatialCapability && !available) {
            wantsSpatial = false
            report("패널 보기로 돌아왔습니다.")
        }
        spatialCapability = available
        showOutput()
    }
    private val nas by lazy {
        NasBrowser(this,
            { name, read -> gallery.clearCurrent(); openImage(name, null, read = read) },
            { name, uri, factory, type -> gallery.clearCurrent(); openVideo(uri, factory, type, name) },
            ::report,
        )
    }
    private val network by lazy {
        NetworkBrowser(this,
            { name, read -> gallery.clearCurrent(); openImage(name, null, read = read) },
            { name, uri, factory, type -> gallery.clearCurrent(); openVideo(uri, factory, type, name) },
            ::report,
        )
    }

    private val photos = registerForActivityResult(Contracts.PickVisualMedia()) { it?.let { uri -> gallery.adoptSingle(uri) } }
    private val files = registerForActivityResult(Contracts.OpenDocument()) { it?.let { uri -> gallery.adoptSingle(uri, durable = true) } }
    private val pairPhoto = registerForActivityResult(Contracts.PickVisualMedia()) { it?.let { editor?.load(it) } }
    private val pairFile = registerForActivityResult(Contracts.OpenDocument()) { it?.let { editor?.load(it) } }
    private val export = registerForActivityResult(Contracts.CreateDocument("image/jpeg")) { it?.let { editor?.write(it) } }
    private val googlePhotos = GooglePhotosPicker(this, ::editorDialogContext) { message -> report(message) }

    private val subtitle = registerForActivityResult(Contracts.OpenDocument()) { uri ->
        val video = player
        val item = video?.currentMediaItem
        if (uri != null && video != null && item != null) {
            val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            val type = if (name?.endsWith(".vtt", ignoreCase = true) == true || contentResolver.getType(uri) == "text/vtt")
                MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
            val config = MediaItem.SubtitleConfiguration.Builder(uri)
                .setMimeType(type).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            video.setMediaItem(item.buildUpon().setSubtitleConfigurations(listOf(config)).build(), video.currentPosition)
            video.prepare()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        gallery = GalleryController(this, ::openLocal, ::report)
        chrome = ViewerChrome(this, ::handleViewerAction) { progress ->
            player?.let { video ->
                if (video.duration > 0) video.seekTo(video.duration * progress / 1000)
            }
        }
        output = ViewerOutput(chrome.stage, ::createSpatialPresenter, ::spatialPose)
        gallery.openMenu = ::showSources
        chrome.onSpaceZoom = { value -> applyZoom(output.zoomState.copy(zoom = value).clamped()) }
        // Another window of the app (sharing opens one) may still be using its copies.
        if (savedInstanceState == null && liveViewers == 0) googlePhotosRoot.deleteRecursively()
        liveViewers++
        chrome.onSpacePlacement = { scale, distance -> setSpacePlacement(scale, distance) }
        chrome.onSpaceDockMoved = { output.replace() }
        getPreferences(0).let { prefs ->
            spaceScale = SpaceLayout.clampScale(prefs.getFloat(SpaceLayout.SCALE_KEY, SpaceLayout.DEFAULT_SCALE))
            spaceDistance = prefs.getFloat(SpaceLayout.DISTANCE_KEY, -1f).takeIf { it > 0f }?.let(SpaceLayout::clampDistance)
        }
        theme = resolvedTheme()
        chrome.applyTheme(theme)
        applySystemBars()
        followMode = FollowMode.parse(getPreferences(0).getString(FollowMode.KEY, null))
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setContentView(chrome.root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    pairPreviewDialog != null -> returnToPairEditor()
                    wantsSpatial -> exitSpace()
                    media != null -> {
                        loading?.cancel()
                        gallery.clearCurrent()
                        replaceMedia()
                        report("")
                        showOutput()
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
        // Only a real change of position is a user choice.
        mode = Segmented(this, darkPalette, listOf("자동", "2D", "SBS", "SBS 반폭", "상하", "상하 반폭"), "눈 배치") { index ->
            if (index != modeIndex) {
                modeIndex = index
                val next = if (index == 0) automaticLayout else StereoLayout.entries[index - 1]
                if (layout != next) { layout = next; showOutput() }
            }
        }
        projection = Segmented(this, darkPalette, listOf("자동", "평면", "VR180", "VR360"), "투영") { index ->
            if (index != projectionIndex) {
                projectionIndex = index
                val next = if (index == 0) automaticProjection else Projection.entries[index - 1]
                if (projectionMode != next) { projectionMode = next; showOutput() }
            }
        }
        showOutput()
        if (packageManager.hasSystemFeature("android.software.xr.api.spatial") ||
            packageManager.hasSystemFeature("android.software.xr.immersive")) {
            lifecycleScope.launch { initializeXr() }
        }
        if (savedInstanceState == null) receiveSharedMedia(intent)
        lifecycleScope.launch {
            while (true) {
                player?.let { if (it.duration > 0) chrome.progress((it.currentPosition * 1000 / it.duration).toInt()) }
                delay(250)
            }
        }
    }

    private suspend fun initializeXr() {
        val session = try {
            (Session.create(context = this, lifecycleOwner = this) as? SessionCreateSuccess)?.session
        } catch (_: IllegalStateException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
        if (session != null) {
            xrSession = session
            configureTracking()
            scene = session.sessionConnectors.filterIsInstance<Scene>().firstOrNull()
            // The panel may be resized to any shape, landscape included: say so explicitly in case a launcher
            // or an earlier version left a preferred (for example square or portrait) ratio on this activity.
            try {
                androidx.xr.scenecore.SpatialWindow.setPreferredAspectRatio(session, this,
                    androidx.xr.scenecore.SpatialWindow.NO_PREFERRED_ASPECT_RATIO)
            } catch (_: RuntimeException) {
                // Older runtimes do not support the call; resizing then follows the system default.
            }
            scene?.let {
                spatialCapability = SpatialCapability.SPATIAL_3D_CONTENT in it.spatialCapabilities
                it.addSpatialCapabilitiesChangedListener(mainExecutor, capabilitiesChanged)
            }
            showOutput()
        }
    }


    private fun handleViewerAction(action: ViewerAction) {
        when (action) {
            ViewerAction.OPEN -> showSources()
            ViewerAction.GALLERY -> gallery.showRecents()
            ViewerAction.MAKE_STEREO -> openEditor()
            ViewerAction.PREVIOUS -> gallery.step(-1)
            ViewerAction.NEXT -> gallery.step(1)
            ViewerAction.RETURN_TO_EDITOR -> returnToPairEditor()
            ViewerAction.SETTINGS -> showViewingSettings()
            ViewerAction.SPACE -> {
                val currentScene = scene ?: return
                if (wantsSpatial) exitSpace() else {
                    wantsSpatial = true
                    panoramaPose = null
                    currentScene.requestFullSpace()
                    if (!spatialCapability) {
                        spaceRequest?.cancel()
                        spaceRequest = lifecycleScope.launch {
                            delay(4_000)
                            if (wantsSpatial && !spatialCapability) {
                                exitSpace()
                                report("공간 보기를 시작하지 못했습니다. 패널에서 볼 수 있습니다.")
                            }
                        }
                    }
                    showOutput()
                }
            }
            ViewerAction.RECENTER -> recenterSpace()
            ViewerAction.CLOSE -> closeViewer()
            ViewerAction.SWAP_EYES -> { reversed = !reversed; showOutput() }
            ViewerAction.PLAY -> player?.let {
                when {
                    it.playbackState == Player.STATE_ENDED -> { it.seekToDefaultPosition(); it.play() }
                    it.playWhenReady -> it.pause()
                    else -> it.play()
                }
            }
        }
    }

    /** "‹ 뒤로" on the viewer: closes the picture and returns to the SBS editor or the home screen. */
    private fun closeViewer() {
        if (pairPreviewDialog != null) {
            returnToPairEditor()
            return
        }
        gallery.clearCurrent()
        loading?.cancel()
        replaceMedia()
        if (wantsSpatial) exitSpace() else showOutput()
    }

    /** Applies a size or distance from the dock sliders or the picture's resize handles and remembers it. */
    private fun setSpacePlacement(scale: Float?, distance: Float?) {
        scale?.let { spaceScale = SpaceLayout.clampScale(it) }
        distance?.let { spaceDistance = SpaceLayout.clampDistance(it) }
        getPreferences(0).edit().putFloat(SpaceLayout.SCALE_KEY, spaceScale)
            .putFloat(SpaceLayout.DISTANCE_KEY, spaceDistance ?: -1f).apply()
        showOutput()
    }

    private fun recenterSpace() {
        if (presentation.projection == Projection.FLAT) {
            spaceScale = SpaceLayout.DEFAULT_SCALE
            spaceDistance = null
            getPreferences(0).edit().remove(SpaceLayout.SCALE_KEY).remove(SpaceLayout.DISTANCE_KEY).apply()
            zoomGesture.reset()
            applyZoom(ZoomState())
            showOutput()
            output.replace()
        }
        else {
            val center = viewerPose()
            panoramaPose = center
            output.recenter(center)
        }
    }

    private fun exitSpace() {
        spaceRequest?.cancel()
        spaceRequest = null
        wantsSpatial = false
        scene?.requestHomeSpace()
        showOutput()
    }

    /** The one "열기" menu: where to open from, collections, slideshow, ZIP and SBS making. */
    private fun showSources() {
        Sheet.show(this, viewerPalette, "열기", listOf(
            SheetSection("이 기기", gallery.openItems()),
            SheetSection("클라우드", listOf(
                SheetItem("Google 포토", R.drawable.ic_cloud, "가져와 보기 · 앱 공유 · SBS 원본", opensMore = true) { showGooglePhotosSources() },
            )),
            SheetSection("NAS", listOf(
                SheetItem("WebDAV", R.drawable.ic_dns, "HTTPS 주소로 연결", opensMore = true) { nas.open(back = ::showSources) },
                SheetItem("SMB·DLNA", R.drawable.ic_lan, "공유 폴더 또는 미디어 서버", opensMore = true) { network.open(back = ::showSources) },
            )),
            SheetSection("모음", gallery.collectionItems()),
            SheetSection("슬라이드쇼", gallery.slideshowItems()),
            SheetSection("ZIP", gallery.archiveItems()),
            SheetSection("만들기", listOf(
                SheetItem("SBS 사진 만들기", R.drawable.ic_view_in_ar, "두 장의 사진으로 입체 사진") { openEditor() },
            )),
        ))
    }

    private fun showGooglePhotosSources() {
        Sheet.show(this, viewerPalette, "Google 포토", listOf(
            SheetSection("감상", listOf(
                if (CloudMediaDiagnostics.collect(this@MainActivity).pickerSettingsResolves) {
                    SheetItem("클라우드 미디어 설정", R.drawable.ic_settings, "사진 선택기에 Google 포토 표시") { openCloudMediaSettings() }
                } else {
                    SheetItem("클라우드 미디어 설정", R.drawable.ic_settings, "이 기기에서 바로 열 수 없음 · 다른 방법 보기",
                        opensMore = true) { showCloudMediaGuide() }
                },
                SheetItem("Google 포토에서 가져와 보기", R.drawable.ic_cloud, "여러 장 선택 · 고른 사진만 임시로 복사") {
                    importGooglePhotosForViewing()
                },
                SheetItem("Google 포토 앱 열기", R.drawable.ic_open_in_new, "앱에서 공유로 보내기") { openGooglePhotosApp() },
            )),
            SheetSection("만들기", listOf(
                SheetItem("Google 포토 사진으로 SBS 만들기", R.drawable.ic_view_in_ar, "여러 장 가져와 왼쪽·오른쪽 지정") {
                    openEditor()
                    importGooglePhotosForEditor()
                },
            )),
        ), back = ::showSources)
    }

    private fun openCloudMediaSettings() {
        try {
            startActivity(Intent(MediaStore.ACTION_PICK_IMAGES_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            showCloudMediaGuide()
        } catch (_: SecurityException) {
            showCloudMediaGuide()
        }
    }

    /** Ways to reach Google Photos media when the photo picker's cloud media settings screen is missing. */
    private fun showCloudMediaGuide() {
        Sheet.show(this, viewerPalette, "클라우드 미디어 설정",
            message = "이 기기는 사진 선택기의 클라우드 미디어 설정 화면을 제공하지 않습니다. " +
                "사진 선택기의 ⋮ 메뉴에 \"클라우드 미디어 앱\" 항목이 있으면 거기서 Google 포토를 고르세요. " +
                "없으면 이 기기의 사진 선택기는 클라우드 사진을 보여 주지 않으므로 아래 방법을 쓰세요.",
            sections = listOf(
                SheetSection("확인하기", listOf(
                    SheetItem("기기 사진 선택기 열기", R.drawable.ic_photo_library, "⋮ 메뉴에서 클라우드 미디어 앱 확인") {
                        photos.launch(PickVisualMediaRequest(Contracts.PickVisualMedia.ImageAndVideo))
                    },
                )),
                SheetSection("다른 방법", listOf(
                    SheetItem("Google 포토 앱 열기", R.drawable.ic_open_in_new, "공유 → XR Image Viewer · 2장을 보내면 SBS로") { openGooglePhotosApp() },
                    SheetItem("Google 포토에서 가져와 보기", R.drawable.ic_cloud, "Google 계정으로 여러 장 선택") {
                        importGooglePhotosForViewing()
                    },
                    SheetItem("NAS에서 보기", R.drawable.ic_dns, "동기화한 사본을 WebDAV·SMB·DLNA로", opensMore = true) { showNasSources() },
                )),
                SheetSection(null, listOf(
                    SheetItem("기기 진단 정보", R.drawable.ic_description, "문제 보고용 · 복사 가능", opensMore = true) {
                        showCloudMediaDiagnostics(back = ::showCloudMediaGuide)
                    },
                )),
            ), back = ::showGooglePhotosSources)
    }

    private fun showNasSources() {
        Sheet.show(this, viewerPalette, "NAS", listOf(SheetSection(null, listOf(
            SheetItem("WebDAV", R.drawable.ic_dns, "HTTPS 주소로 연결", opensMore = true) { nas.open(back = ::showNasSources) },
            SheetItem("SMB·DLNA", R.drawable.ic_lan, "공유 폴더 또는 미디어 서버", opensMore = true) { network.open(back = ::showNasSources) },
        ))), back = ::showCloudMediaGuide)
    }

    /** Device facts for cloud media support, as copyable text without account or media details. */
    private fun showCloudMediaDiagnostics(back: (() -> Unit)? = null) {
        val report = CloudMediaDiagnostics.collect(this).report(packageManager.getPackageInfo(packageName, 0).versionName ?: "?",
            panelDiagnostics())
        val view = text(report, R.dimen.text_caption, viewerPalette.secondary).apply {
            setTextIsSelectable(true)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundRect(viewerPalette.fill, dp(16).toFloat())
        }
        Sheet.show(this, viewerPalette, "기기 진단 정보", content = view, actions = listOf(
            SheetAction("복사", Emphasis.PRIMARY) {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("XR Image Viewer 진단", report))
                report("진단 정보를 복사했습니다")
            },
            SheetAction("닫기"),
        ), back = back)
    }

    /** Temporary copies of Google Photos picks; deleted when the editor closes and on the next app start. */
    private fun googlePhotosFolder(purpose: String) = java.io.File(googlePhotosRoot, "$importOwner/$purpose")

    /** Each window keeps its copies apart, so closing the editor in one does not empty another. */
    private val importOwner = java.util.UUID.randomUUID().toString()

    /** A folder of its own for each import, so cancelling or failing never touches the copies already here. */
    private fun newImportFolder(purpose: String) =
        java.io.File(googlePhotosFolder(purpose), java.util.UUID.randomUUID().toString())

    /** After a finished import, drops earlier copies that the list being viewed no longer needs. */
    private fun dropOldImports(purpose: String, current: java.io.File) {
        googlePhotosFolder(purpose).listFiles().orEmpty()
            .filter { it != current && !gallery.isViewing(it) }.forEach { it.deleteRecursively() }
    }

    /** Several Google Photos pictures into the SBS editor's tray (two go straight into left and right). */
    private fun importGooglePhotosForEditor() {
        themedAlert(editorDialogContext()).setTitle("Google 포토에서 SBS 원본 가져오기")
            .setMessage("고른 사진만 이 기기의 임시 공간에 복사해 SBS 편집에 씁니다. 편집을 닫으면 지워지고, " +
                "다른 서비스로 보내지 않습니다. JPEG 저장을 누르면 합성본만 저장됩니다.")
            .setNegativeButton("취소", null)
            .setPositiveButton("Google 계정 선택") { _, _ ->
                val target = editor ?: return@setPositiveButton
                val folder = newImportFolder(EDITOR_PHOTOS)
                googlePhotos.start(GooglePhotosPicker.MAX_ITEMS, folder) { photos ->
                    if (editor === target) {
                        target.setTray(photos.map { it.file })
                        dropOldImports(EDITOR_PHOTOS, folder)
                    } else folder.deleteRecursively()
                }
            }.show()
    }

    /** Several Google Photos pictures opened in the viewer as a list. */
    private fun importGooglePhotosForViewing() {
        val folder = newImportFolder(VIEWER_PHOTOS)
        googlePhotos.start(GooglePhotosPicker.MAX_ITEMS, folder) { photos ->
            dropOldImports(VIEWER_PHOTOS, folder)
            gallery.adoptShared(photos.map { android.net.Uri.fromFile(it.file) })
        }
    }

    /** Keeps a temporary Google Photos copy in Pictures/XR Image Viewer. */
    private fun saveImportedPhoto(file: java.io.File) {
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    savePhotoCopy(file)
                    true
                } catch (_: java.io.IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            report(if (saved) "사진 폴더의 \"$SAVED_PHOTOS_FOLDER\"에 저장했습니다." else "기기에 저장하지 못했습니다.")
        }
    }

    /** XR panel geometry for layout reports: size, pixels and the system corner radius. */
    private fun panelDiagnostics(): List<String> {
        val panel = scene?.mainPanelEntity ?: return listOf("XR 패널: 없음(일반 화면)")
        return try {
            val size = panel.size
            val px = panel.sizeInPixels
            val radiusDp = if (size.width > 0f) panel.cornerRadius / size.width * px.width / resources.displayMetrics.density else 0f
            listOf("XR 패널: %.2f × %.2f m (가로:세로 %.2f), %d × %d px, 모서리 반경 %.3f m (약 %.0f dp)".format(java.util.Locale.ROOT,
                size.width, size.height, if (size.height > 0f) size.width / size.height else 0f, px.width, px.height,
                panel.cornerRadius, radiusDp))
        } catch (_: RuntimeException) {
            listOf("XR 패널: 확인 실패")
        }
    }

    private fun openGooglePhotosApp() {
        val launch = GOOGLE_PHOTOS_PACKAGES
            .firstNotNullOfOrNull(packageManager::getLaunchIntentForPackage)
        if (launch != null) {
            try {
                startActivity(launch)
                return
            } catch (_: ActivityNotFoundException) {
                // The app may have been disabled after resolving the intent.
            }
        }
        alertBuilder().setTitle("Google 포토 앱")
            .setMessage("이 기기에서 Google 포토 앱을 열 수 없습니다. 설치 여부나 클라우드 미디어 공급자 설정을 확인하세요.")
            .setPositiveButton("확인", null).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveSharedMedia(intent)
    }

    private fun receiveSharedMedia(intent: Intent) {
        val type = intent.type.orEmpty()
        val mixed = intent.action == Intent.ACTION_SEND_MULTIPLE && type == "*/*"
        if (!mixed && !type.startsWith("image/") && !type.startsWith("video/")) return
        val shares: List<*> = try {
            when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> return
            }
        } catch (_: BadParcelableException) {
            emptyList<Uri>()
        }
        val items = shares.ifEmpty {
            intent.clipData?.let { clip -> List(clip.itemCount) { clip.getItemAt(it).uri } }.orEmpty()
        }.filterIsInstance<Uri>().distinct().filter { uri ->
            uri.scheme == ContentResolver.SCHEME_CONTENT &&
                checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
                PackageManager.PERMISSION_GRANTED
        }
        if (items.isEmpty()) {
            report("공유된 사진이나 영상에 접근할 수 없습니다.")
            return
        }
        val dialog = editorDialog
        val offer = ShareOffer.of(dialog != null, items.map { contentResolver.getType(it) })
        // Closes the editor (leaving a stereo preview first) and opens the shared items in the viewer.
        fun viewShared() {
            if (dialog != null) {
                if (pairPreviewDialog != null) returnToPairEditor()
                dialog.dismiss()
            }
            gallery.adoptShared(items)
        }
        // Puts shared photos into the open editor, returning from a stereo preview first.
        fun intoEditor(load: (PairEditor) -> Unit) {
            if (pairPreviewDialog != null) returnToPairEditor()
            editor?.let(load)
        }
        when (offer) {
            ShareOffer.VIEW -> gallery.adoptShared(items)
            ShareOffer.MAKE_SBS -> themedAlert(dialogContext).setTitle("공유된 사진 2장")
                .setMessage("첫 번째 사진을 왼쪽, 두 번째 사진을 오른쪽 원본으로 SBS를 만들 수 있습니다. 순서는 편집기에서 바꿀 수 있습니다.")
                .setNegativeButton("그냥 보기") { _, _ -> gallery.adoptShared(items) }
                .setPositiveButton("SBS로 만들기") { _, _ ->
                    openEditor()
                    editor?.loadPair(items[0], items[1])
                }.show()
            ShareOffer.USE_AS_EYE -> themedAlert(editorDialogContext()).setTitle("공유된 사진")
                .setItems(arrayOf("왼쪽 사진으로 사용", "오른쪽 사진으로 사용", "그냥 보기 (편집 닫기)")) { _, which ->
                    when (which) {
                        0, 1 -> intoEditor { it.load(which, items[0]) }
                        else -> viewShared()
                    }
                }
                .setNegativeButton("취소", null).show()
            ShareOffer.REPLACE_PAIR -> themedAlert(editorDialogContext()).setTitle("공유된 사진 2장")
                .setMessage("첫 번째 사진을 왼쪽, 두 번째 사진을 오른쪽 원본으로 바꿀 수 있습니다. 지금 조정한 값은 새 사진에 맞게 다시 맞춰집니다.")
                .setNeutralButton("취소", null)
                .setNegativeButton("그냥 보기 (편집 닫기)") { _, _ -> viewShared() }
                .setPositiveButton("원본으로 사용") { _, _ -> intoEditor { it.loadPair(items[0], items[1]) } }
                .show()
            ShareOffer.CLOSE_EDITOR_TO_VIEW -> themedAlert(editorDialogContext()).setTitle("공유된 미디어 열기")
                .setMessage("공유 미디어를 열면 현재 SBS 편집이 닫힙니다.")
                .setNegativeButton("편집 계속", null)
                .setPositiveButton("열기") { _, _ -> viewShared() }
                .show()
        }
    }

    private fun showViewingSettings() {
        val current = media
        val rows = buildList {
            if (current is ViewerMedia.Photo && layout != StereoLayout.MONO) add(SheetItem(
                if (reversed) "눈 순서 복원" else "눈 순서 전환", R.drawable.ic_swap_horiz, "왼쪽과 오른쪽 이미지를 바꿉니다",
            ) { reversed = !reversed; showOutput() })
            if (player != null) add(SheetItem("재생 옵션", R.drawable.ic_speed, "소리 · 반복 · 속도 · 자막", opensMore = true) {
                showVideoOptions()
            })
            if (current != null) add(SheetItem("즐겨찾기 전환", R.drawable.ic_star) { gallery.favorite() })
            if (gallery.isSlideshowActive()) add(gallery.slideshowToggle())
            // The photo on screen, not the next one that may still be loading.
            (current as? ViewerMedia.Photo)?.source?.localFile()?.takeIf { it.isInside(googlePhotosRoot) }?.let { file ->
                add(SheetItem("기기에 저장", R.drawable.ic_download, "Google 포토에서 가져온 사본을 사진 폴더에 보관") {
                    saveImportedPhoto(file)
                })
            }
            add(SheetItem("기기 진단 정보", R.drawable.ic_description, "클라우드 미디어 지원 확인 · 복사 가능", opensMore = true) {
                showCloudMediaDiagnostics(back = ::showViewingSettings)
            })
            add(SheetItem("오픈소스 및 라이선스", R.drawable.ic_description, opensMore = true) { showLicenses() })
        }
        val palette = viewerPalette
        mode.setPalette(palette)
        projection.setPalette(palette)
        var sheet: android.app.Dialog? = null
        val themes = Segmented(this, palette, AppTheme.choices.map { it.title }, "테마") { index ->
            applyAppTheme(AppTheme.choices[index])
            // Reopen so the sheet itself shows the chosen material.
            sheet?.dismiss()
            chrome.root.post { showViewingSettings() }
        }.apply { select(AppTheme.choices.indexOf(theme).coerceAtLeast(0)) }
        val content = column().apply {
            addView(sheetGroup(palette, "눈 배치", mode))
            addView(sheetGroup(palette, "투영", projection))
            if (scene != null) {
                val follow = Segmented(this@MainActivity, palette, FollowMode.entries.map { it.title }, "따라오기") { index ->
                    setFollowMode(FollowMode.entries[index])
                }.apply { select(followMode.ordinal) }
                addView(sheetGroup(palette, "공간 보기 따라오기", follow))
                addView(text(if (projectionMode == Projection.FLAT) "Full Space에서 평면·SBS 콘텐츠가 머리를 따라옵니다. VR180·360은 제자리에 고정됩니다."
                    else "VR180·360은 주변을 감싸므로 항상 제자리에 고정됩니다.", R.dimen.text_caption, palette.secondary)
                    .apply { setPadding(dp(4), dp(6), dp(4), 0) })
            }
            addView(sheetGroup(palette, "테마", themes))
            addView(text("앱 전체에 적용됩니다.", R.dimen.text_caption, palette.secondary)
                .apply { setPadding(dp(4), dp(6), dp(4), 0) })
        }
        sheet = Sheet.show(this, palette, "보기 설정", listOf(SheetSection("더 보기", rows)), content = content,
            onDismiss = {
                (mode.parent as? android.view.ViewGroup)?.removeView(mode)
                (projection.parent as? android.view.ViewGroup)?.removeView(projection)
            })
    }

    /** The saved pick, or light/dark from the system until the user picks one. */
    private fun resolvedTheme(): AppTheme = AppTheme.resolve(getPreferences(0).getString(AppTheme.KEY, null),
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)

    /** Stores the user's pick and applies it to the viewer, an open SBS editor and the system bars. */
    private fun applyAppTheme(next: AppTheme) {
        getPreferences(0).edit().putString(AppTheme.KEY, next.name).apply()
        themeChanged()
    }

    private fun themeChanged() {
        theme = resolvedTheme()
        chrome.applyTheme(theme)
        editor?.applyTheme()
        applySystemBars()
        if (editorDialog?.isShowing == true) hideViewerBehindEditor()
    }

    /**
     * Hides the viewer while the SBS editor is open. On a phone or tablet the window behind the editor then
     * takes the theme background (it is transparent for XR panels, where nothing should show behind).
     */
    private fun hideViewerBehindEditor() {
        chrome.root.visibility = View.INVISIBLE
        if (scene == null) window.setBackgroundDrawable(ColorDrawable(
            if (theme.isLight) getColor(R.color.light_background) else getColor(R.color.viewer_background)))
    }

    private fun applySystemBars() {
        val color = if (theme.isLight) getColor(R.color.light_background) else getColor(R.color.viewer_background)
        @Suppress("DEPRECATION")
        window.statusBarColor = color
        @Suppress("DEPRECATION")
        window.navigationBarColor = color
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = theme.isLight
            isAppearanceLightNavigationBars = theme.isLight
        }
    }

    private fun showLicenses() {
        val notices = assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() }
        val text = text(notices, R.dimen.text_footnote, viewerPalette.secondary).apply {
            setLineSpacing(dp(3).toFloat(), 1f)
            setLinkTextColor(viewerPalette.accent)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundRect(viewerPalette.fill, dp(16).toFloat())
            Linkify.addLinks(this, Linkify.WEB_URLS)
        }
        val texts = listOf(
            "Apache License 2.0" to "licenses/Apache-2.0.txt",
            "MIT · SLF4J" to "licenses/SLF4J-MIT.txt",
            "MIT · MBassador" to "licenses/MBassador-MIT.txt",
            "Bouncy Castle Licence" to "licenses/Bouncy-Castle.html",
            "Mozilla Public License 2.0" to "licenses/MPL-2.0.txt",
            "Google Play services 제3자 고지" to "licenses/GOOGLE_PLAY_SERVICES_AUTH_NOTICES.txt",
        )
        Sheet.show(this, viewerPalette, "오픈소스 및 라이선스", content = text, sections = listOf(SheetSection("라이선스 전문",
            texts.map { (title, path) -> SheetItem(title, R.drawable.ic_description, opensMore = true) { showLicenseText(title, path) } })),
            back = ::showViewingSettings)
    }

    /** Shows one bundled license file in full. */
    private fun showLicenseText(title: String, path: String) {
        val raw = assets.open(path).bufferedReader().use { it.readText() }
        val body = if (path.endsWith(".html")) android.text.Html.fromHtml(raw, android.text.Html.FROM_HTML_MODE_COMPACT) else raw
        val view = text("", R.dimen.text_caption, viewerPalette.secondary).apply {
            this.text = body
            setTextIsSelectable(false)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundRect(viewerPalette.fill, dp(16).toFloat())
        }
        Sheet.show(this, viewerPalette, title, content = view, back = ::showLicenses)
    }

    private fun createSpatialPresenter(options: ViewerRenderOptions): StereoPresenter {
        // A new picture surface never gets the end of a press that began on the old one.
        zoomGesture.reset()
        val session = requireNotNull(xrSession)
        val activeScene = requireNotNull(scene)
        return if (options.follow) {
            followPose = null
            StereoPresenter(session, activeScene.activitySpace, headFollowPose(FollowMode.INSTANT) ?: viewerPose(),
                onInput = ::onPictureInput)
        } else if (options.presentation.projection == Projection.FLAT) {
            StereoPresenter(session, activeScene.mainPanelEntity, fixedPicturePose(options), bottomAnchored = true,
                onResized = { scale -> setSpacePlacement(scale, null) }, onInput = ::onPictureInput)
        } else {
            val pose = panoramaPose ?: viewerPose().also { panoramaPose = it }
            StereoPresenter(session, activeScene.activitySpace, pose)
        }
    }

    private val zoomGesture = ZoomGesture()

    /** Hands, controllers or the mouse on a flat picture: two-hand zoom, one-hand drag to pan, double press reset. */
    private fun onPictureInput(event: androidx.xr.scenecore.InputEvent) {
        val action = when (event.action) {
            androidx.xr.scenecore.InputEvent.Action.DOWN -> ZoomGesture.Action.DOWN
            androidx.xr.scenecore.InputEvent.Action.MOVE -> ZoomGesture.Action.MOVE
            androidx.xr.scenecore.InputEvent.Action.UP -> ZoomGesture.Action.UP
            androidx.xr.scenecore.InputEvent.Action.CANCEL -> ZoomGesture.Action.CANCEL
            else -> return
        }
        val pointer = when (event.pointerType) {
            androidx.xr.scenecore.InputEvent.Pointer.LEFT -> 1
            androidx.xr.scenecore.InputEvent.Pointer.RIGHT -> 2
            else -> 0
        }
        val size = output.pictureSize() ?: return
        val direction = event.direction.toNormalized()
        // Yaw and pitch of the pointing ray, so a drag reads the same whichever way the viewer faces.
        val yaw = kotlin.math.atan2(direction.x, -direction.z)
        val pitch = kotlin.math.asin(direction.y.coerceIn(-1f, 1f))
        val origin = event.origin
        val next = zoomGesture.onEvent(output.zoomState, pointer, action, floatArrayOf(origin.x, origin.y, origin.z),
            floatArrayOf(yaw, pitch, 0f), shownDistance(followActive(followMode, wantsSpatial, presentation.projection) && tracking),
            size.width, size.height) ?: return
        runOnUiThread { applyZoom(next) }
    }

    private fun applyZoom(state: ZoomState) {
        if (output.zoom(state)) chrome.showZoom(output.zoomState.zoom)
    }

    /** Where flat content goes for [options]; followed content is placed by the follow loop instead. */
    private fun spatialPose(options: ViewerRenderOptions): Pose? = when {
        scene == null || options.follow -> null
        options.presentation.projection == Projection.FLAT -> fixedPicturePose(options)
        else -> null
    }

    /**
     * Fixed flat content rests just above the Full Space dock (bottom-anchored in the main panel's frame), and
     * moves toward or away from the viewer to the chosen distance.
     */
    private fun fixedPicturePose(options: ViewerRenderOptions): Pose {
        val panel = scene?.mainPanelEntity ?: return Pose(Vector3(0f, SpaceLayout.DOCK_GAP, SpaceLayout.PANEL_FRONT))
        val heightPx = chrome.root.height
        val bottom = SpaceLayout.pictureBottomY(panel.size.height, heightPx, chrome.spaceDockTop() ?: heightPx)
        val depth = SpaceLayout.panelDepth(panelDistance(), options.distance)
        return Pose(Vector3(0f, bottom, depth))
    }

    /** Metres from the viewer's head (or the activity origin without tracking) to the main panel. */
    private fun panelDistance(): Float? {
        val activeScene = scene ?: return null
        val panel = try {
            activeScene.mainPanelEntity.getPose(Space.ACTIVITY).translation
        } catch (_: RuntimeException) {
            return null
        }
        val head = if (tracking) viewerPose().translation else Vector3.Zero
        return (panel - head).length.takeIf { it > 0.1f }
    }

    /** The distance shown on the dock: the chosen one, or where the picture is by default. */
    private fun shownDistance(follow: Boolean): Float = spaceDistance
        ?: if (follow) SpaceLayout.FOLLOW_DISTANCE else (panelDistance() ?: SpaceLayout.FOLLOW_DISTANCE)

    private fun report(message: String) { chrome.report(message) }

    private fun viewerPose(): Pose {
        val activeScene = scene ?: return Pose.Identity
        val session = xrSession ?: return Pose.Identity
        val head = try {
            ArDevice.getInstance(session).state.value.devicePose
        } catch (_: IllegalStateException) {
            return Pose.Identity
        }
        val activePose = activeScene.perceptionSpace.transformPoseTo(head, activeScene.activitySpace)
        val direction = activePose.rotation * Vector3.Forward
        val yaw = kotlin.math.atan2(-direction.x, -direction.z)
        // fromAxisAngle takes degrees.
        return Pose(activePose.translation, Quaternion.fromAxisAngle(Vector3.Up, Math.toDegrees(yaw.toDouble()).toFloat()))
    }

    // Head follow --------------------------------------------------------------------------------

    private var followMode = FollowMode.FIXED
    private var followPose: FollowPose? = null
    private var followJob: Job? = null
    private var tracking = false
    private val headPermission = "android.permission.HEAD_TRACKING"
    private val requestHead = registerForActivityResult(Contracts.RequestPermission()) { granted ->
        if (granted) {
            configureTracking()
            showOutput()
        } else {
            setFollowMode(FollowMode.FIXED)
            report("머리 위치 권한이 없어 따라오기를 쓸 수 없습니다. 콘텐츠는 제자리에 고정됩니다.")
        }
    }

    /** Device (head) tracking is needed for following and for centring panoramas on the viewer. */
    private fun configureTracking(): Boolean {
        val session = xrSession ?: return false
        if (tracking) return true
        if (checkSelfPermission(headPermission) != PackageManager.PERMISSION_GRANTED) return false
        tracking = try {
            session.configure(Config(deviceTracking = DeviceTrackingMode.LAST_KNOWN)) is SessionConfigureSuccess
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        }
        return tracking
    }

    private fun setFollowMode(next: FollowMode) {
        followMode = next
        getPreferences(0).edit().putString(FollowMode.KEY, next.name).apply()
        if (next != FollowMode.FIXED && !configureTracking() && xrSession != null &&
            checkSelfPermission(headPermission) != PackageManager.PERMISSION_GRANTED) {
            requestHead.launch(headPermission)
        }
        showOutput()
    }

    /** The head-relative target pose, smoothed for [mode]; null without tracking. */
    private fun headFollowPose(mode: FollowMode, dtSeconds: Float = 0f): Pose? {
        val activeScene = scene ?: return null
        val session = xrSession ?: return null
        if (!tracking) return null
        val state = try {
            ArDevice.getInstance(session).state.value
        } catch (_: IllegalStateException) {
            return null
        }
        val head = activeScene.perceptionSpace.transformPoseTo(state.devicePose, activeScene.activitySpace)
        val forward = head.rotation * Vector3.Forward
        val target = followTarget(head.translation.x, head.translation.y, head.translation.z,
            forward.x, forward.y, forward.z, spaceDistance ?: SpaceLayout.FOLLOW_DISTANCE)
        val next = approach(followPose, target, smoothingFactor(dtSeconds, mode.timeConstant ?: 0f))
        followPose = next
        val rotation = Quaternion.fromAxisAngle(Vector3.Up, Math.toDegrees(next.yaw.toDouble()).toFloat()) *
            Quaternion.fromAxisAngle(Vector3.Right, Math.toDegrees(next.pitch.toDouble()).toFloat())
        return Pose(Vector3(next.x, next.y, next.z), rotation)
    }

    /** Re-places followed content on every head-tracking update while it is shown in Full Space. */
    private fun updateFollowLoop(active: Boolean) {
        if (!active || !tracking) {
            followJob?.cancel()
            followJob = null
            return
        }
        if (followJob?.isActive == true) return
        val session = xrSession ?: return
        followJob = lifecycleScope.launch {
            var last = System.nanoTime()
            ArDevice.getInstance(session).state.collect {
                val now = System.nanoTime()
                val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                last = now
                headFollowPose(followMode, dt)?.let(output::recenter)
            }
        }
    }

    private fun openLocal(entry: GalleryEntry) {
        if (entry.isVideo) openVideo(entry.uri, null, entry.mimeType, entry.name)
        else {
            var hints = MediaPresentation.fromFilename(entry.name)
            val forced = SAVED_PAIR_PRESENTATION.takeIf { entry.uri == savedPairUri }
            savedPairUri = null
            openImage(entry.name, entry.uri, infer = { hints }, forced = forced) {
                val metadata = readImageMetadata(contentResolver, entry.uri, entry.name.endsWith(".mpo", ignoreCase = true))
                if (metadata.mpo != null) {
                    hints = MediaPresentation(StereoLayout.SBS_FULL)
                    metadata.mpo
                } else {
                    metadata.projection?.let { hints = hints.copy(projection = it) }
                    StereoImages.decode(ImageDecoder.createSource(contentResolver, entry.uri))
                }
            }
        }
    }

    private fun updateHint(hint: MediaPresentation) {
        automaticLayout = hint.layout
        automaticProjection = hint.projection
        val resolved = resolvePresentation(mode.selectedItemPosition, projection.selectedItemPosition, hint, forcedPresentation)
        layout = resolved.layout
        projectionMode = resolved.projection
    }

    private fun openImage(
        name: String,
        uri: Uri?,
        infer: () -> MediaPresentation = { MediaPresentation.fromFilename(name) },
        forced: MediaPresentation? = null,
        read: () -> Bitmap,
    ) {
        loading?.cancel()
        report("사진 불러오는 중…")
        loading = lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { read() }
            } catch (_: IOException) {
                gallery.mediaFailed(uri)
                report("사진을 열 수 없습니다. 파일 형식이나 연결을 확인하세요.")
                return@launch
            } catch (_: SecurityException) {
                gallery.mediaFailed(uri)
                report("사진 접근 권한이 만료되었습니다. 다시 선택하세요.")
                return@launch
            } catch (_: IllegalArgumentException) {
                gallery.mediaFailed(uri)
                report("지원되는 이미지 파일을 선택하세요.")
                return@launch
            }
            replaceMedia()
            media = ViewerMedia.Photo(name, result, uri)
            forcedPresentation = forced
            updateHint(infer())
            report("${result.width} × ${result.height} · 사진")
            showOutput()
            if (uri != null) gallery.imageReady(uri)
        }
    }

    private fun openVideo(uri: Uri, factory: DataSource.Factory?, type: String?, name: String) {
        loading?.cancel()
        replaceMedia()
        localVideoUri = uri.takeIf { factory == null }
        val fileHint = MediaPresentation.fromFilename(name)
        updateHint(fileHint)
        report("영상 불러오는 중…")
        val builder = ExoPlayer.Builder(this)
        if (factory != null) builder.setMediaSourceFactory(DefaultMediaSourceFactory(factory))
        val video = builder.build()
        media = ViewerMedia.Video(name, video)
        video.setAudioAttributes(AudioAttributes.DEFAULT, true)
        video.volume = if (videoPreferences.getBoolean("muted", false)) 0f else 1f
        video.setPlaybackSpeed(videoPreferences.getFloat("speed", 1f))
        video.repeatMode = if (!gallery.isSlideshowActive() && videoPreferences.getBoolean("repeat", false)) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        video.trackSelectionParameters = video.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, videoPreferences.getBoolean("captionsOff", false)).build()
        video.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updateTransport(video)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) report("영상")
                updateTransport(video)
                if (playbackState == Player.STATE_ENDED) {
                    saveVideoPosition()
                    localVideoUri?.let { id -> chrome.root.post { if (player === video) gallery.videoEnded(id) } }
                }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                output.videoSizeChanged(video)
            }
            override fun onCues(cueGroup: CueGroup) {
                chrome.captions.text = cueGroup.cues.mapNotNull { it.text }.joinToString("\n")
                chrome.captions.visibility = if (chrome.captions.text.isEmpty()) View.GONE else View.VISIBLE
            }
            override fun onTracksChanged(tracks: Tracks) {
                val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected } ?: return
                val index = (0 until group.length).firstOrNull(group::isTrackSelected) ?: return
                val stereo = when (group.getTrackFormat(index).stereoMode) {
                    C.STEREO_MODE_MONO -> StereoLayout.MONO
                    C.STEREO_MODE_LEFT_RIGHT -> if (fileHint.layout == StereoLayout.SBS_HALF) fileHint.layout else StereoLayout.SBS_FULL
                    C.STEREO_MODE_TOP_BOTTOM -> if (fileHint.layout == StereoLayout.TB_HALF) fileHint.layout else StereoLayout.TB_FULL
                    else -> fileHint.layout
                }
                if (automaticLayout != stereo) {
                    updateHint(fileHint.copy(layout = stereo))
                    chrome.root.post { if (player === video) showOutput() }
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                gallery.mediaFailed(localVideoUri)
                report("영상을 재생할 수 없습니다. 코덱 또는 파일 연결을 확인하세요.")
            }
        })
        val savedPosition = localVideoUri?.let { videoPreferences.getLong(positionKey(it), 0L) } ?: 0L
        video.setMediaItem(MediaItem.Builder().setUri(uri).setMimeType(type).build(), savedPosition)
        showOutput()
        video.prepare()
        video.playWhenReady = true
    }

    /** Applies the XR panel's corner radius to controls that sit near the panel corners. */
    private fun applyPanelCorners() {
        val panel = scene?.mainPanelEntity ?: return
        try {
            val size = panel.size
            if (size.width <= 0f) return
            chrome.setPanelCornerRadius((panel.cornerRadius / size.width * panel.sizeInPixels.width).toInt())
        } catch (_: RuntimeException) {
            // Keep the default insets.
        }
    }

    private fun showOutput() {
        applyPanelCorners()
        val current = media
        val video = player
        var inSpace = wantsSpatial && spatialCapability && current != null
        val request = ViewerRenderOptions(presentation, inSpace, reversed, spaceScale,
            follow = followActive(followMode, inSpace, presentation.projection) && tracking, distance = spaceDistance)
        if (inSpace) {
            try {
                output.show(current, request)
            } catch (_: RuntimeException) {
                wantsSpatial = false
                inSpace = false
                scene?.requestHomeSpace()
                report("공간 화면 연결에 실패했습니다. 패널에서 볼 수 있습니다.")
                output.show(current, request.copy(inSpace = false, follow = false))
            }
        } else output.show(current, request)
        updateFollowLoop(inSpace && request.follow && current != null)

        val formatLabel = when (request.presentation.layout) {
            StereoLayout.MONO -> "2D"
            StereoLayout.SBS_FULL -> "SBS Full"
            StereoLayout.SBS_HALF -> "SBS Half"
            StereoLayout.TB_FULL -> "상하 Full"
            StereoLayout.TB_HALF -> "상하 Half"
        }
        val projectionLabel = when (request.presentation.projection) {
            Projection.FLAT -> ""
            Projection.VR180 -> " · VR180"
            Projection.VR360 -> " · VR360"
        }
        val detection = if (pairPreviewDialog == null && forcedPresentation == null &&
            mode.selectedItemPosition == 0 && projection.selectedItemPosition == 0)
            "자동 · " else ""
        chrome.show(current?.title, video != null, scene != null, wantsSpatial, inSpace,
            detection + formatLabel + projectionLabel, editingPair = pairPreviewDialog != null,
            navigation = gallery.navigation(),
            spaceControls = spaceControls(inSpace, request.presentation.projection,
                current is ViewerMedia.Photo, request.presentation.layout, reversed,
                SpacePlacement(spaceScale, shownDistance(request.follow),
                    output.zoomState.zoom.takeIf { current is ViewerMedia.Photo })))
        chrome.contentChanged()
        video?.let(::updateTransport)
    }

    private fun updateTransport(video: ExoPlayer) {
        chrome.playback(when {
            video.playbackState == Player.STATE_ENDED -> "다시 재생"
            video.playWhenReady -> "일시정지"
            else -> "재생"
        }, video.isCurrentMediaItemSeekable)
    }

    private fun showVideoOptions() {
        val video = player ?: return
        val repeat = video.repeatMode == Player.REPEAT_MODE_ONE
        val muted = video.volume == 0f
        alertBuilder().setTitle("재생 옵션")
            .setNegativeButton("‹ 이전") { _, _ -> showViewingSettings() }
            .setItems(arrayOf(
                if (muted) "소리 켜기" else "음소거",
                if (repeat) "한 영상 반복 끄기" else "한 영상 반복",
                "재생 속도",
                "자막 파일 열기 · SRT / WebVTT",
                "자막 켜기·끄기",
            )) { _, selected ->
                when (selected) {
                    0 -> {
                        video.volume = if (muted) 1f else 0f
                        videoPreferences.edit().putBoolean("muted", !muted).apply()
                    }
                    1 -> {
                        if (!gallery.isSlideshowActive()) {
                            video.repeatMode = if (repeat) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
                        }
                        videoPreferences.edit().putBoolean("repeat", !repeat).apply()
                    }
                    2 -> {
                        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                        alertBuilder().setTitle("재생 속도")
                            .setSingleChoiceItems(speeds.map { "$it×" }.toTypedArray(),
                                speeds.indexOfFirst { it == video.playbackParameters.speed }) { dialog, index ->
                                video.setPlaybackSpeed(speeds[index])
                                videoPreferences.edit().putFloat("speed", speeds[index]).apply()
                                dialog.dismiss()
                            }.show()
                    }
                    3 -> {
                        if (localVideoUri == null) report("별도 자막 파일은 로컬 영상에서 연결할 수 있습니다.")
                        else subtitle.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream"))
                    }
                    4 -> {
                        val enabled = C.TRACK_TYPE_TEXT !in video.trackSelectionParameters.disabledTrackTypes
                        video.trackSelectionParameters = video.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, enabled).build()
                        videoPreferences.edit().putBoolean("captionsOff", enabled).apply()
                    }
                }
            }.show()
    }

    private fun positionKey(uri: Uri): String {
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
        return "position-" + android.util.Base64.encodeToString(hash, android.util.Base64.NO_WRAP)
    }

    private fun saveVideoPosition() {
        val video = player ?: return
        val uri = localVideoUri ?: return
        val position = if (video.playbackState == Player.STATE_ENDED) 0L else video.currentPosition
        videoPreferences.edit().putLong(positionKey(uri), position).apply()
    }

    private fun replaceMedia() {
        saveVideoPosition()
        output.clear()
        panoramaPose = null
        player?.release()
        media = null
        localVideoUri = null
        chrome.captions.visibility = View.GONE
        reversed = false
        forcedPresentation = null
        holds.forgetVideo()
    }

    private fun openEditor() {
        holds.enterEditor(player?.playWhenReady == true)
        player?.pause()
        gallery.holdForEditor()
        val dialog = ComponentDialog(this)
        // A tap beside the panel must not discard loaded photos and adjustments; ‹ and Back ask first.
        dialog.setCanceledOnTouchOutside(false)
        dialog.onBackPressedDispatcher.addCallback(dialog, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = closeEditor(dialog)
        })
        val panel = PairEditor(this,
            choose = {
                val eyeName = if (editor?.selectedEye == 1) "오른쪽" else "왼쪽"
                Sheet.show(this, editor?.palette ?: viewerPalette, "$eyeName 사진 열기", listOf(SheetSection(null, listOf(
                    SheetItem("기기 사진 선택기", R.drawable.ic_photo_library) {
                        pairPhoto.launch(PickVisualMediaRequest(Contracts.PickVisualMedia.ImageOnly))
                    },
                    SheetItem("파일 열기", R.drawable.ic_folder_open) { pairFile.launch(arrayOf("image/*")) },
                    SheetItem("Google 포토에서 가져오기", R.drawable.ic_cloud, "여러 장 선택 · 아래 줄에서 왼쪽·오른쪽 지정",
                        opensMore = true) { importGooglePhotosForEditor() },
                ))))
            },
            save = { export.launch(sbsFileName(java.time.LocalDateTime.now())) },
            reopen = { uri ->
                dialog.dismiss()
                savedPairUri = uri
                gallery.adoptSingle(uri)
            },
            inspect = { bitmap ->
                dialog.hide()
                chrome.root.visibility = View.VISIBLE
                gallery.clearCurrent()
                loading?.cancel()
                replaceMedia()
                pairPreviewDialog = dialog
                media = ViewerMedia.Photo("입체 미리보기", bitmap)
                chrome.setPairAdjust(editor?.adjustPanel(viewerPalette))
                report(if (scene == null) "이 기기에서는 한쪽 눈의 이미지가 표시됩니다." else "")
                if (!wantsSpatial && scene != null) handleViewerAction(ViewerAction.SPACE) else showOutput()
            },
            dismiss = { closeEditor(dialog) },
            themeChanged = { themeChanged() },
        )
        editor = panel
        // While the pair is previewed in 3D, each new render replaces the picture so adjustments show live.
        panel.onPreviewRendered = { bitmap ->
            if (pairPreviewDialog === dialog) {
                media = ViewerMedia.Photo("입체 미리보기", bitmap)
                showOutput()
            }
        }
        editorDialog = dialog
        dialog.setContentView(ScrollView(this).apply { addView(panel) })
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setOnDismissListener {
            panel.close()
            chrome.setPairAdjust(null)
            googlePhotosFolder(EDITOR_PHOTOS).deleteRecursively()
            chrome.root.visibility = View.VISIBLE
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (pairPreviewDialog === dialog) pairPreviewDialog = null
            editorDialog = null
            editor = null
            gallery.releaseEditor()
            if (holds.leaveEditor()) player?.play()
        }
        dialog.show()
        hideViewerBehindEditor()
        dialog.window?.setLayout(-1, -2)
    }

    private fun editorDialogContext(): Context = editor?.dialogContext() ?: dialogContext

    /** Closes the SBS editor, asking first when photos or adjustments would be lost. */
    private fun closeEditor(dialog: Dialog) {
        val panel = editor
        if (panel == null || !panel.needsCloseConfirmation) {
            dialog.dismiss()
            return
        }
        Sheet.show(this, panel.palette, "SBS 편집을 닫을까요?",
            message = "불러온 사진과 보정이 사라집니다. 결과를 남기려면 먼저 JPEG로 저장하세요.",
            actions = listOf(SheetAction("계속 편집"), SheetAction("닫기", Emphasis.PRIMARY) { dialog.dismiss() }))
    }

    private fun returnToPairEditor() {
        val dialog = pairPreviewDialog ?: return
        pairPreviewDialog = null
        chrome.setPairAdjust(null)
        replaceMedia()
        report("")
        if (wantsSpatial) exitSpace() else showOutput()
        dialog.show()
        hideViewerBehindEditor()
        dialog.window?.setLayout(-1, -2)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Until the user picks a theme, light/dark follows the system setting.
        if (AppTheme.parse(getPreferences(0).getString(AppTheme.KEY, null)) == AppTheme.SYSTEM) themeChanged()
        editor?.applyTheme()
    }

    override fun onStart() {
        super.onStart()
        chrome.setVisible(true)
        gallery.resume()
        if (holds.start()) player?.play()
    }

    override fun onStop() {
        chrome.setVisible(false)
        gallery.suspend()
        saveVideoPosition()
        holds.stop(player?.playWhenReady == true)
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        scene?.removeSpatialCapabilitiesChangedListener(capabilitiesChanged)
        editorDialog?.dismiss()
        editor?.close()
        googlePhotos.close()
        gallery.close()
        replaceMedia()
        liveViewers--
        super.onDestroy()
    }
}

/** Followed flat content sits this far in front of the head, in metres. */

/** Windows of this app alive in the process. */
private var liveViewers = 0

private const val EDITOR_PHOTOS = "editor"
private const val VIEWER_PHOTOS = "viewer"
