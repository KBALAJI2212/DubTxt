package io.github.kbalaji2212.dubtxt

import android.annotation.SuppressLint
import android.app.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.util.Log

/** Keeps capture, recognition and the subtitle box alive while another app is on screen. */
class SubtitleService : Service(), SpeechPipeline.Listener {
    private val main = Handler(Looper.getMainLooper())
    private var state = SubtitleState(2)
    private var overlay: SubtitleOverlay? = null
    private var pipeline: SpeechPipeline? = null
    private var projection: MediaProjection? = null
    private var live = true

    private class Sentence(val segment: Int, val text: String, val newSpeaker: Boolean)
    private val waiting = ArrayDeque<Sentence>()
    private var showing = false

    // The video counts as paused when no app is playing, or when the sound stops completely.
    private var playing = true
    private var silent = false
    private var paused = false
    private var pinned = false
    /** The box closed by itself, so its lines are old. */
    private var stale = false
    /** The box shows subtitles, not a notice. */
    private var linesUp = false
    private var replaying = false
    private var shownAt = 0L
    private var tapAction: (() -> Unit)? = null
    /** The user left the video or swiped the box away, so it stays closed until the video plays again. */
    private var dismissed = false
    private var bubble: Bubble? = null
    private var appWatch: AppWatch? = null
    private val settingsWatch = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key?.startsWith("control") == true) showControls()
    }
    private val playerWatch = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            playing = isPlaying(configs)
            pauseChanged()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (pipeline != null) {
            Control.byId(intent.action)?.let(::control)
            return START_NOT_STICKY
        }
        if (Control.byId(intent.action) != null) { // a button from a session that has ended
            stopSelf()
            return START_NOT_STICKY
        }
        @Suppress("DEPRECATION")
        val consent = intent.getParcelableExtra<Intent>(EXTRA_CONSENT)
        try {
            begin(consent)
        } catch (e: Exception) {
            Log.e(SpeechPipeline.TAG, "start failed", e)
            onProblem("DubTxt could not start: ${e.message}", fatal = true)
        }
        return START_NOT_STICKY
    }

    private fun begin(consent: Intent?) {
        // The microphone type is always included so the user can switch to it mid-video.
        var type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        if (consent != null) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        startForeground(1, notification(), type)
        setRunning(true)

        live = Settings.live(this)
        state = SubtitleState(if (live) 2 else 1)
        SubtitleHistory.start()
        appWatch = AppWatch(this, onLeft = ::dismiss, onBack = { dismissed = false; if (paused && !userPaused) showLines() })
        showControls()
        Settings.prefs(this).registerOnSharedPreferenceChangeListener(settingsWatch)
        getSystemService(AudioManager::class.java).let {
            playing = isPlaying(it.activePlaybackConfigurations)
            it.registerAudioPlaybackCallback(playerWatch, main)
        }
        overlay = SubtitleOverlay(this).also {
            it.onHidden = { stale = true; linesUp = false }
            it.onTap = ::tapped
            it.onSwipe = ::dismiss
            it.show("Starting…", seconds = 30)
        }
        val speech = SpeechPipeline(this, Settings.language(this), live, Settings.speechModel(this), Settings.engine(this), this).also { pipeline = it }
        speech.start()
        if (consent == null) {
            useMicrophone()
        } else {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val granted = manager.getMediaProjection(Activity.RESULT_OK, consent)
                ?: throw IllegalStateException("screen sharing was not allowed")
            projection = granted
            granted.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { if (projection === granted) stopSelf() }
            }, main)
            val config = AudioPlaybackCaptureConfiguration.Builder(granted)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            openRecord { it.setAudioPlaybackCaptureConfig(config) }
        }
    }

    private fun useMicrophone() {
        openRecord { it.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION) }
    }

    /** Some phones refuse 16 kHz playback capture, so 48 kHz is the fallback. */
    @SuppressLint("MissingPermission") // MainActivity asks before starting the service.
    private fun openRecord(configure: (AudioRecord.Builder) -> Unit) {
        for (step in listOf(1, 3)) {
            val rate = SpeechPipeline.RATE * step
            val record = runCatching {
                AudioRecord.Builder()
                    .also(configure)
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build(),
                    )
                    .setBufferSizeInBytes(rate * 2)
                    .build()
            }.onFailure { Log.w(SpeechPipeline.TAG, "AudioRecord $rate Hz failed", it) }.getOrNull() ?: continue
            if (record.state == AudioRecord.STATE_INITIALIZED) {
                pipeline?.listenTo(record, step)
                return
            }
            record.release()
        }
        throw IllegalStateException("sound capture is not available")
    }

    override fun onReady() = ui { message("Listening…", 4) }

    /** Notices are not subtitles: they close by themselves, also while the video is paused. */
    private fun message(text: String, seconds: Int, onTap: (() -> Unit)? = null) {
        tapAction = onTap
        linesUp = false
        overlay?.show(text, seconds)
    }

    override fun onSubtitle(segment: Int, text: String, final: Boolean, newSpeaker: Boolean) = ui {
        if (final) SubtitleHistory.add(SubtitleState.marked(text, newSpeaker))
        if (replaying || userPaused) return@ui // late text from before the rewind
        if (live) {
            put(segment, text, final, newSpeaker)
        } else if (final) {
            waiting.addLast(Sentence(segment, text, newSpeaker))
            if (!showing) showNext()
        }
    }

    private fun put(segment: Int, text: String, final: Boolean, newSpeaker: Boolean) {
        if (stale && !paused) state.clear()
        if (!state.update(segment, text, final, newSpeaker)) return
        Log.d(SpeechPipeline.TAG, "show seg=$segment final=$final words=${text.split(' ').size} paused=$paused")
        if (!pinned) showLines()
    }

    private fun showLines() {
        if (state.text.isBlank() || dismissed || userPaused) return
        stale = false
        linesUp = true
        tapAction = null
        shownAt = SystemClock.elapsedRealtime()
        overlay?.show(state.text, if (paused) PAUSED_SECONDS else SUBTITLE_SECONDS)
        watchApps()
    }

    override fun onReplay(text: String?) = ui {
        Log.d(SpeechPipeline.TAG, "replay ${text?.length ?: "ended"}")
        if (!replaying && text != null) {
            state.clear()
            waiting.clear()
        }
        replaying = text != null
        if (text != null) {
            state.replay(text)
            if (!pinned) showLines()
        }
    }

    /** Gives each sentence time to be read before the next one replaces it. */
    private fun showNext() {
        val next = waiting.removeFirstOrNull()
        showing = next != null
        if (next == null) return
        put(next.segment, next.text, true, next.newSpeaker)
        if (paused) showNext() else main.postDelayed(readNext, SubtitleState.readingMs(next.text, waiting.size))
    }
    private val readNext = Runnable { showNext() }

    override fun onSilence(silent: Boolean) = ui {
        this.silent = silent
        pauseChanged()
    }

    /** While the video is paused nothing disappears, so there is time to read. */
    private fun pauseChanged() {
        val now = !playing || silent
        if (now == paused) return
        paused = now
        if (!paused) dismissed = false
        Log.d(SpeechPipeline.TAG, "paused=$paused playing=$playing silent=$silent")
        main.removeCallbacks(silenceOver)
        if (paused) {
            state.held = true
            // Also brings back a line that closed just before the pause.
            val recent = SystemClock.elapsedRealtime() - shownAt < 20_000
            if (recent && shownAt > 0 && !pinned && (linesUp || stale)) showLines()
            if (showing) { main.removeCallbacks(readNext); showNext() }
            // A silent scene is not a pause, so do not cover it forever.
            if (playing) main.postDelayed(silenceOver, 30_000)
        } else {
            state.held = false
            if (!pinned && linesUp) showLines()
        }
        watchApps()
    }
    private val silenceOver = Runnable { if (paused && playing && !pinned && linesUp) overlay?.show(state.text, 1) }

    /** Tapping pins the last lines, so they can be read while the video goes on. */
    private fun tapped() {
        tapAction?.let { it(); return }
        if (pinned) unpin() else pin()
    }

    private fun pin() {
        val lines = SubtitleHistory.last(6).ifBlank { state.text }
        if (lines.isBlank()) { message("No subtitles yet", 3); return }
        pinned = true
        tapAction = null
        overlay?.show(lines, PAUSED_SECONDS, pinned = true)
        watchApps()
    }

    private fun unpin() {
        pinned = false
        overlay?.dismiss()
        showLines()
        watchApps()
    }

    /** Closes the box. While the video plays, the next subtitle opens it again. */
    private fun dismiss() {
        Log.d(SpeechPipeline.TAG, "dismissed")
        pinned = false
        linesUp = false
        stale = true
        dismissed = paused
        overlay?.dismiss()
    }

    /** Only boxes that wait for the user can end up over another app. */
    private fun watchApps() { appWatch?.watching = (paused && !userPaused && shownAt > 0) || pinned }

    private fun control(control: Control) {
        when (control) {
            Control.PAUSE -> {
                userPaused = !userPaused
                pipeline?.suspended = userPaused
                waiting.clear()
                if (userPaused) { dismiss(); dismissed = false } else { state.clear(); message("Listening…", 3) }
                watchApps()
                showControls()
                onRunningChange()
            }
            Control.LINES -> if (pinned) unpin() else pin()
            Control.OPEN -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Control.STOP -> stopSelf()
        }
    }

    /** Applies the chosen controls and shows whether DubTxt is paused. */
    private fun showControls() {
        if (Control.bubble(this)) {
            val button = bubble ?: Bubble(this, ::control).also { bubble = it }
            button.update(userPaused)
        } else {
            bubble?.remove()
            bubble = null
        }
        getSystemService(NotificationManager::class.java).notify(1, notification())
        TileService.requestListeningState(this, ComponentName(this, SubtitleTile::class.java))
    }

    private fun isPlaying(configs: List<AudioPlaybackConfiguration>) = configs.any {
        it.audioAttributes.usage in setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)
    }

    override fun onNoSound() = ui {
        if (projection != null) {
            message("No sound received. This app may block capture.\nPlaying on speaker? Tap here to use the microphone.", 15) {
                message("Using the microphone…", 4)
                runCatching { useMicrophone() }
                    .onFailure { onProblem("The microphone is not available", fatal = false) }
            }
        }
    }

    override fun onProblem(message: String, fatal: Boolean) = ui {
        message(message, 8)
        if (fatal) {
            if (overlay == null) stopSelf() else main.postDelayed({ stopSelf() }, 6000)
        }
    }

    private fun ui(block: () -> Unit) { main.post(block) }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.fitScreen()
        bubble?.fitScreen()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        Settings.prefs(this).unregisterOnSharedPreferenceChangeListener(settingsWatch)
        appWatch?.stop()
        appWatch = null
        bubble?.remove()
        bubble = null
        userPaused = false
        getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(playerWatch)
        pipeline?.stop()
        pipeline = null
        val held = projection
        projection = null
        held?.stop()
        overlay?.remove()
        overlay = null
        setRunning(false)
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("subs", "Subtitles running", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, "subs")
            .setSmallIcon(R.drawable.ic_subs)
            .setContentTitle(if (userPaused) "DubTxt is paused" else "DubTxt is running")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        for (control in Control.entries) {
            if (!Control.inNotification(this, control)) continue
            val press = if (control == Control.OPEN) open else PendingIntent.getService(
                this, 0, Intent(this, SubtitleService::class.java).setAction(control.id), PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(Notification.Action.Builder(null, control.label(userPaused), press).build())
        }
        return builder.build()
    }

    companion object {
        private const val SUBTITLE_SECONDS = 6
        /** Long enough to read, but a forgotten box closes. */
        private const val PAUSED_SECONDS = 180
        private const val EXTRA_CONSENT = "consent"
        var running = false; private set
        /** Paused by the user, with everything ready to continue. */
        var userPaused = false; private set
        var onRunningChange: () -> Unit = {}

        private fun setRunning(value: Boolean) { running = value; onRunningChange() }

        /** [consent] is the screen-sharing permission; null means use the microphone. */
        fun start(context: Context, consent: Intent?) {
            context.startForegroundService(
                Intent(context, SubtitleService::class.java).putExtra(EXTRA_CONSENT, consent),
            )
        }

        fun send(context: Context, control: Control) {
            context.startService(Intent(context, SubtitleService::class.java).setAction(control.id))
        }

        fun stop(context: Context) { context.stopService(Intent(context, SubtitleService::class.java)) }
    }
}
