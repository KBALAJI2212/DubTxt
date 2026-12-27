package io.github.kbalaji2212.dubtxt

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*

class MainActivity : Activity() {
    private lateinit var startButton: Button
    private lateinit var status: TextView
    private class Row(val pack: Pack, val detail: TextView, val button: Button)
    private val rows = ArrayList<Row>()
    private var waitingForOverlay = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Settings.prefs(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }

        page.addView(heading("Video language"))
        page.addView(choice(Settings.languages.map { it.second },
            Settings.languages.indexOfFirst { it.first == Settings.language(this) }) {
            prefs.edit().putString("language", Settings.languages[it].first).apply()
            render()
        })
        page.addView(heading("Listen to"))
        page.addView(choice(listOf("Phone audio (works with headphones)", "Microphone (video on speaker)"),
            if (Settings.microphone(this)) 1 else 0) {
            prefs.edit().putBoolean("microphone", it == 1).apply()
        })
        page.addView(heading("Subtitle size"))
        page.addView(choice(Settings.sizes.map { it.second },
            Settings.sizes.indexOfFirst { it.first == Settings.textSize(this) }) {
            prefs.edit().putFloat("textSize", Settings.sizes[it].first).apply()
        })

        startButton = Button(this).apply {
            textSize = 18f
            setOnClickListener { if (SubtitleService.running) SubtitleService.stop(this@MainActivity) else tryStart() }
        }
        page.addView(startButton, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(20) })
        status = TextView(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }
        page.addView(status)

        page.addView(heading("Downloads"))
        Packs.all(this).forEach { page.addView(packRow(it)) }
        page.addView(TextView(this).apply {
            text = "Speech model: SenseVoice by FunAudioLLM (Alibaba), run with sherpa-onnx.\nTranslation: Google ML Kit."
            textSize = 12f
            setPadding(0, dp(16), 0, 0)
        })

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(page)
        })
    }

    override fun onResume() {
        super.onResume()
        SubtitleService.onRunningChange = ::render
        Packs.all(this).forEach { it.onChange = ::render; it.refresh() }
        render()
        if (waitingForOverlay) {
            waitingForOverlay = false
            if (android.provider.Settings.canDrawOverlays(this)) tryStart()
        }
    }

    override fun onPause() {
        SubtitleService.onRunningChange = {}
        Packs.all(this).forEach { it.onChange = {} }
        super.onPause()
    }

    /** Runs again after each permission until nothing is missing. */
    private fun tryStart() {
        if (missingPack() != null) return
        if (!android.provider.Settings.canDrawOverlays(this)) {
            waitingForOverlay = true
            Toast.makeText(this, "Allow DubTxt to appear on top, then come back", Toast.LENGTH_LONG).show()
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            val wanted = arrayListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
            requestPermissions(wanted.toTypedArray(), 1)
            return
        }
        if (Settings.microphone(this)) {
            SubtitleService.start(this, null)
            return
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        val request = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else manager.createScreenCaptureIntent()
        @Suppress("DEPRECATION") startActivityForResult(request, 2)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) tryStart()
        else Toast.makeText(this, "Audio permission is needed to hear the video", Toast.LENGTH_LONG).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK && data != null) SubtitleService.start(this, data)
    }

    private fun missingPack(): Pack? {
        val speech = Packs.speech(this)
        if (!speech.installed) return speech
        val language = Settings.language(this)
        if (language == "auto") {
            return Packs.all(this).filterIsInstance<TranslationPack>().let { all ->
                if (all.any { it.installed }) null else all.first()
            }
        }
        return Packs.translation(this, language)?.takeIf { !it.installed }
    }

    private fun render() {
        val running = SubtitleService.running
        val missing = missingPack()
        startButton.text = if (running) "Stop" else "Start subtitles"
        startButton.isEnabled = running || missing == null
        status.text = when {
            running -> "Running. Open your video app."
            missing != null -> "Download below first: ${missing.title}"
            else -> "Ready"
        }
        var downloading = false
        for ((pack, detail, button) in rows.map { Triple(it.pack, it.detail, it.button) }) {
            downloading = downloading || pack.busy
            detail.text = when {
                pack.busy && pack.progress >= 0 -> "Downloading ${pack.progress}%"
                pack.busy -> "Downloading…"
                pack.error != null -> pack.error
                pack.installed -> "Downloaded, about ${pack.sizeMb} MB"
                else -> "About ${pack.sizeMb} MB"
            }
            button.text = when {
                pack.busy && pack.canCancel -> "Pause"
                pack.installed -> "Delete"
                else -> "Download"
            }
            button.isEnabled = if (pack.busy) pack.canCancel else !(pack.installed && running)
        }
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (downloading) window.addFlags(keepOn) else window.clearFlags(keepOn)
    }

    private fun packRow(pack: Pack): View {
        val detail = TextView(this)
        val button = Button(this).apply {
            setOnClickListener {
                when {
                    pack.busy -> pack.cancel()
                    pack.installed -> AlertDialog.Builder(this@MainActivity)
                        .setMessage("Delete ${pack.title}? You can download it again later.")
                        .setPositiveButton("Delete") { _, _ -> pack.delete() }
                        .setNegativeButton("Cancel", null)
                        .show()
                    else -> pack.download()
                }
            }
        }
        rows += Row(pack, detail, button)
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { this.text = pack.title; textSize = 16f })
            addView(detail)
        }
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button, LinearLayout.LayoutParams(dp(120), -2))
        }
    }

    private fun heading(value: String) = TextView(this).apply {
        text = value
        textSize = 14f
        setPadding(0, dp(18), 0, dp(4))
    }

    private fun choice(labels: List<String>, selected: Int, onPick: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, labels)
        setSelection(selected.coerceAtLeast(0))
        minimumHeight = dp(48)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = onPick(position)
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
