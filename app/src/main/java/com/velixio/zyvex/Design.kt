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

internal val accentNames = listOf("Citron", "Coral", "Glacier", "Lilac", "Mint", "Amber", "Rose", "Ocean", "Aurora (multicolor)")
internal const val AURORA = 8

private val hexColor = Regex("#[a-fA-F0-9]{6}")
private val darkRainbow = intArrayOf(0xffa8c7ff.toInt(), 0xff7de3b4.toInt(), 0xffffc266.toInt(),
    0xffff8fc0.toInt(), 0xffd4abff.toInt(), 0xff5cc8ff.toInt())
private val lightRainbow = intArrayOf(0xff174b94.toInt(), 0xff00694a.toInt(), 0xff8a5300.toInt(),
    0xffa3175f.toInt(), 0xff7334a0.toInt(), 0xff00628f.toInt())

/** Six hues used to tell settings groups apart, whatever accent is chosen. */
internal fun rainbow(light: Boolean) = if (light) lightRainbow else darkRainbow

internal data class Palette(val bg: Int, val panel: Int, val raised: Int, val ink: Int, val soft: Int,
    val border: Int, val accent: Int, val titleFont: Typeface, val radius: Int,
    val accent2: Int = accent, val accent3: Int = accent, val accent4: Int = accent) {
    companion object {
        private val darkAccents = intArrayOf(0xffeaf97a.toInt(), 0xffff7468.toInt(), 0xffa8c7ff.toInt(), 0xffd4abff.toInt(),
            0xff7de3b4.toInt(), 0xffffc266.toInt(), 0xffff8fc0.toInt(), 0xff5cc8ff.toInt(), 0xff6fd6c8.toInt())
        private val lightAccents = intArrayOf(0xff426000.toInt(), 0xffad3027.toInt(), 0xff174b94.toInt(), 0xff7334a0.toInt(),
            0xff00694a.toInt(), 0xff8a5300.toInt(), 0xffa3175f.toInt(), 0xff00628f.toInt(), 0xff007a6c.toInt())
        private val darkExtras = intArrayOf(0xffff9d6e.toInt(), 0xffc9a6ff.toInt(), 0xffeaf97a.toInt())
        private val lightExtras = intArrayOf(0xffb34a12.toInt(), 0xff6b3aa0.toInt(), 0xff4d6a00.toInt())

        fun accents(light: Boolean) = if (light) lightAccents else darkAccents
        fun auroraExtras(light: Boolean) = if (light) lightExtras else darkExtras

        /** [fallbackAccent] is used when the person never picked an accent. */
        fun from(context: Context, state: JSONObject, fallbackAccent: Int = 0): Palette {
            val light = when (state.optString("theme")) {
                "Light" -> true
                "System" -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
                else -> false
            }
            val index = (if (state.has("accent")) state.optInt("accent") else fallbackAccent).coerceIn(0, darkAccents.lastIndex)
            val standard = accents(light)[index]
            val bg = if (light) 0xfff1f1ea.toInt() else 0xff121416.toInt()
            val custom = state.optString("customAccent").takeIf { it.matches(hexColor) }
                ?.let { accessibleAccent(Color.parseColor(it), bg, light) }
            val accent = custom ?: standard
            val extras = if (custom == null && index == AURORA) auroraExtras(light) else null
            val typeface = when (state.optString("font")) {
                "Mono" -> Typeface.MONOSPACE
                "Condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
                else -> Typeface.create("sans-serif-light", Typeface.NORMAL)
            }
            val radius = state.optInt("radius", 22).coerceIn(4, 36)
            val second = extras?.get(0) ?: accent
            val third = extras?.get(1) ?: accent
            val fourth = extras?.get(2) ?: accent
            return if (light) Palette(bg, 0xfffdfdf8.toInt(), 0xffe6e8df.toInt(), 0xff161a17.toInt(),
                0xff49544d.toInt(), 0xffcdd2ca.toInt(), accent, typeface, radius, second, third, fourth)
            else Palette(bg, 0xff1b1e20.toInt(), 0xff262a2c.toInt(), 0xfff3f3ee.toInt(),
                0xffb7bfb9.toInt(), 0xff34393b.toInt(), accent, typeface, radius, second, third, fourth)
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

private fun blend(from: Int, to: Int, amount: Float) = Color.rgb(
    (Color.red(from) + (Color.red(to) - Color.red(from)) * amount).toInt(),
    (Color.green(from) + (Color.green(to) - Color.green(from)) * amount).toInt(),
    (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * amount).toInt())

internal class SignalMark(context: Context, private val accent: Int, private val secondary: Int = accent) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val gap = width / 13f
        val center = height / 2f
        for (column in 0..10) {
            val tone = blend(accent, secondary, column / 10f)
            for (row in -4..4) {
                val wave = ((row + column * .60f - 3) % 7 + 7) % 7
                paint.color = tone
                paint.alpha = if (wave in 1.5f..3.7f) 225 else 48
                canvas.drawCircle(gap * (column + 1), center + gap * row, gap * if (wave in 1.5f..3.7f) .19f else .11f, paint)
            }
        }
    }
}
