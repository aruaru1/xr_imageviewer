package com.example.xrimageviewer

import android.annotation.SuppressLint
import android.text.util.Linkify
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts as Contracts
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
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
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Scene
import androidx.xr.scenecore.SpatialCapability
import com.example.stereoviewer.MediaPresentation
import com.example.stereoviewer.Projection
import com.example.stereoviewer.eyeRect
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
class MainActivity : ComponentActivity() {
    private lateinit var stage: FrameLayout
    private lateinit var status: TextView
    private lateinit var theater: Button
    private lateinit var swap: Button
    private lateinit var seek: SeekBar
    private lateinit var play: Button
    private lateinit var mode: Spinner
    private lateinit var projection: Spinner
    private lateinit var videoOptions: Button
    private lateinit var size: Button
    private lateinit var recenter: Button
    private lateinit var captions: TextView
    private lateinit var gallery: GalleryController

    private var image: Bitmap? = null
    private var player: ExoPlayer? = null
    private var texture: TextureView? = null
    private var loading: Job? = null
    private var layout = StereoLayout.MONO
    private var projectionMode = Projection.FLAT
    private var automaticLayout = StereoLayout.MONO
    private var automaticProjection = Projection.FLAT
    private var sizeIndex = 1
    private val sizes = floatArrayOf(0.8f, 1f, 1.16f)
    private val presentation get() = MediaPresentation(layout, projectionMode)
    private var localVideoUri: Uri? = null
    private var xrSession: Session? = null
    private var panoramaPose: Pose? = null
    private val videoPreferences by lazy { getSharedPreferences("video", MODE_PRIVATE) }
    private var reversed = false
    private var wantsSpatial = false
    private var scene: Scene? = null
    private var presenter: StereoPresenter? = null
    private var panorama: StereoPresenter? = null
    private var spatial = false
    private var editor: PairEditor? = null
    private var resumePlayback = false
    private val capabilitiesChanged = Consumer<Set<SpatialCapability>> { showOutput() }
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
        val content = column().apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(246, 248, 251))
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(content) })
        content.addView(label("XR 미디어 뷰어", 26).apply { setTypeface(null, Typeface.BOLD) })
        content.addView(row().apply {
            addView(action("사진 앱에서 열기") {
                photos.launch(PickVisualMediaRequest(Contracts.PickVisualMedia.ImageAndVideo))
            })
            addView(action("파일 열기") { files.launch(arrayOf("image/*", "video/*", "application/octet-stream")) })
            addView(action("갤러리", true) { gallery.show() })
        })
        content.addView(row().apply {
            addView(action("SBS 사진 만들기") { openEditor() })
            addView(action("WebDAV") { nas.open() })
            addView(action("SMB·DLNA") { network.open() })
        })
        stage = FrameLayout(this).apply { setBackgroundColor(Color.rgb(23, 32, 51)) }
        val previewHeight = (resources.configuration.screenHeightDp - 456).coerceIn(168, 270)
        content.addView(stage, LinearLayout.LayoutParams(-1, dp(previewHeight)).apply { topMargin = dp(8) })
        status = label("사진 또는 영상을 열어 보세요.", 14)
        content.addView(status)
        content.addView(row().apply {
            addView(action("이전") { gallery.step(-1) })
            addView(action("다음") { gallery.step(1) })
            addView(action("즐겨찾기") { gallery.favorite() })
        })
        mode = choice("눈 배치", listOf("자동 배치", "2D", "SBS Full", "SBS Half", "상하 Full", "상하 Half")) { index ->
            val next = if (index == 0) automaticLayout else StereoLayout.entries[index - 1]
            if (layout != next) { layout = next; showOutput() }
        }
        projection = choice("투영", listOf("자동 투영", "평면", "VR180", "VR360")) { index ->
            val next = if (index == 0) automaticProjection else Projection.entries[index - 1]
            if (projectionMode != next) { projectionMode = next; showOutput() }
        }
        content.addView(row().apply { addView(mode); addView(projection) })
        theater = action("공간 보기") {
            wantsSpatial = !wantsSpatial
            if (wantsSpatial) {
                panoramaPose = null
                scene?.requestFullSpace()
            } else scene?.requestHomeSpace()
            showOutput()
        }
        swap = action("눈 순서 전환") { reversed = !reversed; showOutput() }
        size = action("크기") { sizeIndex = (sizeIndex + 1) % sizes.size; showOutput() }
        recenter = action("중심 맞추기") {
            if (projectionMode == Projection.FLAT) { sizeIndex = 1; showOutput() }
            else {
                val center = viewerPose()
                panoramaPose = center
                panorama?.recenter(center)
            }
        }
        content.addView(row().apply { addView(theater); addView(swap); addView(size); addView(recenter) })
        seek = SeekBar(this).apply {
            contentDescription = "재생 위치"
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val video = player ?: return
                    if (fromUser && video.duration > 0) video.seekTo(video.duration * progress / max)
                }
            })
        }
        play = action("재생") {
            player?.let {
                when {
                    it.playbackState == Player.STATE_ENDED -> { it.seekToDefaultPosition(); it.play() }
                    it.playWhenReady -> it.pause()
                    else -> it.play()
                }
            }
        }
        videoOptions = action("재생 옵션") { showVideoOptions() }
        content.addView(row().apply {
            addView(play)
            addView(seek, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(videoOptions)
        })
        captions = label("", 16).apply { visibility = View.GONE }
        content.addView(captions)
        content.addView(action("라이선스") {
            val notices = assets.open("THIRD_PARTY_NOTICES.txt").bufferedReader().use { it.readText() }
            val text = label(notices, 14).apply {
                setPadding(dp(16), dp(8), dp(16), dp(16))
                Linkify.addLinks(this, Linkify.WEB_URLS)
            }
            AlertDialog.Builder(this).setTitle("오픈소스 및 라이선스")
                .setView(ScrollView(this).apply { addView(text) })
                .setPositiveButton("닫기", null).show()
        })
        showOutput()
        if (packageManager.hasSystemFeature("android.software.xr.api.spatial") ||
            packageManager.hasSystemFeature("android.software.xr.immersive")) {
            lifecycleScope.launch { initializeXr() }
        }
        lifecycleScope.launch {
            while (true) {
                player?.let { if (it.duration > 0) seek.progress = (it.currentPosition * seek.max / it.duration).toInt() }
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
            scene = session.sessionConnectors.filterIsInstance<Scene>().firstOrNull()
            scene?.let {
                presenter = StereoPresenter(session, it.mainPanelEntity, Pose(Vector3(0f, 0.66f, 0.03f)))
                it.addSpatialCapabilitiesChangedListener(mainExecutor, capabilitiesChanged)
            }
            showOutput()
        }
    }

    private fun choice(label: String, choices: List<String>, onChange: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, choices)
        contentDescription = label
        minimumHeight = dp(48)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = onChange(position)
        }
    }

    private fun report(message: String) { status.text = message }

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
        return Pose(activePose.translation, Quaternion.fromAxisAngle(Vector3.Up, yaw))
    }

    private fun openLocal(entry: GalleryEntry) {
        if (entry.isVideo) openVideo(entry.uri, null, entry.mimeType, entry.name)
        else {
            var hints = MediaPresentation.fromFilename(entry.name)
            openImage(entry.name, entry.uri, infer = { hints }) {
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
        if (mode.selectedItemPosition == 0) layout = hint.layout
        if (projection.selectedItemPosition == 0) projectionMode = hint.projection
    }

    private fun openImage(
        name: String,
        uri: Uri?,
        infer: () -> MediaPresentation = { MediaPresentation.fromFilename(name) },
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
            image = result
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
        player = video
        video.volume = if (videoPreferences.getBoolean("muted", false)) 0f else 1f
        video.setPlaybackSpeed(videoPreferences.getFloat("speed", 1f))
        video.repeatMode = if (!gallery.isSlideshowActive() && videoPreferences.getBoolean("repeat", false)) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        video.trackSelectionParameters = video.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, videoPreferences.getBoolean("captionsOff", false)).build()
        video.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                play.text = if (playWhenReady) "일시정지" else "재생"
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) report("영상")
                play.text = when {
                    playbackState == Player.STATE_ENDED -> "다시 재생"
                    video.playWhenReady -> "일시정지"
                    else -> "재생"
                }
                seek.isEnabled = video.isCurrentMediaItemSeekable
                if (playbackState == Player.STATE_ENDED) {
                    saveVideoPosition()
                    localVideoUri?.let { id -> stage.post { if (player === video) gallery.videoEnded(id) } }
                }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!spatial) texture?.parent?.let { (it as View).requestLayout() }
            }
            override fun onCues(cueGroup: CueGroup) {
                captions.text = cueGroup.cues.mapNotNull { it.text }.joinToString("\n")
                captions.visibility = if (captions.text.isEmpty()) View.GONE else View.VISIBLE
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
                    stage.post { if (player === video) showOutput() }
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

    private fun showOutput() {
        if (!::seek.isInitialized) return
        val bitmap = image
        val video = player
        val hasXr = presenter != null
        val available = scene?.spatialCapabilities?.contains(SpatialCapability.SPATIAL_3D_CONTENT) == true
        val hasMedia = bitmap != null || video != null
        theater.visibility = if (hasXr && hasMedia) View.VISIBLE else View.GONE
        theater.text = if (wantsSpatial) "패널 보기" else "공간 보기"
        swap.visibility = if (bitmap != null && layout != StereoLayout.MONO) View.VISIBLE else View.GONE
        swap.text = if (reversed) "눈 순서 복원" else "눈 순서 전환"
        seek.visibility = if (video != null) View.VISIBLE else View.GONE
        play.visibility = seek.visibility
        videoOptions.visibility = seek.visibility
        size.visibility = if (hasMedia && projectionMode == Projection.FLAT) View.VISIBLE else View.GONE
        size.text = listOf("작게", "기본 크기", "크게")[sizeIndex]
        recenter.visibility = if (available && wantsSpatial && hasMedia) View.VISIBLE else View.GONE
        texture?.let { video?.clearVideoTextureView(it) }
        texture = null
        presenter?.close()
        panorama?.close()
        panorama = null
        spatial = false
        stage.removeAllViews()
        if (hasXr && available && wantsSpatial && hasMedia) {
            try {
                val target = if (projectionMode == Projection.FLAT) requireNotNull(presenter) else {
                    val session = requireNotNull(xrSession)
                    val center = panoramaPose ?: viewerPose().also { panoramaPose = it }
                    StereoPresenter(session, requireNotNull(scene).activitySpace, center).also { panorama = it }
                }
                val scale = sizes[sizeIndex]
                if (video != null) target.showVideo(video, presentation, scale)
                else if (bitmap != null) target.showImage(bitmap, presentation, reversed, scale)
                spatial = true
                showStageLabel("공간 화면에 표시 중")
                return
            } catch (_: RuntimeException) {
                wantsSpatial = false
                theater.text = "공간 보기"
                report("공간 화면 연결에 실패했습니다. 패널에서 볼 수 있습니다.")
            }
        }
        when {
            video != null -> showFlatVideo(video)
            bitmap != null -> {
                val crop = eyeRect(bitmap.width, bitmap.height, layout, reversed)
                val preview = if (layout == StereoLayout.MONO || crop.isEmpty) bitmap else
                    Bitmap.createBitmap(bitmap, crop.left, crop.top, crop.width(), crop.height())
                val aspect = presentation.displayAspect(bitmap.width.toFloat() / bitmap.height)
                stage.addView(ImageView(this).apply {
                    setImageBitmap(preview)
                    scaleType = ImageView.ScaleType.MATRIX
                    addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                        val viewWidth = (right - left).toFloat()
                        val viewHeight = (bottom - top).toFloat()
                        val factor = if (projectionMode == Projection.FLAT) sizes[sizeIndex] / sizes.last() else 1f
                        val height = minOf(viewHeight, viewWidth / aspect) * factor
                        val width = height * aspect
                        imageMatrix = Matrix().apply {
                            setScale(width / preview.width, height / preview.height)
                            postTranslate((viewWidth - width) / 2, (viewHeight - height) / 2)
                        }
                    }
                    contentDescription = if (layout == StereoLayout.MONO) "사진" else "한쪽 눈 사진"
                }, FrameLayout.LayoutParams(-1, -1))
            }
            else -> showStageLabel("사진·영상 미리보기")
        }
    }

    private fun showStageLabel(message: String) {
        stage.addView(label(message, 16).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showFlatVideo(video: Player) {
        val surface = TextureView(this).apply {
            if (layout != StereoLayout.MONO) setTransform(Matrix().apply {
                setScale(if (layout.horizontal) 2f else 1f, if (layout.vertical) 2f else 1f)
            })
            contentDescription = if (layout == StereoLayout.MONO) "영상" else "왼쪽 눈 영상"
        }
        texture = surface
        val frame = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = MeasureSpec.getSize(widthMeasureSpec)
                val height = MeasureSpec.getSize(heightMeasureSpec)
                val size = video.videoSize
                val encodedAspect = if (size.width > 0 && size.height > 0)
                    size.width * size.pixelWidthHeightRatio / size.height else 16f / 9
                val aspect = presentation.displayAspect(encodedAspect)
                val factor = if (projectionMode == Projection.FLAT) sizes[sizeIndex] / sizes.last() else 1f
                surface.measure(
                    MeasureSpec.makeMeasureSpec((minOf(width.toFloat(), height * aspect) * factor).toInt(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((minOf(height.toFloat(), width / aspect) * factor).toInt(), MeasureSpec.EXACTLY),
                )
                setMeasuredDimension(width, height)
            }
        }
        frame.addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        stage.addView(frame, FrameLayout.LayoutParams(-1, -1))
        video.setVideoTextureView(surface)
    }

    private fun showVideoOptions() {
        val video = player ?: return
        val repeat = video.repeatMode == Player.REPEAT_MODE_ONE
        val muted = video.volume == 0f
        AlertDialog.Builder(this).setTitle("재생 옵션")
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
                        AlertDialog.Builder(this).setTitle("재생 속도")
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
        presenter?.close()
        panorama?.close()
        panorama = null
        panoramaPose = null
        player?.release()
        player = null
        image = null
        localVideoUri = null
        captions.visibility = View.GONE
        reversed = false
        resumePlayback = false
    }

    private fun openEditor() {
        player?.pause()
        val dialog = Dialog(this)
        val panel = PairEditor(this,
            choose = {
                AlertDialog.Builder(this).setTitle("원본 사진 열기")
                    .setItems(arrayOf("사진 앱에서 열기", "파일 열기")) { _, index ->
                        if (index == 0) pairPhoto.launch(PickVisualMediaRequest(Contracts.PickVisualMedia.ImageOnly))
                        else pairFile.launch(arrayOf("image/*"))
                    }.show()
            },
            save = { export.launch("stereo-sbs.jpg") },
            reopen = { uri ->
                dialog.dismiss()
                mode.setSelection(StereoLayout.SBS_FULL.ordinal + 1)
                projection.setSelection(Projection.FLAT.ordinal + 1)
                gallery.adoptSingle(uri)
            },
        )
        editor = panel
        dialog.setContentView(ScrollView(this).apply { addView(panel) })
        dialog.setOnDismissListener { panel.close(); editor = null }
        dialog.show()
        dialog.window?.setLayout(-1, -2)
    }

    override fun onStart() {
        super.onStart()
        gallery.resume()
        if (resumePlayback) player?.play()
        resumePlayback = false
    }

    override fun onStop() {
        gallery.suspend()
        saveVideoPosition()
        resumePlayback = player?.playWhenReady == true
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        scene?.removeSpatialCapabilitiesChangedListener(capabilitiesChanged)
        editor?.close()
        gallery.close()
        replaceMedia()
        super.onDestroy()
    }
}
