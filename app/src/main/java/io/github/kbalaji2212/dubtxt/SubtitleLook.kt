package io.github.kbalaji2212.dubtxt

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** Colours and size of the subtitle box, shared by the box itself and the preview. */
object SubtitleLook {
    val sizes = listOf(15f to "Small", 19f to "Medium", 24f to "Large", 30f to "Extra large")
    val backgrounds = listOf(0x000000 to "Black", 0x2B2B2B to "Dark grey", 0x10233F to "Dark blue", 0xFFFFFF to "White")
    val opacities = listOf(100 to "Solid", 80 to "Slightly see-through", 50 to "Half see-through", 0 to "No background")
    val textColors = listOf(AUTO to "Automatic", 0xFFE45C to "Yellow", 0x7FE9FF to "Light blue", 0x9CF29C to "Light green")
    private const val AUTO = -1

    fun size(context: Context) = Settings.prefs(context).getFloat("textSize", 19f)
    fun background(context: Context) = Settings.prefs(context).getInt("background", 0x000000)
    fun opacity(context: Context) = Settings.prefs(context).getInt("opacity", 80)
    fun textColor(context: Context) = Settings.prefs(context).getInt("textColor", AUTO)

    fun apply(view: TextView, pinned: Boolean = false) {
        val context = view.context
        val density = context.resources.displayMetrics.density
        val background = background(context)
        val opacity = opacity(context)
        val chosen = textColor(context)
        view.textSize = size(context)
        view.gravity = Gravity.CENTER
        view.setTextColor(opaque(if (chosen != AUTO) chosen else if (background == 0xFFFFFF && opacity >= 50) 0x111111 else 0xFFFFFF))
        // Without much background, a dark edge keeps the words readable over bright scenes.
        if (opacity < 50) view.setShadowLayer(4 * density, 0f, 0f, Color.BLACK) else view.setShadowLayer(0f, 0f, 0f, 0)
        val h = (14 * density).toInt()
        val v = (8 * density).toInt()
        view.setPadding(h, v, h, v)
        view.background = GradientDrawable().apply {
            setColor((opacity * 255 / 100 shl 24) or background)
            cornerRadius = 10 * density
            if (pinned) setStroke((2 * density).toInt(), opaque(0xFCA311))
        }
    }

    private fun opaque(rgb: Int) = rgb or (0xFF shl 24)
}
