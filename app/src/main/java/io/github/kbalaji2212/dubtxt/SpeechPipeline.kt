package io.github.kbalaji2212.dubtxt

import android.content.Context
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Three threads: capture -> recognize -> translate. A slow phone only makes early text rarer;
 * finished sentences always go first. With an online [engine], one thread sends the sound to a
 * server instead of the last two.
 */
class SpeechPipeline(
    private val context: Context,
    /** "auto", "ko", "ja", "zh" or "en". */
    private val language: String,
    /** Show the certain part of a sentence while it is spoken, or wait for whole sentences. */
    private val live: Boolean,
    private val speech: SpeechModel,
    engine: Engine,
    private val listener: Listener,
) {
    interface Listener {
        fun onReady()
        fun onSubtitle(segment: Int, text: String, final: Boolean, newSpeaker: Boolean)
        fun onNoSound()
        /** The sound stopped completely, or came back. */
        fun onSilence(silent: Boolean)
        /** The video was rewound: a subtitle from before for the current sound, or null when that ends. */
        fun onReplay(text: String?)
        fun onProblem(message: String, fatal: Boolean)
    }

    private class Line(val segment: Int, val text: String, val language: String, val final: Boolean, val newSpeaker: Boolean, val start: Int, val end: Int)

    /** New sound, and its place in [memory]. No samples means: forget the open sentence, the video jumped. */
    private class Sound(val samples: FloatArray?, val at: Int)

    private val audio = ArrayBlockingQueue<Sound>(QUEUE_CHUNKS)
    private val memory = AudioMemory { listener.onReplay(it?.text) }
    private val lock = Object()
    /** Changes when an online translator fails and one on the phone takes over. */
    @Volatile private var engine = engine
    private var firstSegment = 0
    private val finals = ArrayDeque<Line>()
    private var draft: Line? = null
    @Volatile private var running = true
    @Volatile private var source: AudioRecord? = null
    /** The user paused DubTxt: sound is thrown away, so nothing is recognized or sent. */
    @Volatile var suspended = false

    fun start() {
        if (engine.online) thread(name = "online") { guarded("Online translation stopped") { onlineLoop() } }
        else startOnPhone()
    }

    private fun startOnPhone() {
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
        var quiet = 0
        var skipping = false
        val player = context.getSystemService(AudioManager::class.java)
        try {
            record.startRecording()
            while (running && source === record) {
                val n = record.read(pcm, 0, pcm.size)
                if (n < 0) throw IllegalStateException("AudioRecord error $n")
                if (suspended) {
                    if (!skipping) { skipping = true; audio.clear(); audio.offer(Sound(null, memory.now)) }
                    continue
                }
                skipping = false
                val chunk = FloatArray(n / step) { i ->
                    var sum = 0
                    for (k in 0 until step) sum += pcm[i * step + k]
                    sum / (32768f * step)
                }
                val sound = chunk.any { abs(it) > 1e-4f }
                if (sound && quiet >= PAUSE_SAMPLES) listener.onSilence(false)
                val before = quiet
                quiet = if (sound) 0 else minOf(quiet + chunk.size, PAUSE_SAMPLES)
                if (before < PAUSE_SAMPLES && quiet >= PAUSE_SAMPLES) listener.onSilence(true)
                // Apps that block capture give digital silence, not an error. Only report it while
                // something is playing, and once per silent stretch.
                if (sound) {
                    silent = 0
                    reported = false
                } else if (!player.isMusicActive) {
                    silent = 0
                } else if (!reported) {
                    silent += chunk.size
                    if (silent > RATE * NO_SOUND_SECONDS) { reported = true; listener.onNoSound() }
                }
                val replaying = memory.replaying
                if (!memory.hear(chunk)) {
                    while (!audio.offer(Sound(chunk, memory.now))) audio.poll()
                } else if (!replaying) {
                    audio.clear()
                    audio.offer(Sound(null, memory.now))
                }
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    private fun recognizeLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val recognizer = speech.open(context, language)
        val speakers = Packs.speaker(context).takeIf { it.installed }?.let(::SpeakerWatch)
        fun newVad() = Vad(
            context.assets,
            VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = "silero_vad.onnx", threshold = 0.4f, minSpeechDuration = 0.25f, windowSize = WINDOW,
                    // Measured: cutting even sooner makes the translation worse.
                    minSilenceDuration = if (live) 0.35f else 0.5f,
                    maxSpeechDuration = if (live) 6f else 10f,
                ),
                sampleRate = RATE,
            ),
        )
        var vad = newVad()
        try {
            listener.onReady()
            var segment = firstSegment
            var open = false
            var openSamples = 0
            var fresh = 0
            var interval = DRAFT_SAMPLES
            var newSpeaker: Boolean? = null
            val voice = ArrayDeque<FloatArray>()
            val lead = ArrayDeque<FloatArray>()
            val window = FloatArray(WINDOW)
            var filled = 0

            fun add(samples: FloatArray) {
                recognizer.add(samples)
                if (speakers != null) voice.addLast(samples)
                openSamples += samples.size
            }
            var openedAt = 0
            fun ended() { open = false; openSamples = 0; fresh = 0; newSpeaker = null; voice.clear() }

            while (running) {
                val sound = audio.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (sound.samples == null) {
                    recognizer.cancel()
                    // Its reset() keeps old positions, which cuts the wrong audio afterwards.
                    vad.release()
                    vad = newVad()
                    lead.clear()
                    filled = 0
                    ended()
                    synchronized(lock) { draft = null }
                    continue
                }
                for (sample in sound.samples) {
                    window[filled++] = sample
                    if (filled < WINDOW) continue
                    filled = 0
                    val copy = window.copyOf()
                    vad.acceptWaveform(copy)
                    if (vad.isSpeechDetected()) {
                        if (!open) { open = true; openedAt = maxOf(0, sound.at - LEAD_PRINTS); lead.forEach(::add) }
                        add(copy)
                        fresh += WINDOW
                    }
                    lead.addLast(copy)
                    if (lead.size > LEAD_WINDOWS) lead.removeFirst()
                    while (!vad.empty()) {
                        val samples = vad.front().samples
                        vad.pop()
                        val changed = speakers?.changed(samples, remember = true)
                        report(segment++, final = true, newSpeaker ?: changed ?: false, samples.size, openedAt, sound.at - PAUSE_PRINTS) { recognizer.finish(samples) }
                        ended()
                    }
                    if (open && !vad.isSpeechDetected()) { recognizer.cancel(); ended() }
                }
                // Skip early text while audio is waiting, so a slow phone catches up.
                if (live && !engine.slow && openSamples >= RATE && fresh >= interval && audio.size <= 3) {
                    val started = SystemClock.elapsedRealtime()
                    if (speakers != null && newSpeaker == null && openSamples >= RATE * 3 / 2) {
                        newSpeaker = speakers.changed(join(voice), remember = false)
                    }
                    report(segment, final = false, newSpeaker ?: false, openSamples, openedAt, sound.at) { recognizer.draft() }
                    interval = maxOf(DRAFT_SAMPLES, (SystemClock.elapsedRealtime() - started).toInt() * 2 * RATE / 1000)
                    fresh = 0
                }
            }
        } finally {
            vad.release()
            recognizer.close()
            speakers?.close()
        }
    }

    private fun join(parts: Collection<FloatArray>): FloatArray {
        val all = FloatArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) { p.copyInto(all, at); at += p.size }
        return all
    }

    private fun report(
        segment: Int, final: Boolean, newSpeaker: Boolean, samples: Int, start: Int, end: Int, read: () -> Heard,
    ) {
        val started = SystemClock.elapsedRealtime()
        val heard = read()
        Log.d(TAG, "asr seg=$segment final=$final audio=${samples * 1000 / RATE}ms " +
            "took=${SystemClock.elapsedRealtime() - started}ms waiting=${audio.size} newSpeaker=$newSpeaker")
        if (!SubtitleState.hasWords(heard.text)) return
        val code = SubtitleState.languageCode(heard.language, if (language == "auto") SubtitleState.languageOf(heard.text) else language)
        val line = Line(segment, SubtitleState.tidy(heard.text, code), code, final, newSpeaker, start, end)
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
        val translators = HashMap<String, TextTranslator>()
        val warned = HashSet<String>()
        val stable = StableText()
        fun show(line: Line, text: String) {
            if (line.final) stable.reset()
            val certain = if (line.final) text else stable.draft(text) ?: return
            if (!SubtitleState.hasWords(certain)) return
            if (line.final) memory.add(line.start, line.end, SubtitleState.marked(certain, line.newSpeaker))
            listener.onSubtitle(line.segment, certain, line.final, line.newSpeaker)
        }
        fun ready(engine: Engine, language: String) = Packs.translation(context, engine, language)?.installed == true
        fun open(engine: Engine, language: String): TextTranslator {
            // One large model at a time: close the others before loading.
            val key = "${engine.id}-$language"
            return translators[key] ?: run {
                if (engine != Engine.MLKIT) {
                    translators.keys.filter { !it.startsWith(Engine.MLKIT.id) }.forEach { translators.remove(it)?.close() }
                }
                engine.open(context, language).also { translators[key] = it }
            }
        }
        try {
            // Load before the first sentence, so it does not have to wait.
            if (language in engine.languages && ready(engine, language)) open(engine, language)
            while (true) {
                var behind = 0
                val line = synchronized(lock) {
                    while (running && finals.isEmpty() && draft == null) lock.wait()
                    if (!running) return
                    val next = finals.removeFirstOrNull() ?: draft.also { draft = null }
                    behind = finals.size
                    next
                } ?: continue
                if (line.language == "en") {
                    show(line, line.text)
                    continue
                }
                // ML Kit fills in when a slow translator falls behind or cannot do this language.
                val chosen = when {
                    !ready(engine, line.language) -> Engine.MLKIT
                    engine.slow && behind > 0 && ready(Engine.MLKIT, line.language) -> Engine.MLKIT
                    else -> engine
                }
                if (!ready(chosen, line.language)) {
                    if (warned.add(line.language)) {
                        listener.onProblem("Download a ${Engine.languageName(line.language)} translator in DubTxt", fatal = false)
                    }
                    continue
                }
                val started = SystemClock.elapsedRealtime()
                val text = runCatching {
                    val translator = open(chosen, line.language)
                    if (line.final) translator.translate(line.text) else translator.extend(line.text, stable.text)
                }
                    .onFailure { Log.w(TAG, "translate failed", it) }.getOrNull() ?: continue
                Log.d(TAG, "translate seg=${line.segment} engine=${chosen.id} took=${SystemClock.elapsedRealtime() - started}ms waiting=$behind")
                show(line, text)
            }
        } finally {
            translators.values.forEach { it.close() }
        }
    }

    /** The best translator that is ready on the phone, for when the online one fails. */
    private fun backup(): Engine? {
        if (!Packs.speech(context, speech).installed) return null
        val order = listOf(Engine.QUICKMT, Engine.VOXNEXUS, Engine.LFM2, Engine.MLKIT, Engine.HYMT3, Engine.HYMT2)
        return order.firstOrNull { candidate ->
            val languages = if (language == "auto" || language == "en") candidate.languages else listOf(language)
            languages.any { Packs.translation(context, candidate, it)?.installed == true }
        }
    }

    /** Sends sound to the server and shows its text as it arrives. */
    private fun onlineLoop() {
        var lineSegment = -1
        var lineStart = 0
        val text = OnlineText { segment, line, final ->
            // The server answers a few seconds late, so the words belong to earlier sound.
            if (segment != lineSegment) { lineSegment = segment; lineStart = maxOf(0, memory.now - ONLINE_DELAY) }
            if (final) memory.add(lineStart, maxOf(lineStart + 1, memory.now - ONLINE_DELAY / 2), SubtitleState.marked(line, false))
            listener.onSubtitle(segment, line, final, false)
        }
        var active: GeminiLive? = null
        var failures = 0
        var problem: String? = null
        val events = object : GeminiLive.Events {
            override fun onText(session: GeminiLive, text: String) = synchronized(lock) { failures = 0; addText(text) }
            fun addText(value: String) = text.add(value, SystemClock.elapsedRealtime())
            override fun onEnding(session: GeminiLive) = synchronized(lock) { if (active === session) active = null }
            override fun onClosed(session: GeminiLive, reason: String) = synchronized(lock) {
                if (active === session) { active = null; failures++; problem = reason }
            }
        }
        val key = Settings.geminiKey(context)
        val url = Settings.geminiUrl(context)
        listener.onReady()
        var quiet = 0
        try {
            while (running) {
                val chunk = audio.poll(200, TimeUnit.MILLISECONDS)?.samples
                synchronized(lock) { text.tick(SystemClock.elapsedRealtime()) }
                if (chunk == null) continue
                // Silence is not sent for long: it would use up the free limit for nothing.
                quiet = if (chunk.any { abs(it) > 1e-4f }) 0 else quiet + chunk.size
                if (quiet > RATE * 3) continue
                var current = synchronized(lock) { active }
                if (current == null) {
                    val reason = synchronized(lock) { problem.also { problem = null } }
                    if (reason != null) {
                        val permanent = GeminiLive.permanentProblem(reason)
                        if (permanent != null || failures >= 5) {
                            val why = permanent ?: "Could not connect to Gemini. Check your internet"
                            val backup = backup()
                            if (backup == null) {
                                listener.onProblem(why, fatal = true)
                            } else {
                                listener.onProblem("$why\nContinuing with ${backup.title} on this phone", fatal = false)
                                synchronized(lock) { firstSegment = text.segment + 1 }
                                engine = backup
                                startOnPhone()
                            }
                            return
                        }
                        Thread.sleep(500L * failures * failures)
                    }
                    current = GeminiLive(url, key, events)
                    synchronized(lock) { active = current }
                }
                val deadline = SystemClock.elapsedRealtime() + 12_000
                while (running && !current.ready && synchronized(lock) { active === current } && SystemClock.elapsedRealtime() < deadline) {
                    Thread.sleep(20)
                }
                if (current.ready) current.send(chunk)
            }
        } finally {
            synchronized(lock) { active }?.close()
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
        // In sound prints of 16 ms: the lead-in kept before speech, and the pause that ends it.
        private const val LEAD_PRINTS = LEAD_WINDOWS * WINDOW / AudioMemory.HOP
        private const val PAUSE_PRINTS = 22
        private const val ONLINE_DELAY = 125
        private const val PAUSE_SAMPLES = RATE * 8 / 10
        private const val NO_SOUND_SECONDS = 5
    }
}
