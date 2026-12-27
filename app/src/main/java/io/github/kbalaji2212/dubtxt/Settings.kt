package io.github.kbalaji2212.dubtxt

import android.content.Context

object Settings {
    val languages = listOf(
        "ko" to "Korean", "ja" to "Japanese", "zh" to "Chinese", "en" to "English", "auto" to "Detect automatically",
    )

    fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)!!
    fun language(context: Context) = prefs(context).getString("language", "ko")!!
    fun microphone(context: Context) = prefs(context).getBoolean("microphone", false)
    fun engine(context: Context) = Engine.byId(prefs(context).getString("engine", null) ?: Engine.MLKIT.id)
    fun speechModel(context: Context) = SpeechModel.byId(prefs(context).getString("speechModel", null))
    /** Show text while people talk, or wait for whole sentences. */
    fun live(context: Context) = prefs(context).getBoolean("live", true)
    fun geminiKey(context: Context) = prefs(context).getString("geminiKey", "")!!
    /** Debug builds can point this at a test server on the computer. */
    fun geminiUrl(context: Context): String =
        prefs(context).getString("geminiUrl", null).takeIf { BuildConfig.DEBUG } ?: GeminiLive.URL
}
