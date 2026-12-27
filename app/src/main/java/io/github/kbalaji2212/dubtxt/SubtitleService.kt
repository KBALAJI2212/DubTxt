package io.github.kbalaji2212.dubtxt

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/** Keeps capture, recognition and the subtitle box alive while another app is on screen. */
class SubtitleService : Service(), SpeechPipeline.Listener {
    private val main = Handler(Looper.getMainLooper())
    private val state = SubtitleState()
    private var overlay: SubtitleOverlay? = null
    private var pipeline: SpeechPipeline? = null
    private var projection: MediaProjection? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (pipeline != null) return START_NOT_STICKY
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

        overlay = SubtitleOverlay(this, Settings.textSize(this)).also {
            it.onHidden = state::clear
            it.show("Loading speech recognition…", seconds = 30)
        }
        val speech = SpeechPipeline(this, Settings.language(this), this).also { pipeline = it }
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

    override fun onReady() = ui { overlay?.show("Listening…", seconds = 4) }

    override fun onSubtitle(segment: Int, text: String, final: Boolean) = ui {
        state.update(segment, text, final)?.let { overlay?.show(it) }
    }

    override fun onNoSound() = ui {
        if (projection != null) {
            overlay?.show(
                "No sound received. This app may block capture.\nPlaying on speaker? Tap here to use the microphone.",
                seconds = 15,
            ) {
                overlay?.show("Using the microphone…", seconds = 4)
                runCatching { useMicrophone() }
                    .onFailure { onProblem("The microphone is not available", fatal = false) }
            }
        }
    }

    override fun onProblem(message: String, fatal: Boolean) = ui {
        overlay?.show(message, seconds = 8)
        if (fatal) {
            if (overlay == null) stopSelf() else main.postDelayed({ stopSelf() }, 6000)
        }
    }

    private fun ui(block: () -> Unit) { main.post(block) }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.fitScreen()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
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
        val stop = PendingIntent.getService(
            this, 0, Intent(this, SubtitleService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, "subs")
            .setSmallIcon(R.drawable.ic_subs)
            .setContentTitle("DubTxt is running")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val ACTION_STOP = "stop"
        private const val EXTRA_CONSENT = "consent"
        var running = false; private set
        var onRunningChange: () -> Unit = {}

        private fun setRunning(value: Boolean) { running = value; onRunningChange() }

        /** [consent] is the screen-sharing permission; null means use the microphone. */
        fun start(context: Context, consent: Intent?) {
            context.startForegroundService(
                Intent(context, SubtitleService::class.java).putExtra(EXTRA_CONSENT, consent),
            )
        }

        fun stop(context: Context) { context.stopService(Intent(context, SubtitleService::class.java)) }
    }
}
