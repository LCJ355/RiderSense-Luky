package com.ridersense.luky

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.util.Locale
import kotlin.math.abs

/** Columna vertical de PITCH (-60° a +60°) con el mismo degradado que el medidor de inclinación. */
class PitchBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val scaledDensity = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)

    private val barRect = RectF()
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.rgb(52, 64, 76)
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        color = Color.rgb(110, 125, 138)
    }
    private val markerOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(12, 16, 20)
    }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(235, 244, 247, 245)
    }

    /** Último objetivo recibido del sensor (grados ya limitados a ±60). */
    private var pitch: Float? = null
    /** Posición dibujada del marcador; se anima hacia [pitch] para que la columna no dé saltos. */
    private var displayedPitch: Float? = null
    private var animator: ValueAnimator? = null
    private var peakPitchMin: Float? = null
    private var peakPitchMax: Float? = null
    private var barLeft = 0f
    private var barWidth = 0f

    /** Actualiza el pitch mostrado (-60° a +60°); `null` o NaN deja la columna sin marcador. */
    fun setPitch(value: Float?) {
        val clamped = value?.takeIf { it.isFinite() }?.coerceIn(MIN_DEG, MAX_DEG)
        if (clamped == pitch) return
        pitch = clamped
        if (clamped == null) {
            animator?.cancel()
            animator = null
            displayedPitch = null
            contentDescription = "Pitch sin datos"
            invalidate()
            return
        }
        contentDescription = String.format(Locale.US, "Pitch %.0f grados", clamped)
        animator?.cancel()
        val start = displayedPitch
        if (start == null || abs(clamped - start) < 0.05f) {
            displayedPitch = clamped
            invalidate()
            return
        }
        // Se reutiliza el mismo ValueAnimator para no crear un animador nuevo en cada lectura.
        val anim = animator ?: ValueAnimator().apply {
            duration = ANIMATION_MS
            addUpdateListener {
                displayedPitch = it.animatedValue as Float
                invalidate()
            }
        }.also { animator = it }
        anim.setFloatValues(start, clamped)
        anim.start()
    }

    /** Fija los máximos alcanzados de pitch (mínimo y máximo) para dibujar pequeñas marcas. */
    fun setPeakPitch(minPitch: Float?, maxPitch: Float?) {
        val minValue = minPitch?.takeIf { it.isFinite() }?.coerceIn(MIN_DEG, MAX_DEG)
        val maxValue = maxPitch?.takeIf { it.isFinite() }?.coerceIn(MIN_DEG, MAX_DEG)
        if (minValue == peakPitchMin && maxValue == peakPitchMax) return
        peakPitchMin = minValue
        peakPitchMax = maxValue
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val top = 3f * density
        val bottom = (h - 3f * density).coerceAtLeast(top + 1f)
        barWidth = 10f * density
        barLeft = 10f * density
        barRect.set(barLeft, top, barLeft + barWidth, bottom)
        barPaint.shader = LinearGradient(
            0f, barRect.top, 0f, barRect.bottom,
            GRADIENT_COLORS,
            GRADIENT_POSITIONS,
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (barRect.height() <= 0f) return

        // Columna degradada.
        val r = barWidth / 2f
        canvas.drawRoundRect(barRect, r, r, barPaint)

        // Referencia central (0°) y marcas cada 15° a la derecha.
        val zeroY = yFor(0f)
        val tickLeft = barRect.right + 2f * density
        canvas.drawLine(barRect.left - 5f * density, zeroY, tickLeft + 5f * density, zeroY, zeroPaint)
        var deg = MIN_DEG
        while (deg <= MAX_DEG + 0.01f) {
            val y = yFor(deg)
            val major = deg.toInt() % 30 == 0
            val len = (if (major) 5f else 3f) * density
            canvas.drawLine(tickLeft, y, tickLeft + len, y, tickPaint)
            deg += 15f
        }

        // Pequeñas marcas de los máximos alcanzados (pitch - y +).
        peakPitchMin?.let { drawPeakMark(canvas, it) }
        peakPitchMax?.let { drawPeakMark(canvas, it) }

        // Marcador blanco del pitch actual (en su posición animada).
        displayedPitch?.let { value ->
            val y = yFor(value)
            val cx = barRect.centerX()
            canvas.drawCircle(cx, y, 6.5f * density, markerOutlinePaint)
            canvas.drawCircle(cx, y, 4.3f * density, markerPaint)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun drawPeakMark(canvas: Canvas, degrees: Float) {
        if (kotlin.math.abs(degrees) < 0.75f) return
        val y = yFor(degrees)
        canvas.drawLine(
            barRect.left - 5f * density,
            y,
            barRect.right + 7f * density,
            y,
            peakPaint
        )
    }

    private fun yFor(degrees: Float): Float {
        // PITCH positivo hacia arriba y negativo hacia abajo.
        val ratio = ((MAX_DEG - degrees.coerceIn(MIN_DEG, MAX_DEG)) / (MAX_DEG - MIN_DEG))
        return barRect.top + barRect.height() * ratio
    }

    companion object {
        private const val MIN_DEG = -60f
        private const val MAX_DEG = 60f
        /** Duración de la transición del marcador entre dos lecturas (igual que el medidor de roll). */
        private const val ANIMATION_MS = 200L
        private val GRADIENT_COLORS = intArrayOf(
            Color.rgb(235, 70, 62),
            Color.rgb(245, 190, 64),
            Color.rgb(190, 245, 75),
            Color.rgb(190, 245, 75),
            Color.rgb(245, 190, 64),
            Color.rgb(235, 70, 62)
        )
        private val GRADIENT_POSITIONS = floatArrayOf(0f, 0.20f, 0.44f, 0.56f, 0.80f, 1f)

        /** Color del valor PITCH siguiendo el degradado de la columna. */
        fun colorForPitch(pitch: Float): Int {
            val ratio = ((pitch.coerceIn(MIN_DEG, MAX_DEG) - MIN_DEG) / (MAX_DEG - MIN_DEG))
            var index = 0
            while (index < GRADIENT_POSITIONS.lastIndex - 1 && ratio > GRADIENT_POSITIONS[index + 1]) {
                index++
            }
            val start = GRADIENT_POSITIONS[index]
            val end = GRADIENT_POSITIONS[index + 1]
            val t = ((ratio - start) / (end - start)).coerceIn(0f, 1f)
            val a = GRADIENT_COLORS[index]
            val b = GRADIENT_COLORS[index + 1]
            return Color.rgb(
                (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt().coerceIn(0, 255),
                (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt().coerceIn(0, 255),
                (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt().coerceIn(0, 255)
            )
        }
    }
}
