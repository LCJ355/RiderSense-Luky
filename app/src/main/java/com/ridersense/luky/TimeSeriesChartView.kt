package com.ridersense.luky

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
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
    /** Tramo de curva detectado para sombrear en la gráfica (direction > 0 derecha, < 0 izquierda). */
    data class CurveSpan(val startMs: Long, val endMs: Long, val direction: Int)
    /** Marca de acelerada (braking = false) o frenada (braking = true). */
    data class SpeedMark(val timeMs: Long, val braking: Boolean)
    /** Línea horizontal de referencia, como el límite de velocidad. */
    data class ReferenceLine(val value: Float, val color: Int, val label: String)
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
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val referencePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }
    private val referenceTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9f * scaledDensity
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }
    private val speedMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val overviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val overviewBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val overviewWindowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val overviewFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val overviewPath = Path()
    private val clusterBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val clusterTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 8f * scaledDensity
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }
    private val rightAxisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9f * scaledDensity
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    private var archiveMode = false
    private var archiveSpanMs = 1L
    private var archiveStartMs = 0L
    private var archiveWindowMs = 1L
    /** Hueco máximo tolerado en modo archivo; crece con el paso de remuestreo de rutas largas. */
    private var archiveGapToleranceMs = MAX_GAP_MS
    private var dragActive = false
    private var cursorDrag = false
    private var overviewDrag = false
    private var multiTouch = false
    private var downX = 0f
    private var downY = 0f
    private var dragMoved = false
    private var dragLastX = 0f
    private var lastTapTime = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var markers: List<Marker> = emptyList()
    // Cachés de etiquetas y listas reutilizables para no asignar memoria en cada onDraw.
    private val yLabelValue = FloatArray(3) { Float.NaN }
    private val yLabelDecimals = IntArray(3) { -1 }
    private val yLabelText = arrayOfNulls<String>(3)
    private val xLabelKey = LongArray(5) { Long.MIN_VALUE }
    private val xLabelDistance = BooleanArray(5)
    private val xLabelText = arrayOfNulls<String>(5)
    private val selectedMarkers = ArrayList<Marker>()
    private val otherMarkers = ArrayList<Marker>()
    private var overviewTimesMs: LongArray = LongArray(0)
    private var overviewValues: FloatArray = FloatArray(0)
    private var overviewLow = 0f
    private var overviewHigh = 1f

    private var series: List<Series> = emptyList()
    private val samples = mutableListOf<ArrayDeque<Sample>>()
    private var decimals = 1
    private var fixedMin: Float? = null
    private var fixedMax: Float? = null
    private var symmetric = false
    private var zeroBase = false
    private var minSpan = 1f
    private var dualAxis = false
    private var secondaryDecimals = 1

    /** Modo en vivo: instante final de la ventana cuando está congelada; null si sigue al reloj. */
    private var liveViewEndMs: Long? = null
    /** Duración de la ventana visible en vivo (puede cambiar con el zoom sin tocar los chips). */
    private var liveWindowMs: Long = 30_000L
    private var liveDragActive = false
    private val liveBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10f * scaledDensity
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }

    /** True cuando la vista en vivo está congelada (pausa manual o gesto de zoom/arrastre). */
    val liveFrozen: Boolean
        get() = !archiveMode && liveViewEndMs != null

    /**
     * Avisa de que la vista en vivo pasó a congelada (true) o volvió a seguir al reloj (false),
     * por ejemplo tras arrastrar, pellizcar o hacer doble toque. La pausa manual no avisa.
     */
    var onLiveViewChanged: ((Boolean) -> Unit)? = null

    /** Texto que se muestra cuando no hay ningún dato dibujable en la ventana. */
    var emptyText: String = "Sin datos"
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Segundos visibles en el eje X. */
    var windowSeconds: Int = 30
        set(value) {
            field = value.coerceIn(5, 120)
            if (!archiveMode) {
                liveWindowMs = field * 1000L
                if (liveViewEndMs != null) clampLiveViewport()
            }
            invalidate()
        }

    private val scaleGestureDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (archiveMode) {
                val newSpan = (archiveWindowMs / detector.scaleFactor).toLong()
                    .coerceIn(MIN_ARCHIVE_WINDOW_MS, archiveSpanMs)
                val plotLeft = plotLeft()
                val plotRight = plotRight()
                val ratio = ((detector.focusX - plotLeft) / (plotRight - plotLeft)).coerceIn(0f, 1f)
                val focusTime = archiveStartMs + (archiveWindowMs * ratio).toLong()
                setArchiveViewport(focusTime - (newSpan * ratio).toLong(), newSpan)
                return true
            }
            // Zoom en vivo: la primera vez congela la vista y a partir de ahí mantiene el foco.
            val now = SystemClock.elapsedRealtime()
            if (liveViewEndMs == null) enterLiveFrozenFromGesture(now)
            val plotLeft = plotLeft()
            val plotRight = plotRight()
            if (plotRight <= plotLeft) return true
            val ratio = ((detector.focusX - plotLeft) / (plotRight - plotLeft)).coerceIn(0f, 1f)
            val spanBefore = liveWindowMs
            val spanAfter = (spanBefore / detector.scaleFactor).toLong()
                .coerceIn(MIN_LIVE_WINDOW_MS, MAX_LIVE_WINDOW_MS)
            val endNow = liveViewEndMs ?: now
            val focusTime = endNow - spanBefore + (spanBefore * ratio).toLong()
            val newEnd = focusTime + (spanAfter * (1f - ratio)).toLong()
            setLiveViewport(newEnd, spanAfter, allowAutoResume = false)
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

    /** Eje X en distancia (metros en ms sintéticos) en lugar de tiempo; para comparativas. */
    var distanceAxis: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** Se invoca cuando cambia la ventana visible (zoom, desplazamiento o carga de datos). */
    var onViewportChanged: (() -> Unit)? = null

    /** Se invoca al colocar, mover o quitar el cursor de lectura. */
    var onCursorChanged: ((Long?) -> Unit)? = null

    /** Tramos de curva a sombrear (solo se dibujan en modo archivo). */
    var curveSpans: List<CurveSpan> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /** Marcas de acelerada/frenada sobre la gráfica de velocidad. */
    var speedMarks: List<SpeedMark> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /** Líneas horizontales de referencia (límite de velocidad, inclinación máxima, umbral...). */
    var referenceLines: List<ReferenceLine> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /** Línea horizontal de referencia única; se conserva por comodidad para las vistas de ruta. */
    var referenceLine: ReferenceLine?
        get() = referenceLines.firstOrNull()
        set(value) {
            referenceLines = if (value == null) emptyList() else listOf(value)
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
        minSpan: Float = 1f,
        dualAxis: Boolean = false,
        secondaryDecimals: Int = decimals
    ) {
        this.series = series
        this.decimals = decimals
        this.fixedMin = fixedMin
        this.fixedMax = fixedMax
        this.symmetric = symmetric
        this.zeroBase = zeroBase
        this.minSpan = minSpan
        this.dualAxis = dualAxis && series.size > 1
        this.secondaryDecimals = secondaryDecimals
        distanceAxis = false
        archiveMode = false
        archiveGapToleranceMs = MAX_GAP_MS
        liveViewEndMs = null
        liveWindowMs = windowSeconds * 1000L
        liveDragActive = false
        markers = emptyList()
        curveSpans = emptyList()
        speedMarks = emptyList()
        referenceLines = emptyList()
        highlightedMarkerMs = null
        lastTapTime = 0L
        overviewDrag = false
        samples.clear()
        repeat(series.size) { samples.add(ArrayDeque()) }
        invalidate()
    }

    /**
     * Añade una muestra en `timeMs` (reloj monotónico) con un valor por serie; NaN deja hueco.
     * Con `invalidate = false` solo se acumula el dato (el llamador decide cuándo repintar).
     * Mientras la vista en vivo está congelada no se descarta historial antiguo.
     */
    fun addSample(timeMs: Long, values: List<Float>, invalidate: Boolean = true) {
        if (series.isEmpty()) return
        val followLive = liveViewEndMs == null
        for (index in series.indices) {
            val buffer = samples[index]
            val value = values.getOrElse(index) { Float.NaN }
            buffer.addLast(Sample(timeMs, value))
            while (!archiveMode && followLive && buffer.isNotEmpty() && timeMs - buffer.first().timeMs > MAX_AGE_MS) {
                buffer.removeFirst()
            }
        }
        if (invalidate) invalidate()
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
        val sampleStep = if (timesMs.size >= 2) {
            val span = timesMs.last() - timesMs.first()
            if (span > 0L) span / (timesMs.size - 1) else 0L
        } else 0L
        archiveGapToleranceMs = maxOf(MAX_GAP_MS, sampleStep * ARCHIVE_GAP_FACTOR)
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
        buildOverview()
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

    /** Ventana visible actual (inicio y duración en ms), o null si la gráfica no es de archivo. */
    fun archiveViewport(): Pair<Long, Long>? =
        if (archiveMode) archiveStartMs to archiveWindowMs else null

    /** Fija una ventana concreta; se usa al sincronizar la vista ampliada con la tarjeta. */
    fun setArchiveViewportWindow(startMs: Long, spanMs: Long) {
        if (archiveMode) setArchiveViewport(startMs, spanMs)
    }

    /** Ajusta la ventana visible a una duración concreta, centrada en el cursor o en la vista actual. */
    fun setArchiveWindow(spanMs: Long) {
        if (!archiveMode) return
        if (spanMs >= archiveSpanMs) {
            resetArchiveZoom()
            return
        }
        val span = spanMs.coerceAtLeast(minWindowMs())
        val cursor = cursorTimeMs
        val center = if (cursor != null && cursor >= archiveStartMs && cursor <= archiveStartMs + archiveWindowMs) {
            cursor
        } else {
            archiveStartMs + archiveWindowMs / 2L
        }
        setArchiveViewport(center - span / 2L, span)
    }

    /** Duración de la ventana visible en ms; 0 si la gráfica no es de archivo. */
    fun currentWindowSpanMs(): Long = if (archiveMode) archiveWindowMs else 0L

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
        val tolerance = gapToleranceMs()
        val rightOk = right.value.isFinite() && abs(right.timeMs - timeMs) <= tolerance
        val leftOk = left != null && left.value.isFinite() && abs(timeMs - left.timeMs) <= tolerance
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

    /** Mínimo, máximo y media de la primera serie dentro de la ventana visible (archivo o en vivo). */
    fun windowStats(): WindowStats? {
        val buffer = samples.firstOrNull() ?: return null
        val from: Long
        val to: Long
        if (archiveMode) {
            from = archiveStartMs
            to = archiveStartMs + archiveWindowMs
        } else {
            to = liveViewEndMs ?: SystemClock.elapsedRealtime()
            from = to - liveWindowMs
        }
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

    /** Calcula la silueta simplificada de toda la sesión para el mini-mapa inferior. */
    private fun buildOverview() {
        val buffer = samples.firstOrNull()
        if (buffer == null || buffer.isEmpty()) {
            overviewTimesMs = LongArray(0)
            overviewValues = FloatArray(0)
            return
        }
        val buckets = min(buffer.size, OVERVIEW_BUCKETS)
        val times = LongArray(buckets)
        val values = FloatArray(buckets)
        var index = 0
        var low = Float.POSITIVE_INFINITY
        var high = Float.NEGATIVE_INFINITY
        for (b in 0 until buckets) {
            val target = (archiveSpanMs.toDouble() * (b + 0.5) / buckets).toLong()
            while (index + 1 < buffer.size &&
                abs(buffer[index + 1].timeMs - target) <= abs(buffer[index].timeMs - target)) {
                index++
            }
            times[b] = buffer[index].timeMs
            val value = buffer[index].value
            values[b] = value
            if (value.isFinite()) {
                low = min(low, value)
                high = max(high, value)
            }
        }
        overviewTimesMs = times
        overviewValues = values
        if (low <= high) {
            overviewLow = low
            overviewHigh = high
        } else {
            overviewLow = 0f
            overviewHigh = 1f
        }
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
        if (!archiveMode) return handleLiveTouch(event)
        scaleGestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragMoved = false
                multiTouch = false
                overviewDrag = false
                if (event.x >= plotLeft() && event.x <= plotRight() && event.y >= overviewTop() - 4f * density) {
                    overviewDrag = true
                    cursorDrag = false
                    dragActive = false
                    moveOverviewViewport(event.x)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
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
                overviewDrag = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (overviewDrag) {
                    if (event.pointerCount == 1) moveOverviewViewport(event.x)
                    return true
                }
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
                if (overviewDrag) {
                    overviewDrag = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                if (!dragMoved && !multiTouch && event.pointerCount == 1) {
                    val x = event.x
                    val y = event.y
                    val inPlot = x >= plotLeft() && x <= plotRight() && y >= plotTop() && y <= plotBottom()
                    val now = SystemClock.uptimeMillis()
                    val doubleTap = inPlot && now - lastTapTime <= android.view.ViewConfiguration.getDoubleTapTimeout() &&
                        abs(x - lastTapX) <= 48f * density && abs(y - lastTapY) <= 48f * density
                    if (doubleTap) {
                        lastTapTime = 0L
                        resetArchiveZoom()
                    } else if (inPlot) {
                        // El segundo toque puede caer sobre el cursor recién colocado: también cuenta para el doble toque.
                        if (!cursorDrag) cursorTimeMs = archiveTimeAtX(x)
                        lastTapTime = now
                        lastTapX = x
                        lastTapY = y
                    }
                }
                cursorDrag = false
                dragActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                overviewDrag = false
                cursorDrag = false
                dragActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    private fun plotLeft(): Float = PLOT_LEFT_DP * density

    private fun plotRight(): Float =
        width - (if (dualAxis) DUAL_RIGHT_DP else PLOT_RIGHT_DP) * density

    private fun plotTop(): Float = PLOT_TOP_DP * density

    private fun plotBottom(): Float {
        val labelSpace = xAxisTextPaint.textSize + 7f * density
        if (!archiveMode) return height - PLOT_BOTTOM_DP * density - labelSpace
        val overviewSpace = OVERVIEW_HEIGHT_DP * density + 8f * density
        return height - PLOT_BOTTOM_DP * density - labelSpace - overviewSpace
    }

    /**
     * Toques en modo vivo: un dedo en horizontal desplaza la ventana (congelando la vista),
     * dos dedos hacen zoom y el doble toque vuelve a seguir el reloj. El gesto vertical
     * se deja al ScrollView padre para no bloquear el desplazamiento de la pantalla.
     */
    private fun handleLiveTouch(event: MotionEvent): Boolean {
        scaleGestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragMoved = false
                liveDragActive = false
                multiTouch = false
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouch = true
                liveDragActive = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount == 1 && !multiTouch) {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (!liveDragActive) {
                        if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                            liveDragActive = true
                            dragMoved = true
                            dragLastX = event.x
                            if (liveViewEndMs == null) enterLiveFrozenFromGesture()
                            parent?.requestDisallowInterceptTouchEvent(true)
                        } else if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                            parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    } else {
                        val plotWidth = (plotRight() - plotLeft()).coerceAtLeast(1f)
                        val step = (-(event.x - dragLastX) / plotWidth * liveWindowMs).toLong()
                        dragLastX = event.x
                        if (step != 0L) {
                            val currentEnd = liveViewEndMs ?: SystemClock.elapsedRealtime()
                            setLiveViewport(currentEnd + step, liveWindowMs, allowAutoResume = true)
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val now = SystemClock.uptimeMillis()
                if (!dragMoved && !multiTouch && event.pointerCount == 1) {
                    val x = event.x
                    val y = event.y
                    val inPlot = x >= plotLeft() && x <= plotRight() && y >= plotTop() && y <= plotBottom()
                    val doubleTap = inPlot &&
                        now - lastTapTime <= android.view.ViewConfiguration.getDoubleTapTimeout() &&
                        abs(x - lastTapX) <= 48f * density && abs(y - lastTapY) <= 48f * density
                    if (doubleTap) {
                        lastTapTime = 0L
                        if (liveViewEndMs != null) {
                            liveViewEndMs = null
                            liveWindowMs = windowSeconds * 1000L
                            invalidate()
                            onLiveViewChanged?.invoke(false)
                        }
                    } else if (inPlot) {
                        lastTapTime = now
                        lastTapX = x
                        lastTapY = y
                    }
                }
                liveDragActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                liveDragActive = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    private fun overviewTop(): Float = height - 4f * density - OVERVIEW_HEIGHT_DP * density

    private fun moveOverviewViewport(x: Float) {
        val left = plotLeft()
        val right = plotRight()
        if (right <= left) return
        val ratio = ((x - left) / (right - left)).coerceIn(0f, 1f)
        val center = (archiveSpanMs * ratio).toLong()
        setArchiveViewport(center - archiveWindowMs / 2L, archiveWindowMs)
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
        return y >= plotTop() && y <= plotBottom() && abs(x - cursorX) <= 22f * density
    }

    /** Vacía todo el historial de la gráfica. */
    fun clear() {
        samples.forEach { it.clear() }
        invalidate()
    }

    /**
     * Congela la vista en vivo en `atMs` con la ventana actual. No avisa a [onLiveViewChanged]:
     * está pensado para la pausa manual coordinada desde la pantalla. Si ya estaba congelada, no hace nada.
     */
    fun pauseLive(atMs: Long = SystemClock.elapsedRealtime()) {
        if (archiveMode || liveViewEndMs != null) return
        liveWindowMs = windowSeconds * 1000L
        val now = SystemClock.elapsedRealtime()
        val minEnd = min(now, earliestLiveTimeMs() + liveWindowMs)
        liveViewEndMs = min(atMs, now).coerceIn(minEnd, now)
        invalidate()
    }

    /** Vuelve a seguir el reloj en vivo con la ventana de los chips y descarta un zoom congelado. */
    fun resumeLive() {
        if (archiveMode) return
        val wasFrozen = liveViewEndMs != null
        liveViewEndMs = null
        liveWindowMs = windowSeconds * 1000L
        if (wasFrozen) invalidate()
    }

    /** Primer instante disponible entre todas las series, o el reloj si aún no hay muestras. */
    private fun earliestLiveTimeMs(): Long {
        var oldest = Long.MAX_VALUE
        for (buffer in samples) {
            val first = buffer.firstOrNull() ?: continue
            if (first.timeMs < oldest) oldest = first.timeMs
        }
        return if (oldest == Long.MAX_VALUE) SystemClock.elapsedRealtime() else oldest
    }

    /** Congela la vista por un gesto (arrastre o zoom) y pide a la pantalla que pare el muestreo. */
    private fun enterLiveFrozenFromGesture(atMs: Long = SystemClock.elapsedRealtime()) {
        if (archiveMode || liveViewEndMs != null) return
        liveWindowMs = windowSeconds * 1000L
        val now = SystemClock.elapsedRealtime()
        val minEnd = min(now, earliestLiveTimeMs() + liveWindowMs)
        liveViewEndMs = atMs.coerceIn(minEnd, now)
        invalidate()
        onLiveViewChanged?.invoke(true)
    }

    /**
     * Fija la ventana visible en vivo a `spanMs` terminando en `endMs`. Si `allowAutoResume` es true
     * y el borde derecho alcanza el presente, la vista vuelve a seguir al reloj y avisa con false.
     */
    private fun setLiveViewport(endMs: Long, spanMs: Long, allowAutoResume: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val span = spanMs.coerceIn(MIN_LIVE_WINDOW_MS, MAX_LIVE_WINDOW_MS)
        val minEnd = min(now, earliestLiveTimeMs() + span)
        val end = endMs.coerceIn(minEnd, now)
        if (allowAutoResume && end >= now - LIVE_RESUME_THRESHOLD_MS) {
            liveViewEndMs = null
            liveWindowMs = windowSeconds * 1000L
            invalidate()
            onLiveViewChanged?.invoke(false)
        } else {
            liveWindowMs = span
            liveViewEndMs = end
            invalidate()
        }
    }

    /** Mantiene la ventana congelada dentro de los límites cuando cambia el tamaño de ventana. */
    private fun clampLiveViewport() {
        val frozenEnd = liveViewEndMs ?: return
        val now = SystemClock.elapsedRealtime()
        val span = liveWindowMs.coerceIn(MIN_LIVE_WINDOW_MS, MAX_LIVE_WINDOW_MS)
        liveWindowMs = span
        val minEnd = min(now, earliestLiveTimeMs() + span)
        liveViewEndMs = frozenEnd.coerceIn(minEnd, now)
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

        val liveNow = if (archiveMode) 0L else (liveViewEndMs ?: SystemClock.elapsedRealtime())
        val now = if (archiveMode) archiveStartMs + archiveWindowMs else liveNow
        val windowMs = if (archiveMode) archiveWindowMs else liveWindowMs
        val start = if (archiveMode) archiveStartMs else now - windowMs

        // Calcula el rango vertical con las muestras visibles (y el secundario si hay doble eje).
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        var hasAny = false
        var lo2 = Float.POSITIVE_INFINITY
        var hi2 = Float.NEGATIVE_INFINITY
        var hasAny2 = false
        samples.forEachIndexed { index, buffer ->
            val secondary = dualAxis && index > 0
            for (sample in buffer) {
                if (sample.timeMs >= start && sample.timeMs <= start + windowMs && !sample.value.isNaN() && sample.value.isFinite()) {
                    if (secondary) {
                        lo2 = min(lo2, sample.value)
                        hi2 = max(hi2, sample.value)
                        hasAny2 = true
                    } else {
                        lo = min(lo, sample.value)
                        hi = max(hi, sample.value)
                        hasAny = true
                    }
                }
            }
        }
        val references = referenceLines
        for (reference in references) {
            if (reference.value.isFinite() && reference.value > hi) hi = reference.value
        }
        val range = computeRange(lo, hi, hasAny)
        val minV = range.first
        val maxV = range.second
        val spanV = (maxV - minV).coerceAtLeast(0.0001f)
        // El eje derecho siempre parte de cero (p. ej. velocidad en km/h).
        val secMinV = 0f
        val secMaxV = if (hasAny2) max(hi2 * 1.12f, 1f) else 1f
        val secSpanV = (secMaxV - secMinV).coerceAtLeast(0.0001f)

        fun xOf(timeMs: Long): Float = left + ((timeMs - start).toFloat() / windowMs) * plotWidth
        fun yOf(value: Float): Float = bottom - ((value - minV) / spanV).coerceIn(0f, 1f) * plotHeight
        fun yOfSeries(index: Int, value: Float): Float =
            if (dualAxis && index > 0) {
                bottom - ((value - secMinV) / secSpanV).coerceIn(0f, 1f) * plotHeight
            } else {
                yOf(value)
            }

        // Sombreado de curvas detectadas: verde a la derecha, rojo a la izquierda.
        if (archiveMode && curveSpans.isNotEmpty()) {
            for (span in curveSpans) {
                if (span.endMs < start || span.startMs > start + windowMs) continue
                val from = xOf(span.startMs).coerceIn(left, right)
                val to = xOf(span.endMs).coerceIn(left, right)
                // Las curvas cortas se ensanchan hasta un mínimo visible para que no las tape el marcador.
                val center = (from + to) / 2f
                val half = ((to - from) / 2f).coerceAtLeast(2f * density)
                curvePaint.color = if (span.direction >= 0) Color.rgb(190, 245, 75) else Color.rgb(229, 94, 82)
                curvePaint.alpha = 46
                canvas.drawRect(center - half, top, center + half, bottom, curvePaint)
            }
            curvePaint.alpha = 255
        }

        // Líneas de referencia (límite de velocidad, inclinación máxima, umbral...).
        for (reference in references) {
            if (!reference.value.isFinite()) continue
            referencePaint.color = reference.color
            canvas.drawLine(left, yOf(reference.value), right, yOf(reference.value), referencePaint)
        }

        // Etiquetas del eje Y (máximo, medio y mínimo).
        val textSize = axisTextPaint.textSize
        canvas.drawText(cachedYLabel(0, maxV), 0f, top + textSize, axisTextPaint)
        if (archiveMode && archiveWindowMs < archiveSpanMs) {
            val zoom = archiveSpanMs.toFloat() / archiveWindowMs.toFloat()
            val label = String.format(Locale.US, "ZOOM %.1fx", zoom)
            liveBadgePaint.color = Color.rgb(244, 81, 30)
            canvas.drawText(label, right, top + textSize, liveBadgePaint)
        } else if (!archiveMode) {
            // En vivo: avisa de la pausa y del zoom aplicado sobre la ventana de los chips.
            val frozen = liveViewEndMs != null
            val zoom = (windowSeconds * 1000f) / liveWindowMs.coerceAtLeast(1L)
            val showZoom = abs(zoom - 1f) > 0.05f
            if (frozen || showZoom) {
                val label = buildString {
                    if (frozen) append("PAUSA")
                    if (showZoom) {
                        if (isNotEmpty()) append(" · ")
                        append(String.format(Locale.US, "ZOOM %.1fx", zoom))
                    }
                }
                liveBadgePaint.color = Color.rgb(244, 81, 30)
                canvas.drawText(label, right, top + textSize, liveBadgePaint)
            }
        }
        canvas.drawText(cachedYLabel(1, (minV + maxV) / 2f), 0f, (top + bottom) / 2f + textSize / 3f, axisTextPaint)
        canvas.drawText(cachedYLabel(2, minV), 0f, bottom, axisTextPaint)

        // Eje derecho para la serie secundaria (doble eje).
        if (dualAxis && series.size > 1) {
            rightAxisTextPaint.color = series[1].color
            val rightX = right + 4f * density
            val decimalsRight = secondaryDecimals
            fun rightLabel(value: Float): String = String.format(Locale.US, "%.${decimalsRight}f", value)
            canvas.drawText(rightLabel(secMaxV), rightX, top + textSize, rightAxisTextPaint)
            canvas.drawText(
                rightLabel((secMinV + secMaxV) / 2f),
                rightX,
                (top + bottom) / 2f + textSize / 3f,
                rightAxisTextPaint
            )
            canvas.drawText(rightLabel(secMinV), rightX, bottom, rightAxisTextPaint)
        }

        // Etiquetas del eje X: tiempo de sesión en archivo y tiempo relativo al presente en vivo.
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
                canvas.drawText(cachedXLabel(i, timeMs), x, labelY, xAxisTextPaint)
            }
            xAxisTextPaint.textAlign = Paint.Align.LEFT
        } else {
            drawLiveTimeAxis(canvas, left, right, bottom, plotWidth, start, windowMs, liveNow)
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
            val endMs = start + windowMs
            selectedMarkers.clear()
            otherMarkers.clear()
            for (marker in markers) {
                if (marker.timeMs < start || marker.timeMs > endMs) continue
                if (highlight != null && abs(marker.timeMs - highlight) <= HIGHLIGHT_TOLERANCE_MS) {
                    selectedMarkers.add(marker)
                } else {
                    otherMarkers.add(marker)
                }
            }
            fun drawEventFlag(x: Float, color: Int, flagSelected: Boolean) {
                markerPaint.color = if (flagSelected) Color.rgb(244, 247, 245) else color
                markerPaint.alpha = if (flagSelected) 235 else if (highlight == null) 140 else 45
                markerPaint.strokeWidth = (if (flagSelected) 2f else 1f) * density
                canvas.drawLine(x, top, x, bottom, markerPaint)
                flagPaint.color = if (flagSelected) Color.rgb(244, 247, 245) else color
                flagPaint.alpha = if (flagSelected) 255 else if (highlight == null) 170 else 70
                path.reset()
                path.moveTo(x, top)
                path.lineTo(x + FLAG_WIDTH_DP * density, top)
                path.lineTo(x, top + FLAG_HEIGHT_DP * density)
                path.close()
                canvas.drawPath(path, flagPaint)
            }
            // Agrupa los marcadores no seleccionados que caen a menos de CLUSTER_GAP_DP píxeles.
            val clusterGap = CLUSTER_GAP_DP * density
            val clusterAlpha = if (highlight == null) 1f else 0.35f
            var i = 0
            while (i < otherMarkers.size) {
                val firstX = xOf(otherMarkers[i].timeMs)
                var lastX = firstX
                var j = i + 1
                while (j < otherMarkers.size) {
                    val nextX = xOf(otherMarkers[j].timeMs)
                    if (nextX - lastX <= clusterGap) {
                        lastX = nextX
                        j++
                    } else {
                        break
                    }
                }
                val count = j - i
                if (count == 1) {
                    drawEventFlag(firstX, otherMarkers[i].color, false)
                } else {
                    val color = otherMarkers[i].color
                    val centerX = (firstX + lastX) / 2f
                    markerPaint.color = color
                    markerPaint.alpha = (95 * clusterAlpha).toInt()
                    markerPaint.strokeWidth = 1f * density
                    canvas.drawLine(centerX, top, centerX, bottom, markerPaint)
                    val label = count.toString()
                    val textWidth = clusterTextPaint.measureText(label)
                    val badgeWidth = max(FLAG_WIDTH_DP * density, textWidth + 5f * density)
                    val badgeHeight = 12f * density
                    val badgeLeft = (centerX - badgeWidth / 2f).coerceIn(left, (right - badgeWidth).coerceAtLeast(left))
                    clusterBadgePaint.color = color
                    clusterBadgePaint.alpha = (235 * clusterAlpha).toInt()
                    canvas.drawRoundRect(
                        badgeLeft, top, badgeLeft + badgeWidth, top + badgeHeight,
                        3f * density, 3f * density, clusterBadgePaint
                    )
                    clusterTextPaint.color = Color.rgb(10, 14, 18)
                    clusterTextPaint.alpha = (255 * clusterAlpha).toInt()
                    canvas.drawText(
                        label,
                        badgeLeft + (badgeWidth - textWidth) / 2f,
                        top + badgeHeight - 3f * density,
                        clusterTextPaint
                    )
                }
                i = j
            }
            // El evento seleccionado se dibuja siempre por encima y sin agrupar.
            for (marker in selectedMarkers) {
                drawEventFlag(xOf(marker.timeMs), marker.color, true)
            }
            markerPaint.alpha = 255
            flagPaint.alpha = 255
            clusterBadgePaint.alpha = 255
            clusterTextPaint.alpha = 255
        }

        // Traza cada serie con decimación min/max por columna de píxel cuando hay muchas muestras.
        for (index in series.indices) {
            val color = series[index].color
            linePaint.color = color
            dotPaint.color = color
            val seriesMin = if (dualAxis && index > 0) secMinV else minV
            val seriesSpan = if (dualAxis && index > 0) secSpanV else spanV
            drawSeries(
                canvas,
                samples[index],
                start,
                windowMs,
                left,
                top,
                bottom,
                seriesMin,
                seriesSpan,
                plotWidth,
                plotHeight
            )
        }

        // Marcas de acelerada (triángulo hacia arriba) y frenada (hacia abajo) al pie de la gráfica.
        if (archiveMode && speedMarks.isNotEmpty()) {
            val halfBase = 4f * density
            val markHeight = 8f * density
            for (mark in speedMarks) {
                if (mark.timeMs < start || mark.timeMs > start + windowMs) continue
                val x = xOf(mark.timeMs)
                speedMarkPaint.color = if (mark.braking) Color.rgb(229, 94, 82) else Color.rgb(190, 245, 75)
                speedMarkPaint.alpha = 225
                path.reset()
                if (mark.braking) {
                    path.moveTo(x - halfBase, bottom - markHeight)
                    path.lineTo(x + halfBase, bottom - markHeight)
                    path.lineTo(x, bottom - 1f * density)
                } else {
                    path.moveTo(x - halfBase, bottom - 1f * density)
                    path.lineTo(x + halfBase, bottom - 1f * density)
                    path.lineTo(x, bottom - markHeight)
                }
                path.close()
                canvas.drawPath(path, speedMarkPaint)
            }
            speedMarkPaint.alpha = 255
        }

        // Etiquetas de las referencias por encima de trazas y marcadores para que queden legibles.
        for (reference in references) {
            if (!reference.value.isFinite()) continue
            val refY = yOf(reference.value)
            referenceTextPaint.color = reference.color
            canvas.drawText(
                reference.label,
                left + 4f * density,
                (refY - 4f * density).coerceAtLeast(top + referenceTextPaint.textSize),
                referenceTextPaint
            )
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
                val y = yOfSeries(index, value)
                dotPaint.color = Color.rgb(244, 247, 245)
                canvas.drawCircle(x, y, 4f * density, dotPaint)
                dotPaint.color = series[index].color
                canvas.drawCircle(x, y, 2.4f * density, dotPaint)
            }
        }

        if (!hasAny) {
            canvas.drawText(
                emptyText,
                (left + right) / 2f,
                (top + bottom) / 2f + emptyTextPaint.textSize / 3f,
                emptyTextPaint
            )
        }

        if (archiveMode) drawOverview(canvas, left, right)
    }

    /**
     * Dibuja una serie en la ventana visible. Si hay más del doble de muestras que de píxeles,
     * resume cada columna en sus valores mínimo y máximo para no perder picos y aligerar el trazado.
     */
    private fun drawSeries(
        canvas: Canvas,
        buffer: ArrayDeque<Sample>,
        startMs: Long,
        windowMs: Long,
        left: Float,
        top: Float,
        bottom: Float,
        minV: Float,
        spanV: Float,
        plotWidth: Float,
        plotHeight: Float
    ) {
        val n = buffer.size
        if (n == 0 || windowMs <= 0L) return
        val endMs = startMs + windowMs
        val first = lowerBound(buffer, startMs)
        val lastExclusive = upperBound(buffer, endMs)
        val count = lastExclusive - first
        if (count <= 0) return
        path.reset()
        var open = false
        var segmentLines = false
        var lastTime = 0L
        var lastX = 0f
        var lastY = 0f
        fun xOf(timeMs: Long): Float = left + ((timeMs - startMs).toFloat() / windowMs) * plotWidth
        fun yOf(value: Float): Float = bottom - ((value - minV) / spanV).coerceIn(0f, 1f) * plotHeight
        fun closeSegment() {
            if (!open) return
            if (segmentLines) canvas.drawPath(path, linePaint)
            else canvas.drawCircle(lastX, lastY, 2f * density, dotPaint)
            path.reset()
            open = false
            segmentLines = false
        }
        fun emit(timeMs: Long, value: Float, checkGap: Boolean) {
            val x = xOf(timeMs)
            val y = yOf(value)
            if (!open || (checkGap && timeMs - lastTime > gapToleranceMs())) {
                closeSegment()
                path.moveTo(x, y)
                open = true
                segmentLines = false
            } else {
                path.lineTo(x, y)
                segmentLines = true
            }
            lastTime = timeMs
            lastX = x
            lastY = y
        }
        val bucketCount = plotWidth.toInt().coerceAtLeast(1)
        if (count <= bucketCount * 2) {
            for (i in first until lastExclusive) {
                val sample = buffer[i]
                if (!sample.value.isFinite()) {
                    closeSegment()
                    continue
                }
                emit(sample.timeMs, sample.value, true)
            }
            closeSegment()
            return
        }
        // Decimación min/max por columna de píxel.
        var bucket = -1
        var hasData = false
        var minValue = Float.POSITIVE_INFINITY
        var maxValue = Float.NEGATIVE_INFINITY
        var minTime = 0L
        var maxTime = 0L
        fun flushBucket() {
            if (bucket < 0) return
            if (!hasData) {
                closeSegment()
                return
            }
            if (minTime <= maxTime) {
                emit(minTime, minValue, false)
                if (maxTime != minTime && maxValue != minValue) emit(maxTime, maxValue, false)
            } else {
                emit(maxTime, maxValue, false)
                if (minTime != maxTime && minValue != maxValue) emit(minTime, minValue, false)
            }
            hasData = false
        }
        var previousSampleTime = Long.MIN_VALUE
        for (i in first until lastExclusive) {
            val sample = buffer[i]
            // Los huecos reales se detectan sobre las muestras originales, no sobre los puntos reducidos.
            if (previousSampleTime != Long.MIN_VALUE && sample.timeMs - previousSampleTime > gapToleranceMs()) {
                flushBucket()
                closeSegment()
                bucket = -1
                hasData = false
            }
            previousSampleTime = sample.timeMs
            val sampleBucket = (((sample.timeMs - startMs).toDouble() / windowMs) * bucketCount)
                .toInt().coerceIn(0, bucketCount - 1)
            if (sampleBucket != bucket) {
                flushBucket()
                bucket = sampleBucket
                hasData = false
                minValue = Float.POSITIVE_INFINITY
                maxValue = Float.NEGATIVE_INFINITY
            }
            val value = sample.value
            if (!value.isFinite()) continue
            if (!hasData) {
                hasData = true
                minValue = value
                maxValue = value
                minTime = sample.timeMs
                maxTime = sample.timeMs
            } else {
                if (value < minValue) {
                    minValue = value
                    minTime = sample.timeMs
                }
                if (value > maxValue) {
                    maxValue = value
                    maxTime = sample.timeMs
                }
            }
        }
        flushBucket()
        closeSegment()
    }

    private fun lowerBound(buffer: ArrayDeque<Sample>, timeMs: Long): Int {
        var lo = 0
        var hi = buffer.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (buffer[mid].timeMs < timeMs) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun upperBound(buffer: ArrayDeque<Sample>, timeMs: Long): Int {
        var lo = 0
        var hi = buffer.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (buffer[mid].timeMs <= timeMs) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Dibuja el mini-mapa de toda la sesión con el recuadro de la ventana visible. */
    private fun drawOverview(canvas: Canvas, left: Float, right: Float) {
        val top = overviewTop()
        val bottom = height - 4f * density
        if (bottom <= top || right <= left) return
        overviewBgPaint.color = Color.rgb(17, 23, 29)
        canvas.drawRoundRect(left, top, right, bottom, 4f * density, 4f * density, overviewBgPaint)
        val times = overviewTimesMs
        val values = overviewValues
        if (times.isNotEmpty() && values.size == times.size && archiveSpanMs > 0L) {
            val spanV = (overviewHigh - overviewLow).coerceAtLeast(0.0001f)
            val pad = 3f * density
            val drawBottom = bottom - pad
            val drawHeight = ((bottom - pad) - (top + pad)).coerceAtLeast(1f)
            overviewPath.reset()
            var started = false
            for (i in times.indices) {
                val value = values[i]
                if (!value.isFinite()) {
                    started = false
                    continue
                }
                val x = left + (times[i].toFloat() / archiveSpanMs) * (right - left)
                val y = drawBottom - ((value - overviewLow) / spanV).coerceIn(0f, 1f) * drawHeight
                if (!started) {
                    overviewPath.moveTo(x, y)
                    started = true
                } else {
                    overviewPath.lineTo(x, y)
                }
            }
            overviewPaint.color = Color.rgb(151, 164, 174)
            overviewPaint.alpha = 170
            canvas.drawPath(overviewPath, overviewPaint)
            overviewPaint.alpha = 255
        }
        val span = archiveSpanMs.coerceAtLeast(1L)
        val from = (archiveStartMs.toFloat() / span).coerceIn(0f, 1f)
        val to = ((archiveStartMs + archiveWindowMs).toFloat() / span).coerceIn(0f, 1f)
        val viewLeft = left + from * (right - left)
        val viewRight = (left + to * (right - left))
            .coerceAtLeast(viewLeft + 2f * density)
            .coerceAtMost(right)
        overviewWindowPaint.color = Color.argb(46, 190, 245, 75)
        canvas.drawRect(viewLeft, top, viewRight, bottom, overviewWindowPaint)
        overviewFramePaint.color = Color.rgb(190, 245, 75)
        canvas.drawRect(viewLeft, top, viewRight, bottom, overviewFramePaint)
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

    /** Tolerancia de hueco activa: fija en vivo y escalada en archivos remuestreados. */
    private fun gapToleranceMs(): Long = if (archiveMode) archiveGapToleranceMs else MAX_GAP_MS

    /**
     * Eje X del modo vivo: marcas a intervalos redondos relativas al instante actual
     * («-30 s», «-20 s», «-10 s», «ahora»). Si la vista está congelada y el borde derecho no
     * coincide con una marca, se etiqueta también ese borde para saber cuánto se ha retrocedido.
     */
    private fun drawLiveTimeAxis(
        canvas: Canvas,
        left: Float,
        right: Float,
        bottom: Float,
        plotWidth: Float,
        startMs: Long,
        windowMs: Long,
        liveNowMs: Long
    ) {
        if (windowMs <= 0L || plotWidth <= 0f) return
        val labelY = bottom + 4f * density + xAxisTextPaint.textSize
        val endMs = startMs + windowMs
        val step = niceTimeStepMs(windowMs / 4L)
        val maxK = (windowMs + step - 1L) / step
        var lastLabelX = Float.NEGATIVE_INFINITY
        for (k in maxK downTo 0) {
            val t = liveNowMs - k * step
            if (t < startMs || t > endMs) continue
            val x = left + ((t - startMs).toFloat() / windowMs) * plotWidth
            xAxisTextPaint.textAlign = when {
                x - left < 20f * density -> Paint.Align.LEFT
                right - x < 26f * density -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(formatRelativeOffset(liveNowMs - t), x, labelY, xAxisTextPaint)
            lastLabelX = x
        }
        if (endMs < liveNowMs - step / 4L) {
            val label = formatRelativeOffset(liveNowMs - endMs)
            val textWidth = xAxisTextPaint.measureText(label)
            if (right - lastLabelX > textWidth + 16f * density) {
                xAxisTextPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(label, right, labelY, xAxisTextPaint)
            }
        }
        xAxisTextPaint.textAlign = Paint.Align.LEFT
    }

    /** Paso «redondo» (1, 2, 5, 10, 15, 20, 30, 60 o 120 s) para las marcas del eje X en vivo. */
    private fun niceTimeStepMs(targetMs: Long): Long {
        val steps = longArrayOf(1_000L, 2_000L, 5_000L, 10_000L, 15_000L, 20_000L, 30_000L, 60_000L, 120_000L)
        for (step in steps) if (step >= targetMs) return step
        return steps.last()
    }

    /** Etiqueta relativa al instante actual: «ahora», «-12 s», «-2 min» o «-1:30». */
    private fun formatRelativeOffset(offsetMs: Long): String {
        val seconds = (offsetMs / 1000L).coerceAtLeast(0L)
        return when {
            seconds == 0L -> "ahora"
            seconds < 60L -> "-$seconds s"
            seconds % 60L == 0L -> "-${seconds / 60L} min"
            else -> String.format(Locale.US, "-%d:%02d", seconds / 60L, seconds % 60L)
        }
    }

    /** Etiqueta Y cacheada por ranura: solo formatea cuando cambia el valor o los decimales. */
    private fun cachedYLabel(slot: Int, value: Float): String {
        if (yLabelDecimals[slot] == decimals && yLabelValue[slot] == value) {
            yLabelText[slot]?.let { return it }
        }
        val text = String.format(Locale.US, "%.${decimals}f", value)
        yLabelValue[slot] = value
        yLabelDecimals[slot] = decimals
        yLabelText[slot] = text
        return text
    }

    /** Etiqueta X de archivo cacheada por ranura: solo formatea cuando cambia el instante o el eje. */
    private fun cachedXLabel(slot: Int, timeMs: Long): String {
        if (xLabelKey[slot] == timeMs && xLabelDistance[slot] == distanceAxis) {
            xLabelText[slot]?.let { return it }
        }
        val text = if (distanceAxis) formatDistanceAxis(timeMs) else formatAxisTime(timeMs)
        xLabelKey[slot] = timeMs
        xLabelDistance[slot] = distanceAxis
        xLabelText[slot] = text
        return text
    }

    private fun formatAxisTime(ms: Long): String {
        val totalSeconds = ms.coerceAtLeast(0L) / 1000L
        return String.format(Locale.US, "%d:%02d", totalSeconds / 60L, totalSeconds % 60L)
    }

    private fun formatDistanceAxis(meters: Long): String =
        if (meters >= 1000L) String.format(Locale.US, "%.1f km", meters / 1000f)
        else String.format(Locale.US, "%d m", meters)

    override fun onDetachedFromWindow() {
        samples.forEach { it.clear() }
        super.onDetachedFromWindow()
    }

    companion object {
        /** Tolerancia para considerar que el cursor o el resaltado están sobre un evento. */
        const val HIGHLIGHT_TOLERANCE_MS = 1500L
        private const val MAX_AGE_MS = 125_000L
        private const val MAX_GAP_MS = 1_500L
        /** En modo archivo se toleran hasta dos pasos de remuestreo entre muestras válidas. */
        private const val ARCHIVE_GAP_FACTOR = 2L
        private const val MIN_ARCHIVE_WINDOW_MS = 2_000L
        /** Límites de la ventana visible al hacer zoom en vivo (2 s a 125 s de historial). */
        private const val MIN_LIVE_WINDOW_MS = 2_000L
        private const val MAX_LIVE_WINDOW_MS = MAX_AGE_MS
        /** Margen para considerar que el arrastre en vivo ha llegado al presente. */
        private const val LIVE_RESUME_THRESHOLD_MS = 300L
        private const val PLOT_LEFT_DP = 36f
        private const val PLOT_RIGHT_DP = 6f
        private const val PLOT_TOP_DP = 8f
        private const val PLOT_BOTTOM_DP = 8f
        private const val FLAG_WIDTH_DP = 6f
        private const val FLAG_HEIGHT_DP = 7f
        private const val OVERVIEW_HEIGHT_DP = 18f
        private const val OVERVIEW_BUCKETS = 480
        private const val DUAL_RIGHT_DP = 30f
        private const val CLUSTER_GAP_DP = 9f
    }
}
