package com.geopoints

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.*
import java.io.File
import kotlin.math.abs

class MainActivity : Activity(), LocationListener {
    internal var data = Data(mutableListOf(), true)
    private var file: File? = null
    private var here: Location? = null
    internal var recorder: Recorder? = null
    internal var crs = CRS[0]
    private lateinit var title: TextView
    private lateinit var map: MapView
    private var drawing = listOf<List<Pair<Double, Double>>>()
    private var shown: File? = null
    private lateinit var list: ArrayAdapter<String>

    private val dir: File
        get() {
            val shared = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
            val base = if (shared) File(Environment.getExternalStorageDirectory(), "Documents/GeoPoints") else filesDir
            return base.apply { if (!mkdirs() && !canWrite()) return filesDir }
        }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        crs = getPreferences(MODE_PRIVATE).getString("crs", CRS[0])!!
        title = TextView(this).apply { textSize = 18f; setPadding(32, 24, 32, 24) }
        list = ArrayAdapter(this, android.R.layout.simple_list_item_1)
        val view = ListView(this).apply {
            adapter = list
            setOnItemClickListener { _, _, i, _ -> edit(i) }
        }
        map = MapView(this, ::edit) { x, y ->
            AlertDialog.Builder(this).setMessage("Add a point here?")
                .setPositiveButton("Add") { _, _ -> if (map.isGeographic) addWorld(y, x, 0.0, "") else addPlan(x, y, 0.0, "") }
                .setNegativeButton("Cancel", null).show()
        }
        map.visibility = android.view.View.GONE
        val body = FrameLayout(this).apply { addView(view); addView(map) }
        fun row(vararg items: Pair<String, () -> Unit>) = LinearLayout(this).apply {
            for ((label, action) in items) addView(Button(context).apply {
                text = label
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(title)
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(row("Map" to ::mapMenu, "Text" to ::editText, "DXF" to ::openDxf))
            addView(row("Open" to ::open, "Files" to ::files, "New" to ::fresh))
            addView(row("Add" to ::addMenu, "CRS" to ::pickCrs, "Export" to ::exportMenu))
        })
        val last = getPreferences(MODE_PRIVATE).getString("last", null)?.let(::File)
        if (last?.exists() == true) attempt { show(load(last.name, last.readBytes()), last) }
        refresh()
        handle(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        handle(i)
    }

    @Suppress("DEPRECATION")
    private fun handle(i: Intent) {
        val uri = when (i.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            else -> null
        }
        uri?.let(::read)
    }

    internal fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun attempt(block: () -> Unit) {
        runCatching(block).onFailure { toast(it.message ?: "Failed") }
    }

    private fun read(uri: Uri) = attempt {
        var name = uri.lastPathSegment ?: "points.txt"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val d = load(name, bytes)
        // Edits go to a copy; the source file stays untouched.
        show(d, unique(name.substringAfterLast('/').substringBeforeLast('.'), "txt"))
        save()
        if (d.skipped > 0) toast("Skipped ${d.skipped} lines")
    }

    private fun unique(stem: String, ext: String) =
        generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) "$stem.$ext" else "$stem-$it.$ext") }.first { !it.exists() }

    private fun show(d: Data, f: File) {
        data = d
        file = f
        getPreferences(MODE_PRIVATE).edit().putString("last", f.path).apply()
        refresh()
    }

    private fun refresh() {
        title.text = "${file?.name ?: "GeoPoints"} · ${data.pts.size} · $crs"
        list.clear()
        list.addAll(data.pts.map { "${it.p}   ${it.d}\n${it.e}, ${it.n}, ${it.z}" })
        map.update(data, crs, drawing, shown != file)
        shown = file
    }

    private fun save() = attempt { file?.writeText(toText(data)) }

    private fun fresh() = show(Data(mutableListOf(), true), unique("field", "txt")).also { save() }

    @Suppress("DEPRECATION")
    private fun open() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, i: Intent?) {
        if (res == RESULT_OK) i?.data?.let { when (req) {
            5 -> readPhoto(it)
            6 -> attempt {
                drawing = readDxf(decode(contentResolver.openInputStream(it)!!.use { s -> s.readBytes() }))
                map.visibility = android.view.View.VISIBLE
                refresh()
                map.post { map.fit() }
            }
            else -> read(it)
        } }
    }

    private fun choose(items: List<String>, pick: (Int) -> Unit) {
        AlertDialog.Builder(this).setItems(items.toTypedArray()) { _, i -> pick(i) }.show()
    }

    private fun files() {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            AlertDialog.Builder(this).setMessage("Allow file access to use Documents/GeoPoints?")
                .setPositiveButton("Allow") { _, _ -> startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
                .setNegativeButton("App files") { _, _ -> pickFile() }.show()
        } else pickFile()
    }

    private fun pickFile() {
        val all = dir.listFiles { f -> f.extension.lowercase() in listOf("txt", "csv", "kml", "gpx") }.orEmpty().sortedByDescending { it.lastModified() }
        choose(all.map { it.name }) { i ->
            attempt {
                val f = all[i]
                val d = load(f.name, f.readBytes())
                show(d, if (f.extension.lowercase() == "txt") f else unique(f.nameWithoutExtension, "txt"))
            }
        }
    }

    private fun pickCrs() = choose(CRS + "Custom (EPSG or PROJ)") { i ->
        if (i < CRS.size) setCrs(CRS[i])
        else ask("EPSG:32638 or +proj=…") {
            if (convert(31.0, 30.0, it, false, false) == null) toast("Unsupported CRS") else setCrs(it)
        }
    }

    private fun setCrs(c: String) {
        crs = c
        getPreferences(MODE_PRIVATE).edit().putString("crs", c).apply()
        refresh()
    }

    private fun mapMenu() = choose(listOf("List", "Plan only", "Streets", "Satellite", "Topographic", "Fit", "My location")) {
        map.visibility = if (it == 0) android.view.View.GONE else android.view.View.VISIBLE
        when (it) {
            in 1..4 -> map.layer = it - 1
            5 -> map.fit()
            6 -> here?.let { l -> map.center(l.longitude, l.latitude) } ?: toast("Waiting for location")
        }
    }

    @Suppress("DEPRECATION")
    private fun openDxf() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 6)

    private fun editText() {
        if (file == null) fresh()
        val field = EditText(this).apply { setText(toText(data)); typeface = android.graphics.Typeface.MONOSPACE }
        val dialog = AlertDialog.Builder(this).setView(field).setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setCancelable(false)
        dialog.show()
        // Stays open if the text cannot be read.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            attempt {
                data = load("edit.txt", field.text.toString().toByteArray())
                save()
                refresh()
                dialog.dismiss()
            }
        }
    }

    private fun addMenu() = choose(listOf("My location", if (recorder == null) "Record while moving" else "Stop recording", "Type coordinates", "From a photo")) {
        when (it) {
            0 -> addGps()
            1 -> toggleRecording()
            2 -> typedPoint()
            else -> photo()
        }
    }

    private fun addGps() {
        val l = here?.takeIf { android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 10_000_000_000 }
            ?: return toast("Waiting for location")
        addWorld(l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else 0.0, "")
        toast("±${l.accuracy.toInt()} m")
    }

    internal fun addWorld(lat: Double, lon: Double, z: Double, note: String) {
        if (file == null) fresh()
        val xy = convert(lon, lat, crs, data.geo, false) ?: return toast("Choose the correct CRS")
        addPlan(xy.first, xy.second, z, note)
    }

    internal fun addPlan(e: Double, n: Double, z: Double, note: String) {
        if (file == null) fresh()
        val k = if (abs(e) <= 180 && abs(n) <= 90) 1e7 else 1e3
        val number = data.pts.mapNotNull { it.p.toLongOrNull() }.maxOrNull()?.plus(1) ?: (data.pts.size + 1L)
        data.pts += Pt("$number", Math.round(e * k) / k, Math.round(n * k) / k, Math.round(z * 1000) / 1000.0, note)
        save()
        refresh()
    }

    private fun edit(i: Int) {
        val p = data.pts[i]
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val f = listOf("Point" to p.p, "East / Lon" to "${p.e}", "North / Lat" to "${p.n}", "Z" to "${p.z}", "Description" to p.d)
            .map { (h, v) -> EditText(this).apply { hint = h; setText(v); setSingleLine(); box.addView(this) } }
        AlertDialog.Builder(this).setView(box)
            .setPositiveButton("Save") { _, _ ->
                val v = f.map { it.text.toString() }
                val e = v[1].toDoubleOrNull()
                val n = v[2].toDoubleOrNull()
                if (e == null || n == null) toast("Invalid number")
                else {
                    data.pts[i] = Pt(v[0], e, n, v[3].toDoubleOrNull() ?: 0.0, v[4])
                    save()
                    refresh()
                }
            }
            .setNeutralButton("Delete") { _, _ -> data.pts.removeAt(i); save(); refresh() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun exportMenu() {
        if (data.pts.isEmpty()) return toast("No points")
        val types = listOf("csv", "kml", "gpx", "dxf", "txt")
        choose(types.map { it.uppercase() }) { i ->
            attempt {
                val out = File(dir, "export").apply { mkdirs() }.resolve("${file?.nameWithoutExtension ?: "points"}.${types[i]}")
                out.writeText(export(types[i], data, crs))
                val uri = Uri.Builder().scheme("content").authority("$packageName.share").path(out.path).build()
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri("", uri)
                startActivity(Intent.createChooser(send, "Share file"))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(ACCESS_COARSE_LOCATION) != 0) {
            if (!asked) requestPermissions(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), 2)
            asked = true
        } else locate()
    }

    private var asked = false

    override fun onRequestPermissionsResult(req: Int, p: Array<out String>, r: IntArray) {
        if (req == 3) pickPhoto() else locate()
    }

    private fun locate() {
        val m = getSystemService(LocationManager::class.java)
        for (p in listOf("gps", "network")) runCatching { m.requestLocationUpdates(p, 1000L, 0f, this) }
    }

    override fun onPause() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        here = null
        super.onPause()
    }

    override fun onLocationChanged(l: Location) {
        val old = here
        if (old == null || l.provider == "gps" || l.elapsedRealtimeNanos - old.elapsedRealtimeNanos > 10_000_000_000) {
            here = l
            if (recorder?.due(l) == true) addWorld(l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else 0.0, "track")
        }
    }

    @Deprecated("Required on Android 10")
    override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}
}
