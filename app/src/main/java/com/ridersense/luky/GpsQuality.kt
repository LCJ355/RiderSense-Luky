package com.ridersense.luky

import android.location.Location
import android.os.SystemClock

/** Criterios comunes para aceptar fixes GPS en la app, el servicio y el analizador. */
object GpsQuality {
    /** Precisión máxima aceptada para un fix (metros). */
    const val MAX_ACCURACY_M = 30f
    /** Antigüedad máxima de un fix antes de considerarlo caducado (milisegundos). */
    const val MAX_AGE_MS = 5_000L

    /** Valida coordenadas, precisión y, si se indica, frescura del fix. */
    fun isValidFix(lat: Double, lon: Double, accuracy: Float, ageMs: Long = 0L): Boolean {
        if (!lat.isFinite() || !lon.isFinite()) return false
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return false
        if (lat == 0.0 && lon == 0.0) return false
        if (!accuracy.isFinite() || accuracy < 0f || accuracy > MAX_ACCURACY_M) return false
        if (ageMs < 0L || ageMs > MAX_AGE_MS) return false
        return true
    }

    /**
     * Edad del fix respecto al reloj monotónico. Si el proveedor no informa de la marca de tiempo
     * se devuelve un valor enorme para que el fix se descarte por no poder garantizar su frescura.
     */
    fun ageMs(location: Location): Long {
        val timestampNs = location.elapsedRealtimeNanos
        if (timestampNs <= 0L) return Long.MAX_VALUE
        val age = (SystemClock.elapsedRealtimeNanos() - timestampNs) / 1_000_000L
        return age.coerceAtLeast(0L)
    }

    /** Velocidad en km/h, o -1f si el fix no la trae o no es válida. */
    fun speedKmh(hasSpeed: Boolean, speedMps: Float): Float {
        if (!hasSpeed || !speedMps.isFinite() || speedMps < 0f) return -1f
        val kmh = speedMps * 3.6f
        return if (kmh.isFinite() && kmh >= 0f) kmh else -1f
    }
}
