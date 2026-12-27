package io.github.kbalaji2212.dubtxt

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * Developer tool: translates files/segs.json ({"ko/x": [{"seg": ["…"]}]}) with one engine and writes
 * files/<engine>.json with the text and time per sentence, so changes can be scored on a computer.
 * adb shell am start -n <app>/<this class> --es engine quickmt
 */
class TranslateFileActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val engine = Engine.byId(intent.getStringExtra("engine") ?: "mlkit")
        thread {
            runCatching {
                val dir = getExternalFilesDir(null)
                val input = JSONObject(File(dir, "segs.json").readText())
                val output = JSONObject()
                for (key in input.keys()) {
                    val language = key.substringBefore('/')
                    if (language !in engine.languages) continue
                    val opening = SystemClock.elapsedRealtime()
                    engine.open(this, language).use { translator ->
                        val rows = input.getJSONArray(key)
                        val lines = JSONArray()
                        val times = JSONArray()
                        output.put("$key/load", SystemClock.elapsedRealtime() - opening)
                        for (i in 0 until rows.length()) {
                            val parts = rows.getJSONObject(i).getJSONArray("seg")
                            lines.put((0 until parts.length()).joinToString(" ") {
                                val started = SystemClock.elapsedRealtime()
                                translator.translate(parts.getString(it)).also { times.put(SystemClock.elapsedRealtime() - started) }
                            })
                        }
                        output.put(key, lines)
                        output.put("$key/ms", times)
                    }
                }
                File(dir, "${engine.id}.json").writeText(output.toString())
            }.onFailure { Log.e("DubTxt", "translate file failed", it) }
            Log.i("DubTxt", "translate file done ${engine.id}")
            finish()
        }
    }
}
