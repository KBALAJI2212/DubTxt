package io.github.kbalaji2212.dubtxt

import android.app.Activity
import android.media.MediaPlayer
import android.os.Bundle
import android.widget.Button
import java.io.File

/** Developer tool: a plain player for files/speech.wav, to test pausing, leaving and coming back. Tap to pause. */
class PlayFileActivity : Activity() {
    private lateinit var player: MediaPlayer
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = MediaPlayer().apply { setDataSource(File(getExternalFilesDir(null), "speech.wav").path); prepare(); start() }
        setContentView(Button(this).apply {
            text = "Test video: tap to pause or play"
            setOnClickListener { if (player.isPlaying) player.pause() else player.start() }
        })
    }
    override fun onDestroy() { player.release(); super.onDestroy() }
}
