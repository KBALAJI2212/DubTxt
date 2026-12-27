package io.github.kbalaji2212.dubtxt

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock

/**
 * Tells when the user leaves the app they were watching, so subtitles that wait for the video do
 * not cover other apps. Home and Recents work without permission. With Usage access, which is
 * optional, any app change is noticed, and also the return. Only looks while [watching].
 */
class AppWatch(private val context: Context, private val onLeft: () -> Unit, private val onBack: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private var video: String? = null
    private var current: String? = null
    private var previous: String? = null
    private var changedAt = 0L
    private var leftAt = 0L
    private var readUntil = 0L
    private var away = false

    var watching = false
        set(value) {
            if (field == value) return
            field = value
            main.removeCallbacks(check)
            away = false
            if (value && allowed(context)) {
                readUntil = System.currentTimeMillis() - 3 * 60 * 60 * 1000
                current = null
                read()
                // Many apps pause because the user leaves, so the change can come before the pause.
                val justChanged = previous != null && System.currentTimeMillis() - changedAt < JUST_NOW
                video = if (justChanged) previous else current
                main.post(check)
            } else if (value && SystemClock.elapsedRealtime() - leftAt < JUST_NOW) {
                main.post { if (watching) left() }
            }
        }

    private val buttons = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.getStringExtra("reason") !in setOf("homekey", "recentapps")) return
            leftAt = SystemClock.elapsedRealtime()
            if (watching) left()
        }
    }

    init {
        @Suppress("DEPRECATION") val filter = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(buttons, filter, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(buttons, filter)
    }

    private val check = object : Runnable {
        override fun run() {
            read()
            if (video == null) video = current
            if (current != video) left() else if (away) { away = false; onBack() }
            main.postDelayed(this, INTERVAL)
        }
    }

    private fun left() { if (!away) { away = true; onLeft() } }

    private fun read() {
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(readUntil, now) ?: return
        readUntil = now - 500 // events can arrive a little late
        val event = UsageEvents.Event()
        while (events.getNextEvent(event)) {
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED || event.packageName == current) continue
            previous = current
            current = event.packageName
            changedAt = event.timeStamp
        }
    }

    fun stop() {
        watching = false
        context.unregisterReceiver(buttons)
    }

    companion object {
        private const val INTERVAL = 700L
        private const val JUST_NOW = 4_000L

        fun allowed(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION")
            val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
