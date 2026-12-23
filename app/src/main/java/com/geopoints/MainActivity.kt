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
    private lateinit var ui: Look
    private lateinit var plan: FrameLayout
    private lateinit var pages: ScrollView
    private lateinit var navBar: LinearLayout
    private var page = 0
    private var folder: File? = null
    private lateinit var map: MapView
    private var drawing = mapOf<String, List<List<Pair<Double, Double>>>>()
    private val hidden = mutableSetOf<String>()
    private var dxfText = listOf<Pair<Pair<Double, Double>, String>>()
    private val prefs get() = getPreferences(MODE_PRIVATE)
    private var shown: File? = null
    private lateinit var list: ArrayAdapter<String>

    private val dir: File
        get() {
            val shared = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
            val base = if (shared) File(Environment.getExternalStorageDirectory(), "Documents/GeoPoints") else filesDir
            return base.apply { if (!mkdirs() && !canWrite()) return filesDir }
        }

    override fun onCreate(state: Bundle?) {
        val mode = prefs.getInt("theme", 0)
        val dark = mode >= 2 || mode == 0 && resources.configuration.uiMode and 0x30 == 0x20
        setTheme(if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(state)
        if (prefs.getInt("theme", 0) == 3) window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        (lastNonConfigurationInstance as? Pair<*, *>)?.let {
            @Suppress("UNCHECKED_CAST")
            drawing = it.first as Map<String, List<List<Pair<Double, Double>>>>
            @Suppress("UNCHECKED_CAST")
            dxfText = it.second as List<Pair<Pair<Double, Double>, String>>
        }
        crs = getPreferences(MODE_PRIVATE).getString("crs", CRS[0])!!
        columnOrder = getPreferences(MODE_PRIVATE).getInt("order", 0)
        val seeds = longArrayOf(0, 0xFF6750A4, 0xFF006CAA, 0xFF387D44, 0xFF7852BE, 0xFFB83A68)
        val choice = prefs.getInt("color", 0)
        val seed = if (choice == 1 && Build.VERSION.SDK_INT >= 31) getColor(android.R.color.system_accent1_500) else seeds[choice].toInt()
        ui = Look(this, dark, seed, mode == 3)
        window.statusBarColor = ui.panel
        window.navigationBarColor = ui.panel
        if (!dark) window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        title = ui.label("", 20f, ui.text, ui.bold).apply {
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
            setBackgroundColor(ui.panel)
            setSingleLine()
            setOnClickListener { if (page == 3) mapMenu() }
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
        map.visibility = android.view.View.GONE
        map.show = prefs.getInt("show", 2)
        val add = ui.icon("add", ui.on).apply {
            background = ui.round(ui.accent, 20)
            setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18))
            setOnClickListener { if (page == 3) addMenu() else newFile() }
        }
        plan = FrameLayout(this).apply { addView(view); addView(map) }
        pages = ScrollView(this)
        val body = FrameLayout(this).apply {
            addView(plan)
            addView(pages)
            addView(add, FrameLayout.LayoutParams(ui.dp(64), ui.dp(64), android.view.Gravity.END or android.view.Gravity.BOTTOM).apply { setMargins(0, 0, ui.dp(16), ui.dp(16)) })
        }
        navBar = LinearLayout(this).apply { setBackgroundColor(ui.panel) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(ui.bg)
            addView(title)
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(navBar)
        })
        page = state?.getInt("page") ?: 0
        val last = getPreferences(MODE_PRIVATE).getString("last", null)?.let(::File)
        if (last?.exists() == true) attempt { show(load(last.name, last.readBytes()), last) }
        refresh()
        if (state == null) handle(intent)
    }

    @Deprecated("Deprecated in Java")
    override fun onRetainNonConfigurationInstance(): Any = drawing to dxfText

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
        review(name, bytes)
    }

    /** Preview with column order before the file is imported. */
    private fun review(name: String, bytes: ByteArray): Unit = attempt {
        val d = load(name, bytes)
        val sample = d.pts.take(5).joinToString("\n") { "${it.p}: E ${it.e}, N ${it.n}, Z ${it.z} ${it.d}" }
        AlertDialog.Builder(this).setTitle("$name · ${d.pts.size} points").setMessage(sample)
            .setPositiveButton("Open") { _, _ -> importData(name, d) }
            .setNeutralButton("Columns") { _, _ ->
                choose(listOf("Auto", "P E N Z D", "P N E Z D")) {
                    columnOrder = it
                    prefs.edit().putInt("order", it).apply()
                    review(name, bytes)
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun importData(name: String, d: Data) = attempt {
        // Edits go to a copy; the source file stays untouched.
        show(d, unique(name.substringAfterLast('/').substringBeforeLast('.'), "txt"))
        save()
        go(3)
        if (d.skipped > 0) toast("Skipped ${d.skipped} lines")
    }

    private fun unique(stem: String, ext: String) =
        generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) "$stem.$ext" else "$stem-$it.$ext") }.first { !it.exists() }

    private fun show(d: Data, f: File) {
        data = d
        file = f
        getPreferences(MODE_PRIVATE).edit().putString("last", f.path)
            .putString("recent", (listOf(f.path) + prefs.getString("recent", "")!!.split('\n')).filter { it.isNotEmpty() }.distinct().take(20).joinToString("\n")).apply()
        refresh()
    }

    private fun refresh() {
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
        map.setBackgroundColor(intArrayOf(0, android.graphics.Color.BLACK, android.graphics.Color.WHITE)[prefs.getInt("back", 0)])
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

    private fun choose(items: List<String>, pick: (Int) -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12))
            background = ui.round(ui.panel, 28)
        }
        val sheet = android.app.Dialog(this)
        items.forEachIndexed { i, item ->
            box.addView(ui.row("chevron", item, "") { sheet.dismiss(); pick(i) }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(3) })
        }
        sheet.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        sheet.setContentView(ScrollView(this).apply { addView(box) })
        sheet.window?.setBackgroundDrawableResource(android.R.color.transparent)
        sheet.window?.setGravity(android.view.Gravity.BOTTOM)
        sheet.show()
        sheet.window?.setLayout(-1, -2)
    }

    private fun newFile() {
        ask("File name") { name ->
            val stem = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "field" }
            show(Data(mutableListOf(), true), unique(stem, "txt"))
            save()
            go(3)
        }
    }

    private fun pickCrs() {
        choose(CRS + "Custom (EPSG or PROJ)") { i ->
            if (i < CRS.size) setCrs(CRS[i])
            else ask("EPSG:32638 or +proj=…") {
                if (convert(31.0, 30.0, it, false, false) == null) toast("Unsupported CRS") else setCrs(it)
            }
        }
    }

    private fun go(to: Int) {
        page = to
        render()
    }

    private fun open(f: File) = attempt {
        show(load(f.name, f.readBytes()), if (f.extension.lowercase() == "txt") f else unique(f.nameWithoutExtension, "txt"))
        go(3)
    }

    private fun fileActions(f: File) = choose(listOf("Open", "Share", "Delete")) {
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

    private fun render() {
        title.text = when (page) { 0 -> "Recent"; 1 -> "File"; 2 -> "Settings"; else -> "${file?.name ?: "Plan view"} · ${data.pts.size}" }
        plan.visibility = if (page == 3) android.view.View.VISIBLE else android.view.View.GONE
        pages.visibility = if (page == 3) android.view.View.GONE else android.view.View.VISIBLE
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(96))
        }
        fun item(icon: String, name: String, sub: String, action: () -> Unit) = ui.row(icon, name, sub, action)
            .also { box.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = ui.dp(4) }) }
        when (page) {
            0 -> {
                val recent = prefs.getString("recent", "")!!.split('\n').map(::File).filter { it.isFile }
                if (recent.isEmpty()) box.addView(ui.label("No recent files\nTap + to create a file", 15f, ui.muted))
                for (f in recent) item("page", f.name, "") { open(f) }.setOnLongClickListener { fileActions(f); true }
            }
            1 -> {
                val root = Environment.getExternalStorageDirectory()
                val at = folder ?: dir
                if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) item("folder", "Allow file access", "See your phone's files here") {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                }
                item("select-window", "Other locations", "SD cards and Drive") { open() }
                val up = at.parentFile
                if (up != null && at != root && at.path.startsWith(root.path)) item("back", "..", "") { folder = up; render() }
                at.listFiles { f -> f.isDirectory || f.extension.lowercase() in listOf("txt", "csv", "kml", "gpx") }.orEmpty()
                    .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).forEach { f ->
                        item(if (f.isDirectory) "folder" else "page", f.name, "") { if (f.isDirectory) { folder = f; render() } else open(f) }
                            .setOnLongClickListener { if (f.isFile) fileActions(f); true }
                    }
            }
            2 -> {
                item("map-pin", "Coordinate system", crs) { pickCrs() }
                item("sparkle", "App color", "") {
                    choose(listOf("Classic", "Dynamic", "Ocean", "Forest", "Violet", "Rose")) { c -> prefs.edit().putInt("color", c).apply(); recreate() }
                }
                item("view-grid", "Grid style", "") {
                    choose(listOf("Lines", "Dots", "Crosses")) { g -> prefs.edit().putInt("style", g).apply(); refresh() }
                }
                item("settings", "More", "Display, units, theme, about, reset") { more() }
            }
        }
        pages.removeAllViews()
        pages.addView(box)
        navBar.removeAllViews()
        listOf("home" to "Home", "page" to "File", "settings" to "Settings").forEachIndexed { i, (icon, name) ->
            val on = page == i || page == 3 && i == 1
            navBar.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(0, ui.dp(10), 0, ui.dp(10))
                val pill = ui.icon(if (on) "$icon-fill" else icon, if (on) ui.text else ui.muted)
                pill.setPadding(0, ui.dp(5), 0, ui.dp(5))
                if (on) {
                    pill.background = ui.round(ui.accent and 0x00FFFFFF or 0x4D000000, 16)
                    pill.scaleX = 0.6f
                    pill.animate().scaleX(1f).setDuration(150)
                }
                addView(pill, LinearLayout.LayoutParams(ui.dp(64), ui.dp(32)))
                addView(ui.label(name, 12.5f, if (on) ui.text else ui.muted, if (on) ui.bold else ui.regular))
                setOnClickListener { folder = null; go(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (page == 3 && map.visibility == android.view.View.VISIBLE) map.visibility = android.view.View.GONE
        else if (page != 0) go(0)
        else super.onBackPressed()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("page", page)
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
        AlertDialog.Builder(this).setTitle(distance(p).ifEmpty { null }).setView(box)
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
                share(out)
            }
        }
    }

    private fun info(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    private fun distance(p: Pt): String {
        val l = here ?: return ""
        val g = convert(p.e, p.n, crs, data.geo, true) ?: return ""
        val out = FloatArray(1)
        Location.distanceBetween(l.latitude, l.longitude, g.second, g.first, out)
        return if (prefs.getInt("units", 0) == 1) "${(out[0] * 3.28084).toInt()} ft away" else "${out[0].toInt()} m away"
    }

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK") { _, _ -> action() }.setNegativeButton("Cancel", null).show()
    }

    private fun share(out: File) {
                val uri = Uri.Builder().scheme("content").authority("$packageName.share").path(out.path).build()
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri("", uri)
                startActivity(Intent.createChooser(send, "Share file"))
    }

    private fun more() = choose(listOf("Display options", "Column order", "DXF layers", "About", "Theme", "Units", "Marker size", "Zoom window", "What's New", "Plan background", "Reset settings")) {
        val prefs = prefs.edit()
        when (it) {
            0 -> {
                val names = arrayOf("Line", "Labels", "Description", "Elevation", "Grid", "Axis values", "Scale bar", "North arrow")
                AlertDialog.Builder(this).setMultiChoiceItems(names, BooleanArray(8) { i -> map.show and (1 shl i) != 0 }) { _, i, on ->
                    map.show = if (on) map.show or (1 shl i) else map.show and (1 shl i).inv()
                    prefs.putInt("show", map.show).apply()
                }.setPositiveButton("OK", null)
                    .setNeutralButton("Grid spacing") { _, _ ->
                        val steps = listOf(0, 1, 5, 10, 25, 50, 100, 500)
                        choose(steps.map { m -> if (m == 0) "Auto" else "$m m" }) { s ->
                            prefs.putInt("spacing", steps[s]).apply()
                            refresh()
                        }
                    }.show()
            }
            1 -> choose(listOf("Auto", "P E N Z D", "P N E Z D")) { order ->
                columnOrder = order
                prefs.putInt("order", order).apply()
                toast("Applies to the next file you open")
            }
            2 -> {
                if (drawing.isEmpty()) toast("Add a DXF first") else {
                    val names = drawing.keys.toTypedArray()
                    AlertDialog.Builder(this).setMultiChoiceItems(names, BooleanArray(names.size) { i -> names[i] !in hidden }) { _, i, on ->
                        if (on) hidden.remove(names[i]) else hidden.add(names[i])
                        refresh()
                    }.setPositiveButton("OK", null).setNeutralButton("Remove DXF") { _, _ -> drawing = mapOf(); dxfText = listOf(); refresh() }.show()
                }
            }
            3 -> info("GeoPoints 0.19.0", "Developed by Eng. Ahmed Wael")
            4 -> choose(listOf("System", "Light", "Dark", "AMOLED")) { t -> prefs.putInt("theme", t).apply(); recreate() }
            5 -> choose(listOf("Metric", "Imperial")) { u -> prefs.putInt("units", u).apply() }
            6 -> choose(listOf("Small", "Medium", "Large")) { m ->
                prefs.putInt("marker", intArrayOf(6, 10, 16)[m]).apply()
                refresh()
            }
            7 -> {
                map.visibility = android.view.View.VISIBLE
                map.windowZoom = true
                toast("Drag a box on the map")
            }
            8 -> info("What's New", CHANGELOG)
            9 -> choose(listOf("Default", "Black", "White")) { b -> prefs.putInt("back", b).apply(); refresh() }
            else -> confirm("Reset all settings?") {
                prefs.clear().apply()
                crs = CRS[0]
                columnOrder = 0
                recreate()
            }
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
            map.me = l
            if (recorder?.due(l) == true) addWorld(l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else 0.0, "track")
        }
    }

    @Deprecated("Required on Android 10")
    override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) {}
}
