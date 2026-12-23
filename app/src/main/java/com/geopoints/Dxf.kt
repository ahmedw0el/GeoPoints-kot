package com.geopoints

import kotlin.math.*

private typealias P = Pair<Double, Double>
private typealias Entity = List<Pair<Int, String>>

private fun Entity.v(code: Int) = firstOrNull { it.first == code }?.second?.toDoubleOrNull()
private fun Entity.all(code: Int) = filter { it.first == code }.mapNotNull { it.second.toDoubleOrNull() }
private fun Entity.str(code: Int) = firstOrNull { it.first == code }?.second

class DxfLine(val pts: List<P>, val color: Int)
class DxfText(val at: P, val text: String, val height: Double, val angle: Double, val color: Int)
class DxfLayer { val lines = mutableListOf<DxfLine>(); val texts = mutableListOf<DxfText>() }

/** AutoCAD color index to ARGB. 0 stands for the foreground color (ACI 7). */
fun aci(i: Int): Int {
    val basic = intArrayOf(0, 0xFF0000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0x0000FF, 0xFF00FF, 0, 0x808080, 0xC0C0C0)
    fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    if (i == 7 || i < 1 || i > 255) return 0
    if (i < 10) return basic[i] or (0xFF shl 24)
    if (i >= 250) return intArrayOf(51, 91, 132, 173, 214, 235)[i - 250].let { rgb(it, it, it) }
    val hue = (i / 10 - 1) * 15.0
    val value = doubleArrayOf(255.0, 189.0, 129.0, 104.0, 79.0)[i % 10 / 2]
    val low = if (i % 2 == 1) value / 2 else 0.0
    fun part(n: Int): Int {
        val k = (n + hue / 60) % 6
        return (value - (value - low) * maxOf(0.0, minOf(k, 4 - k, 1.0))).toInt()
    }
    return rgb(part(5), part(3), part(1))
}

private fun clean(s: String) = s.replace("\\P", " ").replace(Regex("\\\\[A-Za-z][^;\\\\{}]*;|\\\\[LlOoKk]|[{}]"), "")
    .replace("%%d", "°").replace("%%c", "Ø").replace("%%p", "±")

/** Geometry and text of an ASCII DXF by layer, in drawing coordinates, with their colors. */
fun readDxf(text: String): Map<String, DxfLayer> {
    val pairs = text.lines().chunked(2).filter { it.size == 2 }.map { (it[0].trim().toIntOrNull() ?: -1) to it[1].trim() }
    val all = mutableListOf<MutableList<Pair<Int, String>>>()
    for (p in pairs) if (p.first == 0) all += mutableListOf(p) else all.lastOrNull()?.add(p)
    val main = mutableListOf<Entity>()
    val blocks = mutableMapOf<String, Pair<P, MutableList<Entity>>>()
    val layerColors = mutableMapOf<String, Int>()
    fun trueColor(e: Entity) = e.str(420)?.toIntOrNull()?.let { it or (0xFF shl 24) }
    var section = ""
    var block: MutableList<Entity>? = null
    for (e in all) when (e[0].second) {
        "SECTION" -> section = e.str(2) ?: ""
        "ENDSEC" -> section = ""
        "BLOCK" -> {
            val list = mutableListOf<Entity>()
            block = list
            blocks[e.str(2) ?: ""] = ((e.v(10) ?: 0.0) to (e.v(20) ?: 0.0)) to list
        }
        "ENDBLK" -> block = null
        "LAYER" -> if (section == "TABLES") layerColors[e.str(2) ?: ""] = trueColor(e) ?: aci(abs(e.v(62)?.toInt() ?: 7))
        else -> if (section == "ENTITIES") { if (e.v(67) != 1.0) main += e } else if (section == "BLOCKS") block?.add(e)
    }
    require(main.isNotEmpty()) { "No drawing entities found" }
    val out = mutableMapOf<String, DxfLayer>()

    fun draw(entities: List<Entity>, depth: Int, parent: String, inherited: Int, move: (P) -> P) {
        var poly = mutableListOf<P>()
        var closed = false
        var layer = "0"
        var color = 0
        fun add(l: List<P>) { if (l.size > 1) out.getOrPut(layer) { DxfLayer() }.lines.add(DxfLine(l.map(move), color)) }
        fun close(l: List<P>, c: Boolean) = add(if (c && l.isNotEmpty()) l + l[0] else l)
        for (e in entities) {
            val kind = e[0].second
            if (kind != "VERTEX" && kind != "SEQEND") {
                layer = e.str(8) ?: "0"
                // Block content on layer 0 takes the layer of its insert.
                if (layer == "0" && depth > 0) layer = parent
                val index = e.v(62)?.toInt() ?: 256
                color = trueColor(e) ?: when (index) { 0 -> inherited; 256 -> layerColors[layer] ?: 0; else -> aci(index) }
            }
            val x = e.v(10) ?: 0.0
            val y = e.v(20) ?: 0.0
            val flags = e.v(70)?.toInt() ?: 0
            when (kind) {
                "LINE" -> add(listOf(x to y, (e.v(11) ?: x) to (e.v(21) ?: y)))
                "LWPOLYLINE" -> {
                    // A bulge (code 42) turns the segment after its vertex into an arc.
                    val v = mutableListOf<Pair<P, Double>>()
                    var px = 0.0
                    for ((code, value) in e) when (code) {
                        10 -> px = value.toDoubleOrNull() ?: 0.0
                        20 -> v += (px to (value.toDoubleOrNull() ?: 0.0)) to 0.0
                        42 -> if (v.isNotEmpty()) v[v.lastIndex] = v.last().first to (value.toDoubleOrNull() ?: 0.0)
                    }
                    if (flags and 1 != 0 && v.isNotEmpty()) v += v[0]
                    add(bulged(v))
                }
                "POLYLINE" -> { poly = mutableListOf(); closed = flags and 1 != 0 }
                "VERTEX" -> poly += x to y
                "SEQEND" -> { close(poly, closed); poly = mutableListOf() }
                "3DFACE", "SOLID" -> {
                    val c = (0..3).mapNotNull { n -> e.v(10 + n)?.let { a -> e.v(20 + n)?.let { a to it } } }
                    close(if (kind == "SOLID" && c.size == 4) listOf(c[0], c[1], c[3], c[2]) else c, true)
                }
                "TEXT", "MTEXT", "ATTRIB" -> {
                    val s = clean(e.filter { it.first == 3 }.joinToString("") { it.second } + (e.str(1) ?: ""))
                    val at = move(x to y)
                    val up = move(x to y + (e.v(40) ?: 1.0))
                    if (s.isNotBlank()) out.getOrPut(layer) { DxfLayer() }.texts.add(
                        DxfText(at, s, hypot(up.first - at.first, up.second - at.second), e.v(50) ?: 0.0, color))
                }
                "DIMENSION" -> blocks[e.str(2) ?: ""]?.let { draw(it.second, depth + 1, layer, color, move) }
                "CIRCLE", "ARC" -> {
                    val r = e.v(40) ?: continue
                    val from = if (kind == "ARC") e.v(50) ?: 0.0 else 0.0
                    var sweep = if (kind == "ARC") ((e.v(51) ?: 360.0) - from + 360) % 360 else 360.0
                    if (sweep == 0.0) sweep = 360.0
                    add((0..48).map { val a = Math.toRadians(from + sweep * it / 48); x + r * cos(a) to y + r * sin(a) })
                }
                "ELLIPSE" -> {
                    val mx = e.v(11) ?: continue
                    val my = e.v(21) ?: continue
                    val ratio = e.v(40) ?: 1.0
                    val from = e.v(41) ?: 0.0
                    var to = e.v(42) ?: (2 * PI)
                    if (to <= from) to += 2 * PI
                    add((0..64).map { val t = from + (to - from) * it / 64; x + mx * cos(t) - my * ratio * sin(t) to y + my * cos(t) + mx * ratio * sin(t) })
                }
                "SPLINE" -> {
                    val c = e.all(10).zip(e.all(20))
                    val k = e.all(40)
                    val n = e.v(71)?.toInt() ?: 3
                    if (n < 1 || c.size <= n || k.size != c.size + n + 1) add(e.all(11).zip(e.all(21)))
                    else add((0..100).map { step ->
                        val t = k[n] + (k[c.size] - k[n]) * step / 100
                        var i = n
                        while (i < c.size - 1 && t >= k[i + 1]) i++
                        val q = MutableList(n + 1) { c[i - n + it] }
                        for (r in 1..n) for (j in n downTo r) {
                            val low = k[i - n + j]
                            val span = k[i + 1 + j - r] - low
                            val a = if (span == 0.0) 0.0 else (t - low) / span
                            q[j] = (1 - a) * q[j - 1].first + a * q[j].first to (1 - a) * q[j - 1].second + a * q[j].second
                        }
                        q[n]
                    })
                }
                "INSERT" -> {
                    val (base, content) = blocks[e.str(2) ?: ""] ?: continue
                    if (depth > 4) continue
                    val sx = e.v(41) ?: 1.0
                    val sy = e.v(42) ?: 1.0
                    val angle = Math.toRadians(e.v(50) ?: 0.0)
                    draw(content, depth + 1, layer, color) { p ->
                        val px = (p.first - base.first) * sx
                        val py = (p.second - base.second) * sy
                        move(x + px * cos(angle) - py * sin(angle) to y + px * sin(angle) + py * cos(angle))
                    }
                }
            }
        }
    }
    draw(main, 0, "0", 0) { it }
    return out
}

private fun bulged(v: List<Pair<P, Double>>): List<P> {
    val out = mutableListOf<P>()
    for (i in v.indices) {
        val (a, bulge) = v[i]
        out += a
        val b = v.getOrNull(i + 1)?.first ?: continue
        if (abs(bulge) < 1e-9) continue
        val k = (1 / bulge - bulge) / 4
        val cx = (a.first + b.first) / 2 - k * (b.second - a.second)
        val cy = (a.second + b.second) / 2 + k * (b.first - a.first)
        val r = hypot(a.first - cx, a.second - cy)
        val from = atan2(a.second - cy, a.first - cx)
        for (n in 1 until 16) { val t = from + 4 * atan(bulge) * n / 16; out += cx + r * cos(t) to cy + r * sin(t) }
    }
    return out
}


