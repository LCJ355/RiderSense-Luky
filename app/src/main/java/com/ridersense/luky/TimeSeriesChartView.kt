package com.ridersense.luky

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Gráfica de series temporales dibujada con Canvas: ventana deslizante de los últimos segundos,
 * rejilla tenue, rango fijo o automático y huecos cuando una serie no tiene dato (NaN).
 */
class TimeSeriesChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    data class Series(val label: String, val color: Int)
    /** Marca vertical de un evento sobre la gráfica (hora en ms desde el inicio de la sesión). */
    data class Marker(val timeMs: Long, val color: Int)
    private data class Sample(val timeMs: Long, val value: Float)

    private val density = resources.displayMetrics.density
    private val scaledDensity = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.rgb(33, 43, 52)
    }
    private val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(110, 125, 138)
        textSize = 9f * scaledDensity
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val emptyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(110, 125, 138)
        textSize = 11f * scaledDensity
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val path = Path()
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }

    private var archiveMode = false
    private var archiveSpanMs = 1L
    private var archiveStartMs = 0L
    private var archiveWindowMs = 1L
    private var dragActive = false
    private var dragLastX = 0f
    private var markers: List<Marker> = emptyList()

    private var series: List<Series> = emptyList()
    private val samples = mutableListOf<ArrayDeque<Sample>>()
    private var decimals = 1
    private var fixedMin: Float? = null
    private var fixedMax: Float? = null
    private var symmetric = false
    private var zeroBase = false
    private var minSpan = 1f

    /** Segundos visibles en el eje X. */
    var windowSeconds: Int = 30
        set(value) {
            field = value.coerceIn(5, 120)
            invalidate()
        }

    private val scaleGestureDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (!archiveMode) return false
            val newSpan = (archiveWindowMs / detector.scaleFactor).toLong()
                .coerceIn(MIN_ARCHIVE_WINDOW_MS, archiveSpanMs)
            val plotLeft = 36f * density
            val plotRight = width - 6f * density
            val ratio = ((detector.focusX - plotLeft) / (plotRight - plotLeft)).coerceIn(0f, 1f)
            val focusTime = archiveStartMs + (archiveWindowMs * ratio).toLong()
            setArchiveViewport(focusTime - (newSpan * ratio).toLong(), newSpan)
            return true
        }
    })

    /** Hora del marcador resaltado al pulsar un evento; nulo para mostrar todos iguales. */
    var highlightedMarkerMs: Long? = null
        set(value) {
            field = value
            invalidate()
        }

    /**
     * Define las series de la gráfica. `fixedMin`/`fixedMax` fijan el rango vertical;
     * si no se indican, se calcula automáticamente (simétrico o con base en cero).
     */
    fun configure(
        series: List<Series>,
        decimals: Int,
        fixedMin: Float? = null,
        fixedMax: Float? = null,
        symmetric: Boolean = false,
        zeroBase: Boolean = false,
        minSpan: Float = 1f
    ) {
        this.series = series
        this.decimals = decimals
        this.fixedMin = fixedMin
        this.fixedMax = fixedMax
        this.symmetric = symmetric
        this.zeroBase = zeroBase
        this.minSpan = minSpan
        archiveMode = false
        markers = emptyList()
        highlightedMarkerMs = null
        samples.clear()
        repeat(series.size) { samples.add(ArrayDeque()) }
        invalidate()
    }

    /** Añade una muestra en `timeMs` (reloj monotónico) con un valor por serie; NaN deja hueco. */
    fun addSample(timeMs: Long, values: List<Float>) {
        if (series.isEmpty()) return
        for (index in series.indices) {
            val buffer = samples[index]
            val value = values.getOrElse(index) { Float.NaN }
            buffer.addLast(Sample(timeMs, value))
            while (!archiveMode && buffer.isNotEmpty() && timeMs - buffer.first().timeMs > MAX_AGE_MS) {
                buffer.removeFirst()
            }
        }
        invalidate()
    }

    /**
     * Carga una sesión completa ya remuestreada (tiempos en ms desde el inicio) y la dibuja
     * ocupando todo el ancho, con marcas verticales opcionales para los eventos detectados.
     */
    fun setArchivedData(
        timesMs: LongArray,
        values: List<FloatArray>,
        spanMs: Long,
        markers: List<Marker> = emptyList()
    ) {
        archiveMode = true
        archiveSpanMs = spanMs.coerceAtLeast(1L)
        archiveStartMs = 0L
        archiveWindowMs = archiveSpanMs
        this.markers = markers
        highlightedMarkerMs = null
        samples.forEach { it.clear() }
        while (samples.size < series.size) samples.add(ArrayDeque())
        for (s in series.indices) {
            val buffer = samples[s]
            val array = values.getOrNull(s)
            for (i in timesMs.indices) {
                buffer.addLast(Sample(timesMs[i], array?.getOrNull(i) ?: Float.NaN))
            }
        }
        invalidate()
    }

    fun resetArchiveZoom() {
        if (archiveMode) setArchiveViewport(0L, archiveSpanMs)
    }

    fun zoomArchiveIn() {
        if (!archiveMode) return
        val center = archiveStartMs + archiveWindowMs / 2L
        val newSpan = (archiveWindowMs * 0.7f).toLong().coerceAtLeast(MIN_ARCHIVE_WINDOW_MS)
        setArchiveViewport(center - newSpan / 2L, newSpan)
    }

    fun zoomArchiveOut() {
        if (!archiveMode) return
        val center = archiveStartMs + archiveWindowMs / 2L
        val newSpan = (archiveWindowMs / 0.7f).toLong().coerceAtMost(archiveSpanMs)
        setArchiveViewport(center - newSpan / 2L, newSpan)
    }

    private fun setArchiveViewport(startMs: Long, spanMs: Long) {
        val span = spanMs.coerceIn(MIN_ARCHIVE_WINDOW_MS, archiveSpanMs)
        var start = startMs
        if (start < 0L) start = 0L
        if (start + span > archiveSpanMs) start = (archiveSpanMs - span).coerceAtLeast(0L)
        archiveStartMs = start
        archiveWindowMs = span
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!archiveMode) return super.onTouchEvent(event)
        scaleGestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragActive = event.pointerCount == 1
                dragLastX = event.x
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1 && dragActive) {
                    val dx = event.x - dragLastX
                    dragLastX = event.x
                    val plotWidth = (width - 42f * density).coerceAtLeast(1f)
                    val shift = (-dx / plotWidth * archiveWindowMs).toLong()
                    setArchiveViewport(archiveStartMs + shift, archiveWindowMs)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    /** Vacía todo el historial de la gráfica. */
    fun clear() {
        samples.forEach { it.clear() }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val width = width.toFloat()
        val height = height.toFloat()
        val left = 36f * density
        val right = width - 6f * density
        val top = 8f * density
        val bottom = height - 8f * density
        if (right <= left || bottom <= top) return

        // Rejilla: 3 filas y 4 columnas.
        for (i in 0..3) {
            val y = top + (bottom - top) * i / 3f
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        for (i in 0..4) {
            val x = left + (right - left) * i / 4f
            canvas.drawLine(x, top, x, bottom, gridPaint)
        }

        val now = if (archiveMode) archiveStartMs + archiveWindowMs else SystemClock.elapsedRealtime()
        val windowMs = if (archiveMode) archiveWindowMs else windowSeconds * 1000L
        val start = if (archiveMode) archiveStartMs else now - windowMs

        // Calcula el rango vertical con las muestras visibles.
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        var hasAny = false
        samples.forEach { buffer ->
            for (sample in buffer) {
                if (sample.timeMs >= start && sample.timeMs <= start + windowMs && !sample.value.isNaN() && sample.value.isFinite()) {
                    lo = min(lo, sample.value)
                    hi = max(hi, sample.value)
                    hasAny = true
                }
            }
        }
        val range = computeRange(lo, hi, hasAny)
        val minV = range.first
        val maxV = range.second
        val spanV = (maxV - minV).coerceAtLeast(0.0001f)

        // Etiquetas del eje Y (máximo, medio y mínimo).
        val textSize = axisTextPaint.textSize
        canvas.drawText(formatValue(maxV), 0f, top + textSize, axisTextPaint)
        if (archiveMode && archiveWindowMs < archiveSpanMs) {
            val zoom = archiveSpanMs.toFloat() / archiveWindowMs.toFloat()
            val label = String.format(Locale.US, "ZOOM %.1fx", zoom)
            val zoomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            zoomPaint.color = Color.rgb(244, 81, 30)
            zoomPaint.textSize = 10f * scaledDensity
            zoomPaint.textAlign = Paint.Align.RIGHT
            zoomPaint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            canvas.drawText(label, right, top + textSize, zoomPaint)
        }
        canvas.drawText(formatValue((minV + maxV) / 2f), 0f, (top + bottom) / 2f + textSize / 3f, axisTextPaint)
        canvas.drawText(formatValue(minV), 0f, bottom, axisTextPaint)

        // Marcadores de eventos (solo en sesiones archivadas).
        val highlight = highlightedMarkerMs
        if (archiveMode && markers.isNotEmpty()) {
            for (marker in markers) {
                if (marker.timeMs < start || marker.timeMs > start + windowMs) continue
                val x = left + ((marker.timeMs - start).toFloat() / windowMs) * (right - left)
                val selected = highlight != null && abs(marker.timeMs - highlight) <= 1500L
                markerPaint.color = if (selected) Color.rgb(244, 247, 245) else marker.color
                markerPaint.alpha = if (highlight == null) 110 else if (selected) 235 else 45
                markerPaint.strokeWidth = (if (selected) 2f else 1f) * density
                canvas.drawLine(x, top, x, bottom, markerPaint)
            }
            markerPaint.alpha = 255
        }

        // Traza cada serie, rompiendo la línea en NaN o en huecos largos.
        for (index in series.indices) {
            val buffer = samples[index]
            val color = series[index].color
            linePaint.color = color
            dotPaint.color = color
            path.reset()
            var started = false
            var single = false
            var lastTime = 0L
            var lastX = 0f
            var lastY = 0f
            for (sample in buffer) {
                if (sample.timeMs < start) continue
                if (sample.value.isNaN() || !sample.value.isFinite()) {
                    if (started && single) canvas.drawCircle(lastX, lastY, 2f * density, dotPaint)
                    started = false
                    single = false
                    continue
                }
                val x = left + ((sample.timeMs - start).toFloat() / windowMs) * (right - left)
                val y = bottom - ((sample.value - minV) / spanV).coerceIn(0f, 1f) * (bottom - top)
                if (!started || sample.timeMs - lastTime > MAX_GAP_MS) {
                    if (started && single) canvas.drawCircle(lastX, lastY, 2f * density, dotPaint)
                    path.moveTo(x, y)
                    started = true
                    single = true
                } else {
                    path.lineTo(x, y)
                    single = false
                }
                lastTime = sample.timeMs
                lastX = x
                lastY = y
            }
            if (started && single) canvas.drawCircle(lastX, lastY, 2f * density, dotPaint)
            if (started) canvas.drawPath(path, linePaint)
        }

        if (!hasAny) {
            canvas.drawText(
                "Sin datos",
                (left + right) / 2f,
                (top + bottom) / 2f + emptyTextPaint.textSize / 3f,
                emptyTextPaint
            )
        }
    }

    private fun computeRange(lo: Float, hi: Float, hasAny: Boolean): Pair<Float, Float> {
        val fixedLow = fixedMin
        val fixedHigh = fixedMax
        if (fixedLow != null && fixedHigh != null && fixedHigh > fixedLow) {
            return fixedLow to fixedHigh
        }
        if (symmetric) {
            var magnitude = if (hasAny) max(abs(lo), abs(hi)) else 0f
            magnitude = max(magnitude, minSpan / 2f)
            magnitude = niceCeil(magnitude)
            return -magnitude to magnitude
        }
        if (!hasAny) {
            return if (zeroBase) 0f to max(minSpan, 1f) else -minSpan / 2f to minSpan / 2f
        }
        val base = if (zeroBase) min(lo, 0f) else lo
        val span = (hi - base).coerceAtLeast(0.001f)
        val padding = span * 0.12f
        val lowValue = if (zeroBase) 0f else base - padding
        val highValue = max(hi + padding, lowValue + minSpan)
        return lowValue to highValue
    }

    private fun niceCeil(value: Float): Float {
        if (value <= 0f) return 1f
        val exponent = floor(log10(value.toDouble())).toInt()
        val base = 10.0.pow(exponent).toFloat()
        val fraction = value / base
        val nice = when {
            fraction <= 1f -> 1f
            fraction <= 2f -> 2f
            fraction <= 5f -> 5f
            else -> 10f
        }
        return nice * base
    }

    private fun formatValue(value: Float): String = String.format(Locale.US, "%.${decimals}f", value)

    override fun onDetachedFromWindow() {
        samples.forEach { it.clear() }
        super.onDetachedFromWindow()
    }

    companion object {
        private const val MAX_AGE_MS = 125_000L
        private const val MAX_GAP_MS = 1_500L
        private const val MIN_ARCHIVE_WINDOW_MS = 2_000L
    }
}
