package com.example.xrimageviewer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.lifecycle.lifecycleScope
import com.example.stereoviewer.StereoAdjustment
import com.example.stereoviewer.StereoImages
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal class PairEditor(
    private val activity: MainActivity,
    choose: () -> Unit,
    save: () -> Unit,
    reopen: (Uri) -> Unit,
    inspect: (Bitmap) -> Unit,
) : LinearLayout(activity) {
    private val slots = arrayOfNulls<Bitmap>(2)
    private var selected = 0
    private var swapped = false
    private var exported: Uri? = null
    private var io: Job? = null
    private var render: Job? = null
    private var alignment: Job? = null
    private var previewBitmap: Bitmap? = null
    private val status = activity.label("왼쪽과 오른쪽 원본 사진을 선택하세요.", 14)
    private val geometry = activity.label("", 14).apply { visibility = View.GONE }
    private val preview = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(Color.rgb(23, 32, 51))
        contentDescription = "왼쪽·오른쪽 합성 미리보기"
    }
    private val xValue = activity.label("가로 기준 · 0 px", 14)
    private val yValue = activity.label("세로 이동 · 0 px", 14)
    private val rollValue = activity.label("회전 · 0°", 14)
    private val scaleValue = activity.label("배율 · 100%", 14)
    private val x = slider("가로 기준")
    private val y = slider("세로 이동")
    private val roll = slider("회전").apply { min = -50; max = 50 }
    private val scale = slider("배율").apply { min = 970; max = 1030; progress = 1000 }
    private val leftButton = activity.action("왼쪽 사진 열기") { selected = 0; choose() }
    private val rightButton = activity.action("오른쪽 사진 열기") { selected = 1; choose() }
    private val swapButton = activity.action("좌우 바꾸기") { swapped = !swapped; renderChanged() }
    private val autoButton = activity.action("자동 정렬") { startAlignment() }
    private val resetButton = activity.action("보정 초기화") {
        cancelAlignment()
        setAdjustment(StereoAdjustment())
        status.text = "보정을 초기화했습니다."
        renderChanged()
    }
    private val saveButton = activity.action("JPEG 저장", onClick = save)
    private val inspectButton = activity.action("입체 미리보기", true) { previewBitmap?.let(inspect) }
    private val reopenButton = activity.action("저장본 열기") { exported?.let(reopen) }
    private val fineControls = activity.column().apply {
        addView(xValue)
        addView(this@PairEditor.x)
        addView(yValue)
        addView(this@PairEditor.y)
        addView(rollValue)
        addView(roll)
        addView(scaleValue)
        addView(scale)
        visibility = View.GONE
    }
    private val fineButton = activity.action("세부 조정") {
        val opening = fineControls.visibility != View.VISIBLE
        fineControls.visibility = if (opening) View.VISIBLE else View.GONE
        fineButtonText(opening)
    }

    init {
        orientation = VERTICAL
        setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12))
        setBackgroundColor(Color.rgb(246, 248, 251))
        addView(activity.label("SBS 사진 만들기", 24))
        addView(activity.row().apply { addView(leftButton); addView(rightButton) })
        addView(status)
        addView(geometry)
        addView(preview, LayoutParams(-1, activity.dp(112)))
        addView(activity.row().apply { addView(inspectButton); addView(saveButton) })
        addView(activity.row().apply { addView(autoButton); addView(resetButton); addView(reopenButton) })
        addView(activity.row().apply { addView(fineButton); addView(swapButton) })
        addView(fineControls)
        updateControls()
    }

    private fun fineButtonText(opening: Boolean) {
        fineButton.text = if (opening) "세부 조정 접기" else "세부 조정"
    }

    private fun slider(name: String) = SeekBar(activity).apply {
        contentDescription = name
        minimumHeight = activity.dp(48)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    cancelAlignment()
                    status.text = "수동 조정"
                    renderChanged()
                }
            }
        })
    }

    private fun updateControls() {
        val ready = slots.all { it != null }
        val idle = io?.isActive != true
        val aligning = alignment?.isActive == true
        for (slider in listOf(x, y, roll, scale)) slider.isEnabled = ready && idle
        leftButton.isEnabled = idle
        rightButton.isEnabled = idle
        swapButton.isEnabled = ready && idle
        autoButton.isEnabled = ready && idle && !aligning
        resetButton.isEnabled = ready && idle
        fineButton.isEnabled = ready
        saveButton.isEnabled = ready && previewBitmap != null && render?.isActive != true && idle && !aligning
        inspectButton.isEnabled = saveButton.isEnabled
        reopenButton.visibility = if (exported == null) View.GONE else View.VISIBLE
        reopenButton.isEnabled = idle
    }

    fun load(uri: Uri) {
        if (io?.isActive == true) return
        val eye = selected
        cancelAlignment()
        render?.cancel()
        render = null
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
                    y.min = 1 - right.height
                    y.max = left.height - 1
                    setAdjustment(StereoAdjustment())
                    swapped = false
                    renderChanged()
                    startAlignment()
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

    private fun startAlignment() {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        cancelAlignment()
        status.text = "두 사진의 공통점을 찾는 중…"
        alignment = activity.lifecycleScope.launch {
            val job = coroutineContext.job
            try {
                val result = withContext(Dispatchers.Default) { StereoImages.autoAlign(left, right) }
                if (result == null) {
                    status.text = "자동 정렬이 어렵습니다. 세부 조정에서 직접 맞출 수 있습니다."
                } else {
                    setAdjustment(result.adjustment)
                    val disparity = (result.disparityFraction * 1000f).roundToInt() / 10f
                    status.text = "자동 정렬 완료 · 공통점 ${result.matches}개 · 가로 시차 폭 ${disparity}%"
                    renderChanged()
                }
            } finally {
                if (alignment === job) {
                    alignment = null
                    updateControls()
                }
            }
        }
        updateControls()
    }

    private fun cancelAlignment() {
        alignment?.cancel()
        alignment = null
    }

    private fun setAdjustment(adjustment: StereoAdjustment) {
        x.progress = adjustment.dx
        y.progress = adjustment.dy
        roll.progress = (adjustment.rollDegrees * 10f).roundToInt()
        scale.progress = (adjustment.scale * 1000f).roundToInt()
    }

    private fun currentAdjustment() = StereoAdjustment(x.progress, y.progress, roll.progress / 10f, scale.progress / 1000f)

    private fun renderChanged() {
        exported = null
        updatePreview()
    }

    private fun updatePreview() {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        val adjustment = currentAdjustment()
        val reverse = swapped
        xValue.text = "가로 기준 · ${adjustment.dx} px"
        yValue.text = "세로 이동 · ${adjustment.dy} px"
        rollValue.text = "회전 · ${roll.progress / 10f}°"
        scaleValue.text = "배율 · ${scale.progress / 10f}%"
        swapButton.text = if (swapped) "좌우 복원" else "좌우 바꾸기"
        render?.cancel()
        render = activity.lifecycleScope.launch {
            delay(100)
            try {
                val result = withContext(Dispatchers.Default) {
                    StereoImages.combineAligned(left, right, adjustment, reverse, maxEdge = 1600)
                }
                previewBitmap = result
                preview.setImageBitmap(result)
                geometry.visibility = View.GONE
            } catch (_: IOException) {
                previewBitmap = null
                preview.setImageDrawable(null)
                geometry.text = "사진이 겹치도록 가로·세로 위치를 조정하세요."
                geometry.visibility = View.VISIBLE
            }
            render = null
            updateControls()
        }
        updateControls()
    }

    fun write(uri: Uri) {
        val left = slots[0] ?: return
        val right = slots[1] ?: return
        val adjustment = currentAdjustment()
        val reverse = swapped
        io = activity.lifecycleScope.launch {
            try {
                val dimensions = withContext(Dispatchers.IO) {
                    val result = StereoImages.combineAligned(left, right, adjustment, reverse)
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
        cancelAlignment()
        io?.cancel()
        render?.cancel()
    }
}
