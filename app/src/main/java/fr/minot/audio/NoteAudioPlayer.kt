package fr.minot.audio

import android.media.MediaPlayer
import java.io.File

class NoteAudioPlayer {
    private var player: MediaPlayer? = null

    @Synchronized
    fun play(file: File, onFinished: () -> Unit) {
        stop()
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        mediaPlayer.setDataSource(file.absolutePath)
        mediaPlayer.setOnCompletionListener {
            it.release()
            if (player === it) {
                player = null
            }
            onFinished()
        }
        mediaPlayer.setOnErrorListener { failedPlayer, _, _ ->
            failedPlayer.release()
            if (player === failedPlayer) {
                player = null
            }
            onFinished()
            true
        }
        mediaPlayer.prepare()
        mediaPlayer.start()
    }

    @Synchronized
    fun stop() {
        player?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        player = null
    }
}
