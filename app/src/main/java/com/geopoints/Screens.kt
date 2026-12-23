package com.geopoints

import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File

const val VERSION = "0.20.0"
val SEEDS = longArrayOf(0, 0xFF006EF5, 0xFF006CAA, 0xFF387D44, 0xFF7852BE, 0xFFB83A68, 0xFF72BCD4)

private fun MainActivity.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
private fun LinearLayout.put(v: View, gap: Int = 0, w: Int = -1, h: Int = -2) =
    addView(v, LinearLayout.LayoutParams(w, h).apply { topMargin = gap })

/** A list row: icon in a circle, two lines and a chevron or other tail. */
private fun MainActivity.item(icon: String, name: String, sub: String, tail: View? = null, action: () -> Unit = {}) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    background = ui.round(ui.card, 14)
    setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
    addView(ui.icon(icon, ui.accent).apply {
        background = ui.round(ui.bg, 20)
        setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10))
    }, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
    addView(column().apply {
        setPadding(ui.dp(14), 0, 0, 0)
        put(ui.label(name, 16f))
        if (sub.isNotEmpty()) put(ui.label(sub, 12.5f, ui.muted))
    }, LinearLayout.LayoutParams(0, -2, 1f))
    addView(tail ?: ui.icon("chevron", ui.muted), if (tail == null) LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)) else LinearLayout.LayoutParams(-2, -2))
    setOnClickListener { action() }
}

private fun MainActivity.segmented(items: List<String>, selected: Int, pick: (Int) -> Unit) = LinearLayout(this).apply {
    items.forEachIndexed { i, name ->
        val on = i == selected
        addView(ui.label(name, 14f, if (on) ui.on else ui.text, ui.bold).apply {
            gravity = Gravity.CENTER
            background = ui.round(if (on) ui.accent else ui.bg, if (on) 24 else 10)
            setOnClickListener { pick(i) }
        }, LinearLayout.LayoutParams(0, ui.dp(46), 1f).apply { marginEnd = ui.dp(3) })
    }
}

private fun MainActivity.group(vararg views: View) = column().apply {
    background = ui.round(ui.card, 14)
    setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
    views.forEachIndexed { i, v -> put(v, if (i == 0) 0 else ui.dp(8)) }
}

private fun MainActivity.sheet(fill: (LinearLayout, Dialog) -> Unit) {
    val d = Dialog(this)
    val box = column().apply {
        setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(16))
        background = ui.round(ui.panel, 28)
    }
    box.addView(View(this).apply { background = ui.round(ui.muted, 2) },
        LinearLayout.LayoutParams(ui.dp(36), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(10) })
    fill(box, d)
    d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
    d.setContentView(ScrollView(this).apply { addView(box) })
    d.window?.setBackgroundDrawableResource(android.R.color.transparent)
    d.window?.setGravity(Gravity.BOTTOM)
    d.show()
    d.window?.setLayout(-1, -2)
}

fun MainActivity.choose(items: List<String>, pick: (Int) -> Unit) = sheet { box, d ->
    items.forEachIndexed { i, name -> box.put(item("chevron", name, "") { d.dismiss(); pick(i) }, ui.dp(3)) }
}

fun MainActivity.togglePoints() {
    map.visibility = if (map.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    render()
}

private fun MainActivity.moreSheet() = sheet { box, d ->
    fun row(icon: String, name: String, sub: String, action: () -> Unit) = box.put(item(icon, name, sub) { d.dismiss(); action() }, ui.dp(3))
    row("eye", "Display options", "Line, labels, grid, scale bar") { more() }
    row("select-window", "Zoom to a window", "Drag a box on the map") { map.windowZoom = true }
    row("page", "DXF drawing", "Add one, or choose its layers") { openDxf() }
    box.put(ui.label("Export and share", 14f), ui.dp(8))
    val types = listOf("csv", "kml", "gpx", "dxf")
    box.put(segmented(types.map { it.uppercase() }, -1) { i ->
        d.dismiss()
        attempt {
            require(data.pts.isNotEmpty()) { "No points to export" }
            val out = File(dir, "export").apply { mkdirs() }.resolve("${file?.nameWithoutExtension ?: "points"}.${types[i]}")
            out.writeText(export(types[i], data, crs))
            share(out)
        }
    }, ui.dp(6))
    row("add", "New point list", "Start an empty field file") { newFile() }
}

private fun MainActivity.fab(icon: String, size: Int, fill: Int, ink: Int, action: () -> Unit) {
    val button = ui.icon(icon, ink).apply {
        background = ui.round(fill, if (size > 56) 20 else size / 2)
        val pad = ui.dp(size * 3 / 10)
        setPadding(pad, pad, pad, pad)
        setOnClickListener { action() }
    }
    fabs.addView(button, LinearLayout.LayoutParams(ui.dp(size), ui.dp(size)).apply { topMargin = ui.dp(10) })
}

private fun MainActivity.settingsPage(box: LinearLayout) {
    fun head(s: String) = box.put(ui.label(s, 16f, ui.accent, ui.bold).apply { setPadding(ui.dp(4), ui.dp(14), 0, ui.dp(4)) })
    fun add(v: View) = box.put(v, ui.dp(4))
    fun save(key: String, value: Int) { prefs.edit().putInt(key, value).apply() }

    head("Defaults")
    add(group(ui.label("Source coordinate system", 16f, ui.text, ui.bold),
        ui.label((if (crs == CRS[0]) "Auto (WGS84 degrees)" else crs) + "  ▾", 14f).apply {
            background = ui.round(ui.bg, 8)
            setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
            setOnClickListener { pickCrs() }
        }))
    add(group(ui.label("Units", 16f, ui.text, ui.bold), segmented(listOf("Metric", "Imperial"), prefs.getInt("units", 0)) { save("units", it); render() }))

    head("Appearance")
    fun bar(color: Int) = View(this).apply { background = ui.round(color, 6) }
    val preview = column().apply {
        background = ui.round(ui.bg, 16)
        setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(14))
        put(ui.label("Preview", 15f, ui.text, ui.bold))
        put(bar(ui.card), ui.dp(12), ui.dp(180), ui.dp(16))
        put(bar(ui.card), ui.dp(8), ui.dp(130), ui.dp(16))
        put(bar(ui.accent), ui.dp(16), ui.dp(40), ui.dp(12))
    }
    add(group(preview, ui.label("Mode", 14f), segmented(listOf("System", "Light", "Dark"), prefs.getInt("theme", 0).coerceAtMost(2)) { save("theme", it); recreate() }))

    val names = listOf("Classic", "Dynamic", "Ocean", "Forest", "Violet", "Rose", "Custom")
    val choice = prefs.getInt("color", 0)
    val dots = GridLayout(this).apply {
        columnCount = 5
        names.indices.forEach { i ->
            val color = if (i == 0) 0xFFEA580C.toInt() else SEEDS[i].toInt()
            addView(ui.label(if (i == choice) "●" else "", 14f, -1).apply {
                gravity = Gravity.CENTER
                background = ui.round(color, if (i == choice) 12 else 22)
                setOnClickListener { save("color", i); recreate() }
            }, GridLayout.LayoutParams().apply { width = ui.dp(44); height = ui.dp(44); setMargins(0, 0, ui.dp(12), ui.dp(8)) })
        }
    }
    add(group(ui.label("App theme: ${names[choice]}", 14f), dots))
    add(group(ui.label("Plan background", 14f), segmented(listOf("CAD", "Black", "White"), prefs.getInt("back", 0)) { save("back", it); refresh() }))
    @Suppress("UseSwitchCompatOrMaterialCode")
    val toggle = Switch(this).apply {
        isChecked = prefs.getBoolean("amoled", false)
        setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("amoled", on).apply(); recreate() }
    }
    add(item("settings", "AMOLED mode", "Pure black in dark mode", toggle) { toggle.toggle() })

    head("Other")
    add(item("phone", "System", "Android app info and permissions") {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    })
    add(item("restore", "Reset all settings", "Recent files are kept") {
        confirm("Reset all settings?") {
            val recent = prefs.getString("recent", "")
            prefs.edit().clear().putString("recent", recent).apply()
            columnOrder = 0
            recreate()
        }
    })

    head("App information")
    add(item("sparkle", "What's New", "See the latest features and fixes in v$VERSION") { go(4) })
    add(item("help", "About", "Developed by Eng. Ahmed Wael") { go(5) })
    add(item("info", "Version", "v$VERSION", View(this)))
}

fun MainActivity.render() {
    header.text = when (page) { 0 -> "Recent"; 1 -> "File"; 2 -> "Settings"; 3 -> "☰  ${file?.name ?: "Plan view"}"; 4 -> "←  What's New"; else -> "←  About" }
    header.textSize = if (page == 3) 16f else 20f
    if (page >= 4) header.setOnClickListener { go(2) } else header.setOnClickListener { if (page == 3) togglePoints() }
    plan.visibility = if (page == 3) View.VISIBLE else View.GONE
    pages.visibility = if (page == 3) View.GONE else View.VISIBLE
    val box = column().apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(24)) }
    fabs.removeAllViews()
    fun entry(icon: String, name: String, action: () -> Unit) = item(icon, name, "", View(this), action).also { box.put(it, ui.dp(6)) }
    when (page) {
        0 -> {
            val recent = prefs.getString("recent", "")!!.split('\n').map(::File).filter { it.isFile }
            if (recent.isEmpty()) {
                box.gravity = Gravity.CENTER
                box.put(ui.icon("page", ui.muted), 0, -1, ui.dp(56))
                box.put(ui.label("No recent files", 17f, ui.muted, ui.bold).apply { gravity = Gravity.CENTER }, ui.dp(12))
                box.put(ui.label("Tap + to create a file", 14f, ui.muted).apply { gravity = Gravity.CENTER }, ui.dp(6))
            }
            for (f in recent) item("page", f.name, "", ui.label("⋮", 20f, ui.muted).apply { setOnClickListener { fileActions(f) } }) { open(f) }
                .also { box.put(it, ui.dp(6)) }
            fab("map", 48, ui.card, ui.accent) { if (file == null) fresh(); go(3) }
            fab("add", 68, ui.accent, ui.on) { newFile() }
        }
        1 -> {
            val root = Environment.getExternalStorageDirectory()
            val at = folder ?: root
            box.put(ui.label("Phone storage/" + at.path.removePrefix(root.path).removePrefix("/"), 13f, ui.muted))
            if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) entry("page", "Allow file access") {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            }
            if (at != root) entry("back", "..") { folder = at.parentFile; render() }
            at.listFiles { f -> !f.isHidden && (f.isDirectory || f.extension.lowercase() in listOf("txt", "csv", "kml", "gpx")) }.orEmpty()
                .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).forEach { f ->
                    entry(if (f.isDirectory) "folder" else "page", if (f.isDirectory) "${f.name}/" else f.name) {
                        if (f.isDirectory) { folder = f; render() } else open(f)
                    }.setOnLongClickListener { if (f.isFile) fileActions(f); true }
                }
            entry("select-window", "Other locations") { open() }
        }
        2 -> settingsPage(box)
        3 -> {
            if (map.visibility == View.VISIBLE) {
                fab("more", 48, ui.card, ui.text) { moreSheet() }
                fab("map", 48, ui.card, ui.text) {
                    choose(listOf("Plan only", "Streets", "Satellite", "Topographic")) { map.layer = it }
                }
                fab("expand", 48, ui.card, ui.text) { map.fit() }
                fab("map-pin", 48, ui.card, 0xFF2563EB.toInt()) {
                    map.me?.let { map.center(it.longitude, it.latitude) } ?: toast("Waiting for your position…")
                }
            }
            fab("add", 64, ui.accent, ui.on) { addMenu() }
        }
        4 -> for (r in CHANGELOG) box.put(group(
            ui.label(r.version, 16f, ui.accent, ui.bold), ui.label(r.title, 15f, ui.text, ui.bold),
            ui.label(r.notes.joinToString("\n") { "•  $it" }, 13f, ui.muted)), ui.dp(8))
        else -> {
            box.gravity = Gravity.CENTER_HORIZONTAL
            box.put(ImageView(this).apply { setImageResource(R.drawable.ic_logo) }, ui.dp(8), ui.dp(72), ui.dp(72))
            fun line(s: String, size: Float, color: Int) = box.put(ui.label(s, size, color).apply { gravity = Gravity.CENTER }, ui.dp(8))
            line("GeoPoints-Kln", 24f, ui.text)
            line("Version $VERSION", 14f, ui.muted)
            line("Developed by Eng. Ahmed Wael", 15f, ui.accent)
            line("Plot survey points on a plan from a simple text, CSV or KML file.", 14f, ui.muted)
            line("Pick your coordinate system once in Settings. Points are normalized to WGS84 (EPSG:4326).", 13f, ui.muted)
            box.put(ui.label("CREDITS", 13f, ui.muted), ui.dp(20))
            box.put(group(ui.label("Kotlin. Projections: Proj4J. Typeface: Google Sans Flex. Icons: Material Symbols.", 13f, ui.muted)), ui.dp(6))
        }
    }
    val scroll = pages.scrollY
    val same = pages.tag == page
    pages.tag = page
    pages.removeAllViews()
    pages.addView(box)
    if (same) pages.post { pages.scrollY = scroll } else pages.scrollY = 0
    navBar.removeAllViews()
    listOf("home" to "Home", "page" to "File", "settings" to "Settings").forEachIndexed { i, (icon, name) ->
        val on = i == when (page) { 3 -> 1; 4, 5 -> 2; else -> page }
        navBar.addView(column().apply {
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(10), 0, ui.dp(10))
            val pill = ui.icon(if (on) "$icon-fill" else icon, if (on) ui.text else ui.muted)
            pill.setPadding(0, ui.dp(5), 0, ui.dp(5))
            if (on) pill.background = ui.round(ui.accent and 0x00FFFFFF or 0x4D000000, 16)
            put(pill, 0, ui.dp(64), ui.dp(32))
            put(ui.label(name, 12.5f, if (on) ui.text else ui.muted, if (on) ui.bold else ui.regular).apply { gravity = Gravity.CENTER }, ui.dp(2))
            setOnClickListener { folder = null; go(i) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }
}
