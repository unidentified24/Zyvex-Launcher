package com.velixio.zyvex

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import org.json.JSONObject

internal data class Palette(val bg: Int, val panel: Int, val raised: Int, val ink: Int, val soft: Int,
    val border: Int, val accent: Int, val titleFont: Typeface, val radius: Int) {
    companion object {
        private val darkAccents = intArrayOf(0xffeaf97a.toInt(), 0xffff7468.toInt(), 0xffa8c7ff.toInt(), 0xffd4abff.toInt())
        private val lightAccents = intArrayOf(0xff426000.toInt(), 0xffad3027.toInt(), 0xff174b94.toInt(), 0xff7334a0.toInt())

        fun from(context: Context, state: JSONObject): Palette {
            val light = when (state.optString("theme")) {
                "Light" -> true
                "System" -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
                else -> false
            }
            val index = state.optInt("accent").coerceIn(0, darkAccents.lastIndex)
            val standard = if (light) lightAccents[index] else darkAccents[index]
            val bg = if (light) 0xfff1f1ea.toInt() else 0xff121416.toInt()
            val accent = state.optString("customAccent").takeIf { it.matches(Regex("#[a-fA-F0-9]{6}")) }
                ?.let { accessibleAccent(Color.parseColor(it), bg, light) } ?: standard
            val typeface = when (state.optString("font")) {
                "Mono" -> Typeface.MONOSPACE
                "Condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
                else -> Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
            val radius = state.optInt("radius", 22).coerceIn(4, 36)
            return if (light) Palette(bg, 0xfffdfdf8.toInt(), 0xffe6e8df.toInt(), 0xff161a17.toInt(),
                0xff49544d.toInt(), 0xffcdd2ca.toInt(), accent, typeface, radius)
            else Palette(bg, 0xff1b1e20.toInt(), 0xff262a2c.toInt(), 0xfff3f3ee.toInt(),
                0xffb7bfb9.toInt(), 0xff34393b.toInt(), accent, typeface, radius)
        }

        private fun accessibleAccent(color: Int, bg: Int, light: Boolean): Int {
            val background = Color.luminance(bg)
            var accent = color
            repeat(20) {
                val value = Color.luminance(accent)
                if ((maxOf(value, background) + .05f) / (minOf(value, background) + .05f) >= 4.5f) return accent
                fun adjust(channel: Int) = if (light) (channel * .84f).toInt() else (channel + (255 - channel) * .16f).toInt()
                accent = Color.rgb(adjust(Color.red(accent)), adjust(Color.green(accent)), adjust(Color.blue(accent)))
            }
            return accent
        }
    }
}

internal fun Context.dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()
internal fun surface(color: Int, radiusPx: Int, border: Int = Color.TRANSPARENT) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radiusPx.toFloat()
    if (border != Color.TRANSPARENT) setStroke(1, border)
}

internal class SignalMark(context: Context, private val accent: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val gap = width / 13f
        val center = height / 2f
        for (column in 0..10) for (row in -4..4) {
            val wave = ((row + column * .60f - 3) % 7 + 7) % 7
            paint.color = accent
            paint.alpha = if (wave in 1.5f..3.7f) 225 else 48
            canvas.drawCircle(gap * (column + 1), center + gap * row, gap * if (wave in 1.5f..3.7f) .19f else .11f, paint)
        }
    }
}
