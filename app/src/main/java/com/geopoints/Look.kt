package com.geopoints

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*
import java.nio.ByteBuffer

/** Colors, fonts and icons of the original app. */
class Look(private val c: Context, val dark: Boolean, seed: Int, amoled: Boolean) {
    private fun hex(d: Long, l: Long) = (if (dark) d else l).toInt()
    val bg = if (amoled) Color.BLACK else hex(0xFF11161D, 0xFFF1F5F9)
    val panel = if (amoled) Color.BLACK else hex(0xFF181E26, 0xFFFFFFFF)
    val card = hex(0xFF1F2630, 0xFFFFFFFF)
    val text = hex(0xFFDDE4EB, 0xFF0F172A)
    val muted = hex(0xFF8694A5, 0xFF64748B)
    val accent = if (seed != 0) seed else hex(0xFFE8A33D, 0xFFEA580C)
    val on = hex(0xFF11161D, 0xFFFFFFFF)
    val regular: Typeface = Typeface.createFromAsset(c.assets, "GoogleSansFlex-Regular.ttf")
    val bold: Typeface = Typeface.createFromAsset(c.assets, "GoogleSansFlex-Title.ttf")

    fun dp(v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun round(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    fun icon(name: String, color: Int) = ImageView(c).apply {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ALPHA_8)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(c.assets.open("icons/$name.a8").use { it.readBytes() }))
        setImageBitmap(bitmap)
        setColorFilter(color)
    }

    fun label(s: String, size: Float, color: Int = text, face: Typeface = regular) = TextView(c).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = face
    }

    /** A rounded list row: icon, title and optional second line. */
    fun row(icon: String, title: String, sub: String, action: () -> Unit) = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = round(card, 16)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(icon(icon, accent), LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, 0, 0)
            addView(label(title, 16f, text, bold))
            if (sub.isNotEmpty()) addView(label(sub, 13f, muted))
        })
        setOnClickListener { action() }
    }
}
