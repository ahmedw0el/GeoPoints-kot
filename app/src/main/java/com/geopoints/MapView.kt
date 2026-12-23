package com.geopoints

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.util.LruCache
import android.view.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.*

@SuppressLint("ViewConstructor")
class MapView(context: Context, private val onTap: (Int) -> Unit, private val onPick: (Double, Double) -> Unit) : View(context) {
    var layer = 0
        set(v) { field = v; invalidate() }
    private var points = listOf<Pair<PointF64, String>>()
    private var lines = listOf<List<PointF64>>()
    private var geographic = true
    private var crs = CRS[0]
    private var geo = true
    private var cx = 0.5
    private var cy = 0.5
    private var scale = 1000.0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14 * resources.displayMetrics.scaledDensity }
    private val cache = LruCache<String, Bitmap>(96)
    private val pool = Executors.newFixedThreadPool(2)
    private val loading = mutableSetOf<String>()

    data class PointF64(val x: Double, val y: Double)

    private fun mercator(lon: Double, lat: Double): PointF64 {
        val s = sin(Math.toRadians(lat.coerceIn(-85.0, 85.0)))
        return PointF64((lon + 180) / 360, 0.5 - ln((1 + s) / (1 - s)) / (4 * PI))
    }

    private fun world(e: Double, n: Double) =
        if (!geographic) PointF64(e, -n) else convert(e, n, crs, geo, true)?.let { mercator(it.first, it.second) }

    fun update(data: Data, system: String, drawing: List<List<Pair<Double, Double>>>, refit: Boolean) {
        crs = system
        geo = data.geo
        val sample = data.pts.firstOrNull()?.let { it.e to it.n } ?: drawing.firstOrNull()?.firstOrNull()
        geographic = sample == null || convert(sample.first, sample.second, crs, geo, true) != null
        points = data.pts.mapNotNull { p -> world(p.e, p.n)?.let { it to p.p } }
        lines = drawing.map { l -> l.mapNotNull { world(it.first, it.second) } }
        if (refit) fit()
        invalidate()
    }

    fun fit() {
        val all = points.map { it.first } + lines.flatten()
        if (all.isEmpty() || width == 0) return
        val x0 = all.minOf { it.x }
        val x1 = all.maxOf { it.x }
        val y0 = all.minOf { it.y }
        val y1 = all.maxOf { it.y }
        cx = (x0 + x1) / 2
        cy = (y0 + y1) / 2
        val least = if (geographic) 2e-5 else 10.0
        scale = 0.8 * min(width / max(x1 - x0, least), height / max(y1 - y0, least))
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = fit()

    fun center(lon: Double, lat: Double) {
        if (!geographic) return
        val p = mercator(lon, lat)
        cx = p.x
        cy = p.y
        scale = max(scale, 256.0 * (1 shl 16))
        invalidate()
    }

    private fun sx(x: Double) = ((x - cx) * scale + width / 2).toFloat()
    private fun sy(y: Double) = ((y - cy) * scale + height / 2).toFloat()

    private fun tile(z: Int, x: Int, y: Int): Bitmap? {
        val key = "$layer-$z-$x-$y"
        cache.get(key)?.let { return it }
        if (!loading.add(key)) return null
        val url = when (layer) {
            1 -> "https://a.basemaps.cartocdn.com/rastertiles/voyager/$z/$x/$y@2x.png"
            2 -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
            else -> "https://a.tile.opentopomap.org/$z/$x/$y.png"
        }
        pool.execute {
            val bitmap = runCatching {
                val file = File(context.cacheDir, key)
                if (!file.exists()) {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.setRequestProperty("User-Agent", "GeoPoints/0.19 (com.geopoints)")
                    c.connectTimeout = 10000
                    c.readTimeout = 10000
                    val bytes = c.inputStream.use { it.readBytes() }
                    file.writeBytes(bytes)
                }
                BitmapFactory.decodeFile(file.path)
            }.getOrNull()
            post {
                if (bitmap != null) {
                    cache.put(key, bitmap)
                    loading.remove(key)
                    invalidate()
                } else postDelayed({ loading.remove(key) }, 10000)
            }
        }
        return null
    }

    override fun onDraw(canvas: Canvas) {
        if (geographic && layer > 0) {
            val z = floor(log2(scale / 256)).toInt().coerceIn(0, if (layer == 3) 17 else 19)
            val n = 1 shl z
            fun index(v: Double) = floor(v * n).toInt().coerceIn(0, n - 1)
            for (x in index(cx - width / 2 / scale)..index(cx + width / 2 / scale))
                for (y in index(cy - height / 2 / scale)..index(cy + height / 2 / scale)) {
                    val b = tile(z, x, y) ?: continue
                    canvas.drawBitmap(b, null, RectF(sx(x.toDouble() / n), sy(y.toDouble() / n), sx((x + 1.0) / n), sy((y + 1.0) / n)), paint)
                }
            paint.color = Color.GRAY
            val credit = when (layer) { 1 -> "© OpenStreetMap, © CARTO"; 2 -> "© Esri"; else -> "© OpenStreetMap, SRTM, © OpenTopoMap" }
            canvas.drawText(credit, 8f, height - 8f, paint)
        }
        paint.color = Color.GRAY
        paint.strokeWidth = 3f
        for (l in lines) for (i in 1 until l.size) canvas.drawLine(sx(l[i - 1].x), sy(l[i - 1].y), sx(l[i].x), sy(l[i].y), paint)
        paint.color = Color.rgb(220, 38, 38)
        for ((p, name) in points) {
            canvas.drawCircle(sx(p.x), sy(p.y), 10f, paint)
            canvas.drawText(name, sx(p.x) + 14, sy(p.y) - 8, paint)
        }
    }

    private val zoom = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val dx = d.focusX - width / 2
            val dy = d.focusY - height / 2
            val next = (scale * d.scaleFactor).coerceIn(if (geographic) 256.0 else 1e-4, if (geographic) 256.0 * (1 shl 21) else 1e5)
            cx += dx / scale - dx / next
            cy += dy / scale - dy / next
            scale = next
            invalidate()
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
            cx += dx / scale
            cy += dy / scale
            invalidate()
            return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val near = points.indices.minByOrNull { hypot(sx(points[it].first.x) - e.x, sy(points[it].first.y) - e.y) } ?: return true
            if (hypot(sx(points[near].first.x) - e.x, sy(points[near].first.y) - e.y) < 60) onTap(near)
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            val x = cx + (e.x - width / 2) / scale
            val y = cy + (e.y - height / 2) / scale
            if (geographic) onPick((x * 360) - 180, Math.toDegrees(atan(sinh(PI * (1 - 2 * y)))))
            else onPick(x, -y)
        }
    })

    val isGeographic get() = geographic

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        zoom.onTouchEvent(e)
        if (!zoom.isInProgress) gestures.onTouchEvent(e)
        return true
    }
}
