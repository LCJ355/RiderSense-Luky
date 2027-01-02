package com.ridersense.luky

import kotlin.math.abs

/**
 * Detector conservador de curvas. Fuente única usada en vivo (por muestra IMU) y en
 * post-proceso offline. Una curva se cierra solo al terminar el giro, con su ángulo final.
 */
class CurveDetector {
    data class Point(
        val elapsedMs: Long,
        val yawDeg: Float,
        val gyroZDps: Float,
        val gpsBearingDeg: Float,
        val gpsSpeedKmh: Float,
        val rollDeg: Float
    )

    data class Curve(
        val id: Int,
        val startMs: Long,
        val endMs: Long,
        val direction: Int,
        val angleDeg: Float,
        val peakLeanDeg: Float,
        val medianLeanDeg: Float,
        val p90LeanDeg: Float,
        val confidence: Float,
        val source: String
    )

    /** Estado actual para grabar en CSV sin depender del cierre de la curva. */
    data class Snapshot(
        val id: Int,
        val active: Boolean,
        val direction: String,
        val angleDeg: Float
    ) {
        companion object {
            val EMPTY = Snapshot(id = 0, active = false, direction = "", angleDeg = 0f)
        }
    }

    private var active = false
    private var id = 0
    private var startMs = 0L
    private var startYaw = Float.NaN
    private var lastYaw = Float.NaN
    private var lastTurnMs = 0L
    private var direction = 0
    private var accumulatedYawDeg = 0f
    private var lastGpsBearing = Float.NaN
    private var accumulatedGpsDeg = 0f
    private val leans = ArrayList<Float>()

    fun reset() {
        active = false
        startMs = 0L
        startYaw = Float.NaN
        lastYaw = Float.NaN
        lastTurnMs = 0L
        direction = 0
        accumulatedYawDeg = 0f
        lastGpsBearing = Float.NaN
        accumulatedGpsDeg = 0f
        leans.clear()
    }

    /** Reinicia también el contador de ids (nueva sesión). */
    fun resetSession() {
        reset()
        id = 0
    }

    fun snapshot(): Snapshot {
        if (!active) return Snapshot.EMPTY
        return Snapshot(
            id = id,
            active = true,
            direction = if (direction >= 0) "DERECHA" else "IZQUIERDA",
            angleDeg = currentAngleDeg()
        )
    }

    /**
     * Procesa una muestra. Devuelve una curva solo cuando se cierra una curva válida.
     * Debe llamarse en orden temporal.
     */
    fun process(
        elapsedMs: Long,
        yawDeg: Float,
        gyroZDps: Float,
        rollDeg: Float,
        speedKmh: Float,
        gpsBearingDeg: Float = Float.NaN
    ): Curve? {
        val hasYaw = yawDeg.isFinite()
        val hasGyro = gyroZDps.isFinite()
        if (!hasYaw && !hasGyro) return null

        if (hasYaw && lastYaw.isFinite()) {
            val dy = yawDelta(lastYaw, yawDeg)
            if (active) accumulatedYawDeg += dy
            // se usa también para arrancar dirección cuando no hay gyro
        }

        if (gpsBearingDeg.isFinite()) {
            if (active && lastGpsBearing.isFinite()) {
                accumulatedGpsDeg += bearingDelta(lastGpsBearing, gpsBearingDeg)
            }
            lastGpsBearing = gpsBearingDeg
        }

        // Mantiene criterio conservador: solo abre curva con velocidad conocida >= 8 km/h.
        // Si la velocidad es conocida y baja, cierra una curva activa. Si es desconocida (NaN/-1),
        // no abre curvas nuevas pero tampoco fuerza cierre por velocidad.
        val speedKnown = speedKmh.isFinite() && speedKmh >= 0f
        val moving = speedKnown && speedKmh >= MIN_SPEED_KMH
        val tooSlow = speedKnown && speedKmh < MIN_SPEED_KMH
        val turnRate = if (hasGyro) gyroZDps else 0f
        val turningNow = moving && hasGyro && abs(turnRate) >= TURN_GYRO_DPS
        val directionNow = when {
            turnRate >= TURN_GYRO_DPS -> 1
            turnRate <= -TURN_GYRO_DPS -> -1
            else -> 0
        }

        var closed: Curve? = null
        if (tooSlow && active) {
            closed = finish(elapsedMs)
        } else if (turningNow) {
            if (!active) {
                active = true
                id++
                startMs = elapsedMs
                startYaw = yawDeg
                lastYaw = yawDeg
                lastTurnMs = elapsedMs
                direction = directionNow
                accumulatedYawDeg = 0f
                accumulatedGpsDeg = 0f
                lastGpsBearing = gpsBearingDeg
                leans.clear()
            } else if (directionNow != 0 && directionNow != direction) {
                // Cambio de sentido: cierra la anterior y abre una nueva.
                closed = finish(elapsedMs)
                active = true
                id++
                startMs = elapsedMs
                startYaw = yawDeg
                lastYaw = yawDeg
                lastTurnMs = elapsedMs
                direction = directionNow
                accumulatedYawDeg = 0f
                accumulatedGpsDeg = 0f
                lastGpsBearing = gpsBearingDeg
                leans.clear()
            } else {
                lastTurnMs = elapsedMs
            }
            if (active) {
                val lean = abs(rollDeg)
                if (lean.isFinite()) leans += lean
            }
        } else if (active) {
            // Sigue acumulando ángulo por yaw mientras la curva está activa pero el giro bajó.
            val lean = abs(rollDeg)
            if (lean.isFinite() && moving) leans += lean
            if (elapsedMs - lastTurnMs >= END_QUIET_MS) {
                closed = finish(elapsedMs)
            }
        }

        if (hasYaw) lastYaw = yawDeg
        return closed
    }

    /** Cierra una curva activa al final de la sesión/stream (si cumple mínimos). */
    fun flush(endMs: Long): Curve? = if (active) finish(endMs) else null

    private fun currentAngleDeg(): Float {
        val yawAngle = if (startYaw.isFinite() && lastYaw.isFinite()) abs(yawDelta(startYaw, lastYaw)) else abs(accumulatedYawDeg)
        val gpsAngle = abs(accumulatedGpsDeg)
        return when {
            gpsAngle >= MIN_ANGLE_DEG && yawAngle > 0f && abs(yawAngle - gpsAngle) <= 25f -> (yawAngle * 0.6f + gpsAngle * 0.4f)
            gpsAngle >= MIN_ANGLE_DEG && yawAngle <= 0f -> gpsAngle
            else -> yawAngle
        }
    }

    private fun finish(endMs: Long): Curve? {
        val startedAt = startMs
        val endedAt = if (endMs >= startedAt) endMs else startedAt
        val duration = endedAt - startedAt
        val angle = currentAngleDeg()
        // Se capturan antes de reset(), que pone a cero los acumuladores de la curva cerrada.
        val gpsAngle = abs(accumulatedGpsDeg)
        val yawAngle = if (startYaw.isFinite() && lastYaw.isFinite()) abs(yawDelta(startYaw, lastYaw)) else abs(accumulatedYawDeg)
        val snapshotLeans = leans.toList()
        reset()

        if (duration < MIN_DURATION_MS || snapshotLeans.isEmpty()) return null
        if (angle < MIN_ANGLE_DEG) return null

        val sorted = snapshotLeans.sorted()
        val median = sorted[(sorted.size * 0.5f).toInt().coerceIn(0, sorted.size - 1)]
        val p90 = sorted[(sorted.size * 0.9f).toInt().coerceIn(0, sorted.size - 1)]
        val peak = sorted.last()
        val gpsAvailable = gpsAngle >= MIN_ANGLE_DEG
        val yawAvailable = yawAngle > 0f
        val agree = gpsAvailable && yawAvailable && abs(yawAngle - gpsAngle) <= 25f
        val confidence = when {
            agree -> 0.95f
            gpsAvailable -> 0.7f
            else -> 0.6f
        }
        val source = when {
            agree -> "YAW+GPS"
            gpsAvailable && !yawAvailable -> "GPS"
            else -> "YAW"
        }
        return Curve(
            id = id,
            startMs = startedAt,
            endMs = endedAt,
            direction = direction,
            angleDeg = angle,
            peakLeanDeg = peak,
            medianLeanDeg = median,
            p90LeanDeg = p90,
            confidence = confidence,
            source = source
        )
    }

    companion object {
        private const val TURN_GYRO_DPS = 6f
        private const val MIN_SPEED_KMH = 8f
        private const val END_QUIET_MS = 900L
        private const val MIN_DURATION_MS = 700L
        private const val MIN_ANGLE_DEG = 8f

        fun yawDelta(from: Float, to: Float): Float {
            if (!from.isFinite() || !to.isFinite()) return 0f
            var d = to - from
            while (d > 180f) d -= 360f
            while (d < -180f) d += 360f
            return d
        }

        fun bearingDelta(from: Float, to: Float): Float {
            if (!from.isFinite() || !to.isFinite()) return 0f
            var d = to - from
            while (d > 180f) d -= 360f
            while (d < -180f) d += 360f
            return d
        }
    }
}
