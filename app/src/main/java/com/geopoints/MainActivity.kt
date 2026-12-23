package com.geopoints

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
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
    internal var file: File? = null
    internal var here: Location? = null
    internal var recorder: Recorder? = null
    internal var crs = CRS[0]
    internal lateinit var header: TextView
    internal lateinit var ui: Look
    internal lateinit var plan: FrameLayout
    internal lateinit var pages: ScrollView
    internal lateinit var navBar: LinearLayout
    internal var page = 0
    internal lateinit var fabs: LinearLayout
    internal var folder: File? = null
    internal lateinit var map: MapView
    internal var drawing = mapOf<String, List<List<Pair<Double, Double>>>>()
    internal val hidden = mutableSetOf<String>()
    internal var dxfText = listOf<Pair<Pair<Double, Double>, String>>()
    internal val prefs get() = getPreferences(MODE_PRIVATE)
    internal var shown: File? = null
    internal lateinit var list: ArrayAdapter<String>

    internal var anchor: android.view.View? = null
    /** File being reviewed: name, text and where it came from. */
    internal var draft: Draft? = null
    internal var reviewFrom = 0

    internal val dir: File
        get() {
            val shared = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
            val base = if (shared) File(Environment.getExternalStorageDirectory(), "Documents/GeoPoints-Kln") else filesDir
            return base.apply { if (!mkdirs() && !canWrite()) return filesDir }
        }

    override fun onCreate(state: Bundle?) {
        val mode = prefs.getInt("theme", 0)
        val dark = mode >= 2 || mode == 0 && resources.configuration.uiMode and 0x30 == 0x20
        setTheme(if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(state)
        if (prefs.getInt("theme", 0) == 3) window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        (lastNonConfigurationInstance as? Triple<*, *, *>)?.let {
            draft = it.third as Draft?
            @Suppress("UNCHECKED_CAST")
            drawing = it.first as Map<String, List<List<Pair<Double, Double>>>>
            @Suppress("UNCHECKED_CAST")
            dxfText = it.second as List<Pair<Pair<Double, Double>, String>>
        }
        crs = getPreferences(MODE_PRIVATE).getString("crs", CRS[0])!!
        columnOrder = getPreferences(MODE_PRIVATE).getInt("order", 0)
        val seeds = SEEDS
        val choice = prefs.getInt("color", 0)
        val seed = if (choice == 1 && Build.VERSION.SDK_INT >= 31) getColor(android.R.color.system_accent1_500) else seeds[choice].toInt()
        ui = Look(this, dark, seed, mode == 3 || prefs.getBoolean("amoled", false), choice != 0)
        window.statusBarColor = ui.panel
        window.navigationBarColor = ui.panel
        if (!dark) window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        header = ui.label("", 20f, ui.text, ui.bold).apply {
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            setBackgroundColor(ui.panel)
            setSingleLine()
            setOnClickListener { if (page == 3) togglePoints() }
        }
        list = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1) {
            override fun getView(position: Int, old: android.view.View?, parent: android.view.ViewGroup) =
                (super.getView(position, old, parent) as TextView).apply { typeface = ui.regular; setTextColor(ui.text) }
        }
        val view = ListView(this).apply {
            adapter = list
            setOnItemClickListener { _, _, i, _ -> edit(i) }
        }
        map = MapView(this, ::edit) { x, y ->
            confirm("Add a point here?") { if (map.isGeographic) addWorld(y, x, 0.0, "") else addPlan(x, y, 0.0, "") }
        }
        map.show = prefs.getInt("show", 146)
        plan = FrameLayout(this).apply { addView(view); addView(map) }
        pages = ScrollView(this).apply { isFillViewport = true }
        fabs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER_HORIZONTAL }
        val body = FrameLayout(this).apply {
            addView(plan)
            addView(pages)
            addView(fabs, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.END or android.view.Gravity.BOTTOM).apply { setMargins(0, 0, ui.dp(12), ui.dp(12)) })
        }
        navBar = LinearLayout(this).apply { setBackgroundColor(ui.panel) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(ui.bg)
            addView(header)
            addView(android.view.View(context).apply { setBackgroundColor(ui.line) }, LinearLayout.LayoutParams(-1, 2))
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(android.view.View(context).apply { setBackgroundColor(ui.line) }, LinearLayout.LayoutParams(-1, 2))
            addView(navBar)
        })
        page = state?.getInt("page") ?: 0
        val last = getPreferences(MODE_PRIVATE).getString("last", null)?.let(::File)
        if (last != null && hasPoints(last)) attempt { show(load(last.name, last.readBytes()), last) }
        refresh()
        if (state == null) handle(intent)
    }

    @Deprecated("Deprecated in Java")
    override fun onRetainNonConfigurationInstance(): Any = Triple(drawing, dxfText, draft)

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        handle(i)
    }

    @Suppress("DEPRECATION")
    internal fun handle(i: Intent) {
        val uri = when (i.action) {
            Intent.ACTION_VIEW -> i.data
            Intent.ACTION_SEND -> i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            else -> null
        }
        uri?.let(::read)
    }

    internal fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    internal fun attempt(block: () -> Unit) {
        runCatching(block).onFailure { toast(it.message ?: "Failed") }
    }

    internal fun read(uri: Uri) = attempt {
        var name = uri.lastPathSegment ?: "points.txt"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        review(name, bytes)
    }

    internal fun review(name: String, bytes: ByteArray, source: File? = null) {
        draft = Draft(name.substringAfterLast('/'), decode(bytes), source)
        if (page != 6) reviewFrom = page
        go(6)
    }

    internal fun openDraft() = attempt {
        val x = draft ?: return@attempt
        val d = load(x.name, x.text.toByteArray())
        val own = x.source?.takeIf { it.extension.lowercase() == "txt" && it.parentFile == dir }
        if (own != null) { show(d, own); if (x.text != own.readText()) save(); go(3) } else importData(x.name, d)
        if (d.skipped > 0) toast("Skipped ${d.skipped} lines")
    }

    internal fun saveDraft() = attempt {
        val x = draft ?: return@attempt
        var name = x.name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "-").ifBlank { "field" }
        if (!name.lowercase().endsWith(".txt") && x.source?.name != name) {
            if (name.substringAfterLast('.', "").lowercase() !in listOf("csv", "kml", "gpx")) name += ".txt"
        }
        val out = x.source?.takeIf { it.parentFile == dir && it.name == name } ?: File(dir, name)
        require(out == x.source || !out.exists()) { "A file with that name exists. Choose another name." }
        out.writeText(x.text)
        x.source = out
        x.name = name
        remember(out)
        toast("Saved to ${out.path}")
        render()
    }

    internal fun importData(name: String, d: Data) = attempt {
        // Edits go to a copy; the source file stays untouched.
        show(d, unique(name.substringAfterLast('/').substringBeforeLast('.'), "txt"))
        save()
        go(3)
    }

    internal fun unique(stem: String, ext: String) =
        generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) "$stem.$ext" else "$stem-$it.$ext") }.first { !it.exists() }

    internal fun show(d: Data, f: File) {
        data = d
        file = f
        if (hasPoints(f)) remember(f)
        refresh()
    }

    internal fun remember(f: File) = prefs.edit().putString("last", f.path)
        .putString("recent", (listOf(f.path) + prefs.getString("recent", "")!!.split('\n')).filter { it.isNotEmpty() }.distinct().take(20).joinToString("\n")).apply()

    /** False for a missing file or one holding only the header line. */
    internal fun hasPoints(f: File) = f.isFile && (f.length() > 64 || runCatching { load(f.name, f.readBytes()) }.isSuccess)

    internal fun refresh() {
        render()
        list.clear()
        list.addAll(data.pts.map { "${it.p}   ${it.d}\n${it.e}, ${it.n}, ${it.z}" })
        map.update(data, crs, drawing.filterKeys { it !in hidden }.values.flatten(), shown != file)
        shown = file
        map.texts(dxfText)
        map.marker = prefs.getInt("marker", 10).toFloat()
        map.spacing = prefs.getInt("spacing", 0)
        map.style = prefs.getInt("style", 0)
        map.accent = ui.accent
        map.setBackgroundColor(intArrayOf(if (ui.dark) 0xFF0C1117.toInt() else 0xFFF8FAFC.toInt(), android.graphics.Color.BLACK, android.graphics.Color.WHITE)[prefs.getInt("back", 0)])
    }

    internal fun save() = attempt {
        val f = file ?: return@attempt
        if (data.pts.isNotEmpty() || f.exists()) { f.writeText(toText(data)); remember(f) }
    }

    internal fun fresh() = show(Data(mutableListOf(), true), unique("field", "txt"))

    @Suppress("DEPRECATION")
    internal fun open() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, i: Intent?) {
        if (res == RESULT_OK) i?.data?.let { when (req) {
            5 -> readPhoto(it)
            6 -> attempt {
                hidden.clear()
                val source = decode(contentResolver.openInputStream(it)!!.use { s -> s.readBytes() })
                drawing = readDxf(source)
                dxfText = readDxfText(source)
                map.visibility = android.view.View.VISIBLE
                refresh()
                map.post { map.fit() }
            }
            else -> read(it)
        } }
    }

    internal fun newFile() {
        ask("New file", "File name") { name ->
            val stem = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "field" }
            show(Data(mutableListOf(), true), unique(stem, "txt"))
            go(3)
        }
    }

    internal fun pickCrs() {
        val all = CRS_NAMES.map { it.second } + "Custom (EPSG or PROJ)"
        val at = CRS_NAMES.indexOfFirst { it.first == crs }.let { if (it < 0) all.lastIndex else it }
        choose(all, selected = at) { i ->
            if (i < CRS_NAMES.size) applyCrs(CRS_NAMES[i].first)
            else ask("Coordinate system", "EPSG:32638 or +proj=…") {
                if (convert(31.0, 30.0, it, false, false) == null) toast("Unsupported CRS") else applyCrs(it)
            }
        }
    }

    internal fun go(to: Int) {
        page = to
        render()
    }

    internal fun open(f: File) = attempt { review(f.name, f.readBytes(), f) }

    internal fun fileActions(f: File) = choose(listOf("Open", "Share", "Delete"), listOf("eye", "share", "delete")) {
        when (it) {
            0 -> open(f)
            1 -> share(f)
            else -> confirm("Delete ${f.name}?") {
                f.delete()
                if (f == file) { file = null; data = Data(mutableListOf(), true); refresh() }
                render()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (page == 6) go(reviewFrom)
        else if (page == 3 && map.visibility != android.view.View.VISIBLE) togglePoints()
        else if (page >= 4) go(2)
        else if (page != 0) go(0)
        else super.onBackPressed()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("page", page)
    }

    internal fun applyCrs(c: String) {
        crs = c
        getPreferences(MODE_PRIVATE).edit().putString("crs", c).apply()
        refresh()
    }

    @Suppress("DEPRECATION")
    internal fun openDxf() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 6)

    internal fun addMenu() = choose(listOf("My location", if (recorder == null) "Record while moving" else "Stop recording", "Type coordinates", "From a photo"),
        listOf("map-pin", "restore", "edit", "eye")) {
        when (it) {
            0 -> addGps()
            1 -> toggleRecording()
            2 -> typedPoint()
            else -> photo()
        }
    }

    internal fun addGps() {
        val l = here?.takeIf { android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 10_000_000_000 }
            ?: return toast("Waiting for location")
        addWorld(l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else 0.0, "")
        toast("±${l.accuracy.toInt()} m")
    }

    internal fun addWorld(lat: Double, lon: Double, z: Double, note: String) {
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

    internal fun edit(i: Int) {
        val p = data.pts[i]
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val f = listOf("Point" to p.p, "East / Lon" to "${p.e}", "North / Lat" to "${p.n}", "Z" to "${p.z}", "Description" to p.d).map { (h, v) ->
            box.addView(ui.label(h, 12f, ui.muted).apply { setPadding(ui.dp(4), ui.dp(6), 0, ui.dp(2)) })
            field(h, v).also { box.addView(it) }
        }
        dialog(distance(p).ifEmpty { "Point ${p.p}" }, box, "Save", extra = "Delete", onExtra = { data.pts.removeAt(i); save(); refresh() }) {
            val v = f.map { it.text.toString() }
            val e = v[1].toDoubleOrNull()
            val n = v[2].toDoubleOrNull()
            if (e == null || n == null) toast("Invalid number")
            else {
                data.pts[i] = Pt(v[0], e, n, v[3].toDoubleOrNull() ?: 0.0, v[4])
                save()
                refresh()
            }
            e != null && n != null
        }
    }

    internal fun exportMenu() {
        if (data.pts.isEmpty()) return toast("No points")
        val types = listOf("csv", "kml", "gpx", "dxf", "txt")
        choose(types.map { it.uppercase() }, List(types.size) { "share" }) { i ->
            attempt {
                val out = File(dir, "export").apply { mkdirs() }.resolve("${file?.nameWithoutExtension ?: "points"}.${types[i]}")
                out.writeText(export(types[i], data, crs))
                share(out)
            }
        }
    }

    internal fun distance(p: Pt): String {
        val l = here ?: return ""
        val g = convert(p.e, p.n, crs, data.geo, true) ?: return ""
        val out = FloatArray(1)
        Location.distanceBetween(l.latitude, l.longitude, g.second, g.first, out)
        return if (prefs.getInt("units", 0) == 1) "${(out[0] * 3.28084).toInt()} ft away" else "${out[0].toInt()} m away"
    }

    internal fun confirm(message: String, action: () -> Unit) {
        dialog(message) { action(); true }
    }

    internal fun share(out: File) {
                val uri = Uri.Builder().scheme("content").authority("$packageName.share").path(out.path).build()
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri("", uri)
                startActivity(Intent.createChooser(send, "Share file"))
    }

    internal fun displayOptions() = checks("Display options",
        listOf("Line", "Labels", "Description", "Elevation", "Grid", "Axis values", "Scale bar", "North arrow"),
        { map.show and (1 shl it) != 0 }, "Grid spacing", {
            val steps = listOf(0, 1, 5, 10, 25, 50, 100, 500)
            choose(steps.map { m -> if (m == 0) "Auto" else "$m m" }, selected = steps.indexOf(prefs.getInt("spacing", 0))) { s ->
                prefs.edit().putInt("spacing", steps[s]).apply()
                refresh()
            }
        }) { i, on ->
        map.show = if (on) map.show or (1 shl i) else map.show and (1 shl i).inv()
        prefs.edit().putInt("show", map.show).apply()
    }

    internal fun dxfLayers() {
        if (drawing.isEmpty()) return openDxf()
        val names = drawing.keys.toList()
        checks("DXF layers", names, { names[it] !in hidden }, "Remove DXF", { drawing = mapOf(); dxfText = listOf(); refresh() }) { i, on ->
            if (on) hidden.remove(names[i]) else hidden.add(names[i])
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        render()
        @Suppress("DEPRECATION")
        val screen = windowManager.defaultDisplay
        screen.supportedModes.filter { it.physicalWidth == screen.mode.physicalWidth }.maxByOrNull { it.refreshRate }
            ?.let { window.attributes = window.attributes.apply { preferredDisplayModeId = it.modeId } }
        if (checkSelfPermission(ACCESS_COARSE_LOCATION) != 0) {
            if (!asked) requestPermissions(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), 2)
            asked = true
        } else locate()
    }

    internal var asked = false

    override fun onRequestPermissionsResult(req: Int, p: Array<out String>, r: IntArray) {
        if (req == 3) pickPhoto() else locate()
    }

    internal fun locate() {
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
            map.me = l
            if (recorder?.due(l) == true) addWorld(l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else 0.0, "track")
        }
    }

    @Deprecated("Required on Android 10")
    override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}
}
