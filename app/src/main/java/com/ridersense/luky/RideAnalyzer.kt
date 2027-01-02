package com.ridersense.luky

import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Umbrales de la evaluación del piloto; se guardan en preferencias y se editan en Configuración. */
data class EvalThresholds(
    val accelHarshMs2: Float = 2.5f,
    val brakeHarshMs2: Float = 3.0f,
    val leanHighDeg: Float = 30f,
    val leanMinSpeedKmh: Float = 15f,
    val leanRateDps: Float = 45f,
    /** 200 km/h se interpreta como "sin límite". */
    val speedLimitKmh: Float = 120f,
    val vibrationHighG: Float = 0.15f
)

/** Evento puntual detectado en la sesión; `points` es lo que resta al bloque. */
data class AnalysisEvent(
    val timeMs: Long,
    val block: Int,
    val kind: Int,
    val label: String,
    val detail: String,
    val points: Float
)

/** Resultado de un bloque de evaluación; `score` nulo significa datos insuficientes. */
data class BlockResult(
    val index: Int,
    val title: String,
    val weight: Float,
    val score: Int?,
    val summary: String
)

/** Curva detectada en la sesión, con tiempos relativos al inicio para sombrearla en la gráfica. */
data class ChartCurve(
    val startMs: Long,
    val endMs: Long,
    val direction: Int
)

/** Series remuestreadas (cada ~0,5 s) para dibujar la sesión completa en las gráficas. */
data class AnalysisCharts(
    val timesMs: LongArray,
    val roll: FloatArray,
    val pitch: FloatArray,
    val speed: FloatArray,
    val lateral: FloatArray,
    val vibration: FloatArray,
    val distanceKm: FloatArray,
    val lat: DoubleArray,
    val lon: DoubleArray,
    val curves: List<ChartCurve>,
    val spanMs: Long
)

data class RideAnalysis(
    val durationMs: Long,
    val distanceKm: Float,
    val avgSpeedKmh: Float?,
    val maxSpeedKmh: Float?,
    val movingMs: Long,
    val maxLeanDeg: Float?,
    val p90LeanDeg: Float?,
    val curveCount: Int,
    val maxCurveAngleDeg: Float?,
    val vibrRmsG: Float?,
    val blocks: List<BlockResult>,
    val events: List<AnalysisEvent>,
    val globalScore: Float?,
    val profile: String,
    val warnings: List<String>,
    val charts: AnalysisCharts
)

object RideAnalyzer {
    const val BLOCK_SMOOTH = 0
    const val BLOCK_CURVES = 1
    const val BLOCK_SPEED = 2
    const val BLOCK_VIBRATION = 3

    const val KIND_ACCEL = 0
    const val KIND_BRAKE = 1
    const val KIND_LEAN = 2
    const val KIND_LEAN_RATE = 3
    const val KIND_RHYTHM = 4
    const val KIND_SPEED = 5
    const val KIND_CURVE = 6
    const val KIND_VIBRATION = 7

    private const val MOVING_KMH = 5f
    /** Hueco máximo entre muestras IMU para seguir tratándolas como continuas. */
    private const val MAX_IMU_DT_MS = 1_000L
    /** Duración máxima admitida de una ruta (24 h); evita desbordamientos con CSV manipulados. */
    private const val MAX_RIDE_DURATION_MS = 86_400_000L
    /** Cota de buckets de vibración en las gráficas (con 24 h se necesitan ~173.000). */
    private const val MAX_CHART_BUCKETS = 200_000L

    /** Analiza un CSV de sesión. Con `includeCharts = false` se omite el remuestreo para comparativas. */
    fun analyze(file: File, thresholds: EvalThresholds, includeCharts: Boolean = true): RideAnalysis {
        val imuTbuf = LongBuffer()
        val imuRollBuf = FloatBuffer()
        val imuPitchBuf = FloatBuffer()
        val imuAxBuf = FloatBuffer()
        val imuAyBuf = FloatBuffer()
        val imuAzBuf = FloatBuffer()
        val imuYawBuf = FloatBuffer()
        val imuGzBuf = FloatBuffer()
        val gpsTBuf = LongBuffer()
        val gpsSpeedBuf = FloatBuffer()
        val gpsLatBuf = DoubleBuffer()
        val gpsLonBuf = DoubleBuffer()
        var firstElapsed = -1L
        var lastElapsed = -1L
        var gpsRows = 0

        try {
            BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
                reader.readLine() // cabecera
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val c = splitCsv(line)
                    if (c.size < 18) continue
                    val elapsed = c[1].trim().toLongOrNull() ?: continue
                    if (firstElapsed < 0) firstElapsed = elapsed
                    lastElapsed = elapsed
                    val type = c[2].trim()
                    if (type == "GPS") {
                        gpsRows++
                        val lat = c[4].trim().toDoubleOrNull() ?: continue
                        val lon = c[5].trim().toDoubleOrNull() ?: continue
                        val acc = c[6].trim().toFloatOrNull() ?: Float.NaN
                        if (!GpsQuality.isValidFix(lat, lon, acc)) continue
                        val speed = c[7].trim().toFloatOrNull()
                        gpsTBuf.add(elapsed)
                        gpsSpeedBuf.add(if (speed != null && speed.isFinite() && speed >= 0f) speed else Float.NaN)
                        gpsLatBuf.add(lat)
                        gpsLonBuf.add(lon)
                    } else if (type == "IMU") {
                        val roll = c[15].trim().toFloatOrNull() ?: Float.NaN
                        val pitch = c.getOrNull(16)?.trim()?.toFloatOrNull() ?: Float.NaN
                        val ax = c[9].trim().toFloatOrNull() ?: Float.NaN
                        val ay = c[10].trim().toFloatOrNull() ?: Float.NaN
                        val az = c[11].trim().toFloatOrNull() ?: Float.NaN
                        val yaw = c.getOrNull(17)?.trim()?.toFloatOrNull() ?: Float.NaN
                        val gz = c.getOrNull(14)?.trim()?.toFloatOrNull() ?: Float.NaN
                        imuTbuf.add(elapsed)
                        imuRollBuf.add(roll)
                        imuPitchBuf.add(pitch)
                        imuAxBuf.add(ax)
                        imuAyBuf.add(ay)
                        imuAzBuf.add(az)
                        imuYawBuf.add(yaw)
                        imuGzBuf.add(gz)
                    }
                }
            }
        } catch (_: Exception) {
            // Un CSV corrupto o ilegible se refleja como sesión sin datos suficientes.
        }

        if (firstElapsed < 0 || lastElapsed < firstElapsed) return emptyAnalysis(file)
        val t0 = firstElapsed
        val durationMs = lastElapsed - firstElapsed
        // Un CSV manipulado con saltos enormes de elapsed podría desbordar las gráficas.
        if (durationMs > MAX_RIDE_DURATION_MS) return emptyAnalysis(file)
        val imuT = imuTbuf.toArray()
        val imuRoll = imuRollBuf.toArray()
        val imuPitch = imuPitchBuf.toArray()
        val imuAx = imuAxBuf.toArray()
        val imuAy = imuAyBuf.toArray()
        val imuAz = imuAzBuf.toArray()
        val imuYaw = imuYawBuf.toArray()
        val imuGz = imuGzBuf.toArray()
        val gpsT = gpsTBuf.toArray()
        val gpsSpeed = gpsSpeedBuf.toArray()
        val gpsLat = gpsLatBuf.toArray()
        val gpsLon = gpsLonBuf.toArray()
        val nImu = imuT.size
        val nGps = gpsT.size
        val warnings = ArrayList<String>()

        // --- Velocidad GPS: distancia, tiempo en movimiento, velocidades y exceso ---
        var movingMs = 0L
        var distanceKm = 0f
        var coveredSec = 0f
        var excessSec = 0f
        val limitActive = thresholds.speedLimitKmh < 199.5f
        val intervals = ArrayList<Interval>()
        val gpsStepKm = FloatArray(nGps)
        var gpsGapMs = 0L
        for (i in 0 until nGps - 1) {
            val dtMs = gpsT[i + 1] - gpsT[i]
            if (dtMs <= 0) continue
            if (dtMs > 3500) {
                gpsGapMs += dtMs
                continue
            }
            if (dtMs < 200) continue
            val dt = dtMs / 1000f
            val v1 = gpsSpeed[i]
            val v2 = gpsSpeed[i + 1]
            var vAvg = if (v1.isFinite() && v2.isFinite()) (v1 + v2) / 2f
            else if (v1.isFinite()) v1 else if (v2.isFinite()) v2 else Float.NaN
            if (!vAvg.isFinite() && dtMs >= 800) {
                val km = haversineKm(gpsLat[i], gpsLon[i], gpsLat[i + 1], gpsLon[i + 1])
                val derived = (km / dt * 3600f)
                if (derived.isFinite() && derived < 250f) vAvg = derived
            }
            if (!vAvg.isFinite()) continue
            coveredSec += dt
            if (vAvg >= MOVING_KMH) {
                movingMs += dtMs
                // v (km/h) / 3,6 = m/s; por dt (s) da metros; entre 1000 pasa a km.
                val added = vAvg / 3.6f * dt / 1000f
                distanceKm += added
                gpsStepKm[i + 1] = added
            }
            if (limitActive && vAvg > thresholds.speedLimitKmh) excessSec += dt
            if (v1.isFinite() && v2.isFinite()) {
                val a = ((v2 - v1) / 3.6f) / dt
                intervals.add(Interval(gpsT[i], gpsT[i + 1], a, dtMs.toFloat()))
            }
        }

        // Distancia acumulada por fix GPS (km), con el mismo criterio que la distancia total.
        val gpsDistKm = FloatArray(nGps)
        var gpsAccKm = 0f
        for (i in 0 until nGps) {
            gpsAccKm += gpsStepKm[i]
            gpsDistKm[i] = gpsAccKm
        }

        // Velocidad máxima ignorando picos aislados sin respaldo en un fix vecino.
        var maxSpeed = 0f
        var rawMax = 0f
        for (i in 0 until nGps) {
            val v = gpsSpeed[i]
            if (!v.isFinite()) continue
            if (v > rawMax) rawMax = v
            var backed = false
            for (j in max(0, i - 1)..min(nGps - 1, i + 1)) {
                if (j == i) continue
                val w = gpsSpeed[j]
                if (w.isFinite() && abs(gpsT[j] - gpsT[i]) <= 3000 && w >= v * 0.65f) backed = true
            }
            if (backed && v > maxSpeed) maxSpeed = v
        }
        if (maxSpeed <= 0f) maxSpeed = rawMax
        val avgSpeed = if (movingMs >= 1000) (distanceKm / (movingMs / 1000f) * 3600f).takeIf { it.isFinite() } else null
        val gpsUsable = nGps >= 2 && coveredSec >= 5f

        if (nGps == 0) {
            warnings.add("Sin datos GPS: velocidad y suavidad no se pueden evaluar.")
        } else if (gpsUsable) {
            val gapSec = gpsGapMs / 1000
            if (gapSec >= 5) warnings.add("El GPS tuvo huecos ($gapSec s sin posición): algunas métricas pueden ser parciales.")
            if (gpsRows > 0 && durationMs > 20_000 && coveredSec * 1000f < durationMs * 0.5f) {
                warnings.add("Cobertura GPS baja: la valoración de velocidad es parcial.")
            }
        } else {
            warnings.add("Datos GPS insuficientes para evaluar velocidad y suavidad.")
        }

        // --- Bloque 1: suavidad longitudinal (aceleración y frenada) ---
        val events = ArrayList<AnalysisEvent>()
        val smoothEvents = ArrayList<AnalysisEvent>()
        var smoothScore: Int? = null
        var smoothSummary = "Sin velocidad GPS suficiente"
        if (gpsUsable && intervals.isNotEmpty()) {
            val totalDur = intervals.sumOf { it.durMs.toDouble() }.toFloat()
            val thrA = thresholds.accelHarshMs2
            val thrB = thresholds.brakeHarshMs2
            var strongMs = 0f
            for (itv in intervals) {
                if (itv.a >= thrA * 0.6f || itv.a <= -thrB * 0.6f) strongMs += itv.durMs
            }
            var idx = 0
            var accelCount = 0
            var brakeCount = 0
            while (idx < intervals.size) {
                val first = intervals[idx]
                val accelRun = first.a >= thrA
                val brakeRun = first.a <= -thrB
                if (!accelRun && !brakeRun) {
                    idx++
                    continue
                }
                var endIdx = idx
                var dur = first.durMs
                var peak = first.a
                var lastEnd = first.endMs
                var k = idx + 1
                while (k < intervals.size) {
                    val itv = intervals[k]
                    if (itv.startMs - lastEnd > 1500) break
                    if (accelRun && itv.a >= thrA) {
                        dur += itv.durMs
                        peak = max(peak, itv.a)
                        lastEnd = itv.endMs
                        endIdx = k
                        k++
                    } else if (brakeRun && itv.a <= -thrB) {
                        dur += itv.durMs
                        peak = min(peak, itv.a)
                        lastEnd = itv.endMs
                        endIdx = k
                        k++
                    } else break
                }
                if (dur >= 1000) {
                    val timeMs = ((first.startMs + lastEnd) / 2L - t0).coerceAtLeast(0L)
                    val sev = ((abs(peak) - (if (accelRun) thrA else thrB)) / (if (accelRun) thrA else thrB)).coerceIn(0f, 1f)
                    if (accelRun) {
                        accelCount++
                        smEventAdd(smoothEvents, timeMs, BLOCK_SMOOTH, KIND_ACCEL, "Acelerada brusca",
                            "+${fmt(abs(peak), 1)} m/s² · ${fmt(dur / 1000f, 1)} s", 4f + 4f * sev)
                    } else {
                        brakeCount++
                        smEventAdd(smoothEvents, timeMs, BLOCK_SMOOTH, KIND_BRAKE, "Frenada brusca",
                            "−${fmt(abs(peak), 1)} m/s² · ${fmt(dur / 1000f, 1)} s", 5f + 5f * sev)
                    }
                }
                idx = endIdx + 1
            }
            val strongPct = if (totalDur > 0f) strongMs / totalDur * 100f else 0f
            val strongPenalty = min(15f, strongPct * 0.75f)
            val eventPenalty = smoothEvents.sumOf { it.points.toDouble() }.toFloat()
            smoothScore = (100f - eventPenalty - strongPenalty).roundToInt().coerceIn(0, 100)
            smoothSummary = "$accelCount aceleradas · $brakeCount frenadas · ${fmt(strongPct, 1)} % del tiempo con cambios fuertes" +
                if (strongPenalty >= 0.5f) " (−${fmtPts(strongPenalty)})" else ""
            events.addAll(smoothEvents)
        }

        // --- Bloque 2: curvas e inclinación (IMU + velocidad) ---
        val curveEvents = ArrayList<AnalysisEvent>()
        var curvesScore: Int? = null
        var curvesSummary = "Sin tiempo en movimiento suficiente del sensor"
        var maxLean: Float? = null
        var p90Lean: Float? = null
        val filteredRoll = if (nImu > 0) filterRoll(imuT, imuRoll) else FloatArray(0)
        // Velocidad retenida para cada muestra IMU (NaN si no hay fix cercano).
        val speedAtImu = if (nImu > 0 && nGps > 0) speedAt(imuT, gpsT, gpsSpeed) else FloatArray(nImu) { Float.NaN }
        // Curvas offline con el mismo CurveDetector y criterio que en vivo.
        val detectedCurves = if (nImu >= 20) {
            detectCurves(imuT, imuYaw, imuGz, imuRoll, speedAtImu, gpsT, gpsLat, gpsLon)
        } else emptyList()
        val maxCurveAngle = detectedCurves.maxOfOrNull { it.angleDeg }
        if (detectedCurves.isNotEmpty()) {
            val imuBase = imuT.first()
            detectedCurves.forEach { curve ->
                val midMs = imuBase + (curve.startMs + curve.endMs) / 2L
                val durationMs = (curve.endMs - curve.startMs).coerceAtLeast(0L)
                val direction = if (curve.direction >= 0) "derecha" else "izquierda"
                // Evento informativo: no resta puntos para no duplicar la penalización por inclinación alta.
                events.add(
                    AnalysisEvent(
                        timeMs = (midMs - t0).coerceAtLeast(0L),
                        block = BLOCK_CURVES,
                        kind = KIND_CURVE,
                        label = "Curva a la $direction",
                        detail = "${fmt(curve.angleDeg, 0)}° · ${fmt(durationMs / 1000f, 1)} s · " +
                            "incl. máx ${fmt(curve.peakLeanDeg, 1)}° · ${curve.source}",
                        points = 0f
                    )
                )
            }
        }
        val chartCurves = if (detectedCurves.isEmpty() || imuT.isEmpty()) emptyList() else {
            val imuBase = imuT.first()
            detectedCurves.map { curve ->
                ChartCurve(
                    startMs = (imuBase + curve.startMs - t0).coerceAtLeast(0L),
                    endMs = (imuBase + curve.endMs - t0).coerceAtLeast(0L),
                    direction = if (curve.direction >= 0) 1 else -1
                )
            }
        }
        if (nImu >= 20) {
            val thrLean = thresholds.leanHighDeg
            val minSpeed = thresholds.leanMinSpeedKmh
            val leanish = ArrayList<Float>()

            var evalMs = 0f
            var overMs = 0f
            var inSeg = false
            var segStart = 0L
            var segLast = 0L
            var segPeak = 0f
            var segOverMs = 0f
            var leanMax = 0f
            var prevT = imuT[0]
            for (i in 0 until nImu) {
                val roll = filteredRoll[i]
                val speed = speedAtImu[i]
                val dt = if (i > 0) (imuT[i] - prevT).coerceIn(0L, MAX_IMU_DT_MS).toFloat() else 0f
                prevT = imuT[i]
                val gated = roll.isFinite() && speed.isFinite() && speed >= minSpeed
                if (!gated) {
                    if (inSeg) {
                        if (segOverMs >= 500f) addLeanEvent(curveEvents, segStart, segLast, segPeak, segOverMs, thrLean, t0)
                        inSeg = false
                    }
                    continue
                }
                val lean = abs(roll)
                evalMs += dt
                leanish.add(lean)
                if (lean > leanMax) leanMax = lean
                if (lean >= thrLean) {
                    overMs += dt
                    if (!inSeg) {
                        inSeg = true
                        segStart = imuT[i]
                        segPeak = lean
                        segOverMs = dt
                    } else {
                        segPeak = max(segPeak, lean)
                        segOverMs += dt
                    }
                    segLast = imuT[i]
                } else if (inSeg) {
                    if (segOverMs >= 500f) addLeanEvent(curveEvents, segStart, segLast, segPeak, segOverMs, thrLean, t0)
                    inSeg = false
                }
            }
            if (inSeg && segOverMs >= 500f) addLeanEvent(curveEvents, segStart, segLast, segPeak, segOverMs, thrLean, t0)

            // Cambios bruscos de inclinación (°/s) con la inclinación filtrada.
            val thrRate = thresholds.leanRateDps
            var rateSegStart = 0L
            var rateSegLast = 0L
            var ratePeak = 0f
            var rateDurMs = 0f
            var rateActive = false
            for (i in 1 until nImu) {
                val dtMs = imuT[i] - imuT[i - 1]
                val speedOk = speedAtImu[i].isFinite() && speedAtImu[i] >= minSpeed
                if (dtMs !in 5L..MAX_IMU_DT_MS || !speedOk || !filteredRoll[i].isFinite() || !filteredRoll[i - 1].isFinite()) {
                    if (rateActive && rateDurMs >= 100f) addRateEvent(curveEvents, rateSegStart, rateSegLast, ratePeak, t0)
                    rateActive = false
                    rateDurMs = 0f
                    continue
                }
                val rate = abs((filteredRoll[i] - filteredRoll[i - 1]) / (dtMs / 1000f))
                if (rate >= thrRate) {
                    if (rateActive && imuT[i - 1] - rateSegLast > 200) {
                        if (rateDurMs >= 100f) addRateEvent(curveEvents, rateSegStart, rateSegLast, ratePeak, t0)
                        rateActive = false
                        rateDurMs = 0f
                    }
                    if (!rateActive) {
                        rateActive = true
                        rateSegStart = imuT[i - 1]
                        ratePeak = rate
                        rateDurMs = dtMs.toFloat()
                    } else {
                        rateDurMs += dtMs
                        ratePeak = max(ratePeak, rate)
                    }
                    rateSegLast = imuT[i]
                } else {
                    if (rateActive && rateDurMs >= 100f) addRateEvent(curveEvents, rateSegStart, rateSegLast, ratePeak, t0)
                    rateActive = false
                    rateDurMs = 0f
                }
            }
            if (rateActive && rateDurMs >= 100f) addRateEvent(curveEvents, rateSegStart, rateSegLast, ratePeak, t0)

            if (evalMs >= 5000f && leanish.isNotEmpty()) {
                leanish.sort()
                val p90 = leanish[((leanish.size - 1) * 0.9f).roundToInt().coerceIn(0, leanish.size - 1)]
                maxLean = leanMax
                p90Lean = p90
                val overPct = if (evalMs > 0f) overMs / evalMs * 100f else 0f
                val overPenalty = min(15f, overPct * 0.75f)
                val eventPenalty = curveEvents.sumOf { it.points.toDouble() }.toFloat()
                curvesScore = (100f - eventPenalty - overPenalty).roundToInt().coerceIn(0, 100)
                val curvePart = "${detectedCurves.size} ${if (detectedCurves.size == 1) "curva" else "curvas"}" +
                    (maxCurveAngle?.let { " (máx ${fmt(it, 0)}°)" } ?: "")
                curvesSummary = "$curvePart · Incl. máx ${fmt(leanMax, 1)}° · p90 ${fmt(p90, 1)}° · " +
                    "${fmt(overPct, 1)} % del tiempo sobre ${fmt(thrLean, 0)}°" +
                    if (overPenalty >= 0.5f) " (−${fmtPts(overPenalty)})" else ""
                events.addAll(curveEvents)
            }
        } else {
            warnings.add("Sin datos del sensor inercial: curvas y vibración no se pueden evaluar.")
        }

        // --- Bloque 3: velocidad y ritmo ---
        var speedScore: Int? = null
        var speedSummary = "Sin velocidad GPS suficiente"
        if (gpsUsable) {
            val rhythmEvents = ArrayList<AnalysisEvent>()
            var lastRhythmT = Long.MIN_VALUE
            for (i in 0 until nGps) {
                val v1 = gpsSpeed[i]
                if (!v1.isFinite()) continue
                var j = i + 1
                while (j < nGps && gpsT[j] - gpsT[i] < 1000) j++
                if (j >= nGps) break
                if (gpsT[j] - gpsT[i] > 3000) continue
                val v2 = gpsSpeed[j]
                if (!v2.isFinite()) continue
                if (abs(v2 - v1) < 15f) continue
                if (gpsT[j] - lastRhythmT < 4000) continue
                val nearHarsh = smoothEvents.any { abs(it.timeMs - ((gpsT[i] + gpsT[j]) / 2L - t0)) <= 2500 }
                if (nearHarsh) continue
                lastRhythmT = gpsT[j]
                val mid = ((gpsT[i] + gpsT[j]) / 2L - t0).coerceAtLeast(0L)
                smEventAdd(rhythmEvents, mid, BLOCK_SPEED, KIND_RHYTHM, "Cambio fuerte de ritmo",
                    "${fmt(v1, 0)} → ${fmt(v2, 0)} km/h en ${fmt((gpsT[j] - gpsT[i]) / 1000f, 1)} s", 3f)
            }
            val excessPct = if (limitActive && coveredSec > 0f) excessSec / coveredSec * 100f else 0f
            val excessPenalty = min(20f, excessPct)
            val rhythmPenalty = rhythmEvents.sumOf { it.points.toDouble() }.toFloat()
            speedScore = (100f - rhythmPenalty - excessPenalty).roundToInt().coerceIn(0, 100)
            val parts = ArrayList<String>()
            avgSpeed?.let { parts.add("Media ${fmt(it, 1)} km/h") }
            if (maxSpeed > 0f) parts.add("máx ${fmt(maxSpeed, 0)} km/h")
            if (limitActive) {
                parts.add("${fmt(excessPct, 1)} % sobre ${fmt(thresholds.speedLimitKmh, 0)} km/h")
                if (excessPenalty >= 0.5f) parts.add("(−${fmtPts(excessPenalty)})")
            } else {
                parts.add("sin límite de velocidad")
            }
            parts.add("${rhythmEvents.size} cambios de ritmo")
            speedSummary = parts.joinToString(" · ")
            events.addAll(rhythmEvents)
        }

        // --- Bloque 4: vibración y estabilidad (RMS vectorial de alta frecuencia) ---
        val hpAbs = if (nImu >= 20) {
            // Se separa la oscilación rápida de cada eje respecto a su media móvil de 500 ms.
            val hx = highPassAbs(imuT, imuAx)
            val hy = highPassAbs(imuT, imuAy)
            val hz = highPassAbs(imuT, imuAz)
            FloatArray(nImu) { i ->
                val x = hx[i]
                val y = hy[i]
                val z = hz[i]
                if (x.isFinite() && y.isFinite() && z.isFinite()) sqrt(x * x + y * y + z * z) else Float.NaN
            }
        } else FloatArray(0)
        var vibrScore: Int? = null
        var vibrSummary = "Sin muestras del sensor"
        var vibrRms: Float? = null
        if (nImu >= 20 && hpAbs.isNotEmpty()) {
            var sumSq = 0.0
            var count = 0
            // Prefiere muestras en movimiento; si no hay GPS usa todas.
            for (i in 0 until nImu) {
                val v = hpAbs[i]
                if (!v.isFinite()) continue
                val speed = speedAtImu[i]
                val moving = speed.isFinite() && speed >= MOVING_KMH
                if (nGps > 0 && !moving) continue
                sumSq += v.toDouble() * v.toDouble()
                count++
            }
            if (count < 20) {
                sumSq = 0.0
                count = 0
                for (v in hpAbs) {
                    if (!v.isFinite()) continue
                    sumSq += v.toDouble() * v.toDouble()
                    count++
                }
            }
            if (count >= 20) {
                val rms = sqrt(sumSq / count).toFloat()
                vibrRms = rms
                val thrV = thresholds.vibrationHighG
                val penalty = if (rms > thrV) min(25f, (rms / thrV - 1f) * 25f) else 0f
                vibrScore = (100f - penalty).roundToInt().coerceIn(0, 100)
                vibrSummary = "Vibración media ${fmt(rms, 3)} g · umbral ${fmt(thrV, 2)} g" +
                    if (penalty >= 0.5f) " (−${fmtPts(penalty)})" else ""
            }
        }
        // Una vibración excesiva deja constancia como aviso en la lista, sin hora concreta.
        if (vibrScore != null && vibrScore!! < 100) {
            val pts = (100 - vibrScore!!).toFloat()
            events.add(AnalysisEvent(0L, BLOCK_VIBRATION, KIND_VIBRATION, "Vibración elevada",
                "Media ${fmt(vibrRms ?: 0f, 3)} g en el recorrido", pts))
        }

        /** Ordena los eventos por hora de la sesión. */
        events.sortBy { it.timeMs }

        val blocks = listOf(
            BlockResult(BLOCK_SMOOTH, "Suavidad", 0.30f, smoothScore, smoothSummary),
            BlockResult(BLOCK_CURVES, "Curvas e inclinación", 0.30f, curvesScore, curvesSummary),
            BlockResult(BLOCK_SPEED, "Velocidad y ritmo", 0.20f, speedScore, speedSummary),
            BlockResult(BLOCK_VIBRATION, "Vibración y estabilidad", 0.20f, vibrScore, vibrSummary)
        )
        val available = blocks.filter { it.score != null }
        val weightSum = available.sumOf { it.weight.toDouble() }
        // Sin al menos la mitad del peso (p. ej. solo vibración por falta de GPS) no se da una nota
        // global para no presentar como "Muy suave" una sesión sin datos de conducción.
        val globalScore = if (available.isEmpty() || weightSum < 0.5 - 1e-4) null else {
            (available.sumOf { it.score!! * it.weight.toDouble() } / weightSum).toFloat()
        }
        if (globalScore == null) {
            warnings.add("No hay datos suficientes para calcular una nota global: se necesita GPS y sensor, o al menos la mitad de los bloques.")
        }
        val profile = when {
            globalScore == null -> "Datos insuficientes"
            globalScore >= 85f -> "Muy suave"
            globalScore >= 70f -> "Equilibrado"
            globalScore >= 50f -> "Deportivo"
            else -> "Agresivo"
        }

        val charts = if (includeCharts) {
            buildCharts(
                durationMs, t0, imuT, filteredRoll, imuPitch, hpAbs, gpsT, gpsSpeed, gpsDistKm,
                gpsLat, gpsLon, chartCurves
            )
        } else {
            AnalysisCharts(
                LongArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0),
                FloatArray(0), DoubleArray(0), DoubleArray(0), emptyList(), durationMs
            )
        }

        return RideAnalysis(
            durationMs = durationMs,
            distanceKm = distanceKm,
            avgSpeedKmh = avgSpeed,
            maxSpeedKmh = if (maxSpeed > 0f) maxSpeed else null,
            movingMs = movingMs,
            maxLeanDeg = maxLean,
            p90LeanDeg = p90Lean,
            curveCount = detectedCurves.size,
            maxCurveAngleDeg = maxCurveAngle,
            vibrRmsG = vibrRms,
            blocks = blocks,
            events = events,
            globalScore = globalScore,
            profile = profile,
            warnings = warnings,
            charts = charts
        )
    }

    private data class Interval(val startMs: Long, val endMs: Long, val a: Float, val durMs: Float)

    private fun smEventAdd(
        target: MutableList<AnalysisEvent>,
        timeMs: Long,
        block: Int,
        kind: Int,
        label: String,
        detail: String,
        points: Float
    ) {
        target.add(AnalysisEvent(timeMs, block, kind, label, detail, points))
    }

    private fun addLeanEvent(
        target: MutableList<AnalysisEvent>,
        startMs: Long,
        endMs: Long,
        peak: Float,
        overMs: Float,
        threshold: Float,
        t0: Long
    ) {
        val sev = ((peak - threshold) / threshold).coerceIn(0f, 1f)
        val timeMs = ((startMs + endMs) / 2L - t0).coerceAtLeast(0L)
        target.add(AnalysisEvent(timeMs, BLOCK_CURVES, KIND_LEAN, "Inclinación alta",
            "${fmt(peak, 1)}° · ${fmt(overMs / 1000f, 1)} s", 5f + 5f * sev))
    }

    private fun addRateEvent(
        target: MutableList<AnalysisEvent>,
        startMs: Long,
        endMs: Long,
        peak: Float,
        t0: Long
    ) {
        val timeMs = ((startMs + endMs) / 2L - t0).coerceAtLeast(0L)
        target.add(AnalysisEvent(timeMs, BLOCK_CURVES, KIND_LEAN_RATE, "Cambio brusco de inclinación",
            "${fmt(peak, 0)} °/s", 4f))
    }

    /** Media móvil de 250 ms sobre el roll para quitar ruido sin retrasar las curvas (O(n) con prefijos). */
    private fun filterRoll(times: LongArray, values: FloatArray): FloatArray {
        val n = times.size
        val prefix = DoubleArray(n + 1)
        val prefixValid = IntArray(n + 1)
        val valid = BooleanArray(n)
        for (i in 0 until n) {
            val v = values[i]
            val ok = v.isFinite()
            valid[i] = ok
            prefix[i + 1] = prefix[i] + (if (ok) v.toDouble() else 0.0)
            prefixValid[i + 1] = prefixValid[i] + (if (ok) 1 else 0)
        }
        val out = FloatArray(n) { Float.NaN }
        var left = 0
        var right = 0
        for (i in 0 until n) {
            val center = times[i]
            while (left < n && times[left] < center - 125L) left++
            while (right < n && times[right] <= center + 125L) right++
            if (!valid[i]) continue
            val count = prefixValid[right] - prefixValid[left]
            if (count > 0) {
                val sum = prefix[right] - prefix[left]
                out[i] = (sum / count).toFloat()
            }
        }
        return out
    }

    /**
     * Post-proceso offline de curvas usando el mismo CurveDetector que el registro en vivo.
     * Sus curvas se añaden como eventos informativos y estadísticas; la penalización por
     * inclinación alta y cambios bruscos ya la calcula el bloque a partir de los umbrales.
     */
    private fun detectCurves(
        imuT: LongArray, imuYaw: FloatArray, imuGz: FloatArray, imuRoll: FloatArray,
        speedAtImu: FloatArray, gpsT: LongArray, gpsLat: DoubleArray, gpsLon: DoubleArray
    ): List<CurveDetector.Curve> {
        if (imuT.size < 20) return emptyList()
        val detector = CurveDetector()
        val result = ArrayList<CurveDetector.Curve>()
        var p = 0
        var lastBearing = Float.NaN
        var lastLat = Double.NaN
        var lastLon = Double.NaN
        val firstT = imuT[0]
        for (i in imuT.indices) {
            val t = imuT[i]
            while (p < gpsT.size && gpsT[p] <= t) {
                val lat = gpsLat[p]
                val lon = gpsLon[p]
                if (lastLat.isFinite() && lastLon.isFinite()) {
                    val b = gpsBearingAt(lastLat, lastLon, lat, lon)
                    if (b.isFinite()) lastBearing = b
                }
                lastLat = lat; lastLon = lon
                p++
            }
            val gpsBearing = if (p > 0 && t - gpsT[p - 1] <= 3500) lastBearing else Float.NaN
            val closed = detector.process(
                elapsedMs = t - firstT,
                yawDeg = imuYaw[i],
                gyroZDps = imuGz[i],
                rollDeg = imuRoll[i],
                speedKmh = speedAtImu[i],
                gpsBearingDeg = gpsBearing
            )
            if (closed != null) result += closed
        }
        val tail = detector.flush(imuT[imuT.size - 1] - firstT)
        if (tail != null) result += tail
        return result
    }

    private fun gpsBearingAt(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val approxMeters = Math.sqrt(dLat * dLat + Math.cos(Math.toRadians(lat1)) * dLon * Math.cos(Math.toRadians(lat1)) * dLon) * 6371000.0
        if (approxMeters < 2.0) return Float.NaN
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dl) * kotlin.math.cos(p2)
        val x = kotlin.math.cos(p1) * kotlin.math.sin(p2) - kotlin.math.sin(p1) * kotlin.math.cos(p2) * kotlin.math.cos(dl)
        var bearing = Math.toDegrees(kotlin.math.atan2(y, x)).toFloat()
        if (bearing < 0f) bearing += 360f
        return bearing
    }

    private fun speedAt(times: LongArray, gpsT: LongArray, gpsSpeed: FloatArray): FloatArray {
        val n = times.size
        val out = FloatArray(n) { Float.NaN }
        var p = 0
        for (i in 0 until n) {
            val t = times[i]
            while (p + 1 < gpsT.size && gpsT[p + 1] <= t) p++
            if (gpsT.isNotEmpty() && t >= gpsT[p] && t - gpsT[p] <= 3500) out[i] = gpsSpeed[p]
        }
        return out
    }

    /** |valor - media móvil de 500 ms| de un eje: vibración de alta frecuencia en g (O(n) con prefijos). */
    private fun highPassAbs(times: LongArray, mag: FloatArray): FloatArray {
        val n = times.size
        val prefix = DoubleArray(n + 1)
        val prefixValid = IntArray(n + 1)
        val valid = BooleanArray(n)
        for (i in 0 until n) {
            val ok = mag[i].isFinite()
            valid[i] = ok
            prefix[i + 1] = prefix[i] + (if (ok) mag[i].toDouble() else 0.0)
            prefixValid[i + 1] = prefixValid[i] + (if (ok) 1 else 0)
        }
        val out = FloatArray(n) { Float.NaN }
        val halfWindow = ImuDerived.VIBRATION_WINDOW_MS / 2L
        var left = 0
        var right = 0
        for (i in 0 until n) {
            val center = times[i]
            while (left < n && times[left] < center - halfWindow) left++
            while (right < n && times[right] <= center + halfWindow) right++
            if (!valid[i]) continue
            val count = prefixValid[right] - prefixValid[left]
            if (count > 0) {
                val mean = (prefix[right] - prefix[left]) / count
                out[i] = abs(mag[i] - mean.toFloat())
            }
        }
        return out
    }

    /** Remuestrea las series de la sesión a ~0,5 s para las gráficas de archivo. */
    private fun buildCharts(
        durationMs: Long,
        t0: Long,
        imuT: LongArray,
        filteredRoll: FloatArray,
        imuPitch: FloatArray,
        hpAbs: FloatArray,
        gpsT: LongArray,
        gpsSpeed: FloatArray,
        gpsDistKm: FloatArray,
        gpsLat: DoubleArray,
        gpsLon: DoubleArray,
        curves: List<ChartCurve>
    ): AnalysisCharts {
        val nImu = imuT.size
        val nGps = gpsT.size
        val step = if (durationMs <= 500L * 20_000) 500L else (durationMs / 20_000L).coerceAtLeast(1L)
        // En rutas muy largas el remuestreo espacia las muestras; la tolerancia crece con el paso.
        val imuToleranceMs = maxOf(700L, step)
        val gpsToleranceMs = maxOf(3_500L, step * 2L)
        val count = (durationMs / step).toInt() + 1
        val times = LongArray(count)
        val rollOut = FloatArray(count) { Float.NaN }
        val pitchOut = FloatArray(count) { Float.NaN }
        val speedOut = FloatArray(count) { Float.NaN }
        val lateralOut = FloatArray(count) { Float.NaN }
        val vibrOut = FloatArray(count) { Float.NaN }
        val distanceOut = FloatArray(count) { Float.NaN }
        val latOut = DoubleArray(count) { Double.NaN }
        val lonOut = DoubleArray(count) { Double.NaN }

        // Buckets de 500 ms con la media cuadrática de la vibración (cota por seguridad).
        val bucketCount = ((durationMs / 500L) + 1L).coerceAtMost(MAX_CHART_BUCKETS).toInt()
        val sumSq = DoubleArray(bucketCount)
        val sums = IntArray(bucketCount)
        for (i in 0 until nImu) {
            val v = if (i < hpAbs.size) hpAbs[i] else Float.NaN
            if (!v.isFinite()) continue
            val bucket = ((imuT[i] - t0) / 500L).toInt().coerceIn(0, bucketCount - 1)
            sumSq[bucket] += v.toDouble() * v.toDouble()
            sums[bucket]++
        }
        val bucketRms = FloatArray(bucketCount) { b -> if (sums[b] > 0) sqrt(sumSq[b] / sums[b]).toFloat() else Float.NaN }

        var pImu = 0
        var pGps = 0
        for (g in 0 until count) {
            val rel = g * step
            times[g] = rel
            val abs = t0 + rel
            while (pImu + 1 < nImu && imuT[pImu + 1] <= abs) pImu++
            var roll = Float.NaN
            if (nImu > 0 && abs >= imuT[pImu] && abs - imuT[pImu] <= imuToleranceMs) {
                val r = filteredRoll[pImu]
                if (r.isFinite()) roll = r
            }
            var pitch = Float.NaN
            if (nImu > 0 && abs >= imuT[pImu] && abs - imuT[pImu] <= imuToleranceMs) {
                val p = imuPitch[pImu]
                if (p.isFinite()) pitch = p
            }
            while (pGps + 1 < nGps && gpsT[pGps + 1] <= abs) pGps++
            var speed = Float.NaN
            if (nGps > 0 && abs >= gpsT[pGps] && abs - gpsT[pGps] <= gpsToleranceMs) {
                val v = gpsSpeed[pGps]
                if (v.isFinite()) speed = v
            }
            var distance = Float.NaN
            if (nGps > 0 && abs >= gpsT[pGps] && abs - gpsT[pGps] <= gpsToleranceMs) {
                val d = gpsDistKm[pGps]
                if (d.isFinite()) distance = d
            }
            var lat = Double.NaN
            var lon = Double.NaN
            if (nGps > 0 && abs >= gpsT[pGps] && abs - gpsT[pGps] <= gpsToleranceMs) {
                val la = gpsLat[pGps]
                val lo = gpsLon[pGps]
                if (la.isFinite() && lo.isFinite()) {
                    lat = la
                    lon = lo
                }
            }
            rollOut[g] = roll
            pitchOut[g] = pitch
            speedOut[g] = speed
            if (roll.isFinite() && speed.isFinite() && speed >= MOVING_KMH) {
                lateralOut[g] = ImuDerived.lateralMagnitudeG(roll)
            }
            vibrOut[g] = bucketRms[(rel / 500L).toInt().coerceIn(0, bucketCount - 1)]
            distanceOut[g] = distance
            latOut[g] = lat
            lonOut[g] = lon
        }
        return AnalysisCharts(
            times, rollOut, pitchOut, speedOut, lateralOut, vibrOut, distanceOut, latOut, lonOut, curves, durationMs
        )
    }

    private fun emptyAnalysis(file: File): RideAnalysis {
        val blocks = listOf(
            BlockResult(BLOCK_SMOOTH, "Suavidad", 0.30f, null, "CSV vacío o ilegible"),
            BlockResult(BLOCK_CURVES, "Curvas e inclinación", 0.30f, null, "CSV vacío o ilegible"),
            BlockResult(BLOCK_SPEED, "Velocidad y ritmo", 0.20f, null, "CSV vacío o ilegible"),
            BlockResult(BLOCK_VIBRATION, "Vibración y estabilidad", 0.20f, null, "CSV vacío o ilegible")
        )
        return RideAnalysis(
            durationMs = 0L, distanceKm = 0f, avgSpeedKmh = null, maxSpeedKmh = null, movingMs = 0L,
            maxLeanDeg = null, p90LeanDeg = null, curveCount = 0, maxCurveAngleDeg = null,
            vibrRmsG = null, blocks = blocks, events = emptyList(),
            globalScore = null, profile = "Datos insuficientes",
            warnings = listOf("No se pudo leer la sesión ${file.name}."),
            charts = AnalysisCharts(
                LongArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0),
                FloatArray(0), DoubleArray(0), DoubleArray(0), emptyList(), 0L
            )
        )
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2)
        return (2 * r * Math.asin(min(1.0, sqrt(a)))).toFloat()
    }

    /** Divide una línea CSV respetando comillas dobles. */
    private fun splitCsv(line: String): List<String> {
        if (!line.contains('"')) return line.split(',')
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else inQuotes = false
                } else sb.append(ch)
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        out.add(sb.toString())
                        sb.setLength(0)
                    }
                    else -> sb.append(ch)
                }
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    private fun fmt(value: Float, decimals: Int): String =
        String.format(Locale.getDefault(), "%.${decimals}f", value)

    /** Puntos con un decimal como máximo, sin ",0" innecesario. */
    private fun fmtPts(value: Float): String =
        if (abs(value - value.roundToInt()) < 0.05f) value.roundToInt().toString()
        else String.format(Locale.getDefault(), "%.1f", value)
}
