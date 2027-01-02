package com.ridersense.luky

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Servicio en primer plano que graba la telemetría de la ruta en CSV.
 * Las muestras llegan por [RecorderBridge] (mismo proceso, sin Broadcast a 100 Hz) y se formatean
 * y escriben en un hilo dedicado para no bloquear el hilo principal de la app.
 */
class RideRecorderService : Service(), LocationListener {
    private lateinit var locationManager: LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var writer: RecorderWriter? = null
    private var rideFile: File? = null
    private var startedAt = 0L
    private var startedElapsed = 0L

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording()
            ACTION_STOP -> stopRecording()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (writer != null) return
        // Android 14+ exige el permiso de ubicación antes de iniciar el FGS de tipo location.
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            clearStaleState()
            stopSelf()
            return
        }
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (error: Exception) {
            Log.e(TAG, "No se pudo iniciar el servicio en primer plano", error)
            clearStaleState()
            stopSelf()
            return
        }

        val directory = File(filesDir, "rides").apply { mkdirs() }
        startedAt = System.currentTimeMillis()
        startedElapsed = SystemClock.elapsedRealtime()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(startedAt))
        val rider = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_RIDER_NAME, "Rider")
            ?.trim()?.takeIf { it.isNotEmpty() }?.replace(Regex("[^A-Za-z0-9À-ÿ _.-]", RegexOption.IGNORE_CASE), "")
            ?.take(40)?.takeIf { it.isNotBlank() } ?: "Rider"
        val file = File(directory, "Rider_${rider.replace(' ', '_')}_$stamp.csv")
        var buffered: BufferedWriter? = null
        try {
            buffered = BufferedWriter(OutputStreamWriter(FileOutputStream(file, false), Charsets.UTF_8), 16 * 1024)
            buffered.write(CSV_HEADER)
            buffered.newLine()
            buffered.flush()
            val newWriter = RecorderWriter(buffered) { message ->
                // El fallo llega desde el hilo escritor: se atiende en el hilo principal.
                mainHandler.post { handleWriterFailure(message) }
            }
            writer = newWriter
            rideFile = file
            newWriter.start()
        } catch (error: Exception) {
            Log.e(TAG, "No se pudo crear el archivo CSV de la ruta", error)
            try { buffered?.close() } catch (_: Exception) { }
            writer = null
            rideFile = null
            clearStaleState()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            notifyError("No se pudo crear el archivo de la ruta. Revisa el almacenamiento del móvil.")
            return
        }
        RecorderBridge.activate()
        isRunning = true
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_RECORDING, true)
            .putString(KEY_CURRENT_FILE, file.name)
            .putLong(KEY_STARTED_ELAPSED, SystemClock.elapsedRealtime())
            .apply()

        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        } catch (_: Exception) {
            // La sesión puede conservar IMU aunque el proveedor GPS esté temporalmente indisponible.
        }
        RecorderBridge.listener?.onRecordingChanged(true, null)
    }

    override fun onLocationChanged(location: Location) {
        if (writer == null) return
        val ageMs = GpsQuality.ageMs(location)
        val accuracy = if (location.hasAccuracy()) location.accuracy else Float.NaN
        if (!GpsQuality.isValidFix(location.latitude, location.longitude, accuracy, ageMs)) return
        val speedKmh = GpsQuality.speedKmh(location.hasSpeed(), location.speed)
        val hasAltitude = location.hasAltitude()
        RecorderBridge.offerGps(
            RecordItem.Gps(
                wallTimeMs = System.currentTimeMillis(),
                elapsedMs = SystemClock.elapsedRealtime(),
                lat = location.latitude,
                lon = location.longitude,
                accuracy = accuracy,
                speedKmh = speedKmh,
                altitude = if (hasAltitude) location.altitude else 0.0,
                hasAltitude = hasAltitude
            )
        )
        RecorderBridge.listener?.onLocationUpdate(location.latitude, location.longitude, speedKmh, accuracy)
    }

    /** Fallo persistente de escritura notificado por el hilo escritor; se atiende en el principal. */
    private fun handleWriterFailure(message: String) {
        if (writer == null) return
        stopRecording()
        notifyError(message)
    }

    private fun notifyError(message: String) {
        RecorderBridge.listener?.onRecordingError(message)
    }

    private fun stopRecording() {
        val fileName = rideFile?.name
        val active = writer
        if (active != null) {
            RecorderBridge.requestStop()
            active.join(STOP_JOIN_TIMEOUT_MS)
            writer = null
            val dropped = RecorderBridge.droppedItems
            RecorderBridge.deactivate()
            if (dropped > 0L) Log.w(TAG, "Se descartaron $dropped muestras por atasco del almacenamiento")
            val durationSeconds = ((SystemClock.elapsedRealtime() - startedElapsed).coerceAtLeast(0L) / 1000L).toInt()
            isRunning = false
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean(KEY_RECORDING, false)
                .remove(KEY_CURRENT_FILE)
                .remove(KEY_STARTED_ELAPSED)
                .putInt(KEY_LAST_DURATION, durationSeconds)
                .apply()
            RecorderBridge.listener?.onRecordingChanged(false, fileName ?: "")
        } else {
            RecorderBridge.deactivate()
            // No había sesión activa (por ejemplo, tras morir el proceso): limpiamos la marca huérfana.
            clearStaleState()
            RecorderBridge.listener?.onRecordingChanged(false, null)
        }
        rideFile = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // El IMU depende de la Activity; si se retira la tarea no debe quedar una grabación solo con GPS.
        if (writer != null) stopRecording()
        super.onTaskRemoved(rootIntent)
    }

    private fun clearStaleState() {
        isRunning = false
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_RECORDING, false)
            .remove(KEY_CURRENT_FILE)
            .remove(KEY_STARTED_ELAPSED)
            .apply()
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this, 1, Intent(this, RideRecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_pause), "Detener", stopPending
        ).build()
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("RiderSense-Luky")
            .setContentText("Grabando telemetría de la ruta")
            .setContentIntent(openApp)
            .addAction(stopAction)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Grabación de rutas", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try { locationManager.removeUpdates(this) } catch (_: Exception) { }
        val active = writer
        if (active != null) {
            RecorderBridge.requestStop()
            active.join(STOP_JOIN_TIMEOUT_MS)
            writer = null
            RecorderBridge.deactivate()
            clearStaleState()
            RecorderBridge.listener?.onRecordingChanged(false, null)
        } else {
            RecorderBridge.deactivate()
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.ridersense.luky.action.START"
        const val ACTION_STOP = "com.ridersense.luky.action.STOP"
        const val PREFS = "ridersense_settings"
        const val KEY_RECORDING = "recording"
        const val KEY_CURRENT_FILE = "current_file"
        const val KEY_RIDER_NAME = "rider_name"
        const val KEY_LAST_DURATION = "last_duration"
        const val KEY_STARTED_ELAPSED = "started_elapsed"
        private const val TAG = "RideRecorderService"
        private const val CHANNEL_ID = "ridersense_recording"
        private const val NOTIFICATION_ID = 101
        private const val STOP_JOIN_TIMEOUT_MS = 1500L
        private const val CSV_HEADER = "timestamp_ms,elapsed_realtime_ms,type,chip_time,latitude,longitude,accuracy_m,speed_kmh,altitude_m,ax_g,ay_g,az_g,gx_dps,gy_dps,gz_dps,roll_deg,pitch_deg,yaw_deg,mx_raw,my_raw,mz_raw,q0,q1,q2,q3,temperature_c,battery_v,firmware_version,d0,d1,d2,d3,pressure_pa,barometric_height_m,raw_packet,yaw_delta_deg,gz_fused_dps,gps_bearing_deg,curve_id,curve_direction,curve_angle_deg"

        /** Indica si este proceso tiene una grabación activa; se reinicia a false si el proceso muere. */
        @Volatile
        var isRunning: Boolean = false
            private set
    }
}

/**
 * Hilo escritor del CSV: consume los elementos de [RecorderBridge], construye cada línea con
 * StringBuilder (sin listas ni `String.format` por campo) y vuelca al disco cada segundo.
 */
private class RecorderWriter(
    private val out: BufferedWriter,
    private val onFatalError: (String) -> Unit
) {
    private val thread = Thread({ runLoop() }, "RideRecorderWriter").apply { isDaemon = true }
    private var lastFlushElapsed = SystemClock.elapsedRealtime()
    private var lastImuElapsed = -1L
    private var consecutiveFailures = 0
    private var fatal = false

    fun start() {
        thread.start()
    }

    fun join(timeoutMs: Long) {
        try { thread.join(timeoutMs) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
    }

    private fun runLoop() {
        try {
            while (true) {
                val item = RecorderBridge.take()
                if (item == null) {
                    flushIfDue()
                    continue
                }
                if (item is RecordItem.End) break
                when (item) {
                    is RecordItem.Imu -> {
                        var elapsed = item.record.elapsedMs
                        // Garantiza filas IMU con una base de tiempo estrictamente creciente.
                        if (lastImuElapsed >= 0L && elapsed <= lastImuElapsed) elapsed = lastImuElapsed + 1L
                        lastImuElapsed = elapsed
                        writeLine(buildImuLine(item.record, elapsed))
                    }
                    is RecordItem.Gps -> writeLine(buildGpsLine(item))
                    RecordItem.End -> break
                }
                if (fatal) break
                flushIfDue()
            }
        } finally {
            try { out.flush() } catch (_: Exception) { }
            try { out.close() } catch (_: Exception) { }
        }
    }

    private fun writeLine(line: String) {
        if (fatal) return
        try {
            out.write(line)
            out.newLine()
            if (consecutiveFailures > 0) {
                Log.i(TAG, "Escritura CSV recuperada tras $consecutiveFailures fallos")
                consecutiveFailures = 0
            }
        } catch (error: Exception) {
            registerFailure("Fallo al escribir fila CSV", error)
        }
    }

    private fun flushIfDue() {
        if (fatal) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastFlushElapsed < FLUSH_INTERVAL_MS) return
        try {
            out.flush()
            lastFlushElapsed = now
            if (consecutiveFailures > 0) {
                Log.i(TAG, "Volcado CSV recuperado tras $consecutiveFailures fallos")
                consecutiveFailures = 0
            }
        } catch (error: Exception) {
            registerFailure("Fallo al volcar el CSV", error)
        }
    }

    private fun registerFailure(context: String, error: Exception) {
        consecutiveFailures++
        Log.e(TAG, "$context ($consecutiveFailures)", error)
        if (consecutiveFailures >= MAX_WRITE_FAILURES) {
            fatal = true
            onFatalError("Grabación detenida: no se pudo escribir en el almacenamiento.")
        }
    }

    private fun buildImuLine(record: ImuRecord, elapsed: Long): String {
        val sb = StringBuilder(224)
        sb.append(record.wallTimeMs).append(',').append(elapsed).append(",IMU,")
        appendEscaped(sb, record.chipTime)
        // latitude, longitude, accuracy_m, speed_kmh y altitude_m no aplican a las filas IMU.
        sb.append(",,,,,,")
        appendFixed(sb, record.ax, 4); sb.append(',')
        appendFixed(sb, record.ay, 4); sb.append(',')
        appendFixed(sb, record.az, 4); sb.append(',')
        appendFixed(sb, record.gx, 4); sb.append(',')
        appendFixed(sb, record.gy, 4); sb.append(',')
        appendFixed(sb, record.gz, 4); sb.append(',')
        appendFixed(sb, record.roll, 4); sb.append(',')
        appendFixed(sb, record.pitch, 4); sb.append(',')
        appendFixed(sb, record.yaw, 4); sb.append(',')
        appendFixed(sb, record.mx, 4); sb.append(',')
        appendFixed(sb, record.my, 4); sb.append(',')
        appendFixed(sb, record.mz, 4); sb.append(',')
        appendFixed(sb, record.q0, 4); sb.append(',')
        appendFixed(sb, record.q1, 4); sb.append(',')
        appendFixed(sb, record.q2, 4); sb.append(',')
        appendFixed(sb, record.q3, 4); sb.append(',')
        appendFixed(sb, record.temperature, 4); sb.append(',')
        appendFixed(sb, record.battery, 4); sb.append(',')
        appendInt(sb, record.firmware); sb.append(',')
        appendInt(sb, record.d0); sb.append(',')
        appendInt(sb, record.d1); sb.append(',')
        appendInt(sb, record.d2); sb.append(',')
        appendInt(sb, record.d3); sb.append(',')
        appendLong(sb, record.pressure); sb.append(',')
        appendFixed(sb, record.baroHeight, 4); sb.append(',')
        appendEscaped(sb, record.raw); sb.append(',')
        appendFixed(sb, record.yawDelta, 4); sb.append(',')
        appendFixed(sb, record.gzFused, 4); sb.append(',')
        appendFixed(sb, record.gpsBearing, 4); sb.append(',')
        appendInt(sb, record.curveId); sb.append(',')
        appendEscaped(sb, record.curveDirection); sb.append(',')
        appendFixed(sb, record.curveAngle, 4)
        return sb.toString()
    }

    private fun buildGpsLine(item: RecordItem.Gps): String {
        val sb = StringBuilder(96)
        sb.append(item.wallTimeMs).append(',').append(item.elapsedMs).append(",GPS,,")
        appendFixed(sb, item.lat, 7); sb.append(',')
        appendFixed(sb, item.lon, 7); sb.append(',')
        appendFixed(sb, item.accuracy, 2); sb.append(',')
        if (item.speedKmh >= 0f) appendFixed(sb, item.speedKmh, 3)
        sb.append(',')
        if (item.hasAltitude) appendFixed(sb, item.altitude, 2)
        // Resto de columnas (aceleración, giroscopio, ángulos, magnetómetro, cuaternión...) vacías.
        repeat(32) { sb.append(',') }
        return sb.toString()
    }

    private fun appendEscaped(sb: StringBuilder, value: String) {
        if (value.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            sb.append(value)
            return
        }
        sb.append('"')
        for (ch in value) {
            if (ch == '"') sb.append('"')
            sb.append(ch)
        }
        sb.append('"')
    }

    private fun appendInt(sb: StringBuilder, value: Int) {
        if (value >= 0) sb.append(value)
    }

    private fun appendLong(sb: StringBuilder, value: Long) {
        if (value >= 0L) sb.append(value)
    }

    private fun appendFixed(sb: StringBuilder, value: Float, decimals: Int) {
        if (!value.isFinite()) return
        appendFixed(sb, value.toDouble(), decimals)
    }

    private fun appendFixed(sb: StringBuilder, value: Double, decimals: Int) {
        if (!value.isFinite()) return
        val scale = POW10[decimals]
        val scaled = Math.round(value * scale)
        if (scaled == Long.MIN_VALUE) {
            sb.append(value.toLong())
            return
        }
        if (scaled < 0L) sb.append('-')
        val abs = if (scaled < 0L) -scaled else scaled
        sb.append(abs / scale)
        if (decimals > 0) {
            sb.append('.')
            val frac = abs % scale
            var div = scale / 10L
            while (div > 0L) {
                sb.append(((frac / div) % 10L).toInt())
                div /= 10L
            }
        }
    }

    companion object {
        private const val TAG = "RecorderWriter"
        private const val MAX_WRITE_FAILURES = 5
        private const val FLUSH_INTERVAL_MS = 1000L
        private val POW10 = longArrayOf(1L, 10L, 100L, 1_000L, 10_000L, 100_000L, 1_000_000L, 10_000_000L)
    }
}
