package com.example.xrimageviewer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.lifecycle.lifecycleScope
import com.example.stereoviewer.StereoImages
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PairEditor(
    private val activity: MainActivity,
    choose: () -> Unit,
    save: () -> Unit,
    reopen: (Uri) -> Unit,
) : LinearLayout(activity) {
    private val slots = arrayOfNulls<Bitmap>(2)
    private var selected = 0
    private var swapped = false
    private var exported: Uri? = null
    private var io: Job? = null
    private var render: Job? = null
    private var previewBitmap: Bitmap? = null
    private val status = activity.label("왼쪽과 오른쪽 원본 사진을 선택하세요.", 14)
    private val preview = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(Color.rgb(23, 32, 51))
        contentDescription = "왼쪽·오른쪽 합성 미리보기"
    }
    private val xValue = activity.label("가로 이동 · 0 px", 14)
    private val yValue = activity.label("세로 이동 · 0 px", 14)
    private val x = slider("가로 이동")
    private val y = slider("세로 이동")
    private val leftButton = activity.action("왼쪽 사진 열기") { selected = 0; choose() }
    private val rightButton = activity.action("오른쪽 사진 열기") { selected = 1; choose() }
    private val swapButton = activity.action("좌우 바꾸기") { swapped = !swapped; updatePreview() }
    private val saveButton = activity.action("JPEG 저장", true, save)
    private val reopenButton = activity.action("저장본 열기") { exported?.let(reopen) }

    init {
        orientation = VERTICAL
        setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12))
        setBackgroundColor(Color.rgb(246, 248, 251))
        addView(activity.label("SBS 사진 만들기", 24))
        addView(activity.row().apply { addView(leftButton); addView(rightButton) })
        addView(status)
        addView(preview, LayoutParams(-1, activity.dp(160)))
        addView(xValue)
        addView(x)
        addView(yValue)
        addView(y)
        addView(activity.row().apply { addView(swapButton); addView(saveButton); addView(reopenButton) })
        updateControls()
    }

    private fun slider(name: String) = SeekBar(activity).apply {
        contentDescription = name
        minimumHeight = activity.dp(48)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) updatePreview()
            }
        })
    }

    private fun updateControls() {
        val ready = slots.all { it != null }
        val idle = io?.isActive != true
        x.isEnabled = ready && idle
        y.isEnabled = ready && idle
        leftButton.isEnabled = idle
        rightButton.isEnabled = idle
        swapButton.isEnabled = ready && idle
        saveButton.isEnabled = previewBitmap != null && render?.isActive != true && idle
        reopenButton.isEnabled = exported != null && idle
    }

    fun load(uri: Uri) {
        if (io?.isActive == true) return
        val eye = selected
        io = activity.lifecycleScope.launch {
            try {
                slots[eye] = withContext(Dispatchers.IO) {
                    StereoImages.decode(ImageDecoder.createSource(activity.contentResolver, uri), maxEdge = 2048)
                }
                leftButton.text = if (slots[0] == null) "왼쪽 사진 열기" else "왼쪽 다시 선택"
                rightButton.text = if (slots[1] == null) "오른쪽 사진 열기" else "오른쪽 다시 선택"
                val left = slots[0]
                val right = slots[1]
                if (left != null && right != null) {
                    x.min = 1 - right.width
                    x.max = left.width - 1
                    x.progress = 0
                    y.min = 1 - right.height
                    y.max = left.height - 1
                    y.progress = 0
                    updatePreview()
                } else {
                    preview.setImageBitmap(slots[eye])
                    status.text = "반대쪽 원본 사진을 선택하세요."
                }
            } catch (_: IOException) {
                status.text = "사진을 읽을 수 없습니다."
            } catch (_: SecurityException) {
                status.text = "사진 접근 권한이 만료되었습니다. 다시 선택하세요."
            } finally {
                io = null
                updateControls()
            }
        }
        updateControls()
    }

    private fun updatePreview() {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        val dx = x.progress
        val dy = y.progress
        xValue.text = "가로 이동 · ${dx} px"
        yValue.text = "세로 이동 · ${dy} px"
        swapButton.text = if (swapped) "좌우 복원" else "좌우 바꾸기"
        render?.cancel()
        render = activity.lifecycleScope.launch {
            delay(100)
            try {
                val result = withContext(Dispatchers.Default) { StereoImages.combine(left, right, dx, dy, swapped, maxEdge = 800) }
                previewBitmap = result
                preview.setImageBitmap(result)
                status.text = "두 사진이 겹치는 영역을 저장합니다."
            } catch (_: IOException) {
                previewBitmap = null
                preview.setImageDrawable(null)
                status.text = "사진이 겹치도록 가로·세로 위치를 조정하세요."
            }
            render = null
            updateControls()
        }
        updateControls()
    }

    fun write(uri: Uri) {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        val dx = x.progress
        val dy = y.progress
        val reverse = swapped
        io = activity.lifecycleScope.launch {
            try {
                val dimensions = withContext(Dispatchers.IO) {
                    val result = StereoImages.combine(left, right, dx, dy, reverse)
                    try {
                        val output = activity.contentResolver.openOutputStream(uri)
                            ?: throw IOException("Output unavailable")
                        output.use {
                            if (!result.compress(Bitmap.CompressFormat.JPEG, 95, it)) {
                                throw IOException("JPEG encoding failed")
                            }
                        }
                        "${result.width} × ${result.height}"
                    } finally {
                        result.recycle()
                    }
                }
                exported = uri
                status.text = "JPEG 저장 완료 · ${dimensions}"
            } catch (_: IOException) {
                status.text = "JPEG 저장 실패. 저장 위치를 확인하세요."
            } catch (_: SecurityException) {
                status.text = "선택한 위치에 파일을 저장할 수 없습니다."
            } finally {
                io = null
                updateControls()
            }
        }
        updateControls()
    }

    fun close() {
        io?.cancel()
        render?.cancel()
    }
}
