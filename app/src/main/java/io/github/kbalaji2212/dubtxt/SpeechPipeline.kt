package io.github.kbalaji2212.dubtxt

import android.content.Context
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.k2fsa.sherpa.onnx.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Three threads: capture -> recognize -> translate. A slow phone only makes drafts rarer;
 * finished sentences always go first.
 *
 * Recognition re-reads the open sentence every ~0.6 s for drafts, then once more when the
 * voice detector finds the end of the sentence.
 */
class SpeechPipeline(
    private val context: Context,
    /** "auto", "ko", "ja", "zh" or "en". */
    private val language: String,
    private val listener: Listener,
) {
    interface Listener {
        fun onReady()
        fun onSubtitle(segment: Int, text: String, final: Boolean)
        fun onNoSound()
        fun onProblem(message: String, fatal: Boolean)
    }

    private class Line(val segment: Int, val text: String, val language: String, val final: Boolean)

    private val audio = ArrayBlockingQueue<FloatArray>(QUEUE_CHUNKS)
    private val lock = Object()
    private val finals = ArrayDeque<Line>()
    private var draft: Line? = null
    @Volatile private var running = true
    @Volatile private var source: AudioRecord? = null

    fun start() {
        thread(name = "recognize") { guarded("Speech recognition stopped") { recognizeLoop() } }
        thread(name = "translate") { guarded("Translation stopped") { translateLoop() } }
    }

    /** Starts reading [record], replacing any earlier source. [step] is its rate / 16 kHz. */
    fun listenTo(record: AudioRecord, step: Int) {
        source = record
        audio.clear()
        thread(name = "capture") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            guarded("Sound capture stopped") { captureLoop(record, step) }
        }
    }

    fun stop() {
        running = false
        source = null
        synchronized(lock) { lock.notifyAll() }
    }

    private fun guarded(message: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            Log.e(TAG, message, e)
            if (running) listener.onProblem(message, fatal = true)
        }
    }

    private fun captureLoop(record: AudioRecord, step: Int) {
        val pcm = ShortArray(CHUNK * step)
        var silent = 0
        var reported = false
        val player = context.getSystemService(AudioManager::class.java)
        try {
            record.startRecording()
            while (running && source === record) {
                val n = record.read(pcm, 0, pcm.size)
                if (n < 0) throw IllegalStateException("AudioRecord error $n")
                val chunk = FloatArray(n / step) { i ->
                    var sum = 0
                    for (k in 0 until step) sum += pcm[i * step + k]
                    sum / (32768f * step)
                }
                // Apps that block capture give digital silence, not an error. Only report it while
                // something is playing, and once per silent stretch.
                if (chunk.any { abs(it) > 1e-4f }) {
                    silent = 0
                    reported = false
                } else if (!player.isMusicActive) {
                    silent = 0
                } else if (!reported) {
                    silent += chunk.size
                    if (silent > RATE * NO_SOUND_SECONDS) { reported = true; listener.onNoSound() }
                }
                while (!audio.offer(chunk)) audio.poll()
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    private fun recognizeLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val pack = Packs.speech(context)
        val recognizer = OfflineRecognizer(
            config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = pack.model.path, language = language, useInverseTextNormalization = true,
                    ),
                    tokens = pack.tokens.path,
                    numThreads = 4,
                ),
            ),
        )
        val vad = Vad(
            context.assets,
            VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = "silero_vad.onnx", threshold = 0.4f, minSilenceDuration = 0.35f,
                    minSpeechDuration = 0.25f, windowSize = WINDOW, maxSpeechDuration = 8f,
                ),
                sampleRate = RATE,
            ),
        )
        try {
            listener.onReady()
            var segment = 0
            val open = FloatArray(RATE * 12)
            var openSize = 0
            var fresh = 0
            var interval = DRAFT_SAMPLES
            val lead = ArrayDeque<FloatArray>()
            val window = FloatArray(WINDOW)
            var filled = 0

            fun append(samples: FloatArray) {
                val n = minOf(samples.size, open.size - openSize)
                samples.copyInto(open, openSize, 0, n)
                openSize += n
            }

            while (running) {
                val chunk = audio.poll(200, TimeUnit.MILLISECONDS) ?: continue
                for (sample in chunk) {
                    window[filled++] = sample
                    if (filled < WINDOW) continue
                    filled = 0
                    val copy = window.copyOf()
                    vad.acceptWaveform(copy)
                    if (vad.isSpeechDetected()) {
                        if (openSize == 0) lead.forEach(::append)
                        append(copy)
                        fresh += WINDOW
                    } else {
                        openSize = 0
                        fresh = 0
                    }
                    lead.addLast(copy)
                    if (lead.size > LEAD_WINDOWS) lead.removeFirst()
                    while (!vad.empty()) {
                        val speech = vad.front().samples
                        vad.pop()
                        recognize(recognizer, speech, segment++, final = true)
                        openSize = 0
                        fresh = 0
                    }
                }
                // Skip drafts while audio is waiting, so a slow phone catches up.
                if (openSize > 0 && fresh >= interval && audio.size <= 3) {
                    val started = SystemClock.elapsedRealtime()
                    recognize(recognizer, open.copyOf(openSize), segment, final = false)
                    val took = (SystemClock.elapsedRealtime() - started).toInt()
                    interval = maxOf(DRAFT_SAMPLES, took * 2 * RATE / 1000)
                    fresh = 0
                }
            }
        } finally {
            vad.release()
            recognizer.release()
        }
    }

    private fun recognize(recognizer: OfflineRecognizer, samples: FloatArray, segment: Int, final: Boolean) {
        val started = SystemClock.elapsedRealtime()
        val stream = recognizer.createStream()
        val result = try {
            stream.acceptWaveform(samples, RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream)
        } finally {
            stream.release()
        }
        Log.d(TAG, "asr seg=$segment final=$final audio=${samples.size * 1000 / RATE}ms " +
            "took=${SystemClock.elapsedRealtime() - started}ms waiting=${audio.size}")
        if (!SubtitleState.hasWords(result.text)) return
        val code = SubtitleState.languageCode(result.lang, if (language == "auto") "en" else language)
        val line = Line(segment, SubtitleState.tidy(result.text, code), code, final)
        synchronized(lock) {
            if (final) {
                finals.addLast(line)
                draft = null
            } else {
                draft = line
            }
            lock.notifyAll()
        }
    }

    private fun translateLoop() {
        val translators = HashMap<String, Translator>()
        val warned = HashSet<String>()
        try {
            while (true) {
                val line = synchronized(lock) {
                    while (running && finals.isEmpty() && draft == null) lock.wait()
                    if (!running) return
                    finals.removeFirstOrNull() ?: draft.also { draft = null }
                } ?: continue
                if (line.language == "en") {
                    listener.onSubtitle(line.segment, line.text, line.final)
                    continue
                }
                val pack = Packs.translation(context, line.language)
                if (pack == null || !pack.installed) {
                    if (warned.add(line.language)) {
                        listener.onProblem("Download the ${pack?.title ?: line.language} pack in DubTxt", fatal = false)
                    }
                    continue
                }
                val translator = translators.getOrPut(line.language) {
                    Translation.getClient(
                        TranslatorOptions.Builder()
                            .setSourceLanguage(line.language)
                            .setTargetLanguage(TranslateLanguage.ENGLISH)
                            .build(),
                    )
                }
                val started = SystemClock.elapsedRealtime()
                val text = runCatching { Tasks.await(translator.translate(line.text), 10, TimeUnit.SECONDS) }
                    .onFailure { Log.w(TAG, "translate failed", it) }.getOrNull() ?: continue
                Log.d(TAG, "translate seg=${line.segment} took=${SystemClock.elapsedRealtime() - started}ms")
                if (SubtitleState.hasWords(text)) listener.onSubtitle(line.segment, text, line.final)
            }
        } finally {
            translators.values.forEach { it.close() }
        }
    }

    companion object {
        const val RATE = 16_000
        const val TAG = "DubTxt"
        private const val CHUNK = RATE / 10
        private const val QUEUE_CHUNKS = 150
        private const val WINDOW = 512
        private const val LEAD_WINDOWS = 12
        private const val DRAFT_SAMPLES = RATE * 6 / 10
        private const val NO_SOUND_SECONDS = 5
    }
}
