package com.geopoints

import kotlin.math.*

private typealias P = Pair<Double, Double>
private typealias Entity = List<Pair<Int, String>>

private fun Entity.v(code: Int) = firstOrNull { it.first == code }?.second?.toDoubleOrNull()
private fun Entity.all(code: Int) = filter { it.first == code }.mapNotNull { it.second.toDoubleOrNull() }
private fun Entity.str(code: Int) = firstOrNull { it.first == code }?.second

/** Geometry of an ASCII DXF by layer, in drawing coordinates. */
fun readDxf(text: String): Map<String, List<List<P>>> {
    val pairs = text.lines().chunked(2).filter { it.size == 2 }.map { (it[0].trim().toIntOrNull() ?: -1) to it[1].trim() }
    val all = mutableListOf<MutableList<Pair<Int, String>>>()
    for (p in pairs) if (p.first == 0) all += mutableListOf(p) else all.lastOrNull()?.add(p)
    val main = mutableListOf<Entity>()
    val blocks = mutableMapOf<String, Pair<P, MutableList<Entity>>>()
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
        else -> if (section == "ENTITIES") main += e else if (section == "BLOCKS") block?.add(e)
    }
    require(main.isNotEmpty()) { "No drawing entities found" }
    val out = mutableMapOf<String, MutableList<List<P>>>()

    fun draw(entities: List<Entity>, depth: Int, move: (P) -> P) {
        var poly = mutableListOf<P>()
        var closed = false
        var layer = "0"
        fun add(l: List<P>) { if (l.size > 1) out.getOrPut(layer) { mutableListOf() }.add(l.map(move)) }
        fun close(l: List<P>, c: Boolean) = add(if (c && l.isNotEmpty()) l + l[0] else l)
        for (e in entities) {
            val kind = e[0].second
            if (kind != "VERTEX" && kind != "SEQEND") layer = e.str(8) ?: "0"
            val x = e.v(10) ?: 0.0
            val y = e.v(20) ?: 0.0
            val flags = e.v(70)?.toInt() ?: 0
            when (kind) {
                "LINE" -> add(listOf(x to y, (e.v(11) ?: x) to (e.v(21) ?: y)))
                "LWPOLYLINE" -> close(e.all(10).zip(e.all(20)), flags and 1 != 0)
                "POLYLINE" -> { poly = mutableListOf(); closed = flags and 1 != 0 }
                "VERTEX" -> poly += x to y
                "SEQEND" -> { close(poly, closed); poly = mutableListOf() }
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
                    draw(content, depth + 1) { p ->
                        val px = (p.first - base.first) * sx
                        val py = (p.second - base.second) * sy
                        move(x + px * cos(angle) - py * sin(angle) to y + px * sin(angle) + py * cos(angle))
                    }
                }
            }
        }
    }
    draw(main, 0) { it }
    return out
}

/** TEXT and MTEXT entities as (position, text). */
fun readDxfText(text: String): List<Pair<Pair<Double, Double>, String>> {
    val out = mutableListOf<Pair<Pair<Double, Double>, String>>()
    var kind = ""
    var x: Double? = null
    var y: Double? = null
    var s = ""
    for (pair in text.lines().chunked(2)) {
        if (pair.size < 2) break
        val value = pair[1].trim()
        when (pair[0].trim()) {
            "0" -> {
                val a = x
                val b = y
                if ((kind == "TEXT" || kind == "MTEXT") && a != null && b != null) out += (a to b) to s.replace("\\P", " ")
                kind = value
                x = null
                y = null
                s = ""
            }
            "10" -> x = value.toDoubleOrNull()
            "20" -> y = value.toDoubleOrNull()
            "1", "3" -> s += value
        }
    }
    return out
}
