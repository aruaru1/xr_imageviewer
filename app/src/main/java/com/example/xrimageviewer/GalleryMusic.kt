package com.example.xrimageviewer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import java.io.IOException

internal class GalleryMusic(
    private val context: Context,
    private val report: (String) -> Unit,
) {
    private var selected: Uri? = null
    private var player: MediaPlayer? = null
    private var prepared = false
    private var wanted = false
    private var focused = false
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_GAIN) {
                focused = true
                if (wanted && prepared) player?.start()
            } else {
                if (prepared) player?.takeIf { it.isPlaying }?.pause()
                if (change == AudioManager.AUDIOFOCUS_LOSS) focused = false
            }
        }
        .build()

    val hasSelection: Boolean get() = selected != null

    fun select(uri: Uri?) {
        close()
        selected = uri
    }

    fun play() {
        val uri = selected ?: return
        wanted = true
        if (player != null) {
            if (prepared) startIfFocused()
            return
        }
        val newPlayer = MediaPlayer()
        player = newPlayer
        newPlayer.setAudioAttributes(attributes)
        newPlayer.setOnPreparedListener {
            prepared = true
            it.isLooping = true
            if (wanted) startIfFocused()
        }
        newPlayer.setOnErrorListener { _, _, _ ->
            failed()
            true
        }
        try {
            newPlayer.setDataSource(context, uri)
            newPlayer.prepareAsync()
        } catch (_: IOException) {
            failed()
        } catch (_: IllegalArgumentException) {
            failed()
        } catch (_: SecurityException) {
            failed()
        }
    }

    fun pause() {
        wanted = false
        if (prepared) player?.takeIf { it.isPlaying }?.pause()
        if (focused) audio.abandonAudioFocusRequest(focus)
        focused = false
    }

    fun close() {
        pause()
        prepared = false
        player?.release()
        player = null
    }

    private fun startIfFocused() {
        if (!focused) focused = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (focused) player?.start()
    }

    private fun failed() {
        prepared = false
        close()
        selected = null
        report("배경 음악을 재생할 수 없습니다.")
    }
}
