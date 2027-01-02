package com.ridersense.luky

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Brújula circular con rosa de los vientos fija y aguja animada hacia el rumbo magnético. */
class CompassDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val scaledDensity = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
    private val lime = Color.rgb(190, 245, 75)
    private val trackColor = Color.rgb(38, 48, 58)
    private val tickColor = Color.rgb(78, 94, 108)
    private val labelColor = Color.rgb(110, 125, 138)
    private val secondary = Color.rgb(151, 164, 174)

    private val dialFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(17, 23, 29)
    }
    private val dialStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = trackColor
    }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = Color.rgb(31, 40, 48)
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val cardinalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textSize = 11f * scaledDensity
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(235, 70, 62)
    }
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(86, 170, 255)
    }
    private val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(12, 16, 20)
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = trackColor
    }
    private val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        color = Color.rgb(244, 247, 245)
        fontFeatureSettings = "tnum"
    }
    private val needlePath = Path()
    private val tailPath = Path()

    private var centerX = 0f
    private var centerY = 0f
    private var radius = 0f
    private var scale = 1f
    private var displayedHeading = 0f
    private var headingDegrees = 0f
    private var hasData = false
    private var animator: ValueAnimator? = null

    /** Actualiza el rumbo magnético mostrado (0-360°); `null` o NaN deja la brújula sin aguja. */
    fun setHeading(value: Float?) {
        if (value == null || !value.isFinite()) {
            animator?.cancel()
            hasData = false
            contentDescription = "Brújula sin datos"
            invalidate()
            return
        }
        val target = normalize360(value)
        hasData = true
        headingDegrees = target
        contentDescription = String.format(Locale.US, "Brújula %.0f grados", target)
        animator?.cancel()
        var delta = target - normalize360(displayedHeading)
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        if (abs(delta) < 0.05f) {
            displayedHeading = target
            invalidate()
            return
        }
        val start = displayedHeading
        // Se reutiliza el mismo ValueAnimator para no crear un animador nuevo en cada lectura.
        val anim = animator ?: ValueAnimator().apply {
            duration = ANIMATION_MS
            addUpdateListener {
                displayedHeading = it.animatedValue as Float
                invalidate()
            }
        }.also { animator = it }
        anim.setFloatValues(start, start + delta)
        anim.start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (width > 0) {
            setMeasuredDimension(width, width)
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        centerX = w / 2f
        centerY = h / 2f
        radius = min(w, h) * 0.49f
        scale = (radius / (58f * density)).coerceIn(1f, 2.2f)
        cardinalPaint.textSize = 11f * scaledDensity * scale
        dialStrokePaint.strokeWidth = 1.5f * density * scale
        innerRingPaint.strokeWidth = 1f * density * scale
        badgeStrokePaint.strokeWidth = 1.5f * density * scale
        // Ajusta el tamaño del rumbo para que quepa dentro del disco central.
        val badgeDiameter = radius * 0.76f
        headingPaint.textSize = 100f
        val widthAt100 = headingPaint.measureText("000°").coerceAtLeast(1f)
        val fm100 = headingPaint.fontMetrics
        val heightAt100 = (fm100.descent - fm100.ascent).coerceAtLeast(1f)
        val fitByWidth = (badgeDiameter * 0.68f) / widthAt100
        val fitByHeight = (badgeDiameter * 0.42f) / heightAt100
        headingPaint.textSize = min(fitByWidth, fitByHeight) * 100f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (radius <= 0f) return

        // Esfera del dial.
        canvas.drawCircle(centerX, centerY, radius, dialFillPaint)
        canvas.drawCircle(centerX, centerY, radius, dialStrokePaint)
        canvas.drawCircle(centerX, centerY, radius * 0.78f, innerRingPaint)

        // Marcas cada 15° (con énfasis en 45° y cardinales).
        for (deg in 0 until 360 step 15) {
            val major = deg % 90 == 0
            val medium = deg % 45 == 0
            val angle = Math.toRadians((deg - 90).toDouble())
            val c = cos(angle).toFloat()
            val s = sin(angle).toFloat()
            val outer = radius - 5f * density * scale
            val len = (if (major) 7f else if (medium) 4.5f else 3f) * density * scale
            tickPaint.strokeWidth = (if (major) 1.8f else 1.1f) * density * scale
            tickPaint.color = if (major) tickColor else Color.rgb(52, 64, 76)
            canvas.drawLine(
                centerX + (outer - len) * c,
                centerY + (outer - len) * s,
                centerX + outer * c,
                centerY + outer * s,
                tickPaint
            )
        }

        // Puntos cardinales.
        drawCardinal(canvas, "N", 0f, Color.rgb(235, 70, 62))
        drawCardinal(canvas, "E", 90f, secondary)
        drawCardinal(canvas, "S", 180f, secondary)
        drawCardinal(canvas, "O", 270f, secondary)

        if (hasData && radius > 0f) {
            canvas.save()
            // La aguja marca el rumbo sobre la rosa fija (N arriba, E a la derecha): al girar a la
            // derecha el rumbo aumenta y la aguja gira en el mismo sentido (horario). La punta roja
            // apunta hacia donde avanza la moto y el valor central muestra esos mismos grados.
            canvas.rotate(normalize360(displayedHeading), centerX, centerY)
            val needleLength = radius * 0.74f
            val tailLength = radius * 0.52f
            val halfWidth = 3.3f * density * scale

            // Punta roja (norte) y cola azul (sur).
            needlePath.reset()
            needlePath.moveTo(centerX, centerY - needleLength)
            needlePath.lineTo(centerX - halfWidth, centerY)
            needlePath.lineTo(centerX + halfWidth, centerY)
            needlePath.close()
            canvas.drawPath(needlePath, needlePaint)

            tailPath.reset()
            tailPath.moveTo(centerX, centerY + tailLength)
            tailPath.lineTo(centerX - halfWidth * 0.85f, centerY)
            tailPath.lineTo(centerX + halfWidth * 0.85f, centerY)
            tailPath.close()
            canvas.drawPath(tailPath, tailPaint)
            canvas.restore()
        }

        // Disco central con el rumbo en grados.
        val badgeRadius = radius * 0.38f
        canvas.drawCircle(centerX, centerY, badgeRadius, badgeFillPaint)
        canvas.drawCircle(centerX, centerY, badgeRadius, badgeStrokePaint)
        drawHeadingValue(canvas)
    }

    private fun drawHeadingValue(canvas: Canvas) {
        val headingText = if (hasData) {
            String.format(Locale.US, "%03d°", headingDegrees.roundToInt().mod(360))
        } else "—"
        headingPaint.color = if (hasData) lime else labelColor

        val fm = headingPaint.fontMetrics
        val baseline = centerY - (fm.ascent + fm.descent) / 2f
        canvas.drawText(headingText, centerX, baseline, headingPaint)
    }

    private fun drawCardinal(canvas: Canvas, label: String, deg: Float, color: Int) {
        val angle = Math.toRadians((deg - 90).toDouble())
        val textRadius = radius - 20f * density * scale
        cardinalPaint.color = color
        canvas.drawText(
            label,
            centerX + textRadius * cos(angle).toFloat(),
            centerY + textRadius * sin(angle).toFloat() + cardinalPaint.textSize * 0.34f,
            cardinalPaint
        )
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun normalize360(value: Float): Float {
        var v = value % 360f
        if (v < 0f) v += 360f
        return v
    }

    companion object {
        private const val ANIMATION_MS = 180L
    }
}
