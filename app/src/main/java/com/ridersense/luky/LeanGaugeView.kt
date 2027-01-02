package com.ridersense.luky

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Medidor semicircular de inclinación (roll) con arco animado, marcas y valor central. */
class LeanGaugeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val scaledDensity = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
    private val lime = Color.rgb(190, 245, 75)
    private val trackColor = Color.rgb(38, 48, 58)
    private val tickColor = Color.rgb(78, 94, 108)
    private val labelColor = Color.rgb(110, 125, 138)

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f * density
        strokeCap = Paint.Cap.ROUND
        color = trackColor
    }
    private val valueArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f * density
        strokeCap = Paint.Cap.ROUND
        shader = LinearGradient(
            0f, 0f, 0f, 1f,
            intArrayOf(Color.rgb(235, 70, 62), Color.rgb(245, 190, 64), lime, lime, Color.rgb(245, 190, 64), Color.rgb(235, 70, 62)),
            floatArrayOf(0f, 0.20f, 0.44f, 0.56f, 0.80f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.rgb(235, 70, 62)
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(235, 244, 247, 245)
    }
    private val valueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        color = lime
        textSize = 46f * scaledDensity
        fontFeatureSettings = "tnum"
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        color = labelColor
        textSize = 9f * scaledDensity
    }
    private val tickTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
        color = labelColor
        textSize = 9f * scaledDensity
    }

    private val arcRect = RectF()
    private var centerX = 0f
    private var centerY = 0f
    private var radius = 0f
    private var displayed = 0f
    private var hasData = false
    private var maxLeanAngle: Float? = null
    private var peakRollMin: Float? = null
    private var peakRollMax: Float? = null
    private var animator: ValueAnimator? = null

    /** Actualiza la inclinación mostrada; `null` o NaN deja el medidor sin datos. */
    fun setRoll(value: Float?) {
        if (value == null || value.isNaN()) {
            animator?.cancel()
            hasData = false
            contentDescription = "Inclinación sin datos"
            invalidate()
            return
        }
        val target = value.coerceIn(MIN_ROLL, MAX_ROLL)
        hasData = true
        contentDescription = String.format(Locale.US, "Inclinación %.0f grados", target)
        animator?.cancel()
        if (abs(target - displayed) < 0.05f) {
            displayed = target
            invalidate()
            return
        }
        // Se reutiliza el mismo ValueAnimator para no crear un animador nuevo en cada lectura.
        val anim = animator ?: ValueAnimator().apply {
            duration = ANIMATION_MS
            addUpdateListener {
                displayed = it.animatedValue as Float
                invalidate()
            }
        }.also { animator = it }
        anim.setFloatValues(displayed, target)
        anim.start()
    }

    /** Fija el ángulo máximo de inclinación (en valor absoluto) para dibujar las marcas rojas. */
    fun setMaxLeanAngle(angle: Float?) {
        val value = angle?.takeIf { it.isFinite() && it > 0f }?.coerceIn(1f, MAX_ROLL)
        if (value == maxLeanAngle) return
        maxLeanAngle = value
        invalidate()
    }

    /** Fija los máximos alcanzados de roll (mínimo y máximo) para dibujar pequeñas marcas. */
    fun setPeakRolls(minRoll: Float?, maxRoll: Float?) {
        val minValue = minRoll?.takeIf { it.isFinite() }?.coerceIn(MIN_ROLL, MAX_ROLL)
        val maxValue = maxRoll?.takeIf { it.isFinite() }?.coerceIn(MIN_ROLL, MAX_ROLL)
        if (minValue == peakRollMin && maxValue == peakRollMax) return
        peakRollMin = minValue
        peakRollMax = maxValue
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        centerX = w / 2f
        radius = min(w * 0.40f, h * 0.60f)
        centerY = h * 0.64f
        // Evita que el arco superior quede recortado.
        val topLimit = radius + arcPaint.strokeWidth
        if (centerY - radius < arcPaint.strokeWidth) centerY = topLimit
        arcRect.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        valueArcPaint.shader = LinearGradient(
            arcRect.left, arcRect.centerY(), arcRect.right, arcRect.centerY(),
            intArrayOf(Color.rgb(235, 70, 62), Color.rgb(245, 190, 64), lime, lime, Color.rgb(245, 190, 64), Color.rgb(235, 70, 62)),
            floatArrayOf(0f, 0.20f, 0.44f, 0.56f, 0.80f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (radius <= 0f) return

        // Arco de fondo completo.
        canvas.drawArc(arcRect, START_ANGLE, SWEEP_ANGLE, false, arcPaint)

        // Arco de valor desde el centro (0°) hasta la inclinación actual.
        if (hasData) {
            val sweep = angleFor(displayed) - CENTER_ANGLE
            if (abs(sweep) > 0.2f) {
                canvas.drawArc(arcRect, CENTER_ANGLE, sweep, false, valueArcPaint)
            }
        }

        // Marcas internas cada 15° y etiquetas en las principales.
        var tick = MIN_ROLL
        while (tick <= MAX_ROLL + 0.01f) {
            val angle = angleFor(tick)
            val radians = Math.toRadians(angle.toDouble())
            val major = abs(tick % 30f) < 0.01f
            val outer = radius - 12f * density
            val inner = outer - (if (major) 9f else 5f) * density
            tickPaint.color = if (major) tickColor else Color.rgb(52, 64, 76)
            canvas.drawLine(
                centerX + inner * cos(radians).toFloat(),
                centerY + inner * sin(radians).toFloat(),
                centerX + outer * cos(radians).toFloat(),
                centerY + outer * sin(radians).toFloat(),
                tickPaint
            )
            if (major) {
                val labelRadius = radius - 38f * density
                var label = tick.toInt().toString()
                if (tick == 0f) label = "0"
                canvas.drawText(
                    label,
                    centerX + labelRadius * cos(radians).toFloat(),
                    centerY + labelRadius * sin(radians).toFloat() + 3f * density,
                    tickTextPaint
                )
            }
            tick += 15f
        }

        // Marcas rojas en el ángulo máximo de inclinación configurado (±).
        maxLeanAngle?.let { limit ->
            val inner = radius - 16f * density
            val outer = radius + 10f * density
            for (signed in floatArrayOf(-limit, limit)) {
                val angle = Math.toRadians(angleFor(signed).toDouble())
                val c = cos(angle).toFloat()
                val s = sin(angle).toFloat()
                canvas.drawLine(
                    centerX + inner * c,
                    centerY + inner * s,
                    centerX + outer * c,
                    centerY + outer * s,
                    limitPaint
                )
            }
        }

        // Pequeñas marcas de los máximos alcanzados a izquierda y derecha.
        peakRollMin?.let { drawPeakMark(canvas, it) }
        peakRollMax?.let { drawPeakMark(canvas, it) }

        // Punto indicador sobre el arco.
        if (hasData) {
            val angle = Math.toRadians(angleFor(displayed).toDouble())
            canvas.drawCircle(
                centerX + radius * cos(angle).toFloat(),
                centerY + radius * sin(angle).toFloat(),
                4.5f * density,
                knobPaint
            )
        }

        // Valor central y etiqueta.
        if (hasData) valueTextPaint.color = leanColor(displayed)
        else valueTextPaint.color = lime
        val valueBaseline = centerY - 6f * density + valueTextPaint.textSize * 0.34f
        canvas.drawText(
            if (hasData) String.format(Locale.US, "%.0f°", displayed) else "—",
            centerX,
            valueBaseline,
            valueTextPaint
        )
        canvas.drawText("INCLINACIÓN · ROLL", centerX, centerY + 26f * density, labelTextPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun drawPeakMark(canvas: Canvas, roll: Float) {
        if (abs(roll) < 0.75f) return
        val angle = Math.toRadians(angleFor(roll).toDouble())
        val c = cos(angle).toFloat()
        val s = sin(angle).toFloat()
        val inner = radius - 8f * density
        val outer = radius + 8f * density
        canvas.drawLine(
            centerX + inner * c,
            centerY + inner * s,
            centerX + outer * c,
            centerY + outer * s,
            peakPaint
        )
    }

    private fun leanColor(value: Float): Int {
        val ratio = (abs(value) / MAX_ROLL).coerceIn(0f, 1f)
        val green = lime
        val yellow = Color.rgb(245, 190, 64)
        val red = Color.rgb(235, 70, 62)

        fun blend(a: Int, b: Int, t: Float): Int {
            val ar = Color.red(a).toFloat()
            val ag = Color.green(a).toFloat()
            val ab = Color.blue(a).toFloat()
            val br = Color.red(b).toFloat()
            val bg = Color.green(b).toFloat()
            val bb = Color.blue(b).toFloat()
            return Color.rgb(
                (ar + (br - ar) * t).toInt().coerceIn(0, 255),
                (ag + (bg - ag) * t).toInt().coerceIn(0, 255),
                (ab + (bb - ab) * t).toInt().coerceIn(0, 255)
            )
        }

        val t = if (ratio <= 0.5f) ratio * 2f else (ratio - 0.5f) * 2f
        return if (ratio <= 0.5f) blend(green, yellow, t) else blend(yellow, red, t)
    }

    private fun angleFor(roll: Float): Float = CENTER_ANGLE + (roll / MAX_ROLL) * (SWEEP_ANGLE / 2f)

    companion object {
        private const val MIN_ROLL = -60f
        private const val MAX_ROLL = 60f
        private const val CENTER_ANGLE = 270f
        private const val SWEEP_ANGLE = 240f
        private const val START_ANGLE = CENTER_ANGLE - SWEEP_ANGLE / 2f
        private const val ANIMATION_MS = 220L
    }
}
