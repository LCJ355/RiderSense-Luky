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
    /** Resumen de la primera serie dentro de la ventana visible (sin contar huecos NaN). */
    data class WindowStats(
        val startMs: Long,
        val endMs: Long,
        val minValue: Float,
        val maxValue: Float,
        val avgValue: Float,
        val samples: Int
    )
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
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val flagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.argb(215, 244, 247, 245)
    }
    private val xAxisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(110, 125, 138)
        textSize = 9f * scaledDensity
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    private var archiveMode = false
    private var archiveSpanMs = 1L
    private var archiveStartMs = 0L
    private var archiveWindowMs = 1L
    private var dragActive = false
    private var cursorDrag = false
    private var multiTouch = false
    private var downX = 0f
    private var downY = 0f
    private var dragMoved = false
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

    /** Hora del cursor de lectura en modo archivo; nulo si no está visible. */
    var cursorTimeMs: Long? = null
        set(value) {
            val cleaned = value?.coerceIn(0L, archiveSpanMs)
            if (field == cleaned) return
            field = cleaned
            invalidate()
            onCursorChanged?.invoke(cleaned)
        }

    /** Permite ocultar las marcas y bandas de eventos sin perder el zoom ni el cursor. */
    var showMarkers: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Se invoca cuando cambia la ventana visible (zoom, desplazamiento o carga de datos). */
    var onViewportChanged: (() -> Unit)? = null

    /** Se invoca al colocar, mover o quitar el cursor de lectura. */
    var onCursorChanged: ((Long?) -> Unit)? = null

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
        markers: List<Marker> = emptyList(),
        keepViewport: Boolean = false
    ) {
        val totalSpan = spanMs.coerceAtLeast(1L)
        val keep = keepViewport && totalSpan == archiveSpanMs
        archiveMode = true
        archiveSpanMs = totalSpan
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
        if (keep) applyArchiveViewport(archiveStartMs, archiveWindowMs)
        else applyArchiveViewport(0L, archiveSpanMs)
        invalidate()
        onViewportChanged?.invoke()
        onCursorChanged?.invoke(cursorTimeMs)
    }

    fun resetArchiveZoom() {
        if (archiveMode) setArchiveViewport(0L, archiveSpanMs)
    }

    fun zoomArchiveIn() {
        if (!archiveMode) return
        val center = archiveStartMs + archiveWindowMs / 2L
        val newSpan = (archiveWindowMs * 0.7f).toLong().coerceAtLeast(minWindowMs())
        setArchiveViewport(center - newSpan / 2L, newSpan)
    }

    fun zoomArchiveOut() {
        if (!archiveMode) return
        val center = archiveStartMs + archiveWindowMs / 2L
        val newSpan = (archiveWindowMs / 0.7f).toLong().coerceAtMost(archiveSpanMs)
        setArchiveViewport(center - newSpan / 2L, newSpan)
    }

    /** Desplaza la ventana si `timeMs` queda fuera de lo visible, conservando el zoom actual. */
    fun focusArchiveTime(timeMs: Long) {
        if (!archiveMode) return
        val t = timeMs.coerceIn(0L, archiveSpanMs)
        if (t >= archiveStartMs && t <= archiveStartMs + archiveWindowMs) {
            invalidate()
            return
        }
        setArchiveViewport(t - archiveWindowMs / 2L, archiveWindowMs)
    }

    /**
     * Valor(es) de cada serie en `timeMs`, interpolando entre las muestras contiguas.
     * Devuelve NaN cuando no hay datos cerca de ese instante.
     */
    fun valuesAt(timeMs: Long): List<Float> = series.indices.map { index ->
        samples.getOrNull(index)?.let { valueAt(it, timeMs) } ?: Float.NaN
    }

    private fun valueAt(buffer: ArrayDeque<Sample>, timeMs: Long): Float {
        if (buffer.isEmpty()) return Float.NaN
        var lo = 0
        var hi = buffer.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (buffer[mid].timeMs < timeMs) lo = mid + 1 else hi = mid
        }
        val right = buffer[lo]
        val left = if (lo > 0) buffer[lo - 1] else null
        val rightOk = right.value.isFinite() && abs(right.timeMs - timeMs) <= MAX_GAP_MS
        val leftOk = left != null && left.value.isFinite() && abs(timeMs - left.timeMs) <= MAX_GAP_MS
        if (leftOk && rightOk && left != null && right.timeMs != left.timeMs) {
            val fraction = ((timeMs - left.timeMs).toFloat() / (right.timeMs - left.timeMs)).coerceIn(0f, 1f)
            return left.value + (right.value - left.value) * fraction
        }
        return when {
            leftOk && rightOk && left != null ->
                if (abs(timeMs - left.timeMs) <= abs(right.timeMs - timeMs)) left.value else right.value
            leftOk && left != null -> left.value
            rightOk -> right.value
            else -> Float.NaN
        }
    }

    /** Mínimo, máximo y media de la primera serie dentro de la ventana visible. */
    fun windowStats(): WindowStats? {
        if (!archiveMode) return null
        val buffer = samples.firstOrNull() ?: return null
        val from = archiveStartMs
        val to = archiveStartMs + archiveWindowMs
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        var sum = 0.0
        var count = 0
        for (sample in buffer) {
            if (sample.timeMs < from || sample.timeMs > to) continue
            if (!sample.value.isFinite()) continue
            lo = min(lo, sample.value)
            hi = max(hi, sample.value)
            sum += sample.value
            count++
        }
        if (count == 0) return null
        return WindowStats(from, to, lo, hi, (sum / count).toFloat(), count)
    }

    private fun minWindowMs(): Long = min(MIN_ARCHIVE_WINDOW_MS, archiveSpanMs)

    private fun setArchiveViewport(startMs: Long, spanMs: Long) {
        applyArchiveViewport(startMs, spanMs)
        invalidate()
        onViewportChanged?.invoke()
    }

    /** Ajusta la ventana a los límites de la sesión y oculta el cursor si queda fuera. */
    private fun applyArchiveViewport(startMs: Long, spanMs: Long) {
        val span = spanMs.coerceIn(minWindowMs(), archiveSpanMs)
        var start = startMs
        if (start < 0L) start = 0L
        if (start + span > archiveSpanMs) start = (archiveSpanMs - span).coerceAtLeast(0L)
        archiveStartMs = start
        archiveWindowMs = span
        val cursor = cursorTimeMs
        if (cursor != null && (cursor < start || cursor > start + span)) {
            cursorTimeMs = null
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!archiveMode) return super.onTouchEvent(event)
        scaleGestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragMoved = false
                multiTouch = false
                cursorDrag = isNearCursor(event.x, event.y)
                dragActive = event.pointerCount == 1 && !cursorDrag
                dragLastX = event.x
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouch = true
                cursorDrag = false
                dragActive = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1) {
                    if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) dragMoved = true
                    if (cursorDrag) {
                        cursorTimeMs = archiveTimeAtX(event.x)
                    } else if (dragActive) {
                        if (dragMoved) {
                            val dx = event.x - dragLastX
                            val plotWidth = (plotRight() - plotLeft()).coerceAtLeast(1f)
                            val shift = (-dx / plotWidth * archiveWindowMs).toLong()
                            if (shift != 0L) setArchiveViewport(archiveStartMs + shift, archiveWindowMs)
                        }
                        dragLastX = event.x
                    }
                } else {
                    cursorDrag = false
                    dragActive = false
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragMoved && !cursorDrag && !multiTouch && event.pointerCount == 1) {
                    val x = event.x
                    if (x >= plotLeft() && x <= plotRight()) cursorTimeMs = archiveTimeAtX(x)
                }
                cursorDrag = false
                dragActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cursorDrag = false
                dragActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    private fun plotLeft(): Float = PLOT_LEFT_DP * density

    private fun plotRight(): Float = width - PLOT_RIGHT_DP * density

    private fun plotTop(): Float = PLOT_TOP_DP * density

    private fun plotBottom(): Float {
        val labelSpace = if (archiveMode) xAxisTextPaint.textSize + 7f * density else 0f
        return height - PLOT_BOTTOM_DP * density - labelSpace
    }

    private fun archiveTimeAtX(x: Float): Long {
        val left = plotLeft()
        val right = plotRight()
        if (right <= left) return archiveStartMs
        val ratio = ((x - left) / (right - left)).coerceIn(0f, 1f)
        return archiveStartMs + (archiveWindowMs * ratio).toLong()
    }

    private fun isNearCursor(x: Float, y: Float): Boolean {
        val time = cursorTimeMs ?: return false
        if (time < archiveStartMs || time > archiveStartMs + archiveWindowMs) return false
        val left = plotLeft()
        val right = plotRight()
        if (right <= left) return false
        val cursorX = left + ((time - archiveStartMs).toFloat() / archiveWindowMs) * (right - left)
        return y >= plotTop() && y <= height && abs(x - cursorX) <= 22f * density
    }

    /** Vacía todo el historial de la gráfica. */
    fun clear() {
        samples.forEach { it.clear() }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = plotLeft()
        val right = plotRight()
        val top = plotTop()
        val bottom = plotBottom()
        if (right <= left || bottom <= top) return
        val plotWidth = right - left
        val plotHeight = bottom - top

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

        fun xOf(timeMs: Long): Float = left + ((timeMs - start).toFloat() / windowMs) * plotWidth
        fun yOf(value: Float): Float = bottom - ((value - minV) / spanV).coerceIn(0f, 1f) * plotHeight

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

        // Etiquetas del eje X: tiempo de sesión (solo en gráficas de archivo).
        if (archiveMode) {
            val labelY = bottom + 4f * density + xAxisTextPaint.textSize
            for (i in 0..4) {
                val x = left + plotWidth * i / 4f
                val timeMs = start + (windowMs * i / 4f).toLong()
                xAxisTextPaint.textAlign = when (i) {
                    0 -> Paint.Align.LEFT
                    4 -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                canvas.drawText(formatAxisTime(timeMs), x, labelY, xAxisTextPaint)
            }
            xAxisTextPaint.textAlign = Paint.Align.LEFT
        }

        // Marcadores de eventos (solo en sesiones archivadas).
        val highlight = highlightedMarkerMs
        if (archiveMode && showMarkers && markers.isNotEmpty()) {
            if (highlight != null) {
                for (marker in markers) {
                    if (abs(marker.timeMs - highlight) > HIGHLIGHT_TOLERANCE_MS) continue
                    val from = xOf(marker.timeMs - HIGHLIGHT_TOLERANCE_MS).coerceAtLeast(left)
                    val to = xOf(marker.timeMs + HIGHLIGHT_TOLERANCE_MS).coerceAtMost(right)
                    if (to > from) {
                        bandPaint.color = marker.color
                        bandPaint.alpha = 38
                        canvas.drawRect(from, top, to, bottom, bandPaint)
                    }
                    break
                }
            }
            for (marker in markers) {
                if (marker.timeMs < start || marker.timeMs > start + windowMs) continue
                val x = xOf(marker.timeMs)
                val selected = highlight != null && abs(marker.timeMs - highlight) <= HIGHLIGHT_TOLERANCE_MS
                markerPaint.color = if (selected) Color.rgb(244, 247, 245) else marker.color
                markerPaint.alpha = if (highlight == null) 140 else if (selected) 235 else 45
                markerPaint.strokeWidth = (if (selected) 2f else 1f) * density
                canvas.drawLine(x, top, x, bottom, markerPaint)
                flagPaint.color = if (selected) Color.rgb(244, 247, 245) else marker.color
                flagPaint.alpha = if (highlight == null) 170 else if (selected) 255 else 70
                path.reset()
                path.moveTo(x, top)
                path.lineTo(x + FLAG_WIDTH_DP * density, top)
                path.lineTo(x, top + FLAG_HEIGHT_DP * density)
                path.close()
                canvas.drawPath(path, flagPaint)
            }
            markerPaint.alpha = 255
            flagPaint.alpha = 255
        }

        // Traza cada serie, rompiendo la línea en NaN o en huecos largos.
        // Cada tramo se dibuja al cerrarse para no perder lo trazado si la serie termina en huecos.
        for (index in series.indices) {
            val buffer = samples[index]
            val color = series[index].color
            linePaint.color = color
            dotPaint.color = color
            path.reset()
            var open = false
            var segmentLines = false
            var lastTime = 0L
            var lastX = 0f
            var lastY = 0f
            for (sample in buffer) {
                if (sample.timeMs < start) continue
                if (sample.timeMs > start + windowMs) break
                if (!sample.value.isFinite()) {
                    if (open) {
                        if (segmentLines) canvas.drawPath(path, linePaint)
                        else canvas.drawCircle(lastX, lastY, 2f * density, dotPaint)
                        path.reset()
                        open = false
                        segmentLines = false
                    }
                    continue
                }
                val x = left + ((sample.timeMs - start).toFloat() / windowMs) * (right - left)
                val y = bottom - ((sample.value - minV) / spanV).coerceIn(0f, 1f) * (bottom - top)
                if (!open || sample.timeMs - lastTime > MAX_GAP_MS) {
                    if (open) {
                        if (segmentLines) canvas.drawPath(path, linePaint)
                        else canvas.drawCircle(lastX, lastY, 2f * density, dotPaint)
                        path.reset()
                    }
                    path.moveTo(x, y)
                    open = true
                    segmentLines = false
                } else {
                    path.lineTo(x, y)
                    segmentLines = true
                }
                lastTime = sample.timeMs
                lastX = x
                lastY = y
            }
            if (open) {
                if (segmentLines) canvas.drawPath(path, linePaint)
                else canvas.drawCircle(lastX, lastY, 2f * density, dotPaint)
                path.reset()
            }
        }

        // Cursor de lectura por encima de las trazas.
        val cursor = cursorTimeMs
        if (archiveMode && cursor != null && cursor >= start && cursor <= start + windowMs) {
            val x = xOf(cursor)
            canvas.drawLine(x, top, x, bottom, cursorPaint)
            val values = valuesAt(cursor)
            for (index in series.indices) {
                val value = values.getOrNull(index) ?: Float.NaN
                if (!value.isFinite()) continue
                val y = yOf(value)
                dotPaint.color = Color.rgb(244, 247, 245)
                canvas.drawCircle(x, y, 4f * density, dotPaint)
                dotPaint.color = series[index].color
                canvas.drawCircle(x, y, 2.4f * density, dotPaint)
            }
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

    private fun formatAxisTime(ms: Long): String {
        val totalSeconds = ms.coerceAtLeast(0L) / 1000L
        return String.format(Locale.US, "%d:%02d", totalSeconds / 60L, totalSeconds % 60L)
    }

    override fun onDetachedFromWindow() {
        samples.forEach { it.clear() }
        super.onDetachedFromWindow()
    }

    companion object {
        /** Tolerancia para considerar que el cursor o el resaltado están sobre un evento. */
        const val HIGHLIGHT_TOLERANCE_MS = 1500L
        private const val MAX_AGE_MS = 125_000L
        private const val MAX_GAP_MS = 1_500L
        private const val MIN_ARCHIVE_WINDOW_MS = 2_000L
        private const val PLOT_LEFT_DP = 36f
        private const val PLOT_RIGHT_DP = 6f
        private const val PLOT_TOP_DP = 8f
        private const val PLOT_BOTTOM_DP = 8f
        private const val FLAG_WIDTH_DP = 6f
        private const val FLAG_HEIGHT_DP = 7f
    }
}
