package com.geopoints

import org.locationtech.proj4j.*
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.abs

data class Pt(var p: String, var e: Double, var n: Double, var z: Double = 0.0, var d: String = "")
data class Data(val pts: MutableList<Pt>, val geo: Boolean, val skipped: Int = 0)

fun decode(b: ByteArray): String {
    val s = String(b, Charsets.UTF_8)
    val text = when {
        b.size > 1 && b[0] == (-1).toByte() && b[1] == (-2).toByte() -> String(b, Charsets.UTF_16)
        b.size > 1 && b[0] == (-2).toByte() && b[1] == (-1).toByte() -> String(b, Charsets.UTF_16)
        '\uFFFD' in s -> String(b, Charset.forName("windows-1256"))
        else -> s
    }
    return text.removePrefix("\uFEFF")
}

private fun num(s: String?) = s?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }

private fun split(l: String, max: Int = 0): List<String> {
    val d = listOf(',', ';', '\t').firstOrNull { it in l }
    return if (d != null) l.split(d, limit = max).map { it.trim().trim('"') }
    else l.trim().split(Regex("\\s+"), max)
}

private fun tag(s: String, t: String) = Regex("<$t>(.*?)</$t>", RegexOption.DOT_MATCHES_ALL).find(s)?.groupValues?.get(1)
    ?.replace("<![CDATA[", "")?.replace("]]>", "")?.replace("&lt;", "<")?.replace("&gt;", ">")
    ?.replace("&quot;", "\"")?.replace("&amp;", "&")?.trim()

/** 0 auto, 1 P E N Z D, 2 P N E Z D. Only for files without a header. */
var columnOrder = 0

fun load(name: String, bytes: ByteArray): Data {
    val s = decode(bytes)
    val data = when (name.substringAfterLast('.').lowercase()) {
        "kml" -> kmlIn(s)
        "gpx" -> gpxIn(s)
        else -> textIn(s)
    }
    require(data.pts.isNotEmpty()) { "No points found" }
    return data
}

private fun kmlIn(s: String): Data {
    val out = mutableListOf<Pt>()
    var skip = 0
    for (pm in s.split("<Placemark").drop(1)) {
        val name = tag(pm, "name") ?: ""
        val co = (tag(pm, "coordinates") ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }
        co.forEachIndexed { i, c ->
            val v = c.split(',')
            val e = num(v.getOrNull(0))
            val n = num(v.getOrNull(1))
            if (e == null || n == null) skip++
            else out += Pt(if (co.size > 1) "$name-${i + 1}" else name, e, n, num(v.getOrNull(2)) ?: 0.0, tag(pm, "description") ?: "")
        }
    }
    return Data(out, true, skip)
}

private fun gpxIn(s: String): Data {
    val out = mutableListOf<Pt>()
    var skip = 0
    val re = Regex("<(wpt|rtept|trkpt)\\b([^>]*?)(?:/>|>(.*?)</\\1>)", RegexOption.DOT_MATCHES_ALL)
    for (m in re.findAll(s)) {
        val (_, head, body) = m.destructured
        fun attr(a: String) = num(Regex("\\b$a=[\"']([^\"']*)").find(head)?.groupValues?.get(1))
        val e = attr("lon")
        val n = attr("lat")
        if (e == null || n == null) skip++
        else out += Pt(tag(body, "name") ?: "${out.size + 1}", e, n, num(tag(body, "ele")) ?: 0.0, tag(body, "desc") ?: "")
    }
    return Data(out, true, skip)
}

private fun textIn(s: String): Data {
    val rows = s.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toMutableList()
    val head = rows.firstOrNull()?.let { split(it) }?.takeIf { h -> h.all { num(it) == null } }
    var ip = 0
    var ie = 1
    var inn = 2
    var iz = 3
    var id = 4
    var geo = false
    if (head != null) {
        rows.removeAt(0)
        val h = head.map { it.substringBefore('(').substringBefore('[').trim().lowercase() }
        fun find(keys: String) = h.indexOfFirst { it in keys.split(' ') }
        ip = find("p point id name no pt number")
        val e = find("e east easting x lon lng long longitude")
        val n = find("n north northing y lat latitude")
        if (e >= 0) ie = e
        if (n >= 0) inn = n
        if (e >= 0 && n < 0) inn = if (e == 1) 2 else 1
        if (n >= 0 && e < 0) ie = if (n == 1) 2 else 1
        iz = find("z elev elevation h height alt")
        id = find("d desc description code note notes")
        geo = h.getOrNull(ie) in listOf("lon", "lng", "long", "longitude")
    } else {
        val v = rows.mapNotNull { val c = split(it, 4); val a = num(c.getOrNull(1)); val b = num(c.getOrNull(2)); if (a != null && b != null) abs(a) to abs(b) else null }
        val northFirst = if (columnOrder > 0) columnOrder == 2 else v.isNotEmpty() && (v.all { it.first >= 1e6 && it.second < 1e6 } || v.all { it.first <= 90 && it.second > 90 && it.second <= 180 })
        if (northFirst) { ie = 2; inn = 1 }
    }
    val out = mutableListOf<Pt>()
    var skip = 0
    for (row in rows) {
        var c = split(row, if (head == null) 5 else 0)
        var z = num(c.getOrNull(iz))
        var d = c.getOrNull(id) ?: ""
        if (head == null && z == null) {
            c = split(row, 4)
            d = c.getOrNull(3) ?: ""
        }
        val e = num(c.getOrNull(ie))
        val n = num(c.getOrNull(inn))
        if (e == null || n == null) skip++
        else out += Pt(c.getOrNull(ip) ?: "${out.size + 1}", e, n, z ?: 0.0, d)
    }
    return Data(out, geo, skip)
}

val CRS = listOf("EPSG:4326", "EPSG:32635", "EPSG:32636", "EPSG:32637", "EPSG:22992", "EPSG:22991", "EPSG:22993", "EPSG:22994")

private fun projString(c: String): String {
    fun egypt(lon: Int, x: Int, y: Int) = "+proj=tmerc +lat_0=30 +lon_0=$lon +k=1 +x_0=$x +y_0=$y +a=6378200 +b=6356818.17 +towgs84=-130,110,-13,0,0,0,0 +units=m +no_defs"
    if (c.startsWith("+")) return c
    return when (val code = c.uppercase().removePrefix("EPSG:").toInt()) {
        4326 -> "+proj=longlat +datum=WGS84 +no_defs"
        in 32601..32660 -> "+proj=utm +zone=${code - 32600} +datum=WGS84 +units=m +no_defs"
        in 32701..32760 -> "+proj=utm +zone=${code - 32700} +south +datum=WGS84 +units=m +no_defs"
        3857 -> "+proj=merc +a=6378137 +b=6378137 +lon_0=0 +k=1 +units=m +no_defs"
        22991 -> egypt(35, 300000, 1100000)
        22992 -> egypt(31, 615000, 810000)
        22993 -> egypt(27, 700000, 200000)
        22994 -> egypt(27, 700000, 1200000)
        else -> error("Unsupported CRS")
    }
}

/** (x, y) between the file's CRS and WGS84 (lon, lat). Null when not possible. */
fun convert(x: Double, y: Double, crs: String, geo: Boolean, toWgs: Boolean): Pair<Double, Double>? {
    if (geo || crs == CRS[0] || toWgs && abs(x) <= 180 && abs(y) <= 90) return (x to y).takeIf { abs(x) <= 180 && abs(y) <= 90 }
    return runCatching {
        val f = CRSFactory()
        val a = f.createFromParameters("src", projString(crs))
        val w = f.createFromParameters("wgs", projString(CRS[0]))
        val r = CoordinateTransformFactory().createTransform(if (toWgs) a else w, if (toWgs) w else a)
            .transform(ProjCoordinate(x, y), ProjCoordinate())
        r.x to r.y
    }.getOrNull()
}

private fun cl(s: String) = s.replace(Regex("[,\r\n]"), ";")
private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
private fun f8(v: Double) = String.format(Locale.US, "%.8f", v)

fun toText(d: Data) = (if (d.geo) "P,Lon,Lat,Z,D\n" else "P,E,N,Z,D\n") +
    d.pts.joinToString("") { "${cl(it.p)},${it.e},${it.n},${it.z},${cl(it.d)}\n" }

fun export(ext: String, data: Data, crs: String): String {
    // Degree files are written in the source coordinate system's East and North.
    val d = if (data.geo && crs != CRS[0]) Data(data.pts.map { p ->
        val xy = requireNotNull(convert(p.e, p.n, crs, false, false)) { "Choose the correct CRS" }
        p.copy(e = Math.round(xy.first * 1000) / 1000.0, n = Math.round(xy.second * 1000) / 1000.0)
    }.toMutableList(), false) else data
    if (ext == "txt") return d.pts.joinToString("") { "${cl(it.p)},${it.e},${it.n},${it.z},${cl(it.d)}\n" }
    if (ext == "dxf") return dxf(d.pts)
    val l = d.pts.map { it to requireNotNull(convert(it.e, it.n, crs, d.geo, true)) { "Choose the correct CRS" } }
    fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    return when (ext) {
        "csv" -> "Point,Latitude,Longitude,East,North,Z,Description\n" + l.joinToString("") { (p, g) ->
            "${q(p.p)},${f8(g.second)},${f8(g.first)},${p.e},${p.n},${p.z},${q(p.d)}\n" }
        "kml" -> "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>\n" + l.joinToString("") { (p, g) ->
            "<Placemark><name>${xml(p.p)}</name><description>${xml(p.d)}</description><Point><coordinates>${f8(g.first)},${f8(g.second)},${p.z}</coordinates></Point></Placemark>\n" } + "</Document></kml>\n"
        else -> "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"GeoPoints\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n" + l.joinToString("") { (p, g) ->
            "<wpt lat=\"${f8(g.second)}\" lon=\"${f8(g.first)}\"><ele>${p.z}</ele><name>${xml(p.p)}</name><desc>${xml(p.d)}</desc></wpt>\n" } + "</gpx>\n"
    }
}

private fun dxf(pts: List<Pt>): String {
    val o = StringBuilder()
    fun g(vararg v: Any) = v.toList().chunked(2).forEach { o.append(it[0]).append('\n').append(it[1]).append('\n') }
    fun esc(s: String) = s.filter { !it.isISOControl() }.map { if (it.code < 128) "$it" else "\\U+%04X".format(it.code) }.joinToString("")
    val ext = maxOf(pts.maxOf { it.e } - pts.minOf { it.e }, pts.maxOf { it.n } - pts.minOf { it.n })
    val h = if (ext > 0) ext / 150 else 1.0
    g(0, "SECTION", 2, "HEADER", 9, "\$ACADVER", 1, "AC1009", 9, "\$PDMODE", 70, 35, 9, "\$PDSIZE", 40, h, 0, "ENDSEC", 0, "SECTION", 2, "ENTITIES")
    for (p in pts) {
        g(0, "POINT", 8, "PT_POINTS", 10, p.e, 20, p.n, 30, p.z)
        fun text(layer: String, dy: Double, s: String) = g(0, "TEXT", 8, layer, 10, p.e + h * .6, 20, p.n + h * dy, 30, 0.0, 40, h, 1, esc(s))
        text("PT_NUM", .6, p.p)
        if (p.d.isNotBlank()) text("PT_DESC", -1.6, p.d)
        if (p.z != 0.0) text("PT_ELEV", -3.2, String.format(Locale.US, "%.3f", p.z))
    }
    if (pts.size > 1) {
        g(0, "POLYLINE", 8, "PT_LINE", 66, 1, 10, 0.0, 20, 0.0, 30, 0.0, 70, 0)
        pts.forEach { g(0, "VERTEX", 8, "PT_LINE", 10, it.e, 20, it.n, 30, 0.0) }
        g(0, "SEQEND", 8, "PT_LINE")
    }
    g(0, "ENDSEC", 0, "EOF")
    return o.toString()
}
