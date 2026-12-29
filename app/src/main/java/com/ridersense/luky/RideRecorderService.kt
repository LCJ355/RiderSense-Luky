package com.ridersense.luky

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RideRecorderService : Service(), LocationListener {
    private lateinit var locationManager: LocationManager
    private var writer: BufferedWriter? = null
    private var rideFile: File? = null
    private var startedAt = 0L
    private var startedElapsed = 0L
    private var lastFlushElapsed = 0L
    private var lastImuElapsed = -1L
    private var consecutiveWriteFailures = 0

    private val sensorReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_SENSOR_DATA || writer == null) return
            var elapsed = intent.getLongExtra(EXTRA_SAMPLE_ELAPSED, 0L)
            if (elapsed <= 0L) elapsed = SystemClock.elapsedRealtime()
            // Garantiza que las filas IMU de la sesión tengan una base de tiempo estrictamente creciente.
            if (lastImuElapsed >= 0L && elapsed <= lastImuElapsed) elapsed = lastImuElapsed + 1L
            lastImuElapsed = elapsed
            writeRow(imuRow(intent, System.currentTimeMillis(), elapsed))
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        val filter = IntentFilter(ACTION_SENSOR_DATA)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sensorReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(sensorReceiver, filter)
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
        rideFile = File(directory, "Rider_${rider.replace(' ', '_')}_$stamp.csv")
        try {
            writer = BufferedWriter(FileWriter(rideFile!!, false), 16 * 1024)
            writer?.write(CSV_HEADER)
            writer?.newLine()
            writer?.flush()
        } catch (error: Exception) {
            Log.e(TAG, "No se pudo crear el archivo CSV de la ruta", error)
            try { writer?.close() } catch (_: Exception) { }
            writer = null
            rideFile = null
            clearStaleState()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            sendRecordingError("No se pudo crear el archivo de la ruta. Revisa el almacenamiento del móvil.")
            return
        }
        lastFlushElapsed = SystemClock.elapsedRealtime()
        lastImuElapsed = -1L
        consecutiveWriteFailures = 0
        isRunning = true
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(KEY_RECORDING, true)
            .putString(KEY_CURRENT_FILE, rideFile?.name)
            .putLong(KEY_STARTED_ELAPSED, SystemClock.elapsedRealtime())
            .apply()

        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        } catch (_: Exception) {
            // La sesión puede conservar IMU aunque el proveedor GPS esté temporalmente indisponible.
        }
        sendBroadcast(Intent(ACTION_RECORDING_CHANGED).setPackage(packageName).putExtra("recording", true))
    }

    override fun onLocationChanged(location: Location) {
        if (writer == null) return
        val ageMs = GpsQuality.ageMs(location)
        val accuracy = if (location.hasAccuracy()) location.accuracy else Float.NaN
        if (!GpsQuality.isValidFix(location.latitude, location.longitude, accuracy, ageMs)) return
        val speedKmh = GpsQuality.speedKmh(location.hasSpeed(), location.speed)
        val now = System.currentTimeMillis()
        writeRow(gpsRow(location, speedKmh, now, SystemClock.elapsedRealtime()))
        sendBroadcast(
            Intent(ACTION_LOCATION_UPDATE).setPackage(packageName)
                .putExtra("lat", location.latitude).putExtra("lon", location.longitude)
                .putExtra("speed", speedKmh)
                .putExtra("accuracy", accuracy)
        )
    }

    private fun imuRow(intent: Intent, now: Long, elapsed: Long): List<String> {
        val head = listOf(now.toString(), elapsed.toString(), "IMU", intent.getStringExtra("chipTime") ?: "")
        // latitude, longitude, accuracy_m, speed_kmh y altitude_m no aplican a las filas IMU.
        val base = head + List(BASE_COLUMN_COUNT - head.size) { "" }
        return base + sensorColumns(intent)
    }

    private fun gpsRow(location: Location, speedKmh: Float, now: Long, elapsed: Long): List<String> {
        val head = listOf(
            now.toString(), elapsed.toString(), "GPS", "",
            String.format(Locale.US, "%.7f", location.latitude),
            String.format(Locale.US, "%.7f", location.longitude),
            String.format(Locale.US, "%.2f", location.accuracy),
            if (speedKmh >= 0f) String.format(Locale.US, "%.3f", speedKmh) else "",
            if (location.hasAltitude()) String.format(Locale.US, "%.2f", location.altitude) else ""
        )
        return head + List(COLUMN_COUNT - head.size) { "" }
    }

    private fun sensorColumns(intent: Intent): List<String> {
        fun floatValue(key: String): String {
            val value = intent.getFloatExtra(key, Float.NaN)
            return if (value.isNaN()) "" else String.format(Locale.US, "%.4f", value)
        }
        fun intValue(key: String): String {
            val value = intent.getIntExtra(key, -1)
            return if (value < 0) "" else value.toString()
        }
        val pressure = intent.getLongExtra("pressure", -1L)
        return listOf(
            floatValue("ax"), floatValue("ay"), floatValue("az"),
            floatValue("gx"), floatValue("gy"), floatValue("gz"),
            floatValue("roll"), floatValue("pitch"), floatValue("yaw"),
            floatValue("mx"), floatValue("my"), floatValue("mz"),
            floatValue("q0"), floatValue("q1"), floatValue("q2"), floatValue("q3"),
            floatValue("temperature"), floatValue("battery"), intValue("firmware"),
            intValue("d0"), intValue("d1"), intValue("d2"), intValue("d3"),
            if (pressure < 0) "" else pressure.toString(), floatValue("baroHeight"),
            intent.getStringExtra("raw") ?: "",
            floatValue("yawDelta"), floatValue("gzFused"), floatValue("gpsBearing"),
            intValue("curveId"), intent.getStringExtra("curveDirection") ?: "", floatValue("curveAngle")
        )
    }

    private fun writeRow(columns: List<String>) {
        val out = writer ?: return
        try {
            out.write(columns.joinToString(",") { csvEscape(it) })
            out.newLine()
            // Volcado periódico (1 s) en lugar de flush por cada muestra: menos I/O y batería.
            val now = SystemClock.elapsedRealtime()
            if (now - lastFlushElapsed >= 1000L) {
                out.flush()
                lastFlushElapsed = now
            }
            if (consecutiveWriteFailures > 0) {
                Log.i(TAG, "Escritura CSV recuperada tras $consecutiveWriteFailures fallos")
                consecutiveWriteFailures = 0
            }
        } catch (error: Exception) {
            consecutiveWriteFailures++
            Log.e(TAG, "Fallo al escribir fila CSV ($consecutiveWriteFailures)", error)
            // Un fallo puntual no detiene la ruta; si persiste, se avisa y se cierra la sesión.
            if (consecutiveWriteFailures >= MAX_WRITE_FAILURES) {
                Log.e(TAG, "Demasiados fallos consecutivos; se detiene la grabación", error)
                sendRecordingError("Grabación detenida: no se pudo escribir en el almacenamiento.")
                stopRecording()
            }
        }
    }

    private fun sendRecordingError(message: String) {
        sendBroadcast(
            Intent(ACTION_RECORDING_ERROR).setPackage(packageName).putExtra("message", message)
        )
    }

    private fun csvEscape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else value

    private fun stopRecording() {
        val fileName = rideFile?.name
        if (writer != null) {
            try { locationManager.removeUpdates(this) } catch (_: Exception) { }
            try { writer?.flush() } catch (_: Exception) { }
            try { writer?.close() } catch (_: Exception) { }
            writer = null
            lastImuElapsed = -1L
            consecutiveWriteFailures = 0
            val durationSeconds = ((SystemClock.elapsedRealtime() - startedElapsed).coerceAtLeast(0L) / 1000L).toInt()
            isRunning = false
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean(KEY_RECORDING, false)
                .remove(KEY_CURRENT_FILE)
                .remove(KEY_STARTED_ELAPSED)
                .putInt(KEY_LAST_DURATION, durationSeconds)
                .apply()
            sendBroadcast(
                Intent(ACTION_RECORDING_CHANGED).setPackage(packageName)
                    .putExtra("recording", false).putExtra("file", fileName ?: "")
            )
        } else {
            // No había sesión activa (por ejemplo, tras morir el proceso): limpiamos la marca huérfana.
            clearStaleState()
            sendBroadcast(
                Intent(ACTION_RECORDING_CHANGED).setPackage(packageName).putExtra("recording", false)
            )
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
        try { unregisterReceiver(sensorReceiver) } catch (_: Exception) { }
        if (writer != null) {
            try { writer?.flush() } catch (_: Exception) { }
            try { writer?.close() } catch (_: Exception) { }
            writer = null
            lastImuElapsed = -1L
            consecutiveWriteFailures = 0
            clearStaleState()
            sendBroadcast(
                Intent(ACTION_RECORDING_CHANGED).setPackage(packageName).putExtra("recording", false)
            )
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.ridersense.luky.action.START"
        const val ACTION_STOP = "com.ridersense.luky.action.STOP"
        const val ACTION_SENSOR_DATA = "com.ridersense.luky.action.SENSOR_DATA"
        const val ACTION_LOCATION_UPDATE = "com.ridersense.luky.action.LOCATION_UPDATE"
        const val ACTION_RECORDING_CHANGED = "com.ridersense.luky.action.RECORDING_CHANGED"
        const val ACTION_RECORDING_ERROR = "com.ridersense.luky.action.RECORDING_ERROR"
        const val EXTRA_SAMPLE_ELAPSED = "sampleElapsed"
        const val PREFS = "ridersense_settings"
        const val KEY_RECORDING = "recording"
        const val KEY_CURRENT_FILE = "current_file"
        const val KEY_RIDER_NAME = "rider_name"
        const val KEY_LAST_DURATION = "last_duration"
        const val KEY_STARTED_ELAPSED = "started_elapsed"
        private const val TAG = "RideRecorderService"
        private const val MAX_WRITE_FAILURES = 5
        private const val CHANNEL_ID = "ridersense_recording"
        private const val NOTIFICATION_ID = 101
        private const val BASE_COLUMN_COUNT = 9
        private const val CSV_HEADER = "timestamp_ms,elapsed_realtime_ms,type,chip_time,latitude,longitude,accuracy_m,speed_kmh,altitude_m,ax_g,ay_g,az_g,gx_dps,gy_dps,gz_dps,roll_deg,pitch_deg,yaw_deg,mx_raw,my_raw,mz_raw,q0,q1,q2,q3,temperature_c,battery_v,firmware_version,d0,d1,d2,d3,pressure_pa,barometric_height_m,raw_packet,yaw_delta_deg,gz_fused_dps,gps_bearing_deg,curve_id,curve_direction,curve_angle_deg"
        private val COLUMN_COUNT = CSV_HEADER.split(",").size

        /** Indica si este proceso tiene una grabación activa; se reinicia a false si el proceso muere. */
        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
