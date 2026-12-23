package com.geopoints

import kotlin.math.*

/** Lines, polylines, circles and arcs of an ASCII DXF, in drawing coordinates. */
fun readDxf(text: String): List<List<Pair<Double, Double>>> {
    val pairs = text.lines().chunked(2).filter { it.size == 2 }.map { (it[0].trim().toIntOrNull() ?: -1) to it[1].trim() }
    val start = pairs.indexOf(2 to "ENTITIES")
    require(start >= 0) { "No drawing entities found" }
    val entities = mutableListOf<MutableList<Pair<Int, String>>>()
    for (p in pairs.drop(start + 1)) {
        if (p == 0 to "ENDSEC") break
        if (p.first == 0) entities += mutableListOf(p) else entities.lastOrNull()?.add(p)
    }
    val out = mutableListOf<List<Pair<Double, Double>>>()
    var poly = mutableListOf<Pair<Double, Double>>()
    var closed = false
    fun close(l: MutableList<Pair<Double, Double>>, c: Boolean) {
        if (c && l.isNotEmpty()) l += l[0]
        out += l
    }
    for (e in entities) {
        fun v(code: Int) = e.firstOrNull { it.first == code }?.second?.toDoubleOrNull()
        fun all(code: Int) = e.filter { it.first == code }.mapNotNull { it.second.toDoubleOrNull() }
        val x = v(10) ?: 0.0
        val y = v(20) ?: 0.0
        val flags = v(70)?.toInt() ?: 0
        when (e[0].second) {
            "LINE" -> out += listOf(x to y, (v(11) ?: x) to (v(21) ?: y))
            "LWPOLYLINE" -> close(all(10).zip(all(20)).toMutableList(), flags and 1 != 0)
            "POLYLINE" -> { poly = mutableListOf(); closed = flags and 1 != 0 }
            "VERTEX" -> poly += x to y
            "SEQEND" -> { close(poly, closed); poly = mutableListOf() }
            "CIRCLE", "ARC" -> {
                val r = v(40) ?: continue
                val arc = e[0].second == "ARC"
                val from = if (arc) v(50) ?: 0.0 else 0.0
                var sweep = if (arc) ((v(51) ?: 360.0) - from + 360) % 360 else 360.0
                if (sweep == 0.0) sweep = 360.0
                out += (0..48).map { val a = Math.toRadians(from + sweep * it / 48); x + r * cos(a) to y + r * sin(a) }
            }
        }
    }
    return out.filter { it.size > 1 }
}
