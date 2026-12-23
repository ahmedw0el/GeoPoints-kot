package com.geopoints

import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.app.AlertDialog
import android.content.Intent
import android.location.Location
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.EditText
import kotlin.math.abs

/** Decimal degrees, DMM or DMS. */
fun angle(s: String): Double? {
    val t = s.trim().uppercase()
    val parts = t.replace(Regex("[^0-9.\\-]"), " ").trim().split(Regex("\\s+")).map { it.toDoubleOrNull() ?: return null }
    if (parts.size > 3 || parts.drop(1).any { it < 0 || it >= 60 }) return null
    val v = abs(parts[0]) + parts.getOrElse(1) { 0.0 } / 60 + parts.getOrElse(2) { 0.0 } / 3600
    return if ('S' in t || 'W' in t || t.startsWith("-")) -v else v
}

fun MainActivity.ask(hint: String, done: (String) -> Unit) {
    val field = EditText(this).apply { this.hint = hint; setSingleLine() }
    AlertDialog.Builder(this).setView(field)
        .setPositiveButton("OK") { _, _ -> done(field.text.toString().trim()) }
        .setNegativeButton("Cancel", null).show()
}

fun MainActivity.typedPoint() = ask("Lat, Lon, Note  or  East, North, Note") { s ->
    val v = s.split(Regex("[,;]"), 3)
    val x = angle(v[0])
    val y = v.getOrNull(1)?.let(::angle)
    val note = v.getOrElse(2) { "" }.trim()
    if (x == null || y == null) toast("Invalid coordinates")
    else if (abs(x) > 180 || abs(y) > 180) {
        if (crs == CRS[0] || data.geo) toast("Choose the file's CRS first") else addPlan(x, y, 0.0, note)
    } else {
        val swapped = v[0].uppercase().any { it in "EW" } && v[1].uppercase().any { it in "NS" }
        val lat = if (swapped) y else x
        if (abs(lat) > 90) toast("Invalid latitude") else addWorld(lat, if (swapped) x else y, 0.0, note)
    }
}

fun MainActivity.photo() {
    // Android hides photo locations without this permission.
    if (checkSelfPermission(ACCESS_MEDIA_LOCATION) != 0) requestPermissions(arrayOf(ACCESS_MEDIA_LOCATION), 3)
    else pickPhoto()
}

@Suppress("DEPRECATION")
fun MainActivity.pickPhoto() =
    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 5)

@Suppress("DEPRECATION")
fun MainActivity.readPhoto(uri: Uri) {
    runCatching {
        var name = "Photo"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        contentResolver.openInputStream(uri)!!.use {
            val exif = ExifInterface(it)
            val at = FloatArray(2)
            if (exif.getLatLong(at)) addWorld(at[0].toDouble(), at[1].toDouble(), exif.getAltitude(0.0), name)
            else toast("That photo has no location")
        }
    }.onFailure { toast("Could not read the photo") }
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
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        toast("Recording stopped")
        return
    }
    val labels = arrayOf("Every 5 m", "Every 10 m", "Every 25 m", "Every 50 m", "Every 5 s", "Every 10 s", "Every 30 s", "Every 60 s")
    val steps = intArrayOf(5, 10, 25, 50, 5, 10, 30, 60)
    AlertDialog.Builder(this).setItems(labels) { _, i ->
        recorder = Recorder(i >= 4, steps[i])
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        toast("Recording. Keep GeoPoints open.")
    }.show()
}
