package io.github.kbalaji2212.dubtxt

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import com.k2fsa.sherpa.onnx.WaveReader
import java.io.File
import kotlin.concurrent.thread

/**
 * Developer tool: reads files/speech.wav (16 kHz) in 6 s sentences with a draft every 0.6 s, as live
 * subtitles do, and logs the time each step takes. --es model nemotron --es language ko
 */
class RecognizeFileActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val model = SpeechModel.byId(intent.getStringExtra("model"))
        thread {
            runCatching {
                val wave = WaveReader.readWave(File(getExternalFilesDir(null), "speech.wav").path)
                fun <T> timed(into: ArrayList<Long>, block: () -> T): T {
                    val t = SystemClock.elapsedRealtime()
                    return block().also { into += SystemClock.elapsedRealtime() - t }
                }
                val load = ArrayList<Long>(); val drafts = ArrayList<Long>(); val finals = ArrayList<Long>()
                val step = SpeechPipeline.RATE * 6 / 10
                timed(load) { model.open(this, intent.getStringExtra("language") ?: "ko") }.use { r ->
                    for (from in 0 until wave.samples.size - step * 10 step step * 10) {
                        for (i in 0 until 10) timed(drafts) {
                            r.add(wave.samples.copyOfRange(from + i * step, from + (i + 1) * step)); r.draft()
                        }
                        val heard = timed(finals) { r.finish(wave.samples.copyOfRange(from, from + step * 10)) }
                        Log.i("DubTxt", "heard [${heard.language}] ${heard.text}")
                    }
                }
                Log.i("DubTxt", "recognize done ${model.id} load=$load draft median=${drafts.sorted()[drafts.size / 2]} " +
                    "max=${drafts.max()} final median=${finals.sorted()[finals.size / 2]} ms")
            }.onFailure { Log.e("DubTxt", "recognize done with error", it) }
            finish()
        }
    }
}
