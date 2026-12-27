package io.github.kbalaji2212.dubtxt

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/** The subtitle box drawn over other apps. Drag it up or down. Main thread only. */
@SuppressLint("ClickableViewAccessibility")
class SubtitleOverlay(private val context: Context, textSize: Float) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val prefs = Settings.prefs(context)
    private val main = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private val hide = Runnable { view.visibility = View.GONE; onHidden() }
    private var tapAction: (() -> Unit)? = null
    var onHidden: () -> Unit = {}

    private val view = TextView(context).apply {
        setTextColor(Color.WHITE)
        this.textSize = textSize
        gravity = Gravity.CENTER
        val h = (14 * density).toInt()
        val v = (8 * density).toInt()
        setPadding(h, v, h, v)
        background = GradientDrawable().apply { setColor(0xCC000000.toInt()); cornerRadius = 10 * density }
        visibility = View.GONE
    }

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
        fitScreen()
        windows.addView(view, params)
        var startY = 0f
        var startOffset = 0
        var dragged = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startY = event.rawY; startOffset = params.y; dragged = false }
                MotionEvent.ACTION_MOVE -> {
                    val moved = startY - event.rawY
                    if (abs(moved) > slop) dragged = true
                    if (dragged) {
                        params.y = (startOffset + moved.toInt()).coerceIn(0, height() * 85 / 100)
                        windows.updateViewLayout(view, params)
                    }
                }
                MotionEvent.ACTION_UP ->
                    if (dragged) prefs.edit().putFloat("position", params.y.toFloat() / height()).apply()
                    else tapAction?.invoke()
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

    fun show(text: String, seconds: Int = 6, onTap: (() -> Unit)? = null) {
        tapAction = onTap
        view.text = text
        view.visibility = View.VISIBLE
        fitText()
        main.removeCallbacks(hide)
        main.postDelayed(hide, seconds * 1000L)
    }

    fun remove() {
        main.removeCallbacks(hide)
        windows.removeView(view)
    }
}
