package com.geopoints

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.File

const val VERSION = "0.24.0"
class Draft(var name: String, var text: String, var source: File?)
val CRS_NAMES = listOf(CRS[0] to "WGS84 degrees", "EPSG:32635" to "WGS84 / UTM 35N", "EPSG:32636" to "WGS84 / UTM 36N",
    "EPSG:32637" to "WGS84 / UTM 37N", "EPSG:22992" to "Egypt 1907 / Red Belt", "EPSG:22991" to "Egypt 1907 / Blue Belt",
    "EPSG:22993" to "Egypt 1907 / Purple Belt", "EPSG:22994" to "Egypt 1907 / Extended Purple Belt")
val SEEDS = longArrayOf(0, 0xFF006EF5, 0xFF006CAA, 0xFF387D44, 0xFF7852BE, 0xFFB83A68)

private fun MainActivity.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
private fun LinearLayout.put(v: View, gap: Int = 0, w: Int = -1, h: Int = -2) =
    addView(v, LinearLayout.LayoutParams(w, h).apply { topMargin = gap })

/** A list row: icon in a circle, two lines and a chevron or other tail. */
private fun MainActivity.item(icon: String, name: String, sub: String, tail: View? = null, action: () -> Unit = {}) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    background = ui.round(ui.card, 14)
    tag = "card"
    setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16))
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
    bounce()
    setOnClickListener { anchor = it; action() }
}

private fun MainActivity.segmented(items: List<String>, selected: Int, pick: (Int) -> Unit) = LinearLayout(this).apply {
    items.forEachIndexed { i, name ->
        val on = i == selected
        addView(ui.label(name, 14f, if (on) ui.on else ui.text, ui.bold).apply {
            gravity = Gravity.CENTER
            background = ui.round(if (on) ui.accent else ui.bg, if (on) 24 else 10)
            bounce()
            setOnClickListener { pick(i) }
        }, LinearLayout.LayoutParams(0, ui.dp(46), 1f).apply { marginEnd = ui.dp(3) })
    }
}

private fun MainActivity.group(vararg views: View) = column().apply {
    background = ui.round(ui.card, 14)
    tag = "card"
    setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16))
    views.forEachIndexed { i, v -> put(v, if (i == 0) 0 else ui.dp(8)) }
}

fun MainActivity.togglePoints() {
    picked = null
    map.visibility = if (map.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    render()
}

/** Stacked cards share large outer and small inner corners. */
private fun MainActivity.connect(box: LinearLayout) {
    fun card(i: Int) = box.getChildAt(i)?.tag == "card"
    for (i in 0 until box.childCount) if (card(i)) box.getChildAt(i).background = ui.corners(ui.card, !card(i - 1), !card(i + 1), 24, 4)
}

internal fun MainActivity.moreMenu() = choose(listOf("Points review", "Display options", "DXF layers", "Add DXF", "Export"),
    listOf("list", "eye", "page", "folder", "share")) {
    when (it) {
        0 -> if (data.pts.isEmpty()) toast("No points") else review(file?.name ?: "points.txt", toText(data).toByteArray(), file)
        1 -> displayOptions()
        2 -> dxfLayers()
        3 -> openDxf()
        else -> exportMenu()
    }
}

private fun MainActivity.crsField() = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    background = ui.round(ui.bg, 12).apply { setStroke(ui.dp(1), ui.line) }
    setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
    addView(ui.label(CRS_NAMES.firstOrNull { it.first == crs }?.second ?: crs, 15f), LinearLayout.LayoutParams(0, -2, 1f))
    addView(ui.icon("nav-arrow-down", ui.muted), LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)))
    setOnClickListener { anchor = it; pickCrs() }
}

private fun MainActivity.reviewPage(box: LinearLayout) {
    val x = draft ?: return
    val parsed = runCatching { load(x.name, x.text.toByteArray()) }
    fun pill(name: String, filled: Boolean, action: () -> Unit) = ui.label(name, 15f, if (filled) ui.on else ui.text, ui.bold).apply {
        gravity = Gravity.CENTER
        background = ui.round(if (filled) ui.accent else ui.card, 24)
        bounce()
        setOnClickListener { action() }
    }
    box.put(LinearLayout(this).apply {
        fun add(v: View) = addView(v, LinearLayout.LayoutParams(0, ui.dp(48), 1f).apply { marginEnd = ui.dp(6) })
        add(pill("Open", true) { openDraft() })
        add(pill("Edit text", false) { textEditor(x.name, x.text) { x.text = it; render() } })
        add(pill("Save", false) { saveDraft() })
    })
    box.put(item("edit", "File name", x.name) { ask("File name", "File name", x.name) { if (it.isNotBlank()) { x.name = it; render() } } }, ui.dp(10))
    if (!x.name.lowercase().let { it.endsWith(".kml") || it.endsWith(".gpx") }) {
        box.put(group(ui.label("Columns", 16f, ui.text, ui.bold), segmented(listOf("Auto", "P E N Z D", "P N E Z D"), columnOrder) {
            columnOrder = it
            prefs.edit().putInt("order", it).apply()
            render()
        }, ui.label("Column order applies to files without a header line.", 12f, ui.muted)), ui.dp(8))
    }
    val summary = parsed.fold({ d ->
        val p = d.pts[0]
        "${d.pts.size} points" + (if (d.skipped > 0) ", ${d.skipped} lines skipped" else "") + "\nPoint ${p.p}:  East ${p.e},  North ${p.n}"
    }, { it.message ?: "Cannot read this file" })
    box.put(ui.label(summary, 13f, ui.accent), ui.dp(10))
    val lines = x.text.lineSequence().take(200).joinToString("\n")
    box.put(HorizontalScrollView(this).apply {
        background = ui.round(ui.card, 16)
        addView(ui.label(lines, 13f, ui.text, android.graphics.Typeface.MONOSPACE).apply { setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12)) })
    }, ui.dp(8))
}

private fun MainActivity.fab(icon: String, size: Int, fill: Int, ink: Int, action: () -> Unit) {
    val button = ui.icon(icon, ink).apply {
        background = ui.round(fill, if (size > 56) 20 else size / 2)
        val pad = ui.dp(size * 3 / 10)
        setPadding(pad, pad, pad, pad)
        bounce()
        setOnClickListener { anchor = it; action() }
    }
    fabs.addView(button, LinearLayout.LayoutParams(ui.dp(size), ui.dp(size)).apply { topMargin = ui.dp(10) })
}

private fun MainActivity.settingsPage(box: LinearLayout) {
    fun head(s: String) = box.put(ui.label(s, 16f, ui.accent, ui.bold).apply { setPadding(ui.dp(4), ui.dp(14), 0, ui.dp(4)) })
    fun add(v: View) = box.put(v, ui.dp(4))
    fun save(key: String, value: Int) { prefs.edit().putInt(key, value).apply() }

    head("Defaults")
    add(group(ui.label("Source coordinate system", 16f, ui.text, ui.bold),
        crsField()))
    add(group(ui.label("Units", 16f, ui.text, ui.bold), segmented(listOf("Metric", "Imperial"), prefs.getInt("units", 0)) { save("units", it); render() }))

    head("Appearance")
    fun shape(color: Int) = View(this).apply { background = ui.round(color, 8) }
    val preview = FrameLayout(this).apply {
        background = ui.round(ui.bg, 18).apply { setStroke(ui.dp(1), ui.line) }
        fun at(v: View, w: Int, h: Int, l: Int, t: Int, g: Int = Gravity.TOP or Gravity.START) =
            addView(v, FrameLayout.LayoutParams(ui.dp(w), ui.dp(h), g).apply { setMargins(ui.dp(l), ui.dp(t), ui.dp(l), ui.dp(t)) })
        addView(ui.label("Preview", 15f, ui.text, ui.bold).apply { setPadding(ui.dp(16), ui.dp(10), 0, 0) })
        at(shape(ui.card), 210, 20, 12, 40)
        at(shape(ui.card), 150, 20, 12, 66)
        at(View(context).apply { background = ui.round(ui.accent, 20) }, 34, 34, 14, 34, Gravity.BOTTOM or Gravity.END)
        at(View(context).apply { background = ui.round(ui.muted, 7) }, 14, 14, 44, 8, Gravity.BOTTOM or Gravity.START)
        at(View(context).apply { background = ui.round(ui.muted, 7) }, 14, 14, 0, 8, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        at(View(context).apply { background = ui.round(ui.accent, 7) }, 44, 14, 28, 8, Gravity.BOTTOM or Gravity.END)
        minimumHeight = ui.dp(130)
    }
    add(group(preview, ui.label("Mode", 14f), segmented(listOf("System", "Light", "Dark"), prefs.getInt("theme", 1).coerceAtMost(2)) { save("theme", it); rebuild() }))

    val names = listOf("Classic", "Dynamic", "Ocean", "Forest", "Violet", "Rose")
    val choice = prefs.getInt("color", 0).takeIf { it in names.indices } ?: 0
    val dots = LinearLayout(this).apply {
        names.indices.forEach { i ->
            val color = if (i == 0) 0xFFEA580C.toInt() else SEEDS[i].toInt()
            addView(FrameLayout(context).apply {
                addView(ui.label(if (i == choice) "●" else "", 14f, -1).apply {
                    gravity = Gravity.CENTER
                    background = ui.round(color, if (i == choice) 11 else 20)
                    bounce()
                    setOnClickListener { save("color", i); rebuild() }
                }, FrameLayout.LayoutParams(ui.dp(38), ui.dp(38), Gravity.CENTER))
            }, LinearLayout.LayoutParams(0, ui.dp(42), 1f))
        }
    }
    add(group(ui.label("App theme: ${names[choice]}", 14f), dots))
    add(group(ui.label("Plan background", 14f), segmented(listOf("AutoCAD", "Black", "White"), prefs.getInt("back", 0)) { save("back", it); refresh() }))
    head("Other")
    add(item("phone", "System", "Android app info and permissions") {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    })
    add(item("restore", "Reset all settings", "Recent files are kept") {
        confirm("Reset all settings?") {
            val recent = prefs.getString("recent", "")
            prefs.edit().clear().putString("recent", recent).apply()
            columnOrder = 0
            rebuild()
        }
    })

    head("App information")
    add(item("sparkle", "What's New", "See the latest features and fixes in v$VERSION") { go(4) })
    add(item("help", "About", "Developed by Eng. Ahmed Wael") { go(5) })
    add(item("info", "Version", "v$VERSION", View(this).apply { visibility = View.GONE }))
    connect(box)
}

fun MainActivity.render() {
    header.text = when (page) { 0 -> "Recent"; 1 -> "Files"; 2 -> "Settings"; 3 -> "☰  ${file?.name ?: "Plan view"}"; 6 -> "←  Points review"; 4 -> "←  What's New"; else -> "←  About" }
    header.textSize = if (page == 3) 16f else 24f
    if (page == 6) header.setOnClickListener { go(reviewFrom) } else if (page >= 4) header.setOnClickListener { go(2) } else header.setOnClickListener { if (page == 3) togglePoints() }
    moreButton.visibility = if (page == 3) View.VISIBLE else View.GONE
    plan.visibility = if (page == 3) View.VISIBLE else View.GONE
    pages.visibility = if (page == 3) View.GONE else View.VISIBLE
    val box = column().apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(24)) }
    fabs.removeAllViews()
    fun outline(v: View) { v.background = ui.round(ui.card, 16).apply { setStroke(ui.dp(1), ui.line) } }
    fun entry(icon: String, name: String, action: () -> Unit) =
        item(icon, name, "", View(this).apply { visibility = View.GONE }, action).also { outline(it); box.put(it, ui.dp(8)) }
    when (page) {
        0 -> {
            val recent = prefs.getString("recent", "")!!.split('\n').map(::File).filter { hasPoints(it) }
            val sorts = listOf("Recently opened", "Name", "Size", "Date added")
            val sort = prefs.getInt("sort", 0)
            if (recent.isNotEmpty()) box.put(ui.label("⇅  ${sorts[sort]}", 14f, ui.accent, ui.bold).apply {
                background = ui.round(ui.card, 20).apply { setStroke(ui.dp(1), ui.line) }
                setPadding(ui.dp(16), ui.dp(9), ui.dp(16), ui.dp(9))
                bounce()
                setOnClickListener { anchor = it; choose(sorts, selected = sort) { s -> prefs.edit().putInt("sort", s).apply(); pages.tag = null; render() } }
            }, 0, -2)
            val ordered = when (sort) {
                1 -> recent.sortedBy { it.name.lowercase() }
                2 -> recent.sortedByDescending { it.length() }
                3 -> recent.sortedByDescending { added(it) }
                else -> recent
            }
            if (recent.isEmpty()) {
                box.gravity = Gravity.CENTER
                box.put(ui.icon("page", ui.muted), 0, -1, ui.dp(56))
                box.put(ui.label("No recent files", 17f, ui.muted, ui.bold).apply { gravity = Gravity.CENTER }, ui.dp(12))
                box.put(ui.label("Tap + to create a file", 14f, ui.muted).apply { gravity = Gravity.CENTER }, ui.dp(6))
            }
            for (f in ordered) item("page", f.name, "", ui.label("⋮", 20f, ui.muted).apply { setPadding(ui.dp(12), ui.dp(4), ui.dp(8), ui.dp(4)); setOnClickListener { anchor = it; fileActions(f) } }) { open(f) }
                .also { outline(it); box.put(it, ui.dp(8)) }
            fab("map", 48, ui.card, ui.accent) { map.visibility = View.VISIBLE; go(3) }
            fab("add", 68, ui.accent, ui.on) { newFile() }
        }
        1 -> {
            val root = Environment.getExternalStorageDirectory()
            val at = folder ?: root
            box.put(ui.label("Phone storage/" + at.path.removePrefix(root.path).removePrefix("/"), 13f, ui.muted))
            if (!hasFiles()) {
                box.put(ui.label("Allow file access to browse your point files.", 14f, ui.muted), ui.dp(12))
                entry("folder", "Allow file access") { askFiles() }
            } else {
            if (at != root) entry("back", "..") { folder = at.parentFile; render() }
            at.listFiles { f -> !f.isHidden && (f.isDirectory || f.extension.lowercase() in listOf("txt", "csv", "kml", "gpx")) }.orEmpty()
                .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).forEach { f ->
                    entry(if (f.isDirectory) "folder" else "page", if (f.isDirectory) "${f.name}/" else f.name) {
                        if (f.isDirectory) { folder = f; render() } else open(f)
                    }.setOnLongClickListener { if (f.isFile) fileActions(f); true }
                }
            }
        }
        2 -> settingsPage(box)
        3 -> {
            if (map.visibility == View.VISIBLE) {
                fab("map", 48, ui.card, ui.text) {
                    choose(listOf("Plan only", "Streets", "Satellite", "Topographic"), selected = map.layer) { setLayer(it) }
                }
                fab("expand", 48, ui.card, ui.text) { map.fit() }
                fab("map-pin", 48, ui.card, 0xFF2563EB.toInt()) {
                    locateMe()
                }
            }
            fab("add", 64, ui.accent, ui.on) { addMenu() }
        }
        6 -> reviewPage(box)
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
    if (!same) {
        for (i in 0 until minOf(box.childCount, 10)) box.getChildAt(i).enter(ui.dp(28), 0.97f, i * 35L)
        for (i in 0 until fabs.childCount) fabs.getChildAt(i).enter(ui.dp(16), 0.5f, i * 40L)
    }
    updateCard()
    syncLocation()
    navBar.removeAllViews()
    listOf("home" to "Home", "page" to "Files", "settings" to "Settings").forEachIndexed { i, (icon, name) ->
        val on = i == when (page) { 3, 6 -> 1; 4, 5 -> 2; else -> page }
        navBar.addView(column().apply {
            gravity = Gravity.CENTER
            setPadding(0, ui.dp(10), 0, ui.dp(10))
            val pill = ui.icon(if (on) "$icon-fill" else icon, if (on) ui.text else ui.muted)
            pill.setPadding(0, ui.dp(5), 0, ui.dp(5))
            if (on) pill.background = ui.round(ui.accent and 0x00FFFFFF or 0x4D000000, 16)
            put(pill, 0, ui.dp(64), ui.dp(32))
            if (on && !same) pill.apply { scaleX = 0.4f; animate().scaleX(1f).setInterpolator(SPRING).setDuration(500).start() }
            bounce()
            put(ui.label(name, 12.5f, if (on) ui.text else ui.muted, if (on) ui.bold else ui.regular).apply { gravity = Gravity.CENTER }, ui.dp(2))
            setOnClickListener { folder = null; go(i) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }
}
