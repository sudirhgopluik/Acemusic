package com.acemusic.studio.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class AudioPlayerState(
    val activeJobId: String? = null,
    val activeTitle: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isLooping: Boolean = false
)

class AudioPlayerController(
    context: Context,
    private val scope: CoroutineScope
) {
    private val exoPlayer = ExoPlayer.Builder(context.applicationContext).build()
    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    private var tickerJob: Job? = null

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(
                    isPlaying = isPlaying,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
                if (isPlaying) startTicker() else stopTicker()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    _state.value = _state.value.copy(
                        durationMs = exoPlayer.duration.coerceAtLeast(0L)
                    )
                } else if (playbackState == Player.STATE_ENDED) {
                    _state.value = _state.value.copy(isPlaying = false, positionMs = 0L)
                    exoPlayer.seekTo(0L)
                    exoPlayer.pause()
                }
            }
        })
    }

    fun playOrToggle(jobId: String, title: String, filePath: String) {
        val current = _state.value
        if (current.activeJobId == jobId) {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            } else {
                exoPlayer.play()
            }
            return
        }

        val file = File(filePath)
        if (!file.exists()) return

        exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        exoPlayer.prepare()
        exoPlayer.play()
        _state.value = _state.value.copy(
            activeJobId = jobId,
            activeTitle = title,
            isPlaying = true,
            positionMs = 0L,
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
        )
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _state.value = _state.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun toggleLoop() {
        val next = !_state.value.isLooping
        exoPlayer.repeatMode = if (next) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        _state.value = _state.value.copy(isLooping = next)
    }

    fun stop() {
        exoPlayer.stop()
        stopTicker()
        _state.value = AudioPlayerState()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch(Dispatchers.Main) {
            while (isActive && exoPlayer.isPlaying) {
                _state.value = _state.value.copy(
                    positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
                delay(250L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    fun release() {
        stopTicker()
        exoPlayer.release()
    }
}
