package com.ridersense.luky

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/**
 * Boceto geográfico de una o varias rutas GPS: dibuja los trazados normalizados dentro del View
 * (norte arriba) para ver de un vistazo si discurren por la misma zona y dónde se solapan.
 */
class RouteMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Track(
        val lat: DoubleArray,
        val lon: DoubleArray,
        val color: Int
    )

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(17, 23, 29)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.rgb(33, 43, 52)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.rgb(28, 37, 46)
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(110, 125, 138)
        textSize = 11f * scaledDensity
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private var tracks: List<Track> = emptyList()
    // Límites geográficos precalculados en setTracks para no recorrer los trazados en cada onDraw.
    private var latMin = Double.POSITIVE_INFINITY
    private var latMax = Double.NEGATIVE_INFINITY
    private var lonMin = Double.POSITIVE_INFINITY
    private var lonMax = Double.NEGATIVE_INFINITY
    private var boundsReady = false

    fun setTracks(value: List<Track>) {
        tracks = value
        computeBounds()
        invalidate()
    }

    private fun computeBounds() {
        var laMin = Double.POSITIVE_INFINITY
        var laMax = Double.NEGATIVE_INFINITY
        var loMin = Double.POSITIVE_INFINITY
        var loMax = Double.NEGATIVE_INFINITY
        for (track in tracks) {
            val size = min(track.lat.size, track.lon.size)
            for (i in 0 until size) {
                val lat = track.lat[i]
                val lon = track.lon[i]
                if (!lat.isFinite() || !lon.isFinite()) continue
                if (lat < laMin) laMin = lat
                if (lat > laMax) laMax = lat
                if (lon < loMin) loMin = lon
                if (lon > loMax) loMax = lon
            }
        }
        latMin = laMin
        latMax = laMax
        lonMin = loMin
        lonMax = loMax
        boundsReady = laMin.isFinite() && loMin.isFinite()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val width = width.toFloat()
        val height = height.toFloat()
        if (width <= 0f || height <= 0f) return
        val radius = 10f * density
        canvas.drawRoundRect(0f, 0f, width, height, radius, radius, bgPaint)
        for (i in 1..3) {
            val y = height * i / 4f
            canvas.drawLine(0f, y, width, y, gridPaint)
            val x = width * i / 4f
            canvas.drawLine(x, 0f, x, height, gridPaint)
        }
        canvas.drawRoundRect(0f, 0f, width, height, radius, radius, borderPaint)

        if (!boundsReady) {
            canvas.drawText("Sin datos GPS", width / 2f, height / 2f + emptyPaint.textSize / 3f, emptyPaint)
            return
        }
        val meanLat = Math.toRadians((latMin + latMax) / 2.0)
        val cosLat = max(0.01, cos(meanLat))
        val spanX = ((lonMax - lonMin) * cosLat).coerceAtLeast(1e-7)
        val spanY = (latMax - latMin).coerceAtLeast(1e-7)
        val pad = 10f * density
        val availableWidth = (width - pad * 2f).coerceAtLeast(1f)
        val availableHeight = (height - pad * 2f).coerceAtLeast(1f)
        val scale = min(availableWidth / spanX.toFloat(), availableHeight / spanY.toFloat())
        val drawWidth = spanX.toFloat() * scale
        val drawHeight = spanY.toFloat() * scale
        val offsetX = (width - drawWidth) / 2f
        val offsetY = (height - drawHeight) / 2f

        for (track in tracks) {
            val size = min(track.lat.size, track.lon.size)
            if (size == 0) continue
            trackPaint.color = track.color
            path.reset()
            var started = false
            var lastLat = Double.NaN
            var lastLon = Double.NaN
            for (i in 0 until size) {
                val lat = track.lat[i]
                val lon = track.lon[i]
                if (!lat.isFinite() || !lon.isFinite()) {
                    started = false
                    continue
                }
                // Un salto GPS enorme (más de ~2 km entre muestras) se dibuja como corte.
                if (started && (abs(lat - lastLat) > 0.02 || abs(lon - lastLon) > 0.02)) started = false
                val x = offsetX + ((lon - lonMin) * cosLat).toFloat() * scale
                val y = offsetY + (latMax - lat).toFloat() * scale
                if (!started) {
                    path.moveTo(x, y)
                    started = true
                } else {
                    path.lineTo(x, y)
                }
                lastLat = lat
                lastLon = lon
            }
            canvas.drawPath(path, trackPaint)
        }
    }
}
