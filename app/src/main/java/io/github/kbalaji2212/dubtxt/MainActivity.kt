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
    private lateinit var usageState: TextView
    /** Opened from the tile: go back to the video once DubTxt runs. */
    private var returnToVideo = false
    private class Row(val pack: Pack, val detail: TextView, val button: Button, val importPage: String?)
    private val rows = ArrayList<Row>()
    private var waitingForOverlay = false
    private var importing: FilePack? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Settings.prefs(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }

        startButton = Button(this).apply {
            textSize = 18f
            setOnClickListener { if (SubtitleService.running) SubtitleService.stop(this@MainActivity) else tryStart() }
        }
        page.addView(startButton, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(4) })
        status = TextView(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }
        page.addView(status)

        page.addView(Button(this).apply {
            text = "Subtitle history"
            setOnClickListener { showHistory() }
        }, LinearLayout.LayoutParams(-1, -2))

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
        page.addView(heading("Speech recognition"))
        page.addView(choice(SpeechModel.entries.map { it.title }, Settings.speechModel(this).ordinal) {
            prefs.edit().putString("speechModel", SpeechModel.entries[it].id).apply()
            render()
        })
        page.addView(heading("Translator"))
        page.addView(choice(Engine.entries.map { it.title }, Settings.engine(this).ordinal) {
            prefs.edit().putString("engine", Engine.entries[it].id).apply()
            render()
        })
        page.addView(heading("Subtitle style"))
        page.addView(choice(listOf("Live (while people talk)", "Full sentences (after they stop)"),
            if (Settings.live(this)) 0 else 1) {
            prefs.edit().putBoolean("live", it == 0).apply()
        })
        page.addView(section("Subtitle look"))
        val preview = TextView(this).apply { text = "– This is how your subtitles will look." }
        page.addView(android.widget.FrameLayout(this).apply {
            // A busy background shows how readable the text is over a video.
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF3B6FA0.toInt(), 0xFFE8D9B5.toInt(), 0xFF5B8C5A.toInt()))
            setPadding(dp(12), dp(24), dp(12), dp(24))
            addView(preview, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        fun <T> look(title: String, options: List<Pair<T, String>>, current: T, save: (android.content.SharedPreferences.Editor, T) -> Unit) {
            page.addView(heading(title))
            page.addView(choice(options.map { it.second }, options.indexOfFirst { it.first == current }) {
                prefs.edit().also { e -> save(e, options[it].first) }.apply()
                SubtitleLook.apply(preview)
            })
        }
        look("Text size", SubtitleLook.sizes, SubtitleLook.size(this)) { e, v -> e.putFloat("textSize", v) }
        look("Text colour", SubtitleLook.textColors, SubtitleLook.textColor(this)) { e, v -> e.putInt("textColor", v) }
        look("Background colour", SubtitleLook.backgrounds, SubtitleLook.background(this)) { e, v -> e.putInt("background", v) }
        look("Background strength", SubtitleLook.opacities, SubtitleLook.opacity(this)) { e, v -> e.putInt("opacity", v) }
        page.addView(note("Drag the subtitles to move them. Tap them to pin the last lines, and tap again to continue. Swipe them sideways to close them. They stay while the video is paused."))

        page.addView(section("Controls"))
        page.addView(CheckBox(this).apply {
            text = "Floating button over other apps"
            textSize = 16f
            isChecked = Control.bubble(context)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("controlBubble", on).apply() }
        })
        page.addView(note("Hold it for all actions. Drag it to move it."))
        page.addView(heading("Tapping the floating button"))
        page.addView(choice(Control.entries.map { it.title }, Control.bubbleTap(this).ordinal) {
            prefs.edit().putString("controlBubbleTap", Control.entries[it].id).apply()
        })
        page.addView(heading("Buttons in the notification (Android shows up to 3)"))
        for (control in Control.entries) page.addView(CheckBox(this).apply {
            text = control.title
            textSize = 16f
            isChecked = Control.inNotification(context, control)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("controlButton-${control.id}", on).apply() }
        })
        page.addView(heading("Quick Settings tile"))
        page.addView(note("Starts DubTxt from any app, then pauses and resumes it."))
        page.addView(Button(this).apply { text = "Add tile"; setOnClickListener { addTile() } }, LinearLayout.LayoutParams(-2, -2))
        page.addView(heading("Hide subtitles in other apps"))
        usageState = note("")
        page.addView(usageState)
        page.addView(Button(this).apply {
            text = "Usage access"
            setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }, LinearLayout.LayoutParams(-2, -2))

        page.addView(section("Downloads"))
        page.addView(note("Nothing downloads until you tap it. You need one speech model and one translator, or only Gemini Live."))
        page.addView(section("Speech recognition"))
        for (model in SpeechModel.entries) {
            page.addView(about(model.title, model.pros, model.cons, "${model.licence}. ${model.credit}"))
            page.addView(packRow(Packs.speech(this, model)))
        }
        page.addView(about("Speaker changes (optional)", "Puts a dash before the text when a different person starts talking.",
            "Can miss changes in short lines. Cannot separate people who talk at the same time.", "Apache 2.0. CAM++ by 3D-Speaker"))
        page.addView(packRow(Packs.speaker(this)))
        page.addView(section("Translators"))
        for (engine in Engine.entries) {
            page.addView(about(engine.title, engine.pros, engine.cons, engine.licence))
            if (engine.online) page.addView(keyRow())
            Packs.forEngine(this, engine).forEach { page.addView(packRow(it, engine.importPage)) }
        }

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(page)
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                android.content.ComponentName(this, SubtitleTile::class.java), getString(R.string.app_name),
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_subs), mainExecutor) {}
        } else {
            AlertDialog.Builder(this).setTitle("Add the tile")
                .setMessage("Pull the notification bar down fully, tap the edit button, and drag DubTxt to your tiles.")
                .setPositiveButton("OK", null).show()
        }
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
        usageState.text = if (AppWatch.allowed(this)) "On: paused subtitles hide in every other app, and return with the video."
            else "Home and Recents always hide paused subtitles. Allow Usage access to also hide them in every other app, and to bring them back when you return. DubTxt only checks which app is open while subtitles are waiting."
        if (intent?.action == ACTION_START) {
            intent.action = null
            returnToVideo = true
            // Installed packs are looked up in the background.
            if (!SubtitleService.running) startButton.postDelayed({ if (missing() == null) tryStart() else returnToVideo = false }, 300)
        }
    }

    override fun onPause() {
        SubtitleService.onRunningChange = {}
        Packs.all(this).forEach { it.onChange = {} }
        super.onPause()
    }

    /** Runs again after each permission until nothing is missing. */
    private fun tryStart() {
        if (missing() != null) return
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
            goBack()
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
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == 2) { SubtitleService.start(this, data); goBack() }
        if (requestCode == 3) data.data?.let { importing?.import(it) }
    }

    /** What still has to be done before starting, or null when ready. */
    private fun missing(): String? {
        val engine = Settings.engine(this)
        if (engine.online) return if (Settings.geminiKey(this).isBlank()) "Add your Gemini API key below first" else null
        val speech = Settings.speechModel(this)
        if (!Packs.speech(this, speech).installed) return "Download ${speech.title} below first"
        val language = Settings.language(this)
        if (language == "en") return null
        if (language == "auto") {
            return if (Packs.forEngine(this, engine).any { it.installed }) null else "Download ${engine.title} below first"
        }
        val pack = Packs.translation(this, engine, language)
            ?: return "${engine.title} cannot translate ${Engine.languageName(language)}. Choose another translator"
        return if (pack.installed) null else "Download ${engine.title} for ${Engine.languageName(language)} below first"
    }

    private fun render() {
        val running = SubtitleService.running
        val missing = missing()
        startButton.text = if (running) "Stop" else "Start subtitles"
        startButton.isEnabled = running || missing == null
        status.text = when {
            SubtitleService.userPaused -> "Paused. Resume from the notification, tile or floating button."
            running -> "Running. Open your video app."
            missing != null -> missing
            else -> "Ready"
        }
        var downloading = false
        for (row in rows) {
            val pack = row.pack; val detail = row.detail; val button = row.button; val importPage = row.importPage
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
                importPage != null -> "Import"
                else -> "Download"
            }
            button.isEnabled = if (pack.busy) pack.canCancel else !(pack.installed && running)
        }
        val keepOn = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (downloading) window.addFlags(keepOn) else window.clearFlags(keepOn)
    }

    private fun packRow(pack: Pack, importPage: String? = null): View {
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
                    importPage != null -> askImport(pack, importPage)
                    else -> pack.download()
                }
            }
        }
        rows += Row(pack, detail, button, importPage)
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

    private fun goBack() { if (returnToVideo) { returnToVideo = false; moveTaskToBack(true) } }

    private fun showHistory() {
        if (SubtitleHistory.isEmpty()) {
            Toast.makeText(this, "No subtitles yet", Toast.LENGTH_SHORT).show()
            return
        }
        val everything = SubtitleHistory.all()
        val text = TextView(this).apply {
            text = everything
            textSize = 16f
            setTextIsSelectable(true)
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        AlertDialog.Builder(this)
            .setTitle("Subtitle history")
            .setView(ScrollView(this).apply { addView(text); post { fullScroll(View.FOCUS_DOWN) } })
            .setPositiveButton("Close", null)
            .setNeutralButton("Share") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, everything), null))
            }
            .show()
    }

    /** For models whose licence the user has to accept on the maker's page. */
    private fun askImport(pack: Pack, page: String) {
        AlertDialog.Builder(this)
            .setTitle("Import this model")
            .setMessage("1. Open the model page, sign in to Hugging Face and accept the licence.\n" +
                "2. Under Files, download the file ending in .gguf (${pack.sizeMb} MB).\n3. Come back and choose that file.")
            .setPositiveButton("Choose file") { _, _ ->
                importing = pack as FilePack
                @Suppress("DEPRECATION") startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3,
                )
            }
            .setNeutralButton("Open page") { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page))) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun section(value: String) = TextView(this).apply {
        text = value
        textSize = 20f
        setPadding(0, dp(24), 0, 0)
    }

    private fun about(title: String, pros: String, cons: String, licence: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(context).apply {
            text = title
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(2))
        })
        addView(note("+ $pros\n– $cons\nLicence: $licence"))
    }

    private fun keyRow(): View {
        val state = TextView(this).apply { textSize = 16f }
        val button = Button(this)
        fun refresh() {
            val saved = Settings.geminiKey(this).isNotBlank()
            state.text = if (saved) "API key saved on this phone" else "No API key"
            button.text = if (saved) "Change" else "Add key"
        }
        button.setOnClickListener {
            val field = EditText(this).apply {
                hint = "Paste your key"
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            AlertDialog.Builder(this)
                .setTitle("Gemini API key")
                .setMessage("Create a key in Google AI Studio. It stays on this phone and is only sent to Google. Save an empty field to remove it.")
                .setView(field)
                .setPositiveButton("Save") { _, _ ->
                    Settings.prefs(this).edit().putString("geminiKey", field.text.toString().trim()).apply()
                    refresh()
                    render()
                }
                .setNeutralButton("Get a key") { _, _ ->
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        refresh()
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            addView(state, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button, LinearLayout.LayoutParams(dp(120), -2))
        }
    }

    private fun note(value: String) = TextView(this).apply { text = value; textSize = 13f }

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

    companion object { const val ACTION_START = "io.github.kbalaji2212.dubtxt.START" }
}
