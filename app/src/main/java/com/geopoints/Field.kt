package com.geopoints

import android.location.Location
import android.view.WindowManager
import kotlin.math.abs

/** Decimal degrees, DMM or DMS. */
fun angle(s: String): Double? {
    val t = s.trim().uppercase()
    val parts = t.replace(Regex("[^0-9.\\-]"), " ").trim().split(Regex("\\s+")).map { it.toDoubleOrNull() ?: return null }
    if (parts.size > 3 || parts.drop(1).any { it < 0 || it >= 60 }) return null
    val v = abs(parts[0]) + parts.getOrElse(1) { 0.0 } / 60 + parts.getOrElse(2) { 0.0 } / 3600
    return if ('S' in t || 'W' in t || t.startsWith("-")) -v else v
}

fun MainActivity.ask(title: String, hint: String, value: String = "", done: (String) -> Unit) {
    val input = field(hint, value)
    val d = dialog(title, input) { done(input.text.toString().trim()); true }
    input.requestFocus()
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
}

fun MainActivity.typedPoint() = ask("Type coordinates", "Lat, Lon, Note  or  East, North, Note") { s ->
    val v = s.split(Regex("[,;]"), 3)
    val x = angle(v[0])
    val y = v.getOrNull(1)?.let(::angle)
    val note = v.getOrElse(2) { "" }.trim()
    if (file == null) fresh()
    if (x == null || y == null) toast("Invalid coordinates")
    else if (abs(x) > 180 || abs(y) > 180) {
        if (crs == CRS[0]) toast("Choose the file's CRS first")
        else if (!data.geo) addPlan(x, y, 0.0, note)
        else convert(x, y, crs, false, true)?.let { addWorld(it.second, it.first, 0.0, note) } ?: toast("Invalid coordinates")
    } else {
        val swapped = v[0].uppercase().any { it in "EW" } && v[1].uppercase().any { it in "NS" }
        val lat = if (swapped) y else x
        if (abs(lat) > 90) toast("Invalid latitude") else addWorld(lat, if (swapped) x else y, 0.0, note)
    }
}

class Recorder(val byTime: Boolean, val step: Int) {
    private var last: Location? = null

    fun due(l: Location): Boolean {
        val a = last
        val ok = l.accuracy <= 25 && (a == null ||
            if (byTime) l.elapsedRealtimeNanos - a.elapsedRealtimeNanos >= step * 1_000_000_000L else a.distanceTo(l) >= step)
        if (ok) last = l
        return ok
    }
}

fun MainActivity.toggleRecording() {
    if (recorder != null) {
        recorder = null
        syncLocation()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        toast("Recording stopped")
        return
    }
    val labels = arrayOf("Every 5 m", "Every 10 m", "Every 25 m", "Every 50 m", "Every 5 s", "Every 10 s", "Every 30 s", "Every 60 s")
    val steps = intArrayOf(5, 10, 25, 50, 5, 10, 30, 60)
    choose(labels.toList()) { i ->
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != 0) askLocation()
        recorder = Recorder(i >= 4, steps[i])
        syncLocation()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        toast("Recording. Keep GeoPoints open.")
    }
}
