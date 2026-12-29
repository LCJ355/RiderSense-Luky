package com.ridersense.luky

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Cálculos derivados de la IMU compartidos entre el análisis de rutas y las gráficas en vivo,
 * para que ambas vistas partan del mismo criterio.
 */
object ImuDerived {
    /** Ventana total de la media móvil con la que se separa la vibración de alta frecuencia. */
    const val VIBRATION_WINDOW_MS = 500L
    /** Inclinación máxima (°) tenida en cuenta al estimar la aceleración lateral. */
    const val MAX_LATERAL_LEAN_DEG = 75f

    /** Aceleración lateral estimada a partir del balanceo: tan(roll), con su signo, en g. */
    fun lateralG(rollDeg: Float): Float {
        if (!rollDeg.isFinite()) return Float.NaN
        val clamped = rollDeg.coerceIn(-MAX_LATERAL_LEAN_DEG, MAX_LATERAL_LEAN_DEG)
        return tan(Math.toRadians(clamped.toDouble())).toFloat()
    }

    /** Magnitud de la aceleración lateral (sin signo), usada en las gráficas de rutas. */
    fun lateralMagnitudeG(rollDeg: Float): Float {
        if (!rollDeg.isFinite()) return Float.NaN
        val clamped = abs(rollDeg).coerceAtMost(MAX_LATERAL_LEAN_DEG)
        return tan(Math.toRadians(clamped.toDouble())).toFloat()
    }

    /** Módulo de la aceleración en g; ≈1 g en reposo. */
    fun accelMagnitudeG(x: Float, y: Float, z: Float): Float =
        if (x.isFinite() && y.isFinite() && z.isFinite()) sqrt(x * x + y * y + z * z) else Float.NaN
}

/**
 * Vibración en vivo: replica el criterio de [RideAnalyzer] (diferencia de cada eje respecto a su
 * media móvil de 500 ms, combinada como módulo RMS), pero con la ventana mirando hacia atrás
 * porque en tiempo real no hay muestras futuras. Solo debe usarse desde un único hilo.
 */
class LiveVibrationMeter(private val windowMs: Long = ImuDerived.VIBRATION_WINDOW_MS) {
    private data class Sample(val timeMs: Long, val ax: Float, val ay: Float, val az: Float)

    private val window = ArrayDeque<Sample>()
    private var lastRmsG = Float.NaN

    /** Añade una muestra (timeMs monotónico) y devuelve la vibración RMS en g, o NaN si faltan datos. */
    fun addSample(timeMs: Long, ax: Float, ay: Float, az: Float): Float {
        if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) {
            lastRmsG = Float.NaN
            return lastRmsG
        }
        window.addLast(Sample(timeMs, ax, ay, az))
        while (window.isNotEmpty() && timeMs - window.first().timeMs > windowMs) window.removeFirst()
        if (window.size < MIN_SAMPLES) {
            lastRmsG = Float.NaN
            return lastRmsG
        }
        var sumX = 0.0
        var sumY = 0.0
        var sumZ = 0.0
        for (sample in window) {
            sumX += sample.ax
            sumY += sample.ay
            sumZ += sample.az
        }
        val count = window.size.toDouble()
        val hx = (ax - sumX / count).toFloat()
        val hy = (ay - sumY / count).toFloat()
        val hz = (az - sumZ / count).toFloat()
        lastRmsG = sqrt((hx * hx + hy * hy + hz * hz).toDouble()).toFloat()
        return lastRmsG
    }

    /** Último valor calculado sin añadir muestras. */
    fun lastRms(): Float = lastRmsG

    fun clear() {
        window.clear()
        lastRmsG = Float.NaN
    }

    private companion object {
        const val MIN_SAMPLES = 3
    }
}
