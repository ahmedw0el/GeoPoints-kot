package com.geopoints

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.*

/* Material 3 Expressive menus, dialogs, fields and switches, drawn with plain views. */

/** A lightly damped spring, the Expressive motion feel. */
val SPRING = android.animation.TimeInterpolator { t -> (1 - kotlin.math.exp(-6.0 * t) * kotlin.math.cos(8.0 * t)).toFloat() }

/** Squeezes while pressed and springs back. */
@android.annotation.SuppressLint("ClickableViewAccessibility")
fun View.bounce() = setOnTouchListener { v, e ->
    when (e.actionMasked) {
        android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setStartDelay(0).setInterpolator(null).setDuration(90).start()
        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
            v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setInterpolator(SPRING).setDuration(450).start()
    }
    false
}

fun View.enter(dy: Int = 0, scale: Float = 1f, delay: Long = 0) {
    alpha = 0f
    translationY = dy.toFloat()
    scaleX = scale
    scaleY = scale
    animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(delay).setInterpolator(SPRING).setDuration(500).start()
}

fun Look.corners(color: Int, first: Boolean, last: Boolean, outer: Int = 20, inner: Int = 4) = GradientDrawable().apply {
    setColor(color)
    val t = dp(if (first) outer else inner).toFloat()
    val b = dp(if (last) outer else inner).toFloat()
    cornerRadii = floatArrayOf(t, t, t, t, b, b, b, b)
}

/** Popup menu next to the control that was last tapped. */
fun MainActivity.choose(items: List<String>, icons: List<String> = listOf(), selected: Int = -1, pick: (Int) -> Unit) {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4)) }
    val popup = PopupWindow(this)
    items.forEachIndexed { i, name ->
        val on = i == selected
        val ink = if (on) ui.on else ui.text
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.dp(48)
            setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
            background = ui.corners(if (on) ui.accent else ui.card, i == 0, i == items.lastIndex, 14, 5)
            val icon = if (on) "check" else icons.getOrNull(i)
            if (icon != null) addView(ui.icon(icon, if (on) ui.on else ui.accent), LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)).apply { marginEnd = ui.dp(12) })
            addView(ui.label(name, 15f, ink, ui.bold))
            bounce()
            setOnClickListener { popup.dismiss(); pick(i) }
        }
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (i == 0) 0 else ui.dp(2) })
    }
    popup.contentView = ScrollView(this).apply { addView(box) }
    popup.setBackgroundDrawable(ui.round(ui.panel, 18))
    popup.elevation = ui.dp(8).toFloat()
    popup.isFocusable = true
    popup.width = ui.dp(260)
    popup.height = minOf(ui.dp(items.size * 52 + 8), resources.displayMetrics.heightPixels * 6 / 10)
    popup.animationStyle = android.R.style.Animation_Dialog
    val at = anchor
    if (at != null && at.isAttachedToWindow) popup.showAsDropDown(at, 0, ui.dp(4), Gravity.END)
    else popup.showAtLocation(window.decorView, Gravity.CENTER, 0, 0)
    box.enter(-ui.dp(8), 0.9f)
}

private fun MainActivity.button(text: String, filled: Boolean, action: () -> Unit) = ui.label(text, 14f, if (filled) ui.on else ui.accent, ui.bold).apply {
    gravity = Gravity.CENTER
    minWidth = ui.dp(64)
    minHeight = ui.dp(40)
    setPadding(ui.dp(18), 0, ui.dp(18), 0)
    if (filled) background = ui.round(ui.accent, 20)
    bounce()
    setOnClickListener { action() }
}

/** [onOk] returns false to keep the dialog open. */
fun MainActivity.dialog(title: String?, body: View? = null, ok: String = "OK", cancel: String? = "Cancel",
                        extra: String? = null, onExtra: () -> Unit = {}, onOk: () -> Boolean = { true }): Dialog {
    val d = Dialog(this)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ui.round(ui.panel, 28)
        setPadding(ui.dp(24), ui.dp(22), ui.dp(24), ui.dp(16))
    }
    if (title != null) box.addView(ui.label(title, 20f, ui.text, ui.bold))
    if (body != null) box.addView(ScrollView(this).apply { addView(body) },
        LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ui.dp(14); height = -2; weight = 0f })
    val bar = LinearLayout(this).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
    if (extra != null) {
        bar.addView(button(extra, false) { d.dismiss(); onExtra() })
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    }
    if (cancel != null) bar.addView(button(cancel, false) { d.dismiss() })
    bar.addView(button(ok, true) { if (onOk()) d.dismiss() })
    box.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(20) })
    d.setContentView(ScrollView(this).apply { addView(box) })
    d.window?.setBackgroundDrawable(ColorDrawable(0))
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    d.show()
    box.enter(ui.dp(24), 0.9f)
    d.window?.setLayout(resources.displayMetrics.widthPixels - ui.dp(48), -2)
    return d
}

fun MainActivity.field(hint: String, value: String = "") = EditText(this).apply {
    this.hint = hint
    setText(value)
    setSingleLine()
    typeface = ui.regular
    textSize = 16f
    setTextColor(ui.text)
    setHintTextColor(ui.muted)
    setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
    fun box(line: Int, width: Int) = ui.round(ui.bg, 12).apply { setStroke(ui.dp(width), line) }
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), box(ui.accent, 2))
        addState(intArrayOf(), box(ui.line, 1))
    }
    textCursorDrawable = GradientDrawable().apply { setColor(ui.accent); setSize(ui.dp(2), 0) }
}

fun MainActivity.toggle(on: Boolean, changed: (Boolean) -> Unit) = Switch(this).apply {
    fun states(a: GradientDrawable, b: GradientDrawable) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_checked), a)
        addState(intArrayOf(), b)
    }
    fun track(fill: Int, line: Int) = ui.round(fill, 16).apply { setSize(ui.dp(52), ui.dp(32)); setStroke(ui.dp(2), line) }
    fun thumb(fill: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        setSize(ui.dp(26), ui.dp(32))
        // A transparent ring gives the thumb its inset.
        setStroke(ui.dp(5), 0)
    }
    trackDrawable = states(track(ui.accent, ui.accent), track(0, ui.muted))
    thumbDrawable = states(thumb(ui.on), thumb(ui.muted))
    thumbTintList = null as ColorStateList?
    showText = false
    switchMinWidth = ui.dp(52)
    isChecked = on
    setOnCheckedChangeListener { _, v -> changed(v) }
}

fun MainActivity.checks(title: String, names: List<String>, on: (Int) -> Boolean, extra: String? = null,
                        onExtra: () -> Unit = {}, set: (Int, Boolean) -> Unit) {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    names.forEachIndexed { i, name ->
        box.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.dp(48)
            addView(ui.label(name, 16f), LinearLayout.LayoutParams(0, -2, 1f))
            addView(toggle(on(i)) { set(i, it) })
        })
    }
    dialog(title, box, "Done", null, extra, onExtra)
}

/** Full screen text editor: Cancel / Save, asks before dropping changes. */
fun MainActivity.textEditor(title: String, text: String, done: (String) -> Unit) {
    val d = Dialog(this, if (ui.dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
    val edit = field("One point per line: P,E,N,Z,D", text).apply {
        setSingleLine(false)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        typeface = android.graphics.Typeface.MONOSPACE
        textSize = 14f
        gravity = Gravity.TOP or Gravity.START
        setHorizontallyScrolling(true)
    }
    fun leave() {
        if (edit.text.toString() == text) d.dismiss()
        else dialog("Discard changes?", ok = "Discard", cancel = "Keep editing") { d.dismiss(); true }
    }
    val bar = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(button("Cancel", false) { leave() })
        addView(ui.label(title, 16f, ui.text, ui.bold).apply { gravity = Gravity.CENTER; setSingleLine() }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(button("Save", true) { done(edit.text.toString()); d.dismiss() })
    }
    d.setContentView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        fitsSystemWindows = true
        setBackgroundColor(ui.bg)
        setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
        addView(bar)
        addView(edit, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ui.dp(8) })
    })
    d.setOnKeyListener { _, key, e ->
        if (key == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) leave(); true } else false
    }
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    d.show()
}
