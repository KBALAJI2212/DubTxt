package io.github.kbalaji2212.dubtxt

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** What the notification buttons and the floating button can do. */
enum class Control(val id: String, val title: String) {
    PAUSE("pause", "Pause or resume"),
    LINES("lines", "Show last lines"),
    OPEN("open", "Open DubTxt"),
    STOP("stop", "Stop");

    /** The label for a button, which depends on what is going on now. */
    fun label(paused: Boolean) = if (this == PAUSE) (if (paused) "Resume" else "Pause") else title

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
        fun bubble(context: Context) = Settings.prefs(context).getBoolean("controlBubble", false)
        fun bubbleTap(context: Context) = byId(Settings.prefs(context).getString("controlBubbleTap", null)) ?: PAUSE
        fun inNotification(context: Context, control: Control) =
            Settings.prefs(context).getBoolean("controlButton-${control.id}", control != OPEN)
    }
}

/** The floating button: tap for the chosen action, hold for all of them, drag to move. Main thread only. */
@SuppressLint("ClickableViewAccessibility")
class Bubble(private val context: Context, private val run: (Control) -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val prefs = Settings.prefs(context)
    private val density = context.resources.displayMetrics.density
    private val size = (46 * density).toInt()
    private var menu: View? = null
    private var paused = false

    private val button = ImageView(context).apply {
        setImageResource(R.drawable.ic_subs)
        contentDescription = "DubTxt controls"
        val p = (11 * density).toInt()
        setPadding(p, p, p, p)
    }
    private val params = window(size, size).apply { gravity = Gravity.TOP or Gravity.START }

    init {
        place()
        update(false)
        windows.addView(button, params)
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f; var downY = 0f; var fromX = 0; var fromY = 0
        var dragged = false; var held = false
        val hold = Runnable { held = true; openMenu() }
        button.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; fromX = params.x; fromY = params.y; dragged = false; held = false
                    button.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!held && (abs(dx) > slop || abs(dy) > slop)) { dragged = true; button.removeCallbacks(hold) }
                    if (dragged) {
                        params.x = (fromX + dx.toInt()).coerceIn(0, width() - size)
                        params.y = (fromY + dy.toInt()).coerceIn(0, height() - size)
                        windows.updateViewLayout(button, params)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    button.removeCallbacks(hold)
                    if (dragged) {
                        // Rests at the nearer side, out of the way of the video.
                        val right = params.x + size / 2 > width() / 2
                        prefs.edit().putBoolean("bubbleRight", right).putFloat("bubbleY", params.y.toFloat() / height()).apply()
                        place()
                        windows.updateViewLayout(button, params)
                    } else if (!held && e.actionMasked == MotionEvent.ACTION_UP) {
                        if (menu != null) closeMenu() else run(Control.bubbleTap(context))
                    }
                }
            }
            true
        }
    }

    private fun width() = context.resources.displayMetrics.widthPixels
    private fun height() = context.resources.displayMetrics.heightPixels

    private fun place() {
        params.x = if (prefs.getBoolean("bubbleRight", true)) width() - size else 0
        params.y = (prefs.getFloat("bubbleY", 0.35f) * height()).toInt().coerceIn(0, height() - size)
    }

    fun fitScreen() {
        closeMenu()
        place()
        windows.updateViewLayout(button, params)
    }

    fun update(paused: Boolean) {
        this.paused = paused
        button.alpha = if (paused) 0.55f else 0.9f
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (paused) 0xFF555555.toInt() else 0xFF14213D.toInt())
            setStroke((2 * density).toInt(), if (paused) 0xFF999999.toInt() else 0xFFFCA311.toInt())
        }
    }

    private fun openMenu() {
        closeMenu()
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xF0202020.toInt()); cornerRadius = 12 * density }
        }
        for (control in Control.entries) list.addView(TextView(context).apply {
            text = control.label(paused)
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding((20 * density).toInt(), (12 * density).toInt(), (20 * density).toInt(), (12 * density).toInt())
            setOnClickListener { closeMenu(); run(control) }
        })
        list.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) closeMenu(); false }
        list.measure(0, 0)
        val place = window(list.measuredWidth, list.measuredHeight).apply {
            gravity = Gravity.TOP or Gravity.START
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            x = if (params.x > width() / 2) params.x - list.measuredWidth else params.x + size
            y = params.y.coerceAtMost(maxOf(0, height() - list.measuredHeight))
        }
        windows.addView(list, place)
        menu = list
    }

    private fun closeMenu() { menu?.let(windows::removeView); menu = null }

    fun remove() { closeMenu(); windows.removeView(button) }

    private fun window(w: Int, h: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
    )
}

/** The Quick Settings button: starts DubTxt, or pauses and resumes it while it runs. */
class SubtitleTile : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        if (SubtitleService.running) {
            SubtitleService.send(this, Control.PAUSE)
            return
        }
        // Android asks for permission to hear the video each time, which needs a screen.
        val intent = Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_START).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val active = SubtitleService.running && !SubtitleService.userPaused
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "DubTxt"
        tile.subtitle = when {
            active -> "On"
            SubtitleService.running -> "Paused"
            else -> "Off"
        }
        tile.updateTile()
    }
}
