package io.github.kbalaji2212.dubtxt

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/** The subtitle box drawn over other apps. Drag it up or down, or tap it. Main thread only. */
@SuppressLint("ClickableViewAccessibility")
class SubtitleOverlay(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val prefs = Settings.prefs(context)
    private val main = Handler(Looper.getMainLooper())
    private val hide = Runnable { view.visibility = View.GONE; onHidden() }
    private var pinned = false
    var onHidden: () -> Unit = {}
    var onTap: () -> Unit = {}
    var onSwipe: () -> Unit = {}

    private val view = TextView(context).apply { visibility = View.GONE }
    private val lookChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != "position") { SubtitleLook.apply(view, pinned); fitText() }
    }
    val visible get() = view.visibility == View.VISIBLE

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        title = "DubTxt"
    }

    init {
        SubtitleLook.apply(view)
        fitScreen()
        windows.addView(view, params)
        prefs.registerOnSharedPreferenceChangeListener(lookChanged)
        var startX = 0f
        var startY = 0f
        var sideways = false
        var startOffset = 0
        var dragged = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = event.rawX; startY = event.rawY; startOffset = params.y; dragged = false; sideways = false }
                MotionEvent.ACTION_MOVE -> {
                    val moved = startY - event.rawY
                    val side = event.rawX - startX
                    if (!dragged && !sideways) {
                        if (abs(side) > slop * 2 && abs(side) > abs(moved) * 2) sideways = true else if (abs(moved) > slop) dragged = true
                    }
                    if (sideways) view.translationX = side
                    if (dragged) {
                        params.y = (startOffset + moved.toInt()).coerceIn(0, height() * 85 / 100)
                        windows.updateViewLayout(view, params)
                    }
                }
                MotionEvent.ACTION_CANCEL -> view.translationX = 0f
                MotionEvent.ACTION_UP ->
                    if (sideways) {
                        val far = abs(event.rawX - startX) > view.width / 5
                        view.translationX = 0f
                        if (far) onSwipe()
                    } else if (dragged) prefs.edit().putFloat("position", params.y.toFloat() / height()).apply() else onTap()
            }
            true
        }
    }

    private fun height() = context.resources.displayMetrics.heightPixels

    /** Position is stored as a share of the height, so it survives rotation. */
    fun fitScreen() {
        params.y = (prefs.getFloat("position", 0.08f) * height()).toInt()
        fitText()
    }

    /** Android limits auto-sized windows to about 320dp, so the box is measured here instead. */
    private fun fitText() {
        val widest = context.resources.displayMetrics.widthPixels * 92 / 100
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widest, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        params.width = view.measuredWidth
        params.height = view.measuredHeight
        if (view.isAttachedToWindow) windows.updateViewLayout(view, params)
    }

    /** Stays until [release] or the next text when [seconds] is null. */
    fun show(text: String, seconds: Int?, pinned: Boolean = false) {
        if (pinned != this.pinned) { this.pinned = pinned; SubtitleLook.apply(view, pinned) }
        view.text = text
        view.visibility = View.VISIBLE
        fitText()
        main.removeCallbacks(hide)
        if (seconds != null) main.postDelayed(hide, seconds * 1000L)
    }

    fun dismiss() {
        main.removeCallbacks(hide)
        view.visibility = View.GONE
    }

    fun remove() {
        main.removeCallbacks(hide)
        prefs.unregisterOnSharedPreferenceChangeListener(lookChanged)
        windows.removeView(view)
    }
}
