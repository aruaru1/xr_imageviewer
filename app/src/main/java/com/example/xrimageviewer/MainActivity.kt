package com.example.xrimageviewer

import android.annotation.SuppressLint
import android.text.util.Linkify
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Scene
import androidx.xr.scenecore.SpatialCapability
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

    private var image: Bitmap? = null
    private var player: ExoPlayer? = null
    private var texture: TextureView? = null
    private var loading: Job? = null
    private var layout = StereoLayout.MONO
    private var reversed = false
    private var wantsSpatial = false
    private var scene: Scene? = null
    private var presenter: StereoPresenter? = null
    private var spatial = false
    private var editor: PairEditor? = null
    private var resumePlayback = false
    private val capabilitiesChanged = Consumer<Set<SpatialCapability>> { showOutput() }
    private val nas by lazy { NasBrowser(this, ::openImage, ::openVideo, ::report) }

    private val photos = registerForActivityResult(Contracts.PickVisualMedia()) { it?.let(::openLocal) }
    private val files = registerForActivityResult(Contracts.OpenDocument()) { it?.let(::openLocal) }
    private val pairPhoto = registerForActivityResult(Contracts.PickVisualMedia()) { it?.let { editor?.load(it) } }
    private val pairFile = registerForActivityResult(Contracts.OpenDocument()) { it?.let { editor?.load(it) } }
    private val export = registerForActivityResult(Contracts.CreateDocument("image/jpeg")) { it?.let { editor?.write(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = column().apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.rgb(246, 248, 251))
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(content) })
        content.addView(label("XR 미디어 뷰어", 26).apply { setTypeface(null, Typeface.BOLD) })
        content.addView(row().apply {
            addView(action("사진 앱에서 열기", true) {
                photos.launch(PickVisualMediaRequest(Contracts.PickVisualMedia.ImageAndVideo))
            })
            addView(action("파일 열기") { files.launch(arrayOf("image/*", "video/*")) })
        })
        content.addView(row().apply {
            addView(action("SBS 사진 만들기") { openEditor() })
            addView(action("NAS 열기") { nas.open() })
        })
        stage = FrameLayout(this).apply { setBackgroundColor(Color.rgb(23, 32, 51)) }
        content.addView(stage, LinearLayout.LayoutParams(-1, dp(270)).apply { topMargin = dp(8) })
        status = label("사진 또는 영상을 열어 보세요.", 14)
        content.addView(status)
        mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("2D", "SBS Full", "SBS Half"))
            contentDescription = "미디어 형식"
            minimumHeight = dp(48)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    layout = StereoLayout.entries[position]
                    showOutput()
                }
            }
        }
        theater = action("공간 보기") {
            wantsSpatial = !wantsSpatial
            if (wantsSpatial) scene?.requestFullSpace() else scene?.requestHomeSpace()
            showOutput()
        }
        swap = action("좌우 전환") { reversed = !reversed; showOutput() }
        content.addView(row().apply { addView(mode); addView(swap); addView(theater) })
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
        content.addView(seek)
        content.addView(play)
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
            scene = session.sessionConnectors.filterIsInstance<Scene>().firstOrNull()
            scene?.let {
                presenter = StereoPresenter(session, it.mainPanelEntity, Pose(Vector3(0f, 0.66f, 0.03f)))
                it.addSpatialCapabilitiesChangedListener(mainExecutor, capabilitiesChanged)
            }
            showOutput()
        }
    }

    private fun report(message: String) { status.text = message }

    private fun openLocal(uri: Uri) {
        if (contentResolver.getType(uri)?.startsWith("video/") == true) openVideo(uri, null, null)
        else openImage { StereoImages.decode(ImageDecoder.createSource(contentResolver, uri)) }
    }

    private fun openImage(read: () -> Bitmap) {
        loading?.cancel()
        report("사진 불러오는 중…")
        loading = lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { read() }
            } catch (_: IOException) {
                report("사진을 열 수 없습니다. 파일 형식이나 연결을 확인하세요.")
                return@launch
            } catch (_: SecurityException) {
                report("사진 접근 권한이 만료되었습니다. 다시 선택하세요.")
                return@launch
            } catch (_: IllegalArgumentException) {
                report("지원되는 이미지 파일을 선택하세요.")
                return@launch
            }
            replaceMedia()
            image = result
            report("${result.width} × ${result.height} · 사진")
            showOutput()
        }
    }

    private fun openVideo(uri: Uri, factory: DataSource.Factory?, type: String?) {
        loading?.cancel()
        replaceMedia()
        report("영상 불러오는 중…")
        val builder = ExoPlayer.Builder(this)
        if (factory != null) builder.setMediaSourceFactory(DefaultMediaSourceFactory(factory))
        val video = builder.build()
        player = video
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
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!spatial) texture?.parent?.let { (it as View).requestLayout() }
            }
            override fun onPlayerError(error: PlaybackException) {
                report("영상을 재생할 수 없습니다. 코덱 또는 파일 연결을 확인하세요.")
            }
        })
        video.setMediaItem(MediaItem.Builder().setUri(uri).setMimeType(type).build())
        showOutput()
        video.prepare()
        video.playWhenReady = true
    }

    private fun showOutput() {
        if (!::seek.isInitialized) return
        val bitmap = image
        val video = player
        val activePresenter = presenter
        val available = scene?.spatialCapabilities?.contains(SpatialCapability.SPATIAL_3D_CONTENT) == true
        val hasMedia = bitmap != null || video != null
        theater.visibility = if (activePresenter != null && hasMedia) View.VISIBLE else View.GONE
        theater.text = if (wantsSpatial) "패널 보기" else "공간 보기"
        swap.visibility = if (bitmap != null && layout != StereoLayout.MONO && bitmap.width >= 2) View.VISIBLE else View.GONE
        swap.text = if (reversed) "좌우 복원" else "좌우 전환"
        seek.visibility = if (video != null) View.VISIBLE else View.GONE
        play.visibility = seek.visibility
        texture?.let { video?.clearVideoTextureView(it) }
        texture = null
        activePresenter?.close()
        spatial = false
        stage.removeAllViews()
        if (activePresenter != null && available && wantsSpatial && hasMedia) {
            try {
                if (video != null) activePresenter.showVideo(video, layout)
                else if (bitmap != null) activePresenter.showImage(bitmap, layout, reversed)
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
                val preview = if (layout == StereoLayout.MONO || bitmap.width < 2) bitmap
                    else Bitmap.createBitmap(bitmap, if (reversed) (bitmap.width + 1) / 2 else 0,
                        0, bitmap.width / 2, bitmap.height)
                stage.addView(ImageView(this).apply {
                    setImageBitmap(preview)
                    scaleType = if (layout == StereoLayout.SBS_HALF) ImageView.ScaleType.MATRIX else ImageView.ScaleType.FIT_CENTER
                    if (layout == StereoLayout.SBS_HALF) {
                        addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                            val eyeWidth = preview.width * 2f
                            val height = preview.height.toFloat()
                            val scale = minOf((right - left) / eyeWidth, (bottom - top) / height)
                            imageMatrix = android.graphics.Matrix().apply {
                                setScale(2 * scale, scale)
                                postTranslate((right - left - eyeWidth * scale) / 2, (bottom - top - height * scale) / 2)
                            }
                        }
                    }
                    contentDescription = if (layout == StereoLayout.MONO) "사진" else "왼쪽 눈 사진"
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
            if (layout != StereoLayout.MONO) setTransform(android.graphics.Matrix().apply { setScale(2f, 1f) })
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
                val aspect = layout.displayAspect(encodedAspect)
                surface.measure(
                    MeasureSpec.makeMeasureSpec(minOf(width, (height * aspect).toInt()), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(minOf(height, (width / aspect).toInt()), MeasureSpec.EXACTLY),
                )
                setMeasuredDimension(width, height)
            }
        }
        frame.addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        stage.addView(frame, FrameLayout.LayoutParams(-1, -1))
        video.setVideoTextureView(surface)
    }

    private fun replaceMedia() {
        presenter?.close()
        player?.release()
        player = null
        image = null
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
                mode.setSelection(StereoLayout.SBS_FULL.ordinal)
                openLocal(uri)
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
        if (resumePlayback) player?.play()
        resumePlayback = false
    }

    override fun onStop() {
        resumePlayback = player?.playWhenReady == true
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        scene?.removeSpatialCapabilitiesChangedListener(capabilitiesChanged)
        editor?.close()
        replaceMedia()
        super.onDestroy()
    }
}
