package io.github.kbalaji2212.dubtxt

import android.content.Context

object Settings {
    val languages = listOf(
        "ko" to "Korean", "ja" to "Japanese", "zh" to "Chinese", "en" to "English", "auto" to "Detect automatically",
    )
    val sizes = listOf(15f to "Small", 19f to "Medium", 24f to "Large")

    fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)!!
    fun language(context: Context) = prefs(context).getString("language", "ko")!!
    fun microphone(context: Context) = prefs(context).getBoolean("microphone", false)
    fun textSize(context: Context) = prefs(context).getFloat("textSize", 19f)
}
