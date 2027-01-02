package com.ridersense.luky

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import androidx.core.content.FileProvider
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.roundToInt

class MainActivity : Activity(), RecorderBridge.Listener {
    private val lime = Color.rgb(190, 245, 75)
    private val background = Color.rgb(12, 16, 20)
    private val panelTop = Color.rgb(27, 35, 43)
    private val panelBottom = Color.rgb(21, 27, 33)
    private val stroke = Color.rgb(38, 48, 58)
    private val divider = Color.rgb(40, 49, 58)
    private val ink = Color.rgb(244, 247, 245)
    private val secondary = Color.rgb(151, 164, 174)
    private val muted = Color.rgb(112, 126, 138)
    private val warning = Color.rgb(255, 190, 80)
    private val danger = Color.rgb(229, 94, 82)
    // Paleta Harley para el menú de rutas: negro cálido + naranja + blanco.
    private val harleyOrange = Color.rgb(244, 81, 30)
    private val harleyOrangeDim = Color.rgb(196, 66, 26)
    private val harleyPanelTop = Color.rgb(35, 36, 40)
    private val harleyPanelBottom = Color.rgb(20, 21, 24)
    private val harleyStroke = Color.rgb(84, 64, 52)
    private val harleyOnOrange = Color.rgb(18, 18, 20)
    private val cyan = Color.rgb(86, 204, 242)
    private val violet = Color.rgb(179, 146, 255)
    private val parser = WitMotionParser()
    private val handler = Handler(Looper.getMainLooper())
    private val sensorManager by lazy { getSystemService(SENSOR_SERVICE) as SensorManager }
    @Volatile
    private var phoneSensorsActive = false
    private var phoneAxG = Float.NaN
    private var phoneAyG = Float.NaN
    private var phoneAzG = Float.NaN
    private var phoneGxDps = Float.NaN
    private var phoneGyDps = Float.NaN
    private var phoneGzDps = Float.NaN
    private val phoneRotationMatrix = FloatArray(9)
    private val phoneRemapMatrix = FloatArray(9)
    private val phoneOrientation = FloatArray(3)
    /** Postura de montaje del móvil cuando la fuente es Teléfono (ver constantes PHONE_MOUNT_*). */
    private var phoneMount = PHONE_MOUNT_FLAT_FRONT
    // Rumbo del teléfono: vector de rotación completo (con magnetómetro) o, si no hay, vector de juego.
    private val phoneHeadingMatrix = FloatArray(9)
    private val phoneHeadingRemapMatrix = FloatArray(9)
    private val phoneHeadingOrientation = FloatArray(3)
    private var phoneHeadingUsesMagnetometer = false
    @Volatile
    private var phoneMagneticAzimuth = Float.NaN
    @Volatile
    private var phoneRotationYaw = Float.NaN
    // Actitud del teléfono (pitch/roll) calculada con la gravedad y suavizada con un paso bajo.
    private var phoneGravitySensorActive = false
    private var phoneSmoothRoll = Float.NaN
    private var phoneSmoothPitch = Float.NaN
    private val nearbyDevices = linkedMapOf<String, BluetoothDevice>()
    private val nearbyRssi = mutableMapOf<String, Int>()
    /** Indica si el anuncio BLE del dispositivo incluye el servicio FFE5 del WT901. */
    private val nearbyServiceMatch = mutableMapOf<String, Boolean>()
    private val prefs by lazy { getSharedPreferences(RideRecorderService.PREFS, MODE_PRIVATE) }
    private val locationManager by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    private var bluetoothGatt: BluetoothGatt? = null
    private var scanner: BluetoothLeScanner? = null
    private var isScanning = false
    private var pendingAction: String? = null
    private var exportFile: File? = null
    private var isRecording = false
    /** Pantalla visible: Inicio, Ver o Configuración. */
    private var currentScreen = SCREEN_HOME
    /** Modo de la pantalla Ver: Gráficas o Texto. */
    private var viewMode = VIEW_MODE_CHART
    private var chartWindowSeconds = 30
    private var autoReconnect = true
    private var filterWitMotion = true
    private var liveGpsEnabled = false
    private var riderBike = ""
    private var maxLeanAngleDeg = 45f
    private var resumed = false
    private var gpsUpdatesActive = false
    private var samplerActive = false
    private var reconnectAttempted = false
    /** Reconexión automática en curso al volver a la fuente WT901 desde el teléfono. */
    private var reconnectInProgress = false
    private var reconnectAttemptsLeft = 0
    private var reconnectDevice: BluetoothDevice? = null
    private val reconnectRetryRunnable = Runnable { attemptAutoReconnect() }
    private var connectedDeviceAddress: String? = null
    private var connectedDeviceName: String? = null
    /** Último estado pintado del sensor para restaurarlo si Configuración se construye tarde. */
    private var sensorStatusText = "Desconectado"
    private var sensorStatusTextColor = secondary
    private var sensorStatusPill = "SIN SENSOR"
    private var sensorStatusPillColor = secondary
    private var sensorButtonLabel = "Conectar sensor"
    private var sensorButtonFilled = true
    @Volatile
    private var lastFixElapsed = 0L
    /** Caché del estado de grabación para no leer SharedPreferences en cada muestra BLE. */
    @Volatile
    private var recordingActive = false
    /** True solo cuando el CCCD del sensor quedó confirmado por onDescriptorWrite. */
    @Volatile
    private var channelActive = false
    @Volatile
    private var phoneFallbackStatus = false
    @Volatile
    private var recordingStartedElapsed = 0L
    @Volatile
    private var latestSpeedKmh = -1f
    @Volatile
    private var latestAccuracy = -1f
    @Volatile
    private var latestGps = ""
    @Volatile
    private var ax = Float.NaN
    @Volatile
    private var ay = Float.NaN
    @Volatile
    private var az = Float.NaN
    @Volatile
    private var gx = Float.NaN
    @Volatile
    private var gy = Float.NaN
    @Volatile
    private var gz = Float.NaN
    @Volatile
    private var roll = Float.NaN
    @Volatile
    private var pitch = Float.NaN
    @Volatile
    private var yaw = Float.NaN
    @Volatile
    private var rollRaw = Float.NaN
    @Volatile
    private var pitchRaw = Float.NaN
    @Volatile
    private var rollOffsetDeg = 0f
    @Volatile
    private var pitchOffsetDeg = 0f
    @Volatile
    private var previousYaw = Float.NaN
    @Volatile
    private var fusedYawDelta = 0f
    private var peakRollMin = Float.NaN
    private var peakRollMax = Float.NaN
    private var peakPitchMin = Float.NaN
    private var peakPitchMax = Float.NaN
    private val curveDetector = CurveDetector()
    private var curveSnapshot = CurveDetector.Snapshot.EMPTY
    /** Último tipo de trama de medida (0x51..0x54) y su marca para agrupar un ciclo completo. */
    private var imuCycleLastType = -1
    private var imuCycleLastElapsed = 0L
    /** Marca de la última fila IMU emitida, para garantizar tiempos estrictamente crecientes. */
    private var lastImuSampleElapsed = 0L
    @Volatile
    private var gpsBearing = Float.NaN
    private var gpsPreviousLat = Double.NaN
    private var gpsPreviousLon = Double.NaN
    @Volatile
    private var mx = Float.NaN
    @Volatile
    private var my = Float.NaN
    @Volatile
    private var mz = Float.NaN
    @Volatile
    private var q0 = Float.NaN
    @Volatile
    private var q1 = Float.NaN
    @Volatile
    private var q2 = Float.NaN
    @Volatile
    private var q3 = Float.NaN
    @Volatile
    private var temperature = Float.NaN
    private var latestRawPacket = "—"
    @Volatile
    private var batteryV = Float.NaN
    @Volatile
    private var firmwareVersion = -1
    private val ports = IntArray(4) { -1 }
    @Volatile
    private var pressurePa = -1L
    @Volatile
    private var barometricHeightM = Float.NaN
    private var chipTime = "—"
    @Volatile
    private var rxNotificationCount = 0
    @Volatile
    private var rxByteCount = 0
    @Volatile
    private var decodedFrameCount = 0
    private var lastNotificationHex = "—"
    private val uiRefreshQueued = AtomicBoolean(false)
    private val uiRefreshRunnable = Runnable {
        uiRefreshQueued.set(false)
        if (!resumed) return@Runnable
        when (currentScreen) {
            SCREEN_HOME, SCREEN_VIEW -> refreshMetrics()
            SCREEN_SETTINGS -> updateRxDebugText()
        }
    }
    /** Refresca la UI cuando el último fix GPS supera la antigüedad máxima admitida. */
    private val gpsStaleRunnable = Runnable {
        if (!resumed) return@Runnable
        when (currentScreen) {
            SCREEN_HOME, SCREEN_VIEW -> refreshMetrics()
            SCREEN_SETTINGS -> updateGpsSection()
        }
    }

    // Pantallas
    private lateinit var homeScroll: ScrollView
    private lateinit var viewScroll: ScrollView
    private lateinit var settingsScroll: ScrollView
    private lateinit var routesScroll: ScrollView
    private lateinit var screenHost: FrameLayout
    /** Patrón de los nombres de ruta (evita recompilar la expresión regular en cada llamada). */
    private val rideNameRegex = Regex("^Rider_(.+)_([0-9]{8}_[0-9]{6})$")
    private val HEX_LOWER = "0123456789abcdef".toCharArray()
    // Cabecera de Inicio
    private lateinit var homeSensorNotice: LinearLayout
    private lateinit var homeNoticeDot: View
    private lateinit var homeNoticeValue: TextView
    // Inicio
    private lateinit var gauge: LeanGaugeView
    private lateinit var pitchBar: PitchBarView
    private lateinit var compassDial: CompassDialView
    private lateinit var sourceIconBle: ImageView
    private lateinit var sourceIconPhone: ImageView
    private lateinit var zeroLevelButton: ImageView
    private lateinit var pitchValue: TextView
    private lateinit var speedValue: TextView
    private lateinit var routesContainer: LinearLayout
    private val selectedRouteNames = linkedSetOf<String>()
    private lateinit var routesSelectionCount: TextView
    private lateinit var routeAnalyzeButton: Button
    private lateinit var routeDeleteButton: Button
    private lateinit var routeShareButton: Button
    private lateinit var routeExportButton: Button
    // Pantalla Ver
    private lateinit var chartModeButton: TextView
    private lateinit var textModeButton: TextView
    private lateinit var chartsContainer: LinearLayout
    private lateinit var textContainer: LinearLayout
    private lateinit var chartPauseButton: TextView
    private lateinit var chartPickerButton: TextView
    private lateinit var viewTextValue: TextView
    private val windowButtons = mutableListOf<TextView>()
    private val liveChartBindings = mutableListOf<LiveChartBinding>()
    private val activeLiveCharts = linkedSetOf<String>()
    private var liveChartsPaused = false
    private var samplerTicks = 0
    // Derivados IMU para las gráficas en vivo; se actualizan con cada muestra y no afectan al CSV.
    private val liveVibration = LiveVibrationMeter()
    @Volatile
    private var liveVibrationG = Float.NaN
    @Volatile
    private var liveLateralG = Float.NaN
    @Volatile
    private var liveAccelG = Float.NaN
    private var chartSmoothRoll = Float.NaN
    private var chartSmoothPitch = Float.NaN
    // Pantalla Configuración
    private lateinit var connectionValue: TextView
    private lateinit var connectedDeviceValue: TextView
    private lateinit var rxDebugValue: TextView
    private lateinit var sensorButton: Button
    private lateinit var disconnectButton: Button
    private lateinit var sensorSourceBleTab: TextView
    private lateinit var sensorSourcePhoneTab: TextView
    private lateinit var phoneMountBlock: LinearLayout
    private lateinit var phoneMountButton: TextView
    private lateinit var phoneMountHint: TextView
    private lateinit var autoReconnectSwitch: Switch
    private lateinit var filterSwitch: Switch
    private var sensorSource = SENSOR_SOURCE_BLE
    private val wtRateChips = mutableListOf<Pair<Int, TextView>>()
    private lateinit var wtAxis9Tab: TextView
    private lateinit var wtAxis6Tab: TextView
    private lateinit var wtContentAccel: CheckBox
    private lateinit var wtContentGyro: CheckBox
    private lateinit var wtContentAngle: CheckBox
    private lateinit var wtContentMag: CheckBox
    private lateinit var wtApplyButton: Button
    private lateinit var wtConfigStatus: TextView
    private var wtConfigRateHz = 10
    private var wtConfigAxis6 = false
    private var wtConfigContentMask = 0x07
    @Volatile
    private var sensorWriteChar: BluetoothGattCharacteristic? = null
    private val sensorConfigQueue = java.util.ArrayDeque<ByteArray>()
    private var sensorConfigGeneration = 0
    private var sensorConfigInProgress = false
    private lateinit var gpsPermissionValue: TextView
    private lateinit var gpsProviderValue: TextView
    private lateinit var gpsButton: Button
    private lateinit var gpsFixValue: TextView
    private lateinit var liveGpsSwitch: Switch
    private lateinit var levelOffsetValue: TextView
    private val settingsTabButtons = mutableListOf<TextView>()
    private var riderSettingsContainer: LinearLayout? = null
    private var sensorSettingsContainer: LinearLayout? = null
    private var evalSettingsContainer: LinearLayout? = null
    private var settingsSection = SETTINGS_SECTION_RIDER
    // Evaluación y pantalla Análisis
    private var evalThresholds = EvalThresholds()
    private val thresholdUpdaters = mutableListOf<() -> Unit>()
    private lateinit var analysisScroll: ScrollView
    private lateinit var analysisContent: LinearLayout
    private var analysisFile: File? = null
    private var analysisResult: RideAnalysis? = null
    private var analysisLoadToken = 0
    private var analysisCompareToken = 0
    private var routesCompareToken = 0
    private var comparisonDialog: Dialog? = null
    private var analysisChartView: TimeSeriesChartView? = null
    private val analysisChartChips = mutableListOf<TextView>()
    private var analysisChartIndex = 0
    private var analysisHighlightMs: Long? = null
    private var analysisChartsCard: LinearLayout? = null
    private val analysisEventRows = mutableListOf<Pair<AnalysisEvent, LinearLayout>>()
    private var analysisCursorReadout: TextView? = null
    private var analysisStatsTitle: TextView? = null
    private val analysisWindowStatValues = mutableListOf<TextView>()
    private val analysisGlobalStatValues = mutableListOf<TextView>()
    private var analysisEventsToggle: TextView? = null
    private var analysisShowMarkers = true
    private var analysisSeriesLegend: LinearLayout? = null
    private var analysisSeriesLegendScroll: HorizontalScrollView? = null
    private val analysisPresetButtons = mutableListOf<Pair<Long, TextView>>()
    private var comparisonContainer: LinearLayout? = null
    // Barra inferior
    private lateinit var bottomDock: LinearLayout
    private lateinit var rideButton: Button
    private lateinit var timerRing: FrameLayout
    private lateinit var timerValue: TextView

    private val scanTimeout = Runnable { finishScan() }

    private val connectionTimeout = Runnable {
        if (bluetoothGatt != null && !channelActive) {
            onGattAttemptFailed(
                "No se pudo conectar con el sensor", warning, "SIN SENSOR", secondary,
                "Comprueba que el sensor esté encendido y cerca."
            )
        }
    }

    /** Escucha de ubicación propia de la Activity para el modo "GPS en vivo sin grabar". */
    private val liveLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val accuracy = if (location.hasAccuracy()) location.accuracy else Float.NaN
            if (!GpsQuality.isValidFix(
                    location.latitude, location.longitude, accuracy, GpsQuality.ageMs(location)
                )
            ) return
            val speedKmh = GpsQuality.speedKmh(location.hasSpeed(), location.speed)
            applyGpsFix(location.latitude, location.longitude, speedKmh, accuracy)
        }
    }

    /**
     * Toma una muestra de las gráficas en vivo cada 50 ms (20 Hz). El repintado y los textos se
     * actualizan cada dos muestras (10 Hz) para no redibujar seis gráficas veinte veces por segundo.
     */
    private val samplerRunnable = object : Runnable {
        override fun run() {
            if (!samplerActive) return
            // Solo se muestrean las gráficas cuando la pantalla Ver está visible en modo Gráficas.
            if (currentScreen == SCREEN_VIEW && viewMode == VIEW_MODE_CHART && liveChartBindings.isNotEmpty()) {
                val time = SystemClock.elapsedRealtime()
                sampleLiveCharts(time)
                samplerTicks++
                if (samplerTicks >= CHART_REFRESH_TICKS) {
                    samplerTicks = 0
                    invalidateLiveCharts()
                    updateViewScreen()
                }
            }
            handler.postDelayed(this, SAMPLE_INTERVAL_MS)
        }
    }

    private val timerTick = object : Runnable {
        override fun run() {
            if (!isRecording || !resumed || currentScreen != SCREEN_HOME) return
            val elapsed = (SystemClock.elapsedRealtime() - recordingStartedElapsed).coerceAtLeast(0L)
            if (::timerValue.isInitialized) timerValue.text = formatDuration(elapsed)
            handler.postDelayed(this, 1000L)
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            try {
                nearbyDevices[device.address] = device
                nearbyRssi[device.address] = result.rssi
                val serviceMatch = result.scanRecord?.serviceUuids
                    ?.any { parcelUuid -> parcelUuid.uuid == SENSOR_SERVICE_UUID } == true
                if (serviceMatch) nearbyServiceMatch[device.address] = true
            } catch (_: SecurityException) { }
        }
        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(0, it) }
        }
        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            runOnUiThread {
                setSensorButton("Conectar sensor")
                setSensorStatus("No se pudo iniciar el escaneo Bluetooth ($errorCode)", warning, "ERROR", warning)
                toast("No se pudo iniciar el escaneo Bluetooth ($errorCode)")
            }
        }
    }

    /** Solo cambios del proveedor GPS del sistema; los avisos internos llegan por RecorderBridge. */
    private val appReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != LocationManager.PROVIDERS_CHANGED_ACTION) return
            // Si el usuario apaga o enciende el GPS desde los ajustes rápidos, se refresca el estado.
            if (!isGpsProviderEnabled()) {
                stopLiveGps()
                if (!isRecording) clearGpsState()
            } else if (resumed) {
                startLiveGps()
            }
            updateGpsSection()
            refreshMetrics()
        }
    }

    // --- Avisos del servicio de grabación (mismo proceso, sin Broadcast) ---

    override fun onRecordingChanged(recording: Boolean, file: String?) {
        isRecording = recording
        recordingActive = recording
        if (recording) {
            // Nueva sesión: reinicia detector/contadores de curva para que los ids sean por ruta.
            curveDetector.resetSession()
            curveSnapshot = CurveDetector.Snapshot.EMPTY
            previousYaw = Float.NaN
            fusedYawDelta = 0f
            resetPeaks()
            recordingStartedElapsed = prefs.getLong(RideRecorderService.KEY_STARTED_ELAPSED, SystemClock.elapsedRealtime())
            startTimerTicker()
            stopLiveGps()
        } else {
            stopTimerTicker()
            startLiveGps()
        }
        updateRideButton()
        refreshRides()
        updateGpsSection()
    }

    override fun onRecordingError(message: String) {
        toast(message)
    }

    override fun onLocationUpdate(lat: Double, lon: Double, speedKmh: Float, accuracy: Float) {
        if (lat != 0.0 || lon != 0.0) applyGpsFix(lat, lon, speedKmh, accuracy)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val isCurrent = gatt === bluetoothGatt
            runOnUiThread {
                if (!isCurrent) {
                    try { gatt.close() } catch (_: SecurityException) { }
                    return@runOnUiThread
                }
                when {
                    status != BluetoothGatt.GATT_SUCCESS -> {
                        onGattAttemptFailed("Error de conexión Bluetooth ($status)", warning, "ERROR", warning)
                    }
                    newState == BluetoothGatt.STATE_CONNECTED -> {
                        setSensorStatus("Conectado · leyendo sensor", ink, "CONECTADO", lime)
                        try { gatt.discoverServices() } catch (_: SecurityException) { }
                    }
                    newState == BluetoothGatt.STATE_DISCONNECTED -> {
                        onGattAttemptFailed("Desconectado", secondary, "SIN SENSOR", secondary)
                    }
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== bluetoothGatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failSensor("No se pudieron leer los servicios del sensor ($status)")
                return
            }
            var requested = false
            try {
                val service = gatt.getService(SENSOR_SERVICE_UUID)
                sensorWriteChar = service?.getCharacteristic(SENSOR_WRITE_UUID)
                val characteristic = service?.getCharacteristic(SENSOR_NOTIFY_UUID)
                if (characteristic != null) {
                    val properties = characteristic.properties
                    val supportsNotify = properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
                    val supportsIndicate = properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0
                    if ((supportsNotify || supportsIndicate) && gatt.setCharacteristicNotification(characteristic, true)) {
                        val descriptor = characteristic.getDescriptor(CCCD_UUID)
                        if (descriptor != null) {
                            val value = if (supportsNotify) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                            requested = if (Build.VERSION.SDK_INT >= 33) {
                                gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
                            } else {
                                @Suppress("DEPRECATION")
                                descriptor.value = value
                                @Suppress("DEPRECATION")
                                gatt.writeDescriptor(descriptor)
                            }
                        }
                    }
                }
            } catch (_: SecurityException) { }
            val channelRequested = requested
            runOnUiThread {
                if (gatt !== bluetoothGatt) return@runOnUiThread
                if (channelRequested) {
                    setSensorStatus("Conectado · activando canal…", ink, "ACTIVANDO", lime)
                } else {
                    setSensorStatus("Conectado · no aparece el canal WT901 BLE", warning, "SIN CANAL", warning)
                    setSensorButton("Conectar sensor")
                }
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (gatt !== bluetoothGatt || descriptor.uuid != CCCD_UUID) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                channelActive = true
                handler.removeCallbacks(connectionTimeout)
                // Recuerda el último sensor bueno para la reconexión automática.
                connectedDeviceAddress?.let { address ->
                    prefs.edit()
                        .putString(KEY_LAST_DEVICE_ADDRESS, address)
                        .putString(KEY_LAST_DEVICE_NAME, connectedDeviceName)
                        .apply()
                }
                runOnUiThread {
                    if (gatt !== bluetoothGatt) return@runOnUiThread
                    cancelAutoReconnect()
                    stopPhoneSensors()
                    resetImuStreamState()
                    setSensorStatus("WT901 conectado", ink, "SENSOR ACTIVO", lime)
                    setSensorButton("Cambiar sensor", filled = false)
                    updateConnectedDeviceLabel()
                    updateDisconnectVisibility()
                    updateWtConfigUi()
                }
            } else {
                failSensor("No se pudieron activar las notificaciones del sensor ($status)")
            }
        }

        @Deprecated("Legacy callback retained for Android 11-12")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (gatt !== bluetoothGatt) return
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            // Parser, detector y estado IMU se procesan en el hilo principal, igual que sus resets.
            handler.post { consumeSensorBytes(value) }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt !== bluetoothGatt) return
            handler.post { consumeSensorBytes(value) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoReconnect = prefs.getBoolean(KEY_AUTO_RECONNECT, true)
        filterWitMotion = prefs.getBoolean(KEY_FILTER_WITMOTION, true)
        liveGpsEnabled = prefs.getBoolean(KEY_LIVE_GPS, false)
        sensorSource = if (prefs.getString(KEY_SENSOR_SOURCE, "ble") == "phone") {
            SENSOR_SOURCE_PHONE
        } else SENSOR_SOURCE_BLE
        phoneMount = prefs.getInt(KEY_PHONE_MOUNT, PHONE_MOUNT_FLAT_FRONT)
            .coerceIn(PHONE_MOUNT_FLAT_FRONT, PHONE_MOUNT_UPRIGHT_FORWARD)
        riderBike = prefs.getString(KEY_RIDER_BIKE, "")?.trim().orEmpty()
        maxLeanAngleDeg = prefs.getFloat(KEY_MAX_LEAN_ANGLE, 45f).coerceIn(1f, 60f)
        wtConfigRateHz = prefs.getInt(KEY_WT_RATE_HZ, 10).let { if (it == 20 || it == 50) it else 10 }
        wtConfigAxis6 = prefs.getBoolean(KEY_WT_AXIS6, false)
        wtConfigContentMask = prefs.getInt(KEY_WT_CONTENT, 0x07)
        loadOffsetsForSource()
        loadThresholds()
        loadVisibleLiveCharts()
        @Suppress("DEPRECATION")
        window.statusBarColor = background
        @Suppress("DEPRECATION")
        window.navigationBarColor = background
        buildInterface()
        refreshMetrics()
        refreshRides()
        updateGpsSection()
        registerAppReceiver()
        maybeReconnectLast()
        handleImportedRoute()
        RecorderBridge.listener = this
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleImportedRoute()
    }

    private fun handleImportedRoute() {
        val path = intent?.getStringExtra("imported_route") ?: return
        // Solo se aceptan CSV regulares dentro de la carpeta privada de rutas de la app.
        val file = try { File(path).canonicalFile } catch (_: Exception) { return }
        val ridesDir = try { File(filesDir, "rides").canonicalFile } catch (_: Exception) { return }
        val inside = file.path.startsWith(ridesDir.path + File.separator)
        if (!inside || !file.isFile || !file.extension.equals("csv", true)) {
            intent?.removeExtra("imported_route")
            return
        }
        intent?.removeExtra("imported_route")
        refreshRides()
        showScreen(SCREEN_ROUTES)
        toast("Ruta recibida: ${formatRideName(file)}")
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        syncRecordingState()
        // Si el GPS del sistema está apagado y no se graba, no debe quedar una velocidad antigua.
        if (!isRecording && !isGpsProviderEnabled()) clearGpsState()
        updateGpsSection()
        startLiveGps()
        updateSamplerState()
        refreshMetrics()
        if (sensorSource == SENSOR_SOURCE_PHONE) ensurePhoneSensors()
    }

    override fun onPause() {
        resumed = false
        stopLiveGps()
        stopSampler()
        handler.removeCallbacks(timerTick)
        handler.removeCallbacks(uiRefreshRunnable)
        uiRefreshQueued.set(false)
        if (isScanning) {
            stopScan()
            setSensorButton("Conectar sensor")
            if (!channelActive && bluetoothGatt == null) {
                setSensorStatus("Desconectado", secondary, "SIN SENSOR", secondary)
            }
        }
        if (!isRecording) stopPhoneSensors()
        super.onPause()
    }

    override fun onDestroy() {
        // La telemetría IMU depende de esta Activity: si se destruye, se cierra la grabación con ella.
        if (isRecording || RideRecorderService.isRunning) {
            try {
                startService(
                    Intent(this, RideRecorderService::class.java)
                        .setAction(RideRecorderService.ACTION_STOP)
                )
            } catch (_: Exception) { }
        }
        comparisonDialog?.dismiss()
        comparisonDialog = null
        ++routesCompareToken
        ++analysisCompareToken
        stopPhoneSensors()
        stopSampler()
        stopLiveGps()
        handler.removeCallbacksAndMessages(null)
        if (isScanning) stopScan()
        cancelAutoReconnect()
        closeGatt()
        if (RecorderBridge.listener === this) RecorderBridge.listener = null
        try { unregisterReceiver(appReceiver) } catch (_: Exception) { }
        super.onDestroy()
    }

    @Deprecated("Gestiona el botón atrás entre las pantallas internas")
    override fun onBackPressed() {
        if (currentScreen != SCREEN_HOME) {
            showScreen(SCREEN_HOME)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    /**
     * Sincroniza la UI con el estado real de grabación. Si las preferencias dicen que se grababa
     * pero el servicio ya no está vivo (el proceso murió), limpia la marca huérfana.
     */
    /**
     * Fuente única de verdad del estado de grabación: el servicio expone isRunning; las prefs
     * solo aportan metadatos (inicio). Si hay marca huérfana, delega la limpieza al servicio.
     */
    private fun syncRecordingState() {
        val stored = prefs.getBoolean(RideRecorderService.KEY_RECORDING, false)
        if (stored && !RideRecorderService.isRunning) {
            // Estado huérfano (proceso murió). Pide al servicio que limpie su propia marca.
            startService(Intent(this, RideRecorderService::class.java).setAction(RideRecorderService.ACTION_STOP))
            isRecording = false
            recordingActive = false
            stopTimerTicker()
            updateRideButton()
            refreshRides()
            return
        }
        isRecording = stored && RideRecorderService.isRunning
        recordingActive = isRecording
        if (isRecording) {
            recordingStartedElapsed = prefs.getLong(RideRecorderService.KEY_STARTED_ELAPSED, SystemClock.elapsedRealtime())
            startTimerTicker()
        } else {
            stopTimerTicker()
        }
        updateRideButton()
    }
    private fun startTimerTicker() {
        handler.removeCallbacks(timerTick)
        if (!isRecording || !resumed || currentScreen != SCREEN_HOME) return
        if (::timerValue.isInitialized) timerTick.run()
    }

    private fun stopTimerTicker() {
        handler.removeCallbacks(timerTick)
        if (::timerValue.isInitialized) timerValue.text = "00:00"
    }

    // ---------------------------------------------------------------------------------------------
    // Interfaz
    // ---------------------------------------------------------------------------------------------

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(this@MainActivity.background)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        screenHost = FrameLayout(this)
        // Inicio es la pantalla inicial; Ver, Configuración y Rutas se construyen al mostrarse.
        homeScroll = screenScroll(buildHomeContent())
        analysisContent = screenContent()
        analysisScroll = screenScroll(analysisContent)
        screenHost.addView(homeScroll)
        screenHost.addView(analysisScroll)
        root.addView(screenHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        bottomDock = buildDock()
        root.addView(bottomDock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        updateRideButton()
        showScreen(SCREEN_HOME, animate = false)
    }

    /** Construye cada pantalla la primera vez que se muestra: arranque más rápido y menos memoria. */
    private fun ensureScreen(screen: Int) {
        if (!::screenHost.isInitialized) return
        when (screen) {
            SCREEN_VIEW -> if (!::viewScroll.isInitialized) {
                viewScroll = screenScroll(buildViewContent())
                screenHost.addView(viewScroll)
            }
            SCREEN_SETTINGS -> if (!::settingsScroll.isInitialized) {
                settingsScroll = screenScroll(buildSettingsContent())
                screenHost.addView(settingsScroll)
            }
            SCREEN_ROUTES -> if (!::routesScroll.isInitialized) {
                routesScroll = screenScroll(buildRoutesContent())
                screenHost.addView(routesScroll)
            }
            else -> Unit
        }
    }

    private fun screenScroll(content: LinearLayout) = ScrollView(this).apply {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(content)
    }

    private fun screenContent() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(28))
    }

    private fun buildHomeContent(): LinearLayout {
        val content = screenContent()
        buildHeader(content)
        buildMetrics(content)
        return content
    }

    private fun navPill(
        label: String,
        iconRes: Int,
        textSize: Int = 12,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(6), dp(4), dp(6))
        background = pressable(Color.rgb(21, 28, 34), 100, strokeColor = harleyOrange)
        isClickable = true
        contentDescription = label
        setOnClickListener { onClick() }
        addView(
            ImageView(this@MainActivity).apply {
                setImageResource(iconRes)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setColorFilter(harleyOrange)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )
        addView(
            text(label.uppercase(Locale.getDefault()), textSize, harleyOrange, true, tracking = 0.08f).apply {
                setPadding(0, dp(3), 0, 0)
                gravity = Gravity.CENTER
                textAlignment = android.view.View.TEXT_ALIGNMENT_CENTER
                isSingleLine = true
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )
    }

    private fun buildHeader(content: LinearLayout) {
        val header = column().apply { gravity = Gravity.CENTER_HORIZONTAL }

        val brand = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        brand.addView(text("RIDER SENSE", 16, harleyOrange, true, tracking = 0.14f).apply {
            gravity = Gravity.CENTER
        })
        val subtitle = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(12))
        }
        subtitle.addView(text("LUKY · TELEMETRÍA", 9, muted, true, tracking = 0.12f))
        subtitle.addView(text("  ·  ${versionLabel()}", 9, harleyOrange, true, tracking = 0.10f).apply {
            setPadding(dp(4), 0, 0, 0)
        })
        brand.addView(subtitle)
        header.addView(
            brand,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )

        // Configuración e Información, con el icono encima del texto.
        val navRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        navRow.addView(
            navPill("Configuración", R.drawable.ic_config, 11) { showScreen(SCREEN_SETTINGS) },
            LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginEnd = dp(5) }
        )
        navRow.addView(
            navPill("Información", R.drawable.ic_info, 11) { showInfoDialog() },
            LinearLayout.LayoutParams(0, dp(58), 1f).apply { marginStart = dp(5) }
        )
        header.addView(
            navRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        content.addView(header)
    }

    /** Versión visible leída del paquete instalado (Gradle versionName). */
    private fun versionLabel(): String = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        "V-${info.versionName ?: "?"}"
    } catch (_: Exception) {
        "V?"
    }

    /** Aviso sutil en Inicio cuando el sensor no está activo; al tocarlo abre Configuración. */
    // ---------------------------------------------------------------------------------------------
    // Menú de información (botón i)
    // ---------------------------------------------------------------------------------------------

    private fun showInfoDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(panelTop, panelBottom)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), harleyStroke)
            }
        }
        val titleView = text("RiderSense-Luky", 18, harleyOrange, true)
        val subtitleView = text("", 10, secondary).apply { setPadding(0, dp(2), 0, 0) }
        root.addView(titleView)
        root.addView(subtitleView)

        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val content = column().apply { setPadding(0, dp(10), 0, dp(4)) }
        scroll.addView(content)
        val scrollHeight = (resources.displayMetrics.heightPixels * 0.58f).toInt().coerceAtLeast(dp(220))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight))

        val footer = row().apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        fun footerButton(label: String, color: Int, onClick: () -> Unit): TextView =
            text(label, 11, color, true, tracking = 0.08f).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = pressable(Color.TRANSPARENT, 10)
                setOnClickListener { onClick() }
            }
        var renderPage: (Int) -> Unit = {}
        val backButton = footerButton("VOLVER", secondary) { renderPage(0) }.apply {
            visibility = View.GONE
        }
        val closeButton = footerButton("CERRAR", harleyOrange) { dialog.dismiss() }
        footer.addView(backButton)
        footer.addView(closeButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4) })
        root.addView(footer)

        val version = versionLabel()
        var currentInfoPage = 0
        var updateChecking = false
        var updateStatus: UpdateChecker.Status? = null
        var updateToken = 0
        var startUpdateCheck: () -> Unit = {}
        renderPage = { page ->
            currentInfoPage = page
            content.removeAllViews()
            val pageTitle = when (page) {
                1 -> "Buscar actualización"
                2 -> "Cómo usar"
                3 -> "Privacidad"
                4 -> "Verificar instalación"
                5 -> "Historial"
                6 -> "Sugerencias"
                7 -> "Créditos"
                else -> "RiderSense-Luky"
            }
            titleView.text = pageTitle
            subtitleView.text = if (page == 0) "Información y ayuda · $version" else version
            backButton.visibility = if (page == 0) View.GONE else View.VISIBLE

            when (page) {
                0 -> {
                    addInfoRow(content, R.drawable.ic_refresh, Color.rgb(95, 220, 140),
                        "Buscar actualización", "Comprobar versión nueva") { renderPage(1) }
                    addInfoRow(content, R.drawable.ic_help, Color.rgb(110, 190, 250),
                        "Cómo usar", "Instrucciones paso a paso") { renderPage(2) }
                    addInfoRow(content, R.drawable.ic_route, harleyOrange,
                        "Rutas", "Historial de recorridos") {
                        dialog.dismiss()
                        showScreen(SCREEN_ROUTES)
                    }
                    addInfoRow(content, R.drawable.ic_lock, harleyOrange,
                        "Privacidad", "Qué se guarda y se envía") { renderPage(3) }
                    addInfoRow(content, R.drawable.ic_lock, Color.rgb(95, 220, 140),
                        "Verificar instalación", "Huella de firma del APK") { renderPage(4) }
                    addInfoRow(content, R.drawable.ic_history, Color.rgb(110, 190, 250),
                        "Historial", "Cambios recientes") { renderPage(5) }
                    addInfoRow(content, R.drawable.ic_mail, harleyOrange,
                        "Sugerencias", "Fallos o mejoras") { renderPage(6) }
                    addInfoRow(content, R.drawable.ic_share, Color.rgb(95, 220, 140),
                        "Compartir", "Compartir RiderSense-Luky") {
                        shareAppInfo()
                        dialog.dismiss()
                    }
                    addInfoRow(content, R.drawable.ic_route, Color.rgb(110, 190, 250),
                        "Créditos", "Idea original y autor") { renderPage(7) }
                }
                1 -> {
                    val status = updateStatus
                    val checkingNow = updateChecking || status == null
                    val message = when {
                        checkingNow -> "Comprobando la última versión publicada en GitHub..."
                        status is UpdateChecker.Status.Available ->
                            "Hay una versión nueva publicada: ${status.tag}.\nTu versión instalada es $version."
                        status == UpdateChecker.Status.UpToDate ->
                            "Estás al día: la $version es la última versión publicada."
                        status == UpdateChecker.Status.NoReleases ->
                            "Todavía no hay ninguna versión publicada en GitHub, así que no hay nada que descargar.\n" +
                                "Tu versión instalada es $version."
                        status is UpdateChecker.Status.Failed ->
                            "No se pudo comprobar ahora mismo (${status.detail}).\n" +
                                "Revisa la conexión e inténtalo otra vez."
                        else -> "Pulsa COMPROBAR para mirar si hay una versión nueva."
                    }
                    content.addView(infoParagraph(message))
                    if (!checkingNow) {
                        val available = status as? UpdateChecker.Status.Available
                        if (available != null) {
                            content.addView(infoActionButton("ABRIR DESCARGA", true) {
                                openExternalUrl(available.url)
                            }, topMargin(8))
                        } else {
                            content.addView(infoActionButton("ABRIR GITHUB", false) {
                                openExternalUrl(UpdateChecker.RELEASES_PAGE)
                            }, topMargin(8))
                        }
                        content.addView(infoActionButton("COMPROBAR OTRA VEZ", false) {
                            startUpdateCheck()
                        }, topMargin(8))
                    } else if (status == null && !updateChecking) {
                        startUpdateCheck()
                    }
                }
                2 -> {
                    content.addView(infoHeading("1. Configuración"))
                    content.addView(infoParagraph(
                        "En Configuración → RIDER guarda tu nombre, moto y ángulo máximo de inclinación " +
                            "(marca roja del medidor).\n\n" +
                            "En Configuración → SENSOR elige el origen de datos: WT901 · BLE o Teléfono. " +
                            "Con la moto recta pulsa «Poner a 0» para nivelar roll y pitch; la referencia se " +
                            "guarda por separado para el WT901 y para el teléfono.\n\n" +
                            "Si usas el Teléfono, indica en «Postura del móvil» cómo va montado (plano al frente, " +
                            "plano hacia ti, paisaje o vertical). Así el PITCH es siempre el cabeceo de la moto " +
                            "y la inclinación lateral el roll, aunque el móvil vaya de pie en un soporte."
                    ))
                    content.addView(infoHeading("2. Inicio"))
                    content.addView(infoParagraph(
                        "El medidor muestra la inclinación (roll) y la columna izquierda el PITCH " +
                            "(+ arriba / − abajo).\n\n" +
                            "La brújula muestra el rumbo magnético en grados: la aguja roja apunta hacia el rumbo " +
                            "y gira en el mismo sentido que la moto. Al girar a la derecha la aguja gira a la " +
                            "derecha y los grados aumentan (N=0°, E=90°, S=180°, O=270°).\n\n" +
                            "Los iconos de arriba a la derecha cambian el origen de datos; el icono de diana " +
                            "pone a 0 la referencia y borra los máximos alcanzados.\n\n" +
                            "La barra inferior muestra el tiempo y el botón Guardar Ruta / Detener."
                    ))
                    content.addView(infoHeading("3. Ver"))
                    content.addView(infoParagraph(
                        "En Ver → Gráficas se muestran las series en vivo en ventanas de 15, 30 o 60 s: " +
                            "Inclinación (Roll y Pitch), Velocidad GPS, A. lateral, Vibración y, opcionalmente, " +
                            "Acelerómetro y Giroscopio. Con «Elegir gráficas» activas o desactivas cuáles se ven; " +
                            "«Pausar» congela las gráficas y el arrastre, el zoom con dos dedos y el doble toque " +
                            "permiten revisar el historial. En Texto se ven todas las lecturas en tiempo real."
                    ))
                    content.addView(infoHeading("4. Rutas"))
                    content.addView(infoParagraph(
                        "En Rutas marca el cuadradito de una o varias rutas y usa Analizar, Borrar, " +
                            "Compartir o Exportar. También puedes importar un CSV, comparar rutas o borrar todas. " +
                            "Toca una ruta para analizarla."
                    ))
                    content.addView(infoHeading("5. Grabación"))
                    content.addView(infoParagraph(
                        "Pulsa Guardar Ruta para iniciar la grabación (requiere permiso de ubicación y GPS activo). " +
                            "El anillo del tiempo indica el estado: verde listo, gris no funcional, rojo grabando. " +
                            "La grabación continúa en segundo plano con la pantalla apagada, pero se detiene si " +
                            "cierras la app con Atrás o retiras la tarea, porque el IMU depende de la pantalla activa."
                    ))
                }
                3 -> {
                    content.addView(infoParagraph(
                        "Todo lo que configuras (rider, moto, umbrales, offsets y origen de sensores) se guarda " +
                            "solo en este móvil.\n\n" +
                            "Ubicación: se usa para velocidad, rumbo y grabación de rutas. Las rutas CSV se guardan " +
                            "en el almacenamiento privado de la app; solo salen si las compartes o exportas manualmente.\n\n" +
                            "Sensores: el WT901 se conecta por Bluetooth LE solo cuando lo eliges. Si eliges Teléfono " +
                            "se usan los sensores internos (rotación, acelerómetro y giroscopio).\n\n" +
                            "Conexiones: RiderSense-Luky no tiene cuentas, publicidad, estadísticas ni servidor propio, " +
                            "y no sube datos a Internet.\n\n" +
                            "Borrar datos: al desinstalar la app se borran las rutas y la configuración locales."
                    ))
                }
                4 -> {
                    val fingerprint = signingFingerprint()
                    content.addView(infoHeading("Huella de firma de esta instalación"))
                    content.addView(
                        text(fingerprint ?: "No disponible", 10, lime, mono = true).apply {
                            setTextIsSelectable(true)
                            setLineSpacing(dp(2).toFloat(), 1f)
                            setPadding(0, dp(4), 0, dp(6))
                        }
                    )
                    content.addView(infoActionButton("COPIAR HUELLA", false) {
                        copyTextToClipboard("Huella de firma RiderSense-Luky", fingerprint ?: "No disponible")
                    })
                    content.addView(infoParagraph(
                        "Debe coincidir, caracter por caracter, con la huella del APK oficial. " +
                            "Si no coincide, este APK no es el build esperado: desinstálalo y vuelve a instalar " +
                            "$version desde la carpeta APKs.\n\n" +
                            "RiderSense-Luky no viene de Play Store; es normal que Android o Play Protect avisen " +
                            "al instalar un APK firmado manualmente."
                    ))
                }
                5 -> {
                    content.addView(infoHeading("Versión instalada: $version"))
                    content.addView(infoParagraph(
                        "V-1.10\n" +
                            "• Al volver de los sensores del teléfono al WT901 se reconecta automáticamente con el último sensor hasta dos intentos; se puede cancelar durante el proceso y, si no responde, avisa y deja disponible «Conectar sensor».\n" +
                            "• Configuración › SENSOR muestra el estado real del sensor aunque la pantalla se abra después de conectarlo.\n\n" +
                            "V-1.9\n" +
                            "• Grabación: las muestras IMU se formatean y escriben en un hilo dedicado, sin Broadcast de alta frecuencia; menos consumo y más fluidez.\n" +
                            "• Importación de rutas con confirmación, validación del CSV y límites de 50 MB y 300 rutas; enlaces externos solo HTTPS de GitHub; credenciales de firma fuera del repositorio; R8 activado en release.\n" +
                            "• Rendimiento: análisis con arrays primitivos y vibración/curvas O(n), pantallas construidas al mostrarse, parser BLE sin boxing, caché de etiquetas en las gráficas, límites del mapa precalculados y rutas compartidas sin duplicar en caché.\n" +
                            "• Correcciones: fuente y confianza de las curvas detectadas (YAW+GPS/GPS), rechazo de CSV con duraciones anómalas y limpieza de la caché al compartir.\n\n" +
                            "V-1.8\n" +
                            "• PITCH y roll del teléfono calculados con la gravedad (sensor de gravedad del sistema o acelerómetro, filtrada) y los ejes remapeados según la postura: desaparecen el sesgo de ~10° y las oscilaciones de los vectores de rotación de algunos móviles. El rumbo de la brújula sigue usando el vector de rotación completo.\n\n" +
                            "V-1.7\n" +
                            "• Barra de PITCH fluida: el marcador se anima entre lecturas, la pantalla de Inicio se refresca a ~15 Hz y los sensores del teléfono se leen a 50 Hz.\n\n" +
                            "V-1.6\n" +
                            "• PITCH con los sensores del teléfono: se invierte el signo para que la columna suba cuando el móvil se inclina hacia arriba (+ arriba / − abajo). Con el WT901 no cambia.\n\n" +
                            "V-1.5\n" +
                            "• Brújula con los sensores del teléfono: con el móvil plano y la pantalla hacia arriba, al girar a la derecha los grados aumentan y al girar a la izquierda disminuyen, en el mismo sentido que la aguja.\n\n" +
                            "V-1.4\n" +
                            "• Brújula: la aguja roja apunta al rumbo magnético y gira en el mismo sentido que la moto; al girar a la derecha, la aguja gira a la derecha y los grados aumentan (N=0°, E=90°, S=180°, O=270°).\n\n" +
                            "V-1.3\n" +
                            "• Gráficas en vivo a 20 Hz: Inclinación (±90° con la inclinación máxima del rider), Velocidad GPS, A. lateral, Vibración, Acelerómetro y Giroscopio.\n" +
                            "• Selector de gráficas visibles, pausa, arrastre y zoom sobre 125 s de historial, doble toque para volver al directo y eje de tiempo relativo.\n" +
                            "• Valores actuales con color por serie y avisos si no hay sensor o señal GPS.\n" +
                            "• Grabación detenida también al salir con Atrás o retirar la tarea, y aviso si falla la escritura del CSV.\n" +
                            "• GPS filtrado por precisión (≤30 m) y frescura (5 s): velocidad coherente, «—» sin fix fiable y rumbo solo con fixes válidos.\n" +
                            "• Comparativa de rutas independiente desde Rutas y gráficas de rutas largas sin huecos.\n" +
                            "• Una fila IMU por muestra, dt ampliado a 1 s, vibración como evento propio y correcciones de permisos.\n" +
                            "• Sensores del teléfono: postura de montaje seleccionable (plano, paisaje o vertical) con pitch y roll remapeados a los ejes de la moto y nivelación guardada por fuente.\n\n" +
                            "V-1.2\n" +
                            "• Gráficas de ruta: cursor de lectura, eje de tiempo y estadísticas de ventana y ruta.\n" +
                            "• Mini-mapa navegable, presets de ventana, doble toque y vista ampliada sincronizada.\n" +
                            "• Inclinación con Roll y Pitch, curvas sombreadas y velocidad con límite y marcas de acelerada/frenada.\n" +
                            "• Vista combinada Incl. vs Vel. con doble eje y marcadores de eventos agrupados.\n" +
                            "• Comparativa superpuesta por tiempo, distancia o lugar (GPS ±45 m) con trazado de rutas.\n" +
                            "• Compartir la gráfica como PNG y manual de uso en PDF dentro de la carpeta APKs.\n\n" +
                            "V-1.1\n" +
                            "• Detección de curvas unificada y análisis offline de curvas.\n" +
                            "• Nivelador a 0° de roll/pitch y marcas de máximos/mínimos.\n" +
                            "• Brújula de rumbo magnético con dial y valor en grados.\n" +
                            "• Columna vertical de PITCH con + arriba y − abajo.\n" +
                            "• Configuración organizada en RIDER, SENSOR y EVALUACIÓN.\n" +
                            "• Sensores del teléfono como origen seleccionable.\n" +
                            "• Rutas con selección por casillas, acciones múltiples y estética Harley.\n" +
                            "• Icono de información (i), optimizaciones de batería y correcciones.\n\n" +
                            "V-1.0\n" +
                            "• Base de telemetría, grabación CSV, análisis y comparación de rutas."
                    ))
                }
                6 -> {
                    content.addView(infoParagraph(
                        "Para fallos o mejoras, copia los datos del móvil y envíalos a quien mantiene la app. " +
                            "Con esos datos se puede reproducir el fallo.\n\n" +
                            "Los datos copiados son versión, modelo, Android, origen IMU, estado de grabación y " +
                            "número de rutas. No incluyen tu nombre, ubicación ni rutas."
                    ))
                    content.addView(infoActionButton("COPIAR DATOS DEL MÓVIL", true) {
                        copyTextToClipboard("Datos de RiderSense-Luky", deviceInfoText())
                    })
                    content.addView(infoActionButton("COMPARTIR DATOS", false) {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Datos de RiderSense-Luky")
                            putExtra(Intent.EXTRA_TEXT, deviceInfoText())
                        }
                        try {
                            startActivity(Intent.createChooser(intent, "Compartir datos de RiderSense-Luky"))
                        } catch (_: Exception) { }
                    }, topMargin(8))
                }
                7 -> {
                    val creditsCard = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(16), dp(16), dp(16), dp(16))
                        background = GradientDrawable(
                            GradientDrawable.Orientation.TOP_BOTTOM,
                            intArrayOf(Color.rgb(255, 162, 43), Color.rgb(200, 70, 10))
                        ).apply { cornerRadius = dp(16).toFloat() }
                        addView(text("IDEA ORIGINAL DE", 9, Color.WHITE, true, tracking = 0.10f))
                        addView(text("LUCIANO CJ", 18, Color.WHITE, true).apply { setPadding(0, dp(4), 0, 0) })
                        addView(View(this@MainActivity).apply {
                            setBackgroundColor(Color.argb(90, 255, 255, 255))
                        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                            topMargin = dp(8); bottomMargin = dp(8)
                        })
                        addView(text("\"No me copies sino es para mejorarme\"", 12, Color.WHITE))
                        addView(text("RiderSense-Luky - telemetría y análisis de conducción para moto", 9, Color.WHITE).apply {
                            setPadding(0, dp(8), 0, 0)
                        })
                    }
                    content.addView(creditsCard, topMargin(6))
                    content.addView(infoParagraph(
                        "Gracias a quienes prueban la app en moto y avisan de los fallos: cada versión corrige " +
                            "algo que se detectó usando el móvil de verdad.\n\n" +
                            "Sin publicidad, sin cuentas y sin servidores propios. La app no vende ni comparte datos."
                    ))
                }
            }
            scroll.scrollTo(0, 0)
        }

        startUpdateCheck = {
            if (!updateChecking) {
                updateChecking = true
                updateToken++
                val token = updateToken
                val currentVersion = version.removePrefix("V-").trim()
                Thread {
                    val result = UpdateChecker.check(currentVersion)
                    runOnUiThread {
                        if (token != updateToken) return@runOnUiThread
                        updateStatus = result
                        updateChecking = false
                        if (dialog.isShowing && currentInfoPage == 1) renderPage(1)
                    }
                }.start()
            }
        }

        dialog.setContentView(root)
        renderPage(0)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxWidth = resources.displayMetrics.widthPixels - dp(28)
            val width = (resources.displayMetrics.widthPixels * 0.92f).toInt().coerceAtMost(maxWidth)
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun addInfoRow(
        parent: LinearLayout,
        iconRes: Int,
        tint: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ) {
        val row = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            isClickable = true
            background = pressable(Color.rgb(26, 32, 39), 12)
            setOnClickListener { onClick() }
        }
        val iconCircle = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(withAlpha(tint, 34))
                setStroke(dp(1), withAlpha(tint, 110))
            }
            addView(
                ImageView(this@MainActivity).apply {
                    setImageResource(iconRes)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setColorFilter(tint)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
            )
        }
        row.addView(iconCircle, LinearLayout.LayoutParams(dp(34), dp(34)))
        val infoCol = column().apply {
            addView(text(title, 12, ink, true))
            addView(text(subtitle, 10, muted).apply { setPadding(0, dp(2), 0, 0) })
        }
        row.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(10)
            marginEnd = dp(8)
        })
        row.addView(text("›", 16, harleyOrange, true))
        parent.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
    }

    private fun infoParagraph(value: String): TextView =
        text(value, 11, Color.rgb(178, 190, 200)).apply {
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun infoHeading(value: String): TextView =
        text(value, 12, ink, true).apply { setPadding(0, dp(8), 0, dp(2)) }

    private fun infoActionButton(label: String, primary: Boolean, onClick: () -> Unit): Button =
        button(label, if (primary) harleyOrange else Color.TRANSPARENT, if (primary) harleyOnOrange else harleyOrange).apply {
            textSize = 12f
            minHeight = dp(44)
            minimumHeight = dp(44)
            if (!primary) background = pressable(Color.TRANSPARENT, 14, strokeColor = harleyOrangeDim)
            setOnClickListener { onClick() }
        }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun signingFingerprint(): String? = try {
        val info = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signer = info.signingInfo?.apkContentsSigners?.firstOrNull()
        if (signer == null) null else {
            MessageDigest.getInstance("SHA-256")
                .digest(signer.toByteArray())
                .joinToString(":") { "%02X".format(it) }
        }
    } catch (_: Exception) {
        null
    }

    private fun deviceInfoText(): String {
        val ridesDir = File(filesDir, "rides")
        val routeCount = ridesDir.listFiles { f -> f.extension.equals("csv", true) }?.size ?: 0
        return buildString {
            appendLine("RiderSense-Luky ${versionLabel()}")
            appendLine("Modelo: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Origen IMU: ${if (sensorSource == SENSOR_SOURCE_PHONE) "Teléfono" else "WT901 BLE"}")
            appendLine("Grabación: ${if (isRecording) "activa" else "detenida"}")
            append("Rutas guardadas: $routeCount")
        }
    }

    private fun copyTextToClipboard(label: String, value: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
        toast("Copiado al portapapeles.")
    }

    private fun openExternalUrl(url: String) {
        // Solo se abren enlaces HTTPS del repositorio oficial (evita esquemas file://, intent://, etc.).
        val uri = try { Uri.parse(url) } catch (_: Exception) { null }
        val host = uri?.host?.lowercase(Locale.US)
        if (uri == null || uri.scheme?.lowercase(Locale.US) != "https" || (host != "github.com" && host != "www.github.com")) {
            toast("Enlace no permitido.")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            toast("No se pudo abrir el enlace.")
        }
    }

    private fun shareAppInfo() {
        val text = "RiderSense-Luky ${versionLabel()} · Telemetría y análisis de conducción para moto con WT901 y GPS."
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "RiderSense-Luky")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        try {
            startActivity(Intent.createChooser(intent, "Compartir RiderSense-Luky"))
        } catch (_: Exception) { }
    }

    private fun buildSensorNotice(content: LinearLayout) {
        homeSensorNotice = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), dp(2), dp(8))
            isClickable = true
            background = pressable(Color.TRANSPARENT, 10)
            contentDescription = "Sensor inercial sin conectar. Abrir configuración"
            setOnClickListener { showScreen(SCREEN_SETTINGS) }
        }
        homeNoticeDot = View(this).apply { background = circle(secondary) }
        homeSensorNotice.addView(homeNoticeDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(8) })
        homeNoticeValue = text("Sensor inercial sin conectar · Configurar ›", 12, secondary)
        homeSensorNotice.addView(homeNoticeValue, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(homeSensorNotice, topMargin(20))
    }

    private fun buildRoutesContent(): LinearLayout {
        val content = screenContent()
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(backButton { showScreen(SCREEN_HOME) }, LinearLayout.LayoutParams(dp(40), dp(40)))
        header.addView(text("Rutas", 20, ink, true).apply { setPadding(dp(12), 0, 0, 0) })
        content.addView(header)

        val rider = prefs.getString(KEY_RIDER_NAME, "Rider")?.trim()?.takeIf { it.isNotEmpty() } ?: "Rider"
        content.addView(text("RIDER · ${rider.uppercase(Locale.getDefault())}", 10, harleyOrange, true, tracking = 0.12f).apply {
            setPadding(dp(4), dp(18), dp(4), dp(8))
        })

        routesContainer = column()
        content.addView(routesContainer, topMargin(4))
        refreshRoutesScreen()
        return content
    }

    private fun buildViewContent(): LinearLayout {
        val content = screenContent()
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            backButton { showScreen(SCREEN_HOME) },
            LinearLayout.LayoutParams(dp(40), dp(40))
        )
        header.addView(text("Lecturas en vivo", 20, ink, true).apply { setPadding(dp(12), 0, 0, 0) })
        content.addView(header)

        // Selector Gráficas | Texto.
        val segment = row().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(19, 25, 31))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), stroke)
            }
        }
        chartModeButton = segmentButton("Gráficas") { setViewMode(VIEW_MODE_CHART) }
        textModeButton = segmentButton("Texto") { setViewMode(VIEW_MODE_TEXT) }
        segment.addView(chartModeButton, LinearLayout.LayoutParams(0, dp(40), 1f))
        segment.addView(textModeButton, LinearLayout.LayoutParams(0, dp(40), 1f))
        content.addView(segment, topMargin(18))

        // --- Modo gráficas ---
        chartsContainer = column()
        val windowRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        windowRow.addView(
            text("VENTANA", 10, secondary, true, tracking = 0.12f),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        listOf(15, 30, 60).forEach { seconds ->
            val chip = text("$seconds s", 11, secondary, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(7), dp(12), dp(7))
                isClickable = true
                tag = seconds
                setOnClickListener { setChartWindow(seconds) }
            }
            windowButtons.add(chip)
            windowRow.addView(
                chip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
            )
        }
        chartsContainer.addView(windowRow, topMargin(18))

        // Controles de las gráficas en vivo: pausar/reanudar y elegir cuáles se muestran.
        val controlsRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(10), dp(4), 0)
        }
        chartPauseButton = text("Pausar", 11, secondary, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            isClickable = true
            background = pressable(Color.rgb(21, 28, 34), 100, Color.rgb(43, 53, 62))
            setOnClickListener { toggleLiveChartsPaused() }
        }
        controlsRow.addView(chartPauseButton)
        controlsRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        chartPickerButton = text("Elegir gráficas", 11, secondary, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            isClickable = true
            background = pressable(Color.rgb(21, 28, 34), 100, Color.rgb(43, 53, 62))
            setOnClickListener { showLiveChartPicker() }
        }
        controlsRow.addView(chartPickerButton)
        chartsContainer.addView(controlsRow, topMargin(8))

        liveChartBindings.clear()
        LiveChart.entries.forEach { buildLiveChartCard(it) }
        updateLiveChartReferences()
        applyLiveChartVisibility(clearNewlyShown = false)
        content.addView(chartsContainer)

        // --- Modo texto ---
        textContainer = column()
        val textCard = card().apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        viewTextValue = text("", 11, Color.rgb(214, 222, 228), mono = true).apply {
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        textCard.addView(viewTextValue)
        textContainer.addView(textCard, topMargin(14))
        content.addView(textContainer)

        setViewMode(VIEW_MODE_CHART)
        setChartWindow(chartWindowSeconds)
        return content
    }

    /** Crea la tarjeta de una gráfica en vivo con su configuración, leyenda y valores iniciales. */
    private fun buildLiveChartCard(id: LiveChart) {
        val chart = TimeSeriesChartView(this).apply {
            when (id) {
                LiveChart.INCLINATION -> configure(
                    listOf(TimeSeriesChartView.Series("Roll", lime), TimeSeriesChartView.Series("Pitch", cyan)),
                    decimals = 0,
                    fixedMin = -90f,
                    fixedMax = 90f
                )
                LiveChart.SPEED -> configure(
                    listOf(TimeSeriesChartView.Series("Velocidad", lime)),
                    decimals = 0,
                    zeroBase = true,
                    minSpan = 10f
                )
                LiveChart.LATERAL -> configure(
                    listOf(TimeSeriesChartView.Series("A. lateral", violet)),
                    decimals = 2,
                    symmetric = true,
                    minSpan = 0.2f
                )
                LiveChart.VIBRATION -> configure(
                    listOf(TimeSeriesChartView.Series("Vibración", warning)),
                    decimals = 3,
                    zeroBase = true,
                    minSpan = 0.1f
                )
                LiveChart.ACCEL -> configure(
                    listOf(TimeSeriesChartView.Series("Módulo", cyan)),
                    decimals = 2,
                    zeroBase = true,
                    minSpan = 0.5f
                )
                LiveChart.GYRO -> configure(
                    listOf(TimeSeriesChartView.Series("Gz", lime)),
                    decimals = 0,
                    symmetric = true,
                    minSpan = 20f
                )
            }
            windowSeconds = chartWindowSeconds
            onLiveViewChanged = { frozen -> onLiveChartInteraction(frozen) }
        }
        val legend: List<Pair<String, Int>> = when (id) {
            LiveChart.INCLINATION -> listOf("Roll" to lime, "Pitch" to cyan)
            LiveChart.SPEED -> listOf("Velocidad GPS" to lime)
            LiveChart.LATERAL -> listOf("A. lateral" to violet)
            LiveChart.VIBRATION -> listOf("RMS 500 ms" to warning)
            LiveChart.ACCEL -> listOf("Módulo |a|" to cyan)
            LiveChart.GYRO -> listOf("Gz · guiñada" to lime)
        }
        val initial = if (id == LiveChart.INCLINATION) "Roll — · Pitch —" else "—"
        val parts = buildChartCard(chartsContainer, id.title, id.unit, chart, legend, initial)
        liveChartBindings.add(LiveChartBinding(id, parts.card, chart, parts.value))
    }

    private fun liveChartBinding(id: LiveChart): LiveChartBinding? = liveChartBindings.firstOrNull { it.id == id }

    private fun buildChartCard(
        parent: LinearLayout,
        title: String,
        unit: String,
        chart: TimeSeriesChartView,
        legend: List<Pair<String, Int>>,
        initialValue: String
    ): ChartCardParts {
        val chartCard = card().apply { setPadding(dp(16), dp(14), dp(12), dp(12)) }
        val titleRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, dp(4), 0)
        }
        titleRow.addView(
            text(title, 9, secondary, true, tracking = 0.08f),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        titleRow.addView(text(unit, 9, lime, true))
        chartCard.addView(titleRow)

        val currentValue = text(initialValue, 15, ink, true).apply {
            setPadding(0, dp(8), 0, dp(6))
            fontFeatureSettings = "tnum"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        chartCard.addView(currentValue)
        chartCard.addView(chart, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(132)))

        val legendRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), 0, 0)
        }
        legend.forEach { (label, color) ->
            legendRow.addView(
                View(this).apply { background = circle(color) },
                LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(5) }
            )
            legendRow.addView(
                text(label, 10, secondary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(14)
                }
            )
        }
        chartCard.addView(legendRow)
        parent.addView(chartCard, topMargin(10))
        return ChartCardParts(chartCard, currentValue)
    }

    private fun buildSettingsContent(): LinearLayout {
        val content = screenContent()
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            backButton { showScreen(SCREEN_HOME) },
            LinearLayout.LayoutParams(dp(40), dp(40))
        )
        header.addView(text("Configuración", 20, ink, true).apply { setPadding(dp(12), 0, 0, 0) })
        content.addView(header)

        // Submenús: RIDER | SENSOR | EVALUACIÓN.
        val tabs = row().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(19, 25, 31))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), stroke)
            }
        }
        settingsTabButtons.clear()
        listOf("RIDER", "SENSOR", "EVALUACIÓN").forEachIndexed { index, label ->
            val tab = segmentButton(label) { setSettingsSection(index) }.apply {
                textSize = 11f
                isSingleLine = true
                setPadding(dp(2), 0, dp(2), 0)
            }
            settingsTabButtons.add(tab)
            tabs.addView(tab, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        content.addView(tabs, topMargin(18))
        riderSettingsContainer = column()
        sensorSettingsContainer = column()
        evalSettingsContainer = column()

        // --- Rider ---
        val riderCard = card()
        val riderName = prefs.getString(KEY_RIDER_NAME, "Rider")?.trim()?.takeIf { it.isNotEmpty() } ?: "Rider"
        val riderInput = EditText(this).apply {
            setText(riderName)
            hint = "Nombre del rider"
            setTextColor(ink)
            setHintTextColor(muted)
            setSingleLine(true)
            textSize = 14f
            background = pressable(Color.rgb(19, 25, 31), 12, strokeColor = stroke)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        riderCard.addView(riderInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        riderCard.addView(text("¿Moto?", 11, secondary, true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })
        val riderBikeInput = EditText(this).apply {
            setText(riderBike)
            hint = "Modelo de moto"
            setTextColor(ink)
            setHintTextColor(muted)
            setSingleLine(true)
            textSize = 14f
            background = pressable(Color.rgb(19, 25, 31), 12, strokeColor = stroke)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        riderCard.addView(riderBikeInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        riderCard.addView(text("¿Ángulo máximo de inclinación?", 11, secondary, true).apply {
            setPadding(0, dp(14), 0, dp(6))
        })
        val leanLimitInput = EditText(this).apply {
            val current = if (maxLeanAngleDeg % 1f == 0f) maxLeanAngleDeg.toInt().toString()
            else String.format(Locale.US, "%.1f", maxLeanAngleDeg)
            setText(current)
            hint = "Grados (1-60)"
            setTextColor(ink)
            setHintTextColor(muted)
            setSingleLine(true)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            background = pressable(Color.rgb(19, 25, 31), 12, strokeColor = stroke)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        riderCard.addView(leanLimitInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        riderCard.addView(text("Marca roja en el medidor principal al alcanzar ± este ángulo (1-60°).", 10, muted).apply {
            setPadding(0, dp(8), 0, 0)
        })
        val saveRiderButton = button("Guardar rider", lime, background).apply {
            textSize = 13f
            setOnClickListener {
                val name = riderInput.text.toString().trim().replace(Regex("[^A-Za-z0-9À-ÿ _.-]", RegexOption.IGNORE_CASE), "").take(40)
                val clean = name.takeIf { it.isNotBlank() } ?: "Rider"
                val bike = riderBikeInput.text.toString().trim().replace(Regex("[^A-Za-z0-9À-ÿ _.+\\-/]", RegexOption.IGNORE_CASE), "").take(40)
                val angle = leanLimitInput.text.toString().trim().replace(',', '.').toFloatOrNull() ?: maxLeanAngleDeg
                val cleanAngle = angle.coerceIn(1f, 60f)
                riderInput.setText(clean)
                riderBikeInput.setText(bike)
                val angleText = if (cleanAngle % 1f == 0f) cleanAngle.toInt().toString()
                else String.format(Locale.US, "%.1f", cleanAngle)
                leanLimitInput.setText(angleText)
                riderBike = bike
                maxLeanAngleDeg = cleanAngle
                prefs.edit()
                    .putString(KEY_RIDER_NAME, clean)
                    .putString(KEY_RIDER_BIKE, bike)
                    .putFloat(KEY_MAX_LEAN_ANGLE, cleanAngle)
                    .apply()
                if (::gauge.isInitialized) gauge.setMaxLeanAngle(cleanAngle)
                updateLiveChartReferences()
                refreshRoutesScreen()
                toast("Rider guardado · ${if (bike.isBlank()) "sin moto" else bike} · inclinación máx. ${angleText}°")
            }
        }
        riderCard.addView(saveRiderButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(12) })
        riderCard.addView(text("Las nuevas rutas se nombrarán con este rider.", 10, muted).apply {
            setPadding(0, dp(10), 0, 0)
        })
        riderSettingsContainer?.addView(riderCard, topMargin(14))
        content.addView(riderSettingsContainer)

        // --- Sensor inercial ---
        sensorSettingsContainer?.addView(
            sectionLabel("SENSOR INERCIAL"),
            topMargin(14).apply { bottomMargin = dp(10) }
        )
        val sensorCard = card()
        sensorCard.addView(text("ORIGEN DE DATOS", 10, secondary, true, tracking = 0.12f))
        val sourceTabs = row().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(19, 25, 31))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), stroke)
            }
        }
        sensorSourceBleTab = segmentButton("WT901 · BLE") { setSensorSource(SENSOR_SOURCE_BLE) }.apply {
            textSize = 11f
            isSingleLine = true
            setPadding(dp(2), 0, dp(2), 0)
        }
        sensorSourcePhoneTab = segmentButton("Teléfono") { setSensorSource(SENSOR_SOURCE_PHONE) }.apply {
            textSize = 11f
            isSingleLine = true
            setPadding(dp(2), 0, dp(2), 0)
        }
        sourceTabs.addView(sensorSourceBleTab, LinearLayout.LayoutParams(0, dp(36), 1f))
        sourceTabs.addView(sensorSourcePhoneTab, LinearLayout.LayoutParams(0, dp(36), 1f))
        sensorCard.addView(sourceTabs, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        // Postura de montaje del móvil: solo se muestra cuando la fuente es Teléfono.
        phoneMountBlock = column().apply {
            visibility = if (sensorSource == SENSOR_SOURCE_PHONE) View.VISIBLE else View.GONE
        }
        phoneMountBlock.addView(text("POSTURA DEL MÓVIL", 10, secondary, true, tracking = 0.12f).apply {
            setPadding(0, dp(14), 0, 0)
        })
        phoneMountButton = text("", 12, ink, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = pressable(Color.rgb(19, 25, 31), 12, strokeColor = stroke)
            isClickable = true
            setOnClickListener { showPhoneMountDialog() }
        }
        phoneMountBlock.addView(phoneMountButton, topMargin(6))
        phoneMountHint = text("", 10, muted).apply {
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        phoneMountBlock.addView(phoneMountHint)
        sensorCard.addView(phoneMountBlock)
        updatePhoneMountUi()
        connectionValue = text("Desconectado", 17, ink, true).apply { setPadding(0, dp(14), 0, dp(4)) }
        sensorCard.addView(connectionValue)
        connectedDeviceValue = text("Ninguno", 10, muted, mono = true).apply { setPadding(0, 0, 0, dp(4)) }
        sensorCard.addView(connectedDeviceValue)
        rxDebugValue = text("BLE RX: esperando notificaciones", 10, muted).apply {
            setPadding(0, 0, 0, dp(14))
            setLineSpacing(dp(2).toFloat(), 1f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        sensorCard.addView(rxDebugValue)
        sensorButton = button("Conectar sensor", lime, background).apply {
            setOnClickListener {
                when {
                    reconnectInProgress -> cancelSourceReconnect()
                    isScanning -> finishScan()
                    else -> ensurePermissions(ACTION_SCAN)
                }
            }
        }
        sensorCard.addView(sensorButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
        disconnectButton = button("Desconectar", Color.TRANSPARENT, danger).apply {
            textSize = 13f
            background = pressable(Color.TRANSPARENT, 14, strokeColor = Color.rgb(96, 56, 52))
            setOnClickListener { disconnectSensor() }
            visibility = View.GONE
        }
        sensorCard.addView(
            disconnectButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(8) }
        )

        val levelRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        val levelInfo = column().apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        levelInfo.addView(text("Nivelar a 0°", 13, ink, true))
        levelOffsetValue = text(levelOffsetLabel(), 10, muted).apply { setPadding(0, dp(3), 0, 0) }
        levelInfo.addView(levelOffsetValue)
        levelRow.addView(levelInfo)
        val levelNowButton = button("Poner a 0", Color.TRANSPARENT, lime).apply {
            textSize = 11f
            minWidth = 0; minimumWidth = 0
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = pressable(Color.TRANSPARENT, 12, strokeColor = Color.rgb(62, 76, 88))
            setOnClickListener { zeroLevel() }
        }
        levelRow.addView(levelNowButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginStart = dp(8) })
        val resetLevelButton = button("Quitar", Color.TRANSPARENT, secondary).apply {
            textSize = 11f
            minWidth = 0; minimumWidth = 0
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = pressable(Color.TRANSPARENT, 12, strokeColor = stroke)
            setOnClickListener { clearLevel() }
        }
        levelRow.addView(resetLevelButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginStart = dp(8) })
        sensorCard.addView(levelRow)
        sensorCard.addView(text("Usa \"Poner a 0\" con la moto recta y el sensor o el móvil ya montados. La referencia se guarda por separado para el WT901 y para el teléfono.", 10, muted).apply {
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        })

        // --- Parámetros configurables del WT901 ---
        sensorCard.addView(text("PARÁMETROS DEL WT901", 11, secondary, true, tracking = 0.12f).apply {
            setPadding(0, dp(16), 0, 0)
        })
        sensorCard.addView(text("Frecuencia de salida", 10, muted).apply {
            setPadding(0, dp(6), 0, dp(4))
        })
        wtRateChips.clear()
        val wtRateRow = row().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(19, 25, 31))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), stroke)
            }
        }
        listOf(10, 20, 50).forEach { hz ->
            val chip = segmentButton("$hz Hz") {
                wtConfigRateHz = hz
                updateWtConfigUi()
            }.apply {
                textSize = 11f
                isSingleLine = true
            }
            wtRateChips.add(hz to chip)
            wtRateRow.addView(chip, LinearLayout.LayoutParams(0, dp(36), 1f))
        }
        sensorCard.addView(
            wtRateRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            }
        )

        sensorCard.addView(text("Modo de ejes", 10, muted).apply {
            setPadding(0, dp(10), 0, dp(4))
        })
        val wtAxisRow = row().apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(19, 25, 31))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), stroke)
            }
        }
        wtAxis9Tab = segmentButton("9 ejes · brújula") {
            wtConfigAxis6 = false
            updateWtConfigUi()
        }.apply {
            textSize = 11f
            isSingleLine = true
        }
        wtAxis6Tab = segmentButton("6 ejes") {
            wtConfigAxis6 = true
            updateWtConfigUi()
        }.apply {
            textSize = 11f
            isSingleLine = true
        }
        wtAxisRow.addView(wtAxis9Tab, LinearLayout.LayoutParams(0, dp(36), 1f))
        wtAxisRow.addView(wtAxis6Tab, LinearLayout.LayoutParams(0, dp(36), 1f))
        sensorCard.addView(
            wtAxisRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            }
        )

        sensorCard.addView(text("Datos que emite", 10, muted).apply {
            setPadding(0, dp(10), 0, dp(2))
        })
        fun wtCheckBox(label: String, checked: Boolean): CheckBox = CheckBox(this).apply {
            text = label
            textSize = 12f
            setTextColor(ink)
            buttonTintList = ColorStateList.valueOf(lime)
            isChecked = checked
            minHeight = dp(36)
            minimumHeight = dp(36)
            setPadding(0, 0, 0, 0)
        }
        wtContentAccel = wtCheckBox("Aceleración", wtConfigContentMask and 0x01 != 0)
        wtContentGyro = wtCheckBox("Giroscopio", wtConfigContentMask and 0x02 != 0)
        wtContentAngle = wtCheckBox("Ángulos", wtConfigContentMask and 0x04 != 0)
        wtContentMag = wtCheckBox("Magnetómetro", wtConfigContentMask and 0x08 != 0)
        val wtChecksRow1 = row()
        wtChecksRow1.addView(wtContentAccel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        wtChecksRow1.addView(wtContentGyro, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sensorCard.addView(wtChecksRow1, topMargin(2))
        val wtChecksRow2 = row()
        wtChecksRow2.addView(wtContentAngle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        wtChecksRow2.addView(wtContentMag, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sensorCard.addView(wtChecksRow2)

        wtApplyButton = button("Aplicar al WT901", lime, background).apply {
            textSize = 13f
            setOnClickListener { applyWtConfigToSensor() }
        }
        sensorCard.addView(
            wtApplyButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(10) }
        )
        wtConfigStatus = text("Conecta el WT901 para aplicar cambios.", 10, muted).apply {
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        sensorCard.addView(wtConfigStatus)
        sensorCard.addView(text("Los cambios se guardan en la memoria del WT901. La frecuencia alta aumenta el consumo de batería.", 10, muted).apply {
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        })

        autoReconnectSwitch = settingsSwitch(autoReconnect) { checked ->
            autoReconnect = checked
            prefs.edit().putBoolean(KEY_AUTO_RECONNECT, checked).apply()
        }
        sensorCard.addView(
            switchRow(
                "Reconexión automática",
                "Recuerda el último sensor y reconecta al abrir la app o al volver desde el teléfono",
                autoReconnectSwitch
            ),
            topMargin(14)
        )
        filterSwitch = settingsSwitch(filterWitMotion) { checked ->
            filterWitMotion = checked
            prefs.edit().putBoolean(KEY_FILTER_WITMOTION, checked).apply()
        }
        sensorCard.addView(
            switchRow("Solo sensores WitMotion", "Oculta otros dispositivos BLE al buscar", filterSwitch),
            topMargin(10)
        )
        sensorSettingsContainer?.addView(sensorCard)
        // Restaura el estado real: Configuración puede construirse después de conectar el sensor.
        setSensorStatus(sensorStatusText, sensorStatusTextColor, sensorStatusPill, sensorStatusPillColor)
        setSensorButton(sensorButtonLabel, sensorButtonFilled)

        // --- GPS del teléfono ---
        sensorSettingsContainer?.addView(
            sectionLabel("GPS DEL TELÉFONO"),
            topMargin(22).apply { bottomMargin = dp(10) }
        )
        val gpsCard = card()
        gpsPermissionValue = text("Sin permiso de ubicación", 13, ink, true).apply { setPadding(0, dp(8), 0, 0) }
        gpsCard.addView(gpsPermissionValue)
        gpsProviderValue = text("Ubicación del sistema desactivada", 13, ink, true).apply { setPadding(0, dp(6), 0, 0) }
        gpsCard.addView(gpsProviderValue)
        gpsButton = button("Conceder permiso de ubicación", lime, background).apply {
            textSize = 13f
            minHeight = dp(46)
            minimumHeight = dp(46)
            setOnClickListener { onGpsButtonClick() }
        }
        gpsCard.addView(
            gpsButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(14) }
        )
        gpsFixValue = text("Sin posición todavía.", 10, muted, mono = true).apply {
            setPadding(0, dp(12), 0, 0)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        gpsCard.addView(gpsFixValue)
        liveGpsSwitch = settingsSwitch(liveGpsEnabled) { checked -> onLiveGpsToggled(checked) }
        gpsCard.addView(
            switchRow(
                "GPS en vivo sin grabar",
                "Actualiza velocidad y posición aunque no estés grabando (solo con la app abierta)",
                liveGpsSwitch
            ),
            topMargin(14)
        )
        gpsCard.addView(
            text(
                "El WT9011DCL-BT50 no tiene GPS: la ubicación y la velocidad salen del teléfono.",
                10, muted
            ).apply {
                setPadding(0, dp(12), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
        )
        sensorSettingsContainer?.addView(gpsCard, topMargin(10))
        content.addView(sensorSettingsContainer)

        // --- Evaluación del piloto ---
        val evalCard = card()
        evalCard.addView(
            text(
                "Umbrales usados para calificar la conducción al abrir una ruta guardada.",
                10, muted
            ).apply { setLineSpacing(dp(2).toFloat(), 1f) }
        )
        thresholdUpdaters.clear()
        val evalDefaults = EvalThresholds()
        val oneDecimal = { v: Float -> String.format(Locale.getDefault(), "%.1f", v) }
        addThresholdRow(evalCard, "Acelerada brusca", 1f, 5f, 0.5f,
            evalThresholds.accelHarshMs2, evalDefaults.accelHarshMs2,
            { "${oneDecimal(it)} m/s²" }) { evalThresholds = evalThresholds.copy(accelHarshMs2 = it) }
        addThresholdRow(evalCard, "Frenada brusca", 1.5f, 6f, 0.5f,
            evalThresholds.brakeHarshMs2, evalDefaults.brakeHarshMs2,
            { "${oneDecimal(it)} m/s²" }) { evalThresholds = evalThresholds.copy(brakeHarshMs2 = it) }
        addThresholdRow(evalCard, "Inclinación alta", 15f, 50f, 1f,
            evalThresholds.leanHighDeg, evalDefaults.leanHighDeg,
            { "${it.roundToInt()}°" }) { evalThresholds = evalThresholds.copy(leanHighDeg = it) }
        addThresholdRow(evalCard, "Velocidad mínima para inclinación", 5f, 40f, 5f,
            evalThresholds.leanMinSpeedKmh, evalDefaults.leanMinSpeedKmh,
            { "${it.roundToInt()} km/h" }) { evalThresholds = evalThresholds.copy(leanMinSpeedKmh = it) }
        addThresholdRow(evalCard, "Cambio brusco de inclinación", 20f, 100f, 5f,
            evalThresholds.leanRateDps, evalDefaults.leanRateDps,
            { "${it.roundToInt()} °/s" }) { evalThresholds = evalThresholds.copy(leanRateDps = it) }
        addThresholdRow(evalCard, "Límite de velocidad", 60f, 200f, 5f,
            evalThresholds.speedLimitKmh, evalDefaults.speedLimitKmh,
            { if (it >= 199.5f) "Sin límite" else "${it.roundToInt()} km/h" }) {
            evalThresholds = evalThresholds.copy(speedLimitKmh = it)
        }
        addThresholdRow(evalCard, "Vibración alta", 0.05f, 0.40f, 0.01f,
            evalThresholds.vibrationHighG, evalDefaults.vibrationHighG,
            { "${String.format(Locale.getDefault(), "%.2f", it)} g" }) {
            evalThresholds = evalThresholds.copy(vibrationHighG = it)
        }
        val resetButton = button("Restablecer valores", Color.TRANSPARENT, lime).apply {
            textSize = 13f
            background = pressable(Color.TRANSPARENT, 14, strokeColor = Color.rgb(62, 76, 88))
            setOnClickListener {
                evalThresholds = EvalThresholds()
                saveThresholds()
                thresholdUpdaters.forEach { it() }
                toast("Valores de evaluación restablecidos.")
            }
        }
        evalCard.addView(
            resetButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(14) }
        )
        evalSettingsContainer?.addView(evalCard, topMargin(14))
        content.addView(evalSettingsContainer)

        // --- Acerca de ---
        content.addView(sectionLabel("ACERCA DE"), topMargin(22).apply { bottomMargin = dp(10) })
        val aboutCard = card()
        aboutCard.addView(aboutRow("Versión", versionLabel()))
        aboutCard.addView(aboutRow("Sensor", "WT9011DCL-BT50"))
        aboutCard.addView(aboutRow("Perfil BLE", "FFE5 · FFE4 · FFE9"))
        aboutCard.addView(
            text(
                "Servicio FFE5, notificaciones FFE4 y escritura FFE9. Los datos son orientativos y dependen del montaje y calibración del sensor. No manipules el móvil mientras conduces.",
                10, muted
            ).apply {
                setPadding(0, dp(12), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
        )
        content.addView(aboutCard)
        setSettingsSection(settingsSection)
        updateSensorSourceUi()
        updateWtConfigUi()
        return content
    }

    private fun buildMetrics(content: LinearLayout) {
        val gaugeCard = card().apply { setPadding(0, dp(16), dp(14), dp(14)) }
        val metricsRow = row().apply { gravity = Gravity.TOP }

        // Columna vertical de PITCH en el filo izquierdo, desde arriba hasta el texto PITCH.
        pitchBar = PitchBarView(this)
        metricsRow.addView(pitchBar, LinearLayout.LayoutParams(dp(30), dp(214)))

        val mainCol = column()
        gauge = LeanGaugeView(this)
        gauge.setMaxLeanAngle(maxLeanAngleDeg)
        mainCol.addView(gauge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(196)))

        val angleRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
        pitchValue = statBlock(angleRow, "PITCH")
        angleRow.addView(View(this).apply { setBackgroundColor(divider) }, LinearLayout.LayoutParams(dp(1), dp(30)))

        val gpsBlock = statBlock(angleRow, "GPS")
        gpsBlock.textSize = 16f
        gpsBlock.setTextColor(muted)
        speedValue = gpsBlock

        zeroLevelButton = ImageView(this).apply {
            setImageResource(R.drawable.ic_level_zero)
            setColorFilter(lime)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Poner referencia de inclinación a 0"
            isClickable = true
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.rgb(21, 28, 34))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), stroke)
            }
            setOnClickListener { zeroLevel() }
        }
        angleRow.addView(
            zeroLevelButton,
            LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(4) }
        )

        mainCol.addView(angleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        metricsRow.addView(mainCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(2)
        })

        // Indicadores de origen de datos en la esquina superior derecha del medidor.
        val gaugeFrame = FrameLayout(this)
        gaugeFrame.addView(
            metricsRow,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        val sourceIcons = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.argb(150, 12, 16, 20))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.argb(90, 62, 76, 88))
            }
        }
        fun sourceIcon(resId: Int, description: String, source: Int): ImageView = ImageView(this).apply {
            setImageResource(resId)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = description
            isClickable = true
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { setSensorSource(source) }
        }
        sourceIconBle = sourceIcon(R.drawable.ic_bluetooth, "Origen WT901 BLE", SENSOR_SOURCE_BLE)
        sourceIconPhone = sourceIcon(R.drawable.ic_phone, "Origen sensores del teléfono", SENSOR_SOURCE_PHONE)
        sourceIcons.addView(sourceIconBle, LinearLayout.LayoutParams(dp(28), dp(28)))
        sourceIcons.addView(sourceIconPhone, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(2) })
        gaugeFrame.addView(
            sourceIcons,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            )
        )
        gaugeCard.addView(
            gaugeFrame,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        content.addView(gaugeCard)

        // Brújula circular en su propia tarjeta, flanqueada por RUTAS y VER.
        val compassCard = card().apply { setPadding(0, 0, 0, 0) }
        compassDial = CompassDialView(this)
        compassCard.addView(
            compassDial,
            LinearLayout.LayoutParams(dp(196), dp(196))
        )
        val compassRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        compassRow.addView(
            navPill("Rutas", R.drawable.ic_routes, 10) { showScreen(SCREEN_ROUTES) },
            LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginEnd = dp(4) }
        )
        compassRow.addView(compassCard, LinearLayout.LayoutParams(dp(196), dp(196)))
        compassRow.addView(
            navPill("Ver", R.drawable.ic_view, 10) { showScreen(SCREEN_VIEW) },
            LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(4) }
        )
        content.addView(
            compassRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        )
    }


    private fun buildDock(): LinearLayout {
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(24, 32, 40), Color.rgb(15, 20, 26))
            ).apply {
                val r = dp(24).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(dp(1), Color.rgb(36, 46, 56))
            }
            elevation = dp(10).toFloat()
        }
        val info = column()
        timerValue = text("00:00", 17, ink, true).apply {
            gravity = Gravity.CENTER
            fontFeatureSettings = "tnum"
        }
        timerRing = FrameLayout(this).apply {
            background = timerRingDrawable(secondary)
            addView(
                timerValue,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
        }
        info.addView(timerRing, LinearLayout.LayoutParams(dp(106), dp(44)))
        dock.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        rideButton = button("Guardar Ruta", lime, background).apply {
            textSize = 14f
            setOnClickListener { onRideButtonClick() }
        }
        dock.addView(rideButton, LinearLayout.LayoutParams(dp(150), dp(54)))
        return dock
    }

    /**
     * Actualiza el estado del sensor en Configuración, el punto del engranaje y el aviso de Inicio.
     * `pill` identifica el estado interno: SENSOR ACTIVO, BUSCANDO, CONECTANDO, RECONECTANDO,
     * ACTIVANDO, CONECTADO, ERROR, SIN CANAL o SIN SENSOR.
     */
    private fun setSensorStatus(text: String, color: Int, pill: String, pillColor: Int) {
        sensorStatusText = text
        sensorStatusTextColor = color
        sensorStatusPill = pill
        sensorStatusPillColor = pillColor
        if (::connectionValue.isInitialized) {
            connectionValue.text = text
            connectionValue.setTextColor(color)
        }
        val dotColor = when (pill) {
            "SENSOR ACTIVO" -> lime
            "SENSOR MÓVIL" -> cyan
            "BUSCANDO", "CONECTANDO", "RECONECTANDO", "ACTIVANDO", "CONECTADO" -> warning
            "ERROR", "SIN CANAL" -> danger
            else -> secondary
        }
        if (::homeSensorNotice.isInitialized) {
            // El aviso de Inicio solo aparece si no hay enlace activo con el sensor y el origen es BLE.
            val active = pill == "SENSOR ACTIVO" || channelActive
            val phoneSelected = sensorSource == SENSOR_SOURCE_PHONE
            homeSensorNotice.visibility = if (active || phoneSelected) View.GONE else View.VISIBLE
            if (!active && !phoneSelected) {
                val idle = pill == "SIN SENSOR" || pill == "ERROR" || pill == "SIN CANAL"
                homeNoticeValue.text = if (idle) "Sensor inercial sin conectar · Configurar ›"
                else "Sensor inercial: $text · Configurar ›"
                homeNoticeDot.background = circle(
                    when {
                        pill == "ERROR" || pill == "SIN CANAL" -> danger
                        idle -> secondary
                        else -> warning
                    }
                )
            }
        }
        updateConnectedDeviceLabel()
        updateDisconnectVisibility()
        updateWtConfigUi()
        if (currentScreen == SCREEN_VIEW && viewMode == VIEW_MODE_TEXT) refreshTextView()
    }

    private fun setSensorButton(label: String, filled: Boolean = true) {
        sensorButtonLabel = label
        sensorButtonFilled = filled
        if (!::sensorButton.isInitialized) return
        sensorButton.text = label
        if (filled) {
            sensorButton.background = pressable(lime, 14)
            sensorButton.setTextColor(background)
        } else {
            sensorButton.background = pressable(Color.TRANSPARENT, 14, strokeColor = Color.rgb(62, 76, 88))
            sensorButton.setTextColor(lime)
        }
        updateDisconnectVisibility()
    }

    private fun connectedDeviceLabel(): String {
        val name = connectedDeviceName
        val address = connectedDeviceAddress
        return when {
            address.isNullOrBlank() -> "Ninguno"
            name.isNullOrBlank() -> address
            else -> "$name · $address"
        }
    }

    private fun updateConnectedDeviceLabel() {
        if (!::connectedDeviceValue.isInitialized) return
        connectedDeviceValue.text = when {
            bluetoothGatt != null || channelActive -> connectedDeviceLabel()
            phoneSensorsActive -> "Teléfono · sensores internos"
            else -> "Ninguno"
        }
    }

    private fun updateDisconnectVisibility() {
        if (!::disconnectButton.isInitialized) return
        if (sensorSource == SENSOR_SOURCE_PHONE) {
            disconnectButton.visibility = View.GONE
            return
        }
        disconnectButton.visibility = if (bluetoothGatt != null || channelActive) View.VISIBLE else View.GONE
    }

    private fun disconnectSensor() {
        cancelAutoReconnect()
        handler.removeCallbacks(connectionTimeout)
        closeGatt()
        setSensorStatus("Desconectado", secondary, "SIN SENSOR", secondary)
        setSensorButton("Conectar sensor")
        toast("Sensor desconectado.")
    }

    // ---------------------------------------------------------------------------------------------
    // Navegación entre pantallas
    // ---------------------------------------------------------------------------------------------

    private fun showScreen(screen: Int, animate: Boolean = true) {
        val previousScreen = currentScreen
        currentScreen = screen
        ensureScreen(screen)
        if (screen == SCREEN_VIEW && previousScreen != SCREEN_VIEW) {
            // Entrar en Ver empieza con las gráficas limpias y siguiendo el reloj.
            liveChartsPaused = false
            resetChartStream()
            liveChartBindings.forEach { it.chart.resumeLive() }
            updatePauseButton()
        } else if (previousScreen == SCREEN_VIEW && screen != SCREEN_VIEW) {
            // Al salir se abandona la pausa para que la próxima visita arranque en directo.
            liveChartsPaused = false
            liveChartBindings.forEach { it.chart.resumeLive() }
            updatePauseButton()
        }
        if (::bottomDock.isInitialized) {
            bottomDock.visibility = if (screen == SCREEN_HOME) View.VISIBLE else View.GONE
        }
        if (::homeScroll.isInitialized) {
            homeScroll.visibility = if (screen == SCREEN_HOME) View.VISIBLE else View.GONE
            if (::viewScroll.isInitialized) viewScroll.visibility = if (screen == SCREEN_VIEW) View.VISIBLE else View.GONE
            if (::settingsScroll.isInitialized) settingsScroll.visibility = if (screen == SCREEN_SETTINGS) View.VISIBLE else View.GONE
            if (::routesScroll.isInitialized) routesScroll.visibility = if (screen == SCREEN_ROUTES) View.VISIBLE else View.GONE
            if (::analysisScroll.isInitialized) analysisScroll.visibility = if (screen == SCREEN_ANALYSIS) View.VISIBLE else View.GONE
            val target = when (screen) {
                SCREEN_VIEW -> viewScroll
                SCREEN_SETTINGS -> settingsScroll
                SCREEN_ROUTES -> routesScroll
                SCREEN_ANALYSIS -> analysisScroll
                else -> homeScroll
            }
            if (animate) {
                target.alpha = 0f
                target.animate().alpha(1f).setDuration(180L).start()
            } else {
                target.animate().cancel()
                target.alpha = 1f
            }
        }
        when (screen) {
            SCREEN_HOME -> refreshMetrics()
            SCREEN_VIEW -> updateViewScreen()
            SCREEN_SETTINGS -> updateSettingsScreen()
            SCREEN_ROUTES -> refreshRoutesScreen()
        }
        updateSamplerState()
        if (isRecording) startTimerTicker() else handler.removeCallbacks(timerTick)
    }

    private fun updateSettingsScreen() {
        updateGpsSection()
        updateRxDebugText()
        updateConnectedDeviceLabel()
        updateDisconnectVisibility()
        updateWtConfigUi()
    }

    private fun backButton(onClick: () -> Unit): FrameLayout = FrameLayout(this).apply {
        isClickable = true
        contentDescription = "Volver"
        background = pressable(Color.rgb(21, 28, 34), 100, strokeColor = Color.rgb(43, 53, 62))
        setOnClickListener { onClick() }
        addView(
            ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_arrow_back)
                imageTintList = ColorStateList.valueOf(this@MainActivity.ink)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
        )
    }

    private fun segmentButton(label: String, onClick: () -> Unit): TextView =
        text(label, 13, secondary, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun setViewMode(mode: Int) {
        val previousMode = viewMode
        viewMode = mode
        if (!::chartsContainer.isInitialized) return
        chartsContainer.visibility = if (mode == VIEW_MODE_CHART) View.VISIBLE else View.GONE
        textContainer.visibility = if (mode == VIEW_MODE_TEXT) View.VISIBLE else View.GONE
        styleSegment(chartModeButton, mode == VIEW_MODE_CHART)
        styleSegment(textModeButton, mode == VIEW_MODE_TEXT)
        if (mode == VIEW_MODE_TEXT) {
            refreshTextView()
        } else if (previousMode != VIEW_MODE_CHART && !liveChartsPaused) {
            // Volver a Gráficas limpia los buffers para no arrastrar el hueco del modo Texto.
            resetChartStream()
        }
        updateSamplerState()
    }

    private fun styleSegment(view: TextView, active: Boolean) {
        if (active) {
            view.background = pressable(
                Color.argb(42, 190, 245, 75), 12, strokeColor = Color.argb(120, 190, 245, 75)
            )
            view.setTextColor(lime)
        } else {
            view.background = pressable(Color.TRANSPARENT, 12)
            view.setTextColor(secondary)
        }
    }

    private fun updateWtConfigUi() {
        if (::wtApplyButton.isInitialized) {
            wtRateChips.forEach { (hz, chip) -> styleSegment(chip, hz == wtConfigRateHz) }
            if (::wtAxis9Tab.isInitialized) styleSegment(wtAxis9Tab, !wtConfigAxis6)
            if (::wtAxis6Tab.isInitialized) styleSegment(wtAxis6Tab, wtConfigAxis6)
            val connected = channelActive && bluetoothGatt != null && sensorWriteChar != null
            val canApply = connected && !sensorConfigInProgress
            wtApplyButton.isEnabled = canApply
            wtApplyButton.alpha = if (canApply) 1f else 0.4f
        }
        if (::wtConfigStatus.isInitialized && !sensorConfigInProgress) {
            val connected = channelActive && bluetoothGatt != null && sensorWriteChar != null
            when {
                !connected -> wtConfigStatus.text = "Conecta el WT901 para aplicar cambios."
                wtConfigStatus.text == "Conecta el WT901 para aplicar cambios." ->
                    wtConfigStatus.text = "WT901 conectado. Elige los parámetros y pulsa Aplicar."
            }
        }
    }

    private fun applyWtConfigToSensor() {
        if (isRecording) {
            toast("Detén la grabación antes de cambiar parámetros del sensor.")
            return
        }
        val gatt = bluetoothGatt
        val characteristic = sensorWriteChar
        if (!channelActive || gatt == null || characteristic == null) {
            toast("Conecta el WT901 para aplicar la configuración.")
            return
        }
        if (sensorConfigInProgress) return
        var content = 0
        if (wtContentAccel.isChecked) content = content or 0x01
        if (wtContentGyro.isChecked) content = content or 0x02
        if (wtContentAngle.isChecked) content = content or 0x04
        if (wtContentMag.isChecked) content = content or 0x08
        if (content == 0) {
            toast("Selecciona al menos un dato de salida.")
            return
        }
        val rateCode = when (wtConfigRateHz) {
            50 -> 0x08
            20 -> 0x07
            else -> 0x06
        }
        val axisCode = if (wtConfigAxis6) 0x01 else 0x00
        prefs.edit()
            .putInt(KEY_WT_RATE_HZ, wtConfigRateHz)
            .putBoolean(KEY_WT_AXIS6, wtConfigAxis6)
            .putInt(KEY_WT_CONTENT, content)
            .apply()
        wtConfigContentMask = content
        sensorConfigGeneration++
        val generation = sensorConfigGeneration
        sensorConfigQueue.clear()
        sensorConfigQueue.add(WT_UNLOCK)
        sensorConfigQueue.add(wtRegisterCommand(0x24, axisCode))
        sensorConfigQueue.add(wtRegisterCommand(0x03, rateCode))
        sensorConfigQueue.add(wtRegisterCommand(0x02, content))
        sensorConfigQueue.add(WT_SAVE)
        sensorConfigInProgress = true
        if (::wtConfigStatus.isInitialized) {
            wtConfigStatus.text = "Aplicando al WT901: ${wtConfigRateHz} Hz · ${if (wtConfigAxis6) "6" else "9"} ejes ..."
        }
        updateWtConfigUi()
        pumpSensorConfig(generation)
    }

    private fun pumpSensorConfig(generation: Int) {
        if (generation != sensorConfigGeneration) return
        val gatt = bluetoothGatt
        val characteristic = sensorWriteChar
        if (!channelActive || gatt == null || characteristic == null) {
            sensorConfigQueue.clear()
            sensorConfigInProgress = false
            updateWtConfigUi()
            return
        }
        val next = sensorConfigQueue.pollFirst()
        if (next == null) {
            sensorConfigInProgress = false
            if (::wtConfigStatus.isInitialized) {
                wtConfigStatus.text = "Configuración enviada y guardada en el WT901 ($wtConfigRateHz Hz)."
            }
            updateWtConfigUi()
            return
        }
        if (!writeSensorCommand(gatt, characteristic, next)) {
            sensorConfigQueue.clear()
            sensorConfigInProgress = false
            if (::wtConfigStatus.isInitialized) wtConfigStatus.text = "No se pudo escribir en el sensor WT901."
            updateWtConfigUi()
            return
        }
        handler.postDelayed({ pumpSensorConfig(generation) }, WT_CMD_GAP_MS)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeSensorCommand(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray
    ): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                bytes,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            characteristic.value = bytes
            gatt.writeCharacteristic(characteristic)
        }
    } catch (_: SecurityException) {
        false
    }

    /** Cambia el origen de datos IMU solo por elección explícita (iconos de Inicio o Configuración → SENSOR). */
    private fun setSensorSource(source: Int) {
        if (source == sensorSource) return
        if (isRecording) {
            toast("Detén la grabación antes de cambiar el origen de datos.")
            return
        }
        // Cada fuente guarda su propia nivelación: la del WT901 no debe desplazar al teléfono.
        persistOffsetsForSource()
        sensorSource = source
        loadOffsetsForSource()
        prefs.edit().putString(KEY_SENSOR_SOURCE, if (source == SENSOR_SOURCE_PHONE) "phone" else "ble").apply()
        if (source == SENSOR_SOURCE_PHONE) {
            if (isScanning) {
                stopScan()
                setSensorButton("Conectar sensor")
            }
            cancelAutoReconnect()
            closeGatt()
            startPhoneSensors()
            if (phoneSensorsActive) {
                showPhoneFallbackStatus()
            } else {
                setSensorStatus("Sensores del teléfono no disponibles", warning, "ERROR", warning)
                setSensorButton("Conectar sensor")
                updateConnectedDeviceLabel()
                updateDisconnectVisibility()
            }
        } else {
            stopPhoneSensors()
            resetImuStreamState()
            setSensorStatus("Desconectado", secondary, "SIN SENSOR", secondary)
            setSensorButton("Conectar sensor")
            updateConnectedDeviceLabel()
            updateDisconnectVisibility()
            startSourceReconnect()
        }
        updateSensorSourceUi()
    }

    private fun updateSensorSourceUi() {
        if (::sensorSourceBleTab.isInitialized) {
            styleSegment(sensorSourceBleTab, sensorSource == SENSOR_SOURCE_BLE)
        }
        if (::sensorSourcePhoneTab.isInitialized) {
            styleSegment(sensorSourcePhoneTab, sensorSource == SENSOR_SOURCE_PHONE)
        }
        val phone = sensorSource == SENSOR_SOURCE_PHONE
        if (::sourceIconBle.isInitialized) {
            sourceIconBle.setColorFilter(if (phone) muted else lime)
        }
        if (::sourceIconPhone.isInitialized) {
            sourceIconPhone.setColorFilter(if (phone) lime else muted)
        }
        if (::sensorButton.isInitialized) {
            sensorButton.visibility = if (phone) View.GONE else View.VISIBLE
        }
        if (::disconnectButton.isInitialized) {
            if (phone) disconnectButton.visibility = View.GONE else updateDisconnectVisibility()
        }
        if (::autoReconnectSwitch.isInitialized) {
            (autoReconnectSwitch.parent as? View)?.visibility = if (phone) View.GONE else View.VISIBLE
        }
        if (::filterSwitch.isInitialized) {
            (filterSwitch.parent as? View)?.visibility = if (phone) View.GONE else View.VISIBLE
        }
        if (::phoneMountBlock.isInitialized) {
            phoneMountBlock.visibility = if (phone) View.VISIBLE else View.GONE
        }
        updatePhoneMountUi()
    }

    /** Muestra solo el submenú seleccionado dentro de Configuración. */
    private fun setSettingsSection(section: Int) {
        settingsSection = section
        riderSettingsContainer?.visibility = if (section == SETTINGS_SECTION_RIDER) View.VISIBLE else View.GONE
        sensorSettingsContainer?.visibility = if (section == SETTINGS_SECTION_SENSOR) View.VISIBLE else View.GONE
        evalSettingsContainer?.visibility = if (section == SETTINGS_SECTION_EVAL) View.VISIBLE else View.GONE
        settingsTabButtons.forEachIndexed { index, button -> styleSegment(button, index == section) }
        if (::settingsScroll.isInitialized) settingsScroll.post { settingsScroll.scrollTo(0, 0) }
    }

    private fun setChartWindow(seconds: Int) {
        chartWindowSeconds = seconds
        for (binding in liveChartBindings) binding.chart.windowSeconds = seconds
        windowButtons.forEach { chip ->
            val active = (chip.tag as? Int) == seconds
            chip.background = if (active) {
                pressable(Color.argb(42, 190, 245, 75), 100, Color.argb(120, 190, 245, 75))
            } else {
                pressable(Color.rgb(21, 28, 34), 100, Color.rgb(43, 53, 62))
            }
            chip.setTextColor(if (active) lime else secondary)
        }
    }

    /** Añade una muestra (20 Hz) a cada gráfica visible con los valores actuales. */
    private fun sampleLiveCharts(time: Long) {
        val imuOnline = liveImuOnline()
        chartSmoothRoll = smoothChartAngle(chartSmoothRoll, if (imuOnline) roll else Float.NaN)
        chartSmoothPitch = smoothChartAngle(chartSmoothPitch, if (imuOnline) pitch else Float.NaN)
        val speed = currentSpeedKmh()
        val lateral = if (imuOnline) liveLateralG else Float.NaN
        val vibration = if (imuOnline) liveVibrationG else Float.NaN
        val accel = if (imuOnline) liveAccelG else Float.NaN
        val gyro = if (imuOnline) gz else Float.NaN
        for (binding in liveChartBindings) {
            if (binding.card.visibility != View.VISIBLE) continue
            val values: List<Float> = when (binding.id) {
                LiveChart.INCLINATION -> listOf(chartSmoothRoll, chartSmoothPitch)
                LiveChart.SPEED -> listOf(speed)
                LiveChart.LATERAL -> listOf(lateral)
                LiveChart.VIBRATION -> listOf(vibration)
                LiveChart.ACCEL -> listOf(accel)
                LiveChart.GYRO -> listOf(gyro)
            }
            binding.chart.addSample(time, values, invalidate = false)
        }
    }

    /** True si la fuente IMU activa (WT901 o sensores del teléfono) está enlazada. */
    private fun liveImuOnline(): Boolean =
        if (sensorSource == SENSOR_SOURCE_PHONE) phoneSensorsActive else channelActive

    /** Suavizado exponencial solo para el trazo de inclinación; NaN reinicia el filtro. */
    private fun smoothChartAngle(previous: Float, raw: Float): Float {
        if (!raw.isFinite()) return Float.NaN
        return if (previous.isFinite()) previous + (raw - previous) * CHART_SMOOTH_ALPHA else raw
    }

    /** Repinta las gráficas visibles tras acumular muestras sin invalidar en cada una. */
    private fun invalidateLiveCharts() {
        for (binding in liveChartBindings) {
            if (binding.card.visibility == View.VISIBLE) binding.chart.invalidate()
        }
    }

    /** Vacía los buffers de las gráficas y reinicia el suavizado de dibujo. */
    private fun resetChartStream() {
        liveChartBindings.forEach { it.chart.clear() }
        chartSmoothRoll = Float.NaN
        chartSmoothPitch = Float.NaN
        samplerTicks = 0
    }

    /** Pausa manual: congela todas las gráficas en el mismo instante y detiene el muestreo. */
    private fun pauseLiveChartsFromUser() {
        if (liveChartsPaused || liveChartBindings.isEmpty()) return
        liveChartsPaused = true
        stopSampler()
        val now = SystemClock.elapsedRealtime()
        liveChartBindings.forEach { it.chart.pauseLive(now) }
        updatePauseButton()
        invalidateLiveCharts()
    }

    private fun resumeLiveChartsFromUser() {
        if (!liveChartsPaused) return
        liveChartsPaused = false
        resumeChartsAndSampler()
    }

    private fun toggleLiveChartsPaused() {
        if (liveChartsPaused) resumeLiveChartsFromUser() else pauseLiveChartsFromUser()
    }

    /** Reanuda el muestreo tras una pausa, limpiando los buffers para no arrastrar el hueco. */
    private fun resumeChartsAndSampler() {
        resetChartStream()
        liveChartBindings.forEach { it.chart.resumeLive() }
        updatePauseButton()
        updateSamplerState()
        updateViewScreen()
    }

    /**
     * Un gesto sobre una gráfica (arrastrar, pellizcar o doble toque) congela o reanuda todas a la
     * vez: si la pausa fuese solo visual, las demás dejarían de recibir muestras y quedarían obsoletas.
     */
    private fun onLiveChartInteraction(frozen: Boolean) {
        if (frozen) {
            if (liveChartsPaused) return
            liveChartsPaused = true
            stopSampler()
            val now = SystemClock.elapsedRealtime()
            liveChartBindings.forEach { it.chart.pauseLive(now) }
            updatePauseButton()
        } else if (liveChartsPaused) {
            liveChartsPaused = false
            resumeChartsAndSampler()
        }
    }

    /** Refleja el estado de pausa en el botón Pausar / Reanudar sin recrear fondos en cada refresco. */
    private fun updatePauseButton() {
        if (!::chartPauseButton.isInitialized) return
        val target = if (liveChartsPaused) "Reanudar" else "Pausar"
        if (chartPauseButton.text.toString() == target) return
        chartPauseButton.text = target
        if (liveChartsPaused) {
            chartPauseButton.setTextColor(lime)
            chartPauseButton.background = pressable(
                Color.argb(42, 190, 245, 75), 100, Color.argb(120, 190, 245, 75)
            )
        } else {
            chartPauseButton.setTextColor(secondary)
            chartPauseButton.background = pressable(Color.rgb(21, 28, 34), 100, Color.rgb(43, 53, 62))
        }
    }

    /** Lee de preferencias las gráficas activas; si no hay ninguna válida, usa las cuatro principales. */
    private fun loadVisibleLiveCharts() {
        activeLiveCharts.clear()
        val saved = prefs.getString(KEY_VIEW_CHARTS, DEFAULT_VIEW_CHARTS).orEmpty()
        val ids = saved.split(',').map { it.trim() }.toSet()
        for (chart in LiveChart.entries) {
            if (chart.id in ids) activeLiveCharts.add(chart.id)
        }
        if (activeLiveCharts.isEmpty()) {
            val defaults = DEFAULT_VIEW_CHARTS.split(',').toSet()
            for (chart in LiveChart.entries) {
                if (chart.id in defaults) activeLiveCharts.add(chart.id)
            }
        }
    }

    /** Muestra u oculta cada tarjeta según las gráficas activas; opcionalmente limpia las recién activadas. */
    private fun applyLiveChartVisibility(clearNewlyShown: Boolean) {
        for (binding in liveChartBindings) {
            val show = binding.id.id in activeLiveCharts
            if (show && clearNewlyShown && binding.card.visibility != View.VISIBLE) binding.chart.clear()
            binding.card.visibility = if (show) View.VISIBLE else View.GONE
        }
    }

    private fun applySelectedLiveCharts(selected: Set<String>) {
        activeLiveCharts.clear()
        for (chart in LiveChart.entries) {
            if (chart.id in selected) activeLiveCharts.add(chart.id)
        }
        prefs.edit().putString(KEY_VIEW_CHARTS, activeLiveCharts.joinToString(",")).apply()
        applyLiveChartVisibility(clearNewlyShown = true)
        updateViewScreen()
    }

    /** Diálogo para elegir qué gráficas se muestran en «Ver → Gráficas». */
    private fun showLiveChartPicker() {
        val entries = LiveChart.entries
        val labels = entries.map { it.label }.toTypedArray()
        val selected = activeLiveCharts.toMutableSet()
        val checked = BooleanArray(entries.size) { entries[it].id in activeLiveCharts }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Gráficas visibles")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                val id = entries[which].id
                if (isChecked) selected.add(id) else selected.remove(id)
            }
            .setPositiveButton("Aplicar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (selected.isEmpty()) {
                    toast("Mantén al menos una gráfica activa.")
                    return@setOnClickListener
                }
                applySelectedLiveCharts(selected)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /** Actualiza las líneas de referencia: inclinación máxima del rider y umbral de vibración. */
    private fun updateLiveChartReferences() {
        if (liveChartBindings.isEmpty()) return
        val lean = maxLeanAngleDeg
        val leanText = if (lean % 1f == 0f) lean.toInt().toString() else String.format(Locale.US, "%.1f", lean)
        val leanColor = Color.argb(190, 255, 190, 80)
        val vibration = evalThresholds.vibrationHighG
        val vibrationText = String.format(Locale.getDefault(), "%.2f", vibration)
        for (binding in liveChartBindings) {
            when (binding.id) {
                LiveChart.INCLINATION -> binding.chart.referenceLines = listOf(
                    TimeSeriesChartView.ReferenceLine(lean, leanColor, "máx +$leanText°"),
                    TimeSeriesChartView.ReferenceLine(-lean, leanColor, "máx -$leanText°")
                )
                LiveChart.VIBRATION -> binding.chart.referenceLines = listOf(
                    TimeSeriesChartView.ReferenceLine(vibration, warning, "umbral $vibrationText g")
                )
                else -> binding.chart.referenceLines = emptyList()
            }
        }
    }

    /** Texto con color por serie para la línea de valor actual de las tarjetas. */
    private fun coloredSeriesText(vararg parts: Pair<String, Int>): CharSequence {
        val builder = SpannableStringBuilder()
        for ((value, color) in parts) {
            val start = builder.length
            builder.append(value)
            builder.setSpan(ForegroundColorSpan(color), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return builder
    }

    private fun mutedLabel(value: String): CharSequence =
        SpannableStringBuilder(value).apply {
            setSpan(ForegroundColorSpan(muted), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    /** Texto de la gráfica cuando aún no hay datos dibujables (sin sensor, sin GPS...). */
    private fun refreshLiveChartHints(imuOnline: Boolean) {
        for (binding in liveChartBindings) {
            val hint = when (binding.id) {
                LiveChart.SPEED -> when {
                    !hasLocationPermission() -> "Sin permiso de ubicación"
                    !isGpsProviderEnabled() -> "GPS desactivado"
                    else -> "Sin señal GPS"
                }
                else -> if (imuOnline) "Esperando datos…" else "Esperando sensor…"
            }
            if (binding.chart.emptyText != hint) binding.chart.emptyText = hint
        }
    }

    /** Valores actuales de cada tarjeta, con color por serie y el máximo visible en velocidad. */
    private fun updateLiveChartValues(imuOnline: Boolean) {
        for (binding in liveChartBindings) {
            if (binding.card.visibility != View.VISIBLE) continue
            binding.value.text = when (binding.id) {
                LiveChart.INCLINATION -> if (!imuOnline) {
                    mutedLabel("—")
                } else {
                    coloredSeriesText(
                        "Roll ${formatAngle(roll)}" to lime,
                        " · Pitch ${formatAngle(pitch)}" to cyan
                    )
                }
                LiveChart.SPEED -> {
                    val speed = currentSpeedKmh()
                    if (speed.isNaN()) {
                        mutedLabel("—")
                    } else {
                        val max = binding.chart.windowStats()?.maxValue
                        val main = String.format(Locale.getDefault(), "%.1f km/h", speed)
                        val extra = if (max != null && max.isFinite() && max > 0.05f) {
                            String.format(Locale.getDefault(), " · máx %.0f", max)
                        } else ""
                        coloredSeriesText(main to lime, extra to secondary)
                    }
                }
                LiveChart.LATERAL -> {
                    val lateral = liveLateralG
                    if (!imuOnline || !lateral.isFinite()) {
                        mutedLabel("—")
                    } else {
                        val valueText = String.format(Locale.getDefault(), "%+.2f g", lateral)
                        coloredSeriesText(valueText to violet)
                    }
                }
                LiveChart.VIBRATION -> {
                    val vibration = liveVibrationG
                    if (!imuOnline || !vibration.isFinite()) {
                        mutedLabel("—")
                    } else {
                        val valueText = String.format(Locale.getDefault(), "%.3f g", vibration)
                        val limitText = String.format(Locale.getDefault(), " · umbral %.2f g", evalThresholds.vibrationHighG)
                        coloredSeriesText(valueText to warning, limitText to muted)
                    }
                }
                LiveChart.ACCEL -> {
                    val accel = liveAccelG
                    if (!imuOnline || !accel.isFinite()) {
                        mutedLabel("—")
                    } else {
                        val valueText = String.format(Locale.getDefault(), "%.2f g", accel)
                        coloredSeriesText(valueText to cyan)
                    }
                }
                LiveChart.GYRO -> {
                    val gyro = gz
                    if (!imuOnline || !gyro.isFinite()) {
                        mutedLabel("—")
                    } else {
                        val valueText = String.format(Locale.getDefault(), "%+.0f °/s", gyro)
                        coloredSeriesText(valueText to lime)
                    }
                }
            }
        }
    }

    /** Actualiza los valores actuales de las tarjetas de gráficas y, si toca, la tabla de texto. */
    private fun updateViewScreen() {
        if (currentScreen != SCREEN_VIEW) return
        if (liveChartBindings.isEmpty()) return
        val imuOnline = liveImuOnline()
        refreshLiveChartHints(imuOnline)
        updateLiveChartValues(imuOnline)
        updatePauseButton()
        if (viewMode == VIEW_MODE_TEXT) refreshTextView()
    }

    /** Construye la tabla de texto monoespaciada con todas las lecturas. */
    private fun refreshTextView() {
        if (!::viewTextValue.isInitialized) return
        val kb = String.format(Locale.US, "%.1f", rxByteCount / 1024f)
        val phoneLinked = phoneSensorsActive && !channelActive
        val estado = when {
            channelActive -> "Conectado"
            bluetoothGatt != null -> "Conectando…"
            phoneLinked -> "Sensores del teléfono"
            else -> "Desconectado"
        }
        val deviceLinked = bluetoothGatt != null || channelActive
        val deviceName = when {
            deviceLinked -> connectedDeviceName?.takeIf { it.isNotBlank() } ?: "—"
            phoneLinked -> "Teléfono"
            else -> "—"
        }
        val deviceAddress = if (deviceLinked) connectedDeviceAddress?.takeIf { it.isNotBlank() } ?: "—" else "—"
        val fresh = gpsFixFresh()
        val fix = if (latestGps.isEmpty()) "—" else latestGps.replace("\n", ", ")
        val acc = if (fresh && latestAccuracy >= 0f) String.format(Locale.US, "± %.0f m", latestAccuracy) else "—"
        val speedKmh = currentSpeedKmh()
        val speed = if (speedKmh.isNaN()) "—" else String.format(Locale.US, "%.1f km/h", speedKmh)
        val pressure = if (pressurePa < 0) "—" else "$pressurePa Pa"
        viewTextValue.text = buildString {
            appendLine("SENSOR")
            appendLine("  Estado      $estado")
            appendLine("  Nombre      $deviceName")
            appendLine("  MAC         $deviceAddress")
            appendLine("  BLE RX      $rxNotificationCount notif · $kb KB")
            appendLine("  Tramas      $decodedFrameCount")
            appendLine()
            appendLine("INCLINACIÓN")
            appendLine("  Roll        ${formatAngle(roll)}")
            appendLine("  Pitch       ${formatAngle(pitch)}")
            appendLine("  Brújula     ${formatHeading(magneticHeadingDeg())}")
            appendLine()
            appendLine("ACELERACIÓN (g)")
            appendLine("  X ${formatFixed(ax, 2).padStart(8)}   Y ${formatFixed(ay, 2).padStart(8)}   Z ${formatFixed(az, 2).padStart(8)}")
            appendLine()
            appendLine("GIROSCOPIO (°/s)")
            appendLine("  X ${formatFixed(gx, 1).padStart(8)}   Y ${formatFixed(gy, 1).padStart(8)}   Z ${formatFixed(gz, 1).padStart(8)}")
            appendLine()
            appendLine("GPS (TELÉFONO)")
            appendLine("  Velocidad   $speed")
            appendLine("  Posición    $fix")
            appendLine("  Precisión   $acc")
            appendLine()
            appendLine("MAGNÉTICO (LSB)")
            appendLine("  X ${format(mx).padStart(8)}   Y ${format(my).padStart(8)}   Z ${format(mz).padStart(8)}")
            appendLine()
            appendLine("CUATERNIÓN")
            appendLine("  ${format(q0)}  ${format(q1)}  ${format(q2)}  ${format(q3)}")
            appendLine()
            appendLine("AMBIENTE")
            appendLine("  Temperatura ${if (temperature.isNaN()) "—" else "${format(temperature)} °C"}   Batería ${if (batteryV.isNaN()) "—" else "${format(batteryV)} V"}")
            appendLine("  Presión     $pressure   Altura ${format(barometricHeightM)} m")
            appendLine("  Firmware    ${if (firmwareVersion < 0) "—" else firmwareVersion.toString()}   Chip $chipTime")
            appendLine("  Puertos     ${portText(ports[0])}/${portText(ports[1])}/${portText(ports[2])}/${portText(ports[3])}")
            appendLine()
            appendLine("TRAMA")
            appendLine("  $latestRawPacket")
        }.trimEnd()
    }

    // ---------------------------------------------------------------------------------------------
    // GPS del teléfono y reconexión automática
    // ---------------------------------------------------------------------------------------------

    private fun hasLocationPermission(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun isGpsProviderEnabled(): Boolean = try {
        locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
    } catch (_: Exception) {
        false
    }

    private fun openLocationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (_: Exception) {
            toast("Abre los ajustes de ubicación del móvil.")
        }
    }

    private fun onGpsButtonClick() {
        when {
            !hasLocationPermission() -> ensurePermissions(ACTION_GPS)
            !isGpsProviderEnabled() -> openLocationSettings()
            else -> toast("La ubicación del sistema ya está activa.")
        }
    }

    private fun onLiveGpsToggled(checked: Boolean) {
        liveGpsEnabled = checked
        prefs.edit().putBoolean(KEY_LIVE_GPS, checked).apply()
        if (checked) {
            if (!hasLocationPermission()) {
                pendingAction = ACTION_LIVE_GPS
                requestPermissions(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ),
                    PERMISSIONS_REQUEST
                )
            } else {
                startLiveGps()
                updateGpsSection()
            }
        } else {
            stopLiveGps()
            if (!isRecording) clearGpsState()
            updateGpsSection()
            refreshMetrics()
        }
    }

    private fun setLiveGpsSwitchChecked(checked: Boolean) {
        if (!::liveGpsSwitch.isInitialized) return
        liveGpsSwitch.setOnCheckedChangeListener(null)
        liveGpsSwitch.isChecked = checked
        liveGpsSwitch.setOnCheckedChangeListener { _, value -> onLiveGpsToggled(value) }
    }

    @SuppressLint("MissingPermission")
    private fun startLiveGps() {
        if (!resumed || isRecording || !liveGpsEnabled || gpsUpdatesActive) return
        if (!hasLocationPermission()) return
        if (!isGpsProviderEnabled()) {
            updateGpsSection()
            return
        }
        try {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 1000L, 0f, liveLocationListener, Looper.getMainLooper()
            )
            gpsUpdatesActive = true
        } catch (_: SecurityException) {
            gpsUpdatesActive = false
        } catch (_: Exception) {
            gpsUpdatesActive = false
        }
    }

    private fun stopLiveGps() {
        if (!gpsUpdatesActive) return
        gpsUpdatesActive = false
        try { locationManager.removeUpdates(liveLocationListener) } catch (_: Exception) { }
    }

    /** True solo si el último fix GPS aceptado sigue siendo reciente. */
    private fun gpsFixFresh(): Boolean {
        val last = lastFixElapsed
        return last > 0L && SystemClock.elapsedRealtime() - last <= GpsQuality.MAX_AGE_MS
    }

    /** Velocidad GPS actual en km/h, o NaN si no hay fix fresco y fiable. */
    private fun currentSpeedKmh(): Float {
        if (!gpsFixFresh()) return Float.NaN
        val accuracy = latestAccuracy
        val speed = latestSpeedKmh
        if (!accuracy.isFinite() || accuracy < 0f || accuracy > GpsQuality.MAX_ACCURACY_M) return Float.NaN
        return if (speed.isFinite() && speed >= 0f) speed else Float.NaN
    }

    /** Borra la última posición/velocidad GPS para no mostrar datos caducados. */
    private fun clearGpsState() {
        latestSpeedKmh = -1f
        latestAccuracy = -1f
        latestGps = ""
        gpsBearing = Float.NaN
        gpsPreviousLat = Double.NaN
        gpsPreviousLon = Double.NaN
        lastFixElapsed = 0L
        handler.removeCallbacks(gpsStaleRunnable)
    }

    private fun applyGpsFix(lat: Double, lon: Double, speedKmh: Float, accuracy: Float) {
        if (!GpsQuality.isValidFix(lat, lon, accuracy)) return
        latestSpeedKmh = if (speedKmh.isFinite() && speedKmh >= 0f) speedKmh else -1f
        latestAccuracy = accuracy
        latestGps = String.format(Locale.US, "%.5f\n%.5f", lat, lon)
        if (gpsPreviousLat.isFinite() && gpsPreviousLon.isFinite()) {
            val distanceM = haversineMeters(gpsPreviousLat, gpsPreviousLon, lat, lon)
            if (distanceM >= 3f) gpsBearing = gpsBearingDeg(gpsPreviousLat, gpsPreviousLon, lat, lon)
        }
        gpsPreviousLat = lat
        gpsPreviousLon = lon
        lastFixElapsed = SystemClock.elapsedRealtime()
        handler.removeCallbacks(gpsStaleRunnable)
        handler.postDelayed(gpsStaleRunnable, GpsQuality.MAX_AGE_MS + 50L)
        if (resumed) {
            when (currentScreen) {
                SCREEN_HOME, SCREEN_VIEW -> refreshMetrics()
                SCREEN_SETTINGS -> updateGpsSection()
            }
        }
    }

    private fun updateGpsSection() {
        if (!::gpsPermissionValue.isInitialized) return
        val hasPermission = hasLocationPermission()
        gpsPermissionValue.text =
            if (hasPermission) "Permiso de ubicación concedido" else "Sin permiso de ubicación"
        gpsPermissionValue.setTextColor(if (hasPermission) lime else warning)
        val providerOn = isGpsProviderEnabled()
        gpsProviderValue.text =
            if (providerOn) "GPS del sistema activado" else "Ubicación del sistema desactivada"
        gpsProviderValue.setTextColor(if (providerOn) lime else warning)
        when {
            !hasPermission -> {
                gpsButton.text = "Conceder permiso de ubicación"
                gpsButton.background = pressable(lime, 14)
                gpsButton.setTextColor(background)
            }
            !providerOn -> {
                gpsButton.text = "Activar ubicación en el sistema"
                gpsButton.background = pressable(lime, 14)
                gpsButton.setTextColor(background)
            }
            else -> {
                gpsButton.text = "Ubicación lista"
                gpsButton.background = pressable(Color.TRANSPARENT, 14, strokeColor = Color.rgb(62, 76, 88))
                gpsButton.setTextColor(lime)
            }
        }
        gpsFixValue.text = if (latestGps.isEmpty()) {
            "Sin posición todavía."
        } else {
            val fresh = gpsFixFresh()
            val age = if (lastFixElapsed > 0L) {
                formatDuration((SystemClock.elapsedRealtime() - lastFixElapsed).coerceAtLeast(0L))
            } else "—"
            val speedKmh = currentSpeedKmh()
            val speed = if (speedKmh.isNaN()) "—" else String.format(Locale.US, "%.1f km/h", speedKmh)
            val acc = if (fresh && latestAccuracy >= 0f) String.format(Locale.US, "± %.0f m", latestAccuracy) else "—"
            "Posición   ${latestGps.replace("\n", ", ")}\nPrecisión  $acc  ·  Velocidad  $speed\nÚltimo fix hace $age"
        }
        updateRideButton()
    }

    private fun startSampler() {
        if (samplerActive) return
        samplerActive = true
        handler.removeCallbacks(samplerRunnable)
        handler.post(samplerRunnable)
    }

    private fun stopSampler() {
        samplerActive = false
        handler.removeCallbacks(samplerRunnable)
    }

    /** El muestreo de gráficas solo corre con la pantalla Ver visible, en modo Gráficas y sin pausa. */
    private fun updateSamplerState() {
        val needed = resumed && currentScreen == SCREEN_VIEW && viewMode == VIEW_MODE_CHART && !liveChartsPaused
        if (needed) startSampler() else stopSampler()
    }

    /** Reconecta una sola vez por apertura con el último sensor que llegó a dar telemetría. */
    @SuppressLint("MissingPermission")
    private fun maybeReconnectLast() {
        if (reconnectAttempted) return
        reconnectAttempted = true
        if (sensorSource == SENSOR_SOURCE_PHONE) return
        if (!autoReconnect) return
        val address = prefs.getString(KEY_LAST_DEVICE_ADDRESS, null)?.takeIf { it.isNotBlank() } ?: return
        val name = prefs.getString(KEY_LAST_DEVICE_NAME, null)
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter ?: return
        if (!adapter.isEnabled) return
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return
        val device = try { adapter.getRemoteDevice(address) } catch (_: Exception) { return }
        connectedDeviceAddress = address
        connectedDeviceName = name
        connectTo(device, auto = true)
    }

    /**
     * Al volver de los sensores del teléfono a WT901, intenta reconectar con el último sensor
     * hasta dos veces. Si no responde, avisa y deja disponible la conexión manual.
     */
    @SuppressLint("MissingPermission")
    private fun startSourceReconnect() {
        cancelAutoReconnect()
        if (!autoReconnect) return
        val address = connectedDeviceAddress
            ?: prefs.getString(KEY_LAST_DEVICE_ADDRESS, null)?.takeIf { it.isNotBlank() }
            ?: return
        if (connectedDeviceName.isNullOrBlank()) {
            connectedDeviceName = prefs.getString(KEY_LAST_DEVICE_NAME, null)
        }
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            toast("Activa Bluetooth para reconectar con el sensor.")
            return
        }
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            toast("Permiso Bluetooth denegado: no se puede reconectar.")
            return
        }
        val device = try { adapter.getRemoteDevice(address) } catch (_: Exception) { null }
        if (device == null) {
            toast("No se pudo reconectar con el sensor: dirección Bluetooth no válida.")
            return
        }
        connectedDeviceAddress = address
        reconnectDevice = device
        reconnectAttemptsLeft = AUTO_RECONNECT_ATTEMPTS
        reconnectInProgress = true
        attemptAutoReconnect()
    }

    @SuppressLint("MissingPermission")
    private fun attemptAutoReconnect() {
        if (!reconnectInProgress) return
        if (sensorSource != SENSOR_SOURCE_BLE) {
            cancelAutoReconnect()
            return
        }
        val device = reconnectDevice
        if (device == null || reconnectAttemptsLeft <= 0) {
            finishSourceReconnectFailure()
            return
        }
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            finishSourceReconnectFailure("No se pudo reconectar: Bluetooth desactivado.")
            return
        }
        connectTo(device, auto = true)
    }

    private fun scheduleNextReconnectAttempt() {
        val attempt = AUTO_RECONNECT_ATTEMPTS - reconnectAttemptsLeft + 1
        setSensorStatus(
            "Reconectando con ${connectedDeviceName ?: "el último sensor"}… " +
                "(intento $attempt de $AUTO_RECONNECT_ATTEMPTS)",
            ink, "RECONECTANDO", warning
        )
        setSensorButton("Cancelar reconexión", filled = false)
        handler.removeCallbacks(reconnectRetryRunnable)
        handler.postDelayed(reconnectRetryRunnable, AUTO_RECONNECT_RETRY_DELAY_MS)
    }

    private fun finishSourceReconnectFailure(detail: String? = null) {
        val name = connectedDeviceName ?: "el sensor"
        cancelAutoReconnect()
        closeGatt()
        setSensorStatus("No se pudo reconectar con $name", warning, "SIN SENSOR", warning)
        setSensorButton("Conectar sensor")
        toast(
            detail
                ?: "No se pudo reconectar tras $AUTO_RECONNECT_ATTEMPTS intentos. " +
                    "Enciende el sensor y acércalo."
        )
    }

    /** Cancela los reintentos pendientes y limpia el estado de reconexión automática. */
    private fun cancelAutoReconnect() {
        handler.removeCallbacks(reconnectRetryRunnable)
        reconnectInProgress = false
        reconnectAttemptsLeft = 0
        reconnectDevice = null
    }

    /** El usuario pulsa «Cancelar reconexión» durante los reintentos. */
    private fun cancelSourceReconnect() {
        cancelAutoReconnect()
        closeGatt()
        setSensorStatus("Desconectado", secondary, "SIN SENSOR", secondary)
        setSensorButton("Conectar sensor")
    }

    /** Registra un intento fallido; solo debe llamarse desde el hilo principal. */
    private fun onGattAttemptFailed(
        statusText: String,
        textColor: Int,
        badge: String,
        badgeColor: Int,
        toastText: String? = null
    ) {
        if (reconnectInProgress) {
            closeGatt()
            reconnectAttemptsLeft = (reconnectAttemptsLeft - 1).coerceAtLeast(0)
            if (reconnectAttemptsLeft > 0) {
                scheduleNextReconnectAttempt()
            } else {
                finishSourceReconnectFailure()
            }
            return
        }
        closeGatt()
        setSensorStatus(statusText, textColor, badge, badgeColor)
        setSensorButton("Conectar sensor")
        if (toastText != null) toast(toastText)
    }

    private fun refreshMetrics() {
        if (!::speedValue.isInitialized) return
        if (currentScreen == SCREEN_HOME) {
            val hasRoll = roll.isFinite()
            if (hasRoll) {
                if (peakRollMin.isNaN() || roll < peakRollMin) peakRollMin = roll
                if (peakRollMax.isNaN() || roll > peakRollMax) peakRollMax = roll
            }
            gauge.setRoll(if (hasRoll) roll else null)
            gauge.setPeakRolls(
                if (peakRollMin.isFinite()) peakRollMin else null,
                if (peakRollMax.isFinite()) peakRollMax else null
            )
            val hasPitch = pitch.isFinite()
            if (hasPitch) {
                if (peakPitchMin.isNaN() || pitch < peakPitchMin) peakPitchMin = pitch
                if (peakPitchMax.isNaN() || pitch > peakPitchMax) peakPitchMax = pitch
            }
            pitchBar.setPitch(if (hasPitch) pitch else null)
            pitchBar.setPeakPitch(
                if (peakPitchMin.isFinite()) peakPitchMin else null,
                if (peakPitchMax.isFinite()) peakPitchMax else null
            )
            pitchValue.text = formatAngle(pitch)
            pitchValue.setTextColor(if (hasPitch) PitchBarView.colorForPitch(pitch) else muted)
            val heading = magneticHeadingDeg()
            compassDial.setHeading(if (heading.isNaN()) null else heading)
            val speed = currentSpeedKmh()
            if (!speed.isNaN()) {
                speedValue.text = String.format(Locale.getDefault(), "%.0f km/h", speed)
                speedValue.setTextColor(lime)
            } else {
                speedValue.text = "— km/h"
                speedValue.setTextColor(muted)
            }
        }
        updateViewScreen()
    }

    private fun updateRideButton() {
        if (!::rideButton.isInitialized) return
        rideButton.text = if (isRecording) "Detener" else "Guardar Ruta"
        rideButton.background = pressable(if (isRecording) danger else lime, 16)
        rideButton.setTextColor(if (isRecording) Color.WHITE else background)
        val ready = canRecordRoute()
        val ringColor = when {
            isRecording -> danger
            ready -> lime
            else -> secondary
        }
        if (::timerRing.isInitialized) timerRing.background = timerRingDrawable(ringColor)
        if (!isRecording && ::timerValue.isInitialized) timerValue.text = "00:00"
    }

    /** La grabación de ruta necesita permiso de ubicación y el GPS del sistema activo. */
    private fun canRecordRoute(): Boolean = hasLocationPermission() && isGpsProviderEnabled()

    private fun timerRingDrawable(color: Int): Drawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(3), color)
        }

    private fun refreshRoutesScreen() {
        if (!::routesContainer.isInitialized) return
        routesContainer.removeAllViews()
        val directory = File(filesDir, "rides")
        val files = directory.listFiles { file -> file.extension.equals("csv", true) }
            ?.filter { it.name != currentRecordingFileName() }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
        selectedRouteNames.retainAll(files.map { it.name }.toSet())

        val importButton = button("Importar ruta (CSV)", Color.TRANSPARENT, harleyOrange).apply {
            textSize = 13f
            background = pressable(Color.TRANSPARENT, 14, strokeColor = harleyOrangeDim)
            setOnClickListener { importRouteRequest() }
        }
        routesContainer.addView(importButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)))

        if (files.isEmpty()) {
            routesContainer.addView(card().apply {
                setPadding(dp(16), dp(18), dp(16), dp(18))
                addView(text("No hay rutas guardadas todavía.", 13, muted).apply {
                    setPadding(0, dp(4), 0, dp(4))
                })
            }, topMargin(10).apply { bottomMargin = dp(8) })
            return
        }

        val compareAll = button("Comparar rutas", harleyOrange, harleyOnOrange).apply {
            textSize = 13f
            setOnClickListener { openRoutesCompareDialog() }
        }
        routesContainer.addView(compareAll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(8); bottomMargin = dp(10) })

        // Acciones globales sobre las rutas seleccionadas con el cuadradito.
        val actionsCard = card().apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(harleyPanelTop, harleyPanelBottom)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), harleyStroke)
            }
        }
        val countRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
        countRow.addView(
            text("RUTAS SELECCIONADAS", 10, harleyOrange, true, tracking = 0.12f),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        routesSelectionCount = text("0", 12, harleyOrange, true)
        countRow.addView(routesSelectionCount)
        actionsCard.addView(countRow)
        actionsCard.addView(text("Marca las rutas con el cuadradito para actuar sobre ellas.", 10, secondary).apply {
            setPadding(0, dp(4), 0, 0)
        })

        routeAnalyzeButton = button("Analizar", harleyOrange, harleyOnOrange).apply {
            textSize = 12f
            setOnClickListener {
                val selected = selectedRouteFiles(files)
                if (selected.size != 1) toast("Selecciona una sola ruta para analizar.")
                else openAnalysis(selected.first())
            }
        }
        routeDeleteButton = button("Borrar", Color.TRANSPARENT, danger).apply {
            textSize = 12f
            background = pressable(Color.TRANSPARENT, 15, strokeColor = Color.rgb(128, 66, 58))
            setOnClickListener {
                val selected = selectedRouteFiles(files)
                if (selected.isNotEmpty()) confirmDeleteSelectedRoutes(selected)
            }
        }
        routeShareButton = button("Compartir", Color.TRANSPARENT, harleyOrange).apply {
            textSize = 12f
            background = pressable(Color.TRANSPARENT, 15, strokeColor = harleyOrangeDim)
            setOnClickListener {
                val selected = selectedRouteFiles(files)
                if (selected.isNotEmpty()) shareRides(selected)
            }
        }
        routeExportButton = button("Exportar", Color.TRANSPARENT, harleyOrange).apply {
            textSize = 12f
            background = pressable(Color.TRANSPARENT, 15, strokeColor = harleyOrangeDim)
            setOnClickListener {
                val selected = selectedRouteFiles(files)
                if (selected.isNotEmpty()) exportRides(selected)
            }
        }
        val actionsRow1 = row()
        actionsRow1.addView(routeAnalyzeButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
        actionsRow1.addView(routeDeleteButton, LinearLayout.LayoutParams(0, dp(42), 1f))
        actionsCard.addView(actionsRow1, topMargin(10))
        val actionsRow2 = row()
        actionsRow2.addView(routeShareButton, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
        actionsRow2.addView(routeExportButton, LinearLayout.LayoutParams(0, dp(42), 1f))
        actionsCard.addView(actionsRow2, topMargin(6))
        routesContainer.addView(actionsCard, topMargin(4))

        for (file in files) {
            val rowView = routeCard(isSelected = file.name in selectedRouteNames)
            val line = row().apply { gravity = Gravity.CENTER_VERTICAL }
            val check = CheckBox(this).apply {
                isChecked = file.name in selectedRouteNames
                buttonTintList = ColorStateList.valueOf(harleyOrange)
                contentDescription = "Seleccionar ${formatRideName(file)}"
                minWidth = 0
                minimumWidth = 0
                setPadding(0, 0, 0, 0)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedRouteNames.add(file.name) else selectedRouteNames.remove(file.name)
                    applyRouteCardSelection(rowView, checked)
                    updateRouteSelectionUi()
                }
            }
            line.addView(check, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(4) })
            val info = column()
            info.addView(text(formatRideName(file), 13, ink, true))
            info.addView(text("${file.length() / 1024} KB", 10, muted).apply { setPadding(0, dp(2), 0, 0) })
            line.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            rowView.addView(line)
            routesContainer.addView(rowView, topMargin(8))
        }

        val deleteAllButton = button("Borrar todas las rutas", Color.TRANSPARENT, danger).apply {
            textSize = 13f
            background = pressable(Color.TRANSPARENT, 14, strokeColor = Color.rgb(128, 66, 58))
            setOnClickListener { confirmDeleteAllRides() }
        }
        routesContainer.addView(
            deleteAllButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(10) }
        )
        updateRouteSelectionUi()
    }

    private fun selectedRouteFiles(allFiles: List<File>): List<File> =
        allFiles.filter { it.name in selectedRouteNames }

    private fun routeCard(isSelected: Boolean): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(10), dp(14), dp(10))
        applyRouteCardSelection(this, isSelected)
    }

    private fun applyRouteCardSelection(view: LinearLayout, selected: Boolean) {
        view.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(harleyPanelTop, harleyPanelBottom)
        ).apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(if (selected) 2 else 1), if (selected) harleyOrange else harleyStroke)
        }
        view.elevation = dp(if (selected) 3 else 1).toFloat()
    }

    private fun updateRouteSelectionUi() {
        val count = selectedRouteNames.size
        if (::routesSelectionCount.isInitialized) {
            routesSelectionCount.text = count.toString()
            routesSelectionCount.setTextColor(if (count > 0) harleyOrange else muted)
        }
        if (::routeAnalyzeButton.isInitialized) setRouteButtonEnabled(routeAnalyzeButton, count == 1)
        if (::routeDeleteButton.isInitialized) setRouteButtonEnabled(routeDeleteButton, count >= 1)
        if (::routeShareButton.isInitialized) setRouteButtonEnabled(routeShareButton, count >= 1)
        if (::routeExportButton.isInitialized) setRouteButtonEnabled(routeExportButton, count >= 1)
    }

    private fun setRouteButtonEnabled(button: Button, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.35f
    }

    private fun confirmDeleteSelectedRoutes(files: List<File>) {
        val current = currentRecordingFileName()
        val deletable = files.filter { it.name != current }
        if (deletable.isEmpty()) {
            toast("No hay rutas seleccionadas que borrar.")
            return
        }
        val message = if (deletable.size == 1) {
            "¿Eliminar ${formatRideName(deletable.first())}? Esta acción no se puede deshacer."
        } else {
            "Se eliminarán ${deletable.size} rutas seleccionadas. Esta acción no se puede deshacer."
        }
        AlertDialog.Builder(this)
            .setTitle(if (deletable.size == 1) "Borrar ruta" else "Borrar rutas")
            .setMessage(message)
            .setPositiveButton("Borrar") { _, _ ->
                var deleted = 0
                deletable.forEach { if (it.delete()) deleted++ }
                selectedRouteNames.removeAll(deletable.map { it.name }.toSet())
                toast("$deleted ${if (deleted == 1) "ruta borrada" else "rutas borradas"}.")
                refreshRides()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun shareRides(files: List<File>) {
        if (files.isEmpty()) return
        if (isRecording && files.any { it.name == currentRecordingFileName() }) {
            toast("Detén la grabación antes de compartir la ruta.")
            return
        }
        if (files.size == 1) {
            shareRide(files.first())
            return
        }
        try {
            // El FileProvider ya expone files/rides: se comparte el CSV original sin copiarlo a caché.
            val uris = ArrayList<Uri>()
            files.forEach { file ->
                uris.add(FileProvider.getUriForFile(this, "$packageName.fileprovider", file))
            }
            val clip = android.content.ClipData.newRawUri("Rutas RiderSense-Luky", uris.first())
            uris.drop(1).forEach { clip.addItem(android.content.ClipData.Item(it)) }
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "text/csv"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                putExtra(Intent.EXTRA_SUBJECT, "Rutas RiderSense-Luky (${files.size})")
                putExtra(Intent.EXTRA_TEXT, "Rutas grabadas con RiderSense-Luky. Adjuntados CSV para análisis.")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = clip
            }
            startActivity(Intent.createChooser(intent, "Compartir rutas por"))
        } catch (error: Exception) {
            toast("No se pudieron compartir las rutas: ${error.localizedMessage ?: "error"}")
        }
    }

    private fun exportRides(files: List<File>) {
        if (files.isEmpty()) return
        if (files.size == 1) {
            exportRide(files.first())
            return
        }
        try {
            val exportDirectory = File(cacheDir, "export").apply { mkdirs() }
            // Se limpian los ZIP anteriores para que la caché no crezca con cada exportación.
            exportDirectory.listFiles { f -> f.isFile && f.name.endsWith(".zip", ignoreCase = true) }?.forEach { it.delete() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val archive = File(exportDirectory, "RiderSense_rutas_$stamp.zip")
            ZipOutputStream(FileOutputStream(archive)).use { zos ->
                files.forEach { file ->
                    zos.putNextEntry(ZipEntry(file.name))
                    FileInputStream(file).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            exportFile = archive
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_TITLE, archive.name)
            }
            startActivityForResult(intent, EXPORT_REQUEST)
        } catch (error: Exception) {
            toast("No se pudieron exportar las rutas: ${error.localizedMessage ?: "error"}")
        }
    }

    private fun refreshRides() {
        if (::routesContainer.isInitialized) refreshRoutesScreen()
    }
    private fun currentRecordingFileName(): String? =
        if (isRecording) prefs.getString(RideRecorderService.KEY_CURRENT_FILE, null) else null

    private fun confirmDeleteRide(file: File) {
        if (isRecording && file.name == currentRecordingFileName()) {
            toast("No se puede borrar la ruta que se está grabando.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Borrar ruta")
            .setMessage("¿Eliminar ${formatRideName(file)}? Esta acción no se puede deshacer.")
            .setPositiveButton("Borrar") { _, _ ->
                if (file.delete()) {
                    toast("Ruta borrada.")
                    refreshRides()
                } else {
                    toast("No se pudo borrar la ruta.")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmDeleteAllRides() {
        val directory = File(filesDir, "rides")
        val files = directory.listFiles { file -> file.extension.equals("csv", true) }.orEmpty()
        val current = currentRecordingFileName()
        val deletable = files.filter { it.name != current }
        if (deletable.isEmpty()) {
            toast("No hay rutas que borrar.")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Borrar todas las rutas")
            .setMessage("Se eliminará ${deletable.size} ${if (deletable.size == 1) "ruta guardada" else "rutas guardadas"}. Esta acción no se puede deshacer.")
            .setPositiveButton("Borrar todas") { _, _ ->
                var deleted = 0
                deletable.forEach { if (it.delete()) deleted++ }
                toast("$deleted ${if (deleted == 1) "ruta borrada" else "rutas borradas"}.")
                refreshRides()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun smallAction(
        label: String,
        textColor: Int,
        fill: Int,
        strokeColor: Int? = null,
        onClick: () -> Unit
    ): Button = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        letterSpacing = 0.04f
        setTextColor(textColor)
        setPadding(dp(4), 0, dp(4), 0)
        isSingleLine = true
        minHeight = dp(32)
        minimumHeight = dp(32)
        minWidth = 0
        minimumWidth = 0
        stateListAnimator = null
        gravity = Gravity.CENTER
        background = pressable(fill, 11, strokeColor)
        setOnClickListener { onClick() }
    }

    // ---------------------------------------------------------------------------------------------
    // Permisos y acciones
    // ---------------------------------------------------------------------------------------------

    /** El botón de grabar exige GPS activo y permiso antes de iniciar la sesión. */
    private fun onRideButtonClick() {
        if (isRecording) {
            performAction(ACTION_STOP)
            return
        }
        if (!hasLocationPermission()) {
            ensurePermissions(ACTION_START)
            return
        }
        if (!isGpsProviderEnabled()) {
            toast("Activa la ubicación (GPS) del móvil para guardar una ruta.")
            updateGpsSection()
            openLocationSettings()
            return
        }
        ensurePermissions(ACTION_START)
    }

    private fun ensurePermissions(action: String) {
        val requested = when (action) {
            ACTION_SCAN -> if (Build.VERSION.SDK_INT >= 31) {
                listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            ACTION_GPS -> listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            ACTION_START -> buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> emptyList()
        }
        val missing = requested.distinct().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) performAction(action) else {
            pendingAction = action
            requestPermissions(missing.toTypedArray(), PERMISSIONS_REQUEST)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != PERMISSIONS_REQUEST) return
        val action = pendingAction
        pendingAction = null
        val granted = when (action) {
            ACTION_SCAN -> if (Build.VERSION.SDK_INT >= 31) {
                checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            ACTION_START, ACTION_GPS, ACTION_LIVE_GPS -> hasLocationPermission()
            else -> false
        }
        if (action == ACTION_LIVE_GPS && !granted) {
            // Si se deniega el permiso al activar el interruptor, se deja desactivado.
            liveGpsEnabled = false
            prefs.edit().putBoolean(KEY_LIVE_GPS, false).apply()
            setLiveGpsSwitchChecked(false)
            updateGpsSection()
            toast("Falta el permiso de ubicación para el GPS en vivo.")
            return
        }
        if (granted) {
            action?.let(::performAction)
        } else {
            if (action == ACTION_GPS || action == ACTION_START) updateGpsSection()
            toast("Falta un permiso necesario para esta función.")
        }
    }

    private fun performAction(action: String) {
        when (action) {
            ACTION_SCAN -> beginScan()
            ACTION_GPS -> {
                updateGpsSection()
                startLiveGps()
            }
            ACTION_LIVE_GPS -> {
                updateGpsSection()
                startLiveGps()
            }
            ACTION_START -> {
                if (!canRecordRoute()) {
                    updateGpsSection()
                    if (!hasLocationPermission()) {
                        toast("Falta el permiso de ubicación para grabar la ruta.")
                    } else {
                        toast("Activa la ubicación (GPS) del móvil para guardar una ruta.")
                        openLocationSettings()
                    }
                    return
                }
                val intent = Intent(this, RideRecorderService::class.java).setAction(RideRecorderService.ACTION_START)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
                // La UI cambia a "Grabando" cuando el servicio confirma con RecorderBridge.listener.
            }
            ACTION_STOP -> startService(Intent(this, RideRecorderService::class.java).setAction(RideRecorderService.ACTION_STOP))
        }
    }

    @SuppressLint("MissingPermission")
    private fun beginScan() {
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            toast("Activa Bluetooth para buscar el sensor.")
            return
        }
        scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            toast("Este móvil no ofrece escaneo Bluetooth LE.")
            return
        }
        cancelAutoReconnect()
        // Al buscar otro sensor se cierra el enlace actual: el WT901 solo se anuncia si está desconectado.
        if (bluetoothGatt != null || channelActive) {
            closeGatt()
            setSensorStatus("Desconectado", secondary, "SIN SENSOR", secondary)
            setSensorButton("Conectar sensor")
        }
        nearbyDevices.clear()
        nearbyRssi.clear()
        nearbyServiceMatch.clear()
        try {
            scanner?.startScan(scanCallback)
            isScanning = true
            setSensorButton("Buscando… · cancelar", filled = false)
            val text = if (filterWitMotion) "Buscando sensores WitMotion cercanos"
            else "Buscando sensores Bluetooth cercanos"
            setSensorStatus(text, ink, "BUSCANDO", lime)
            handler.postDelayed(scanTimeout, 10000)
        } catch (_: SecurityException) {
            toast("Permiso Bluetooth denegado.")
        } catch (_: Exception) {
            toast("No se pudo iniciar el escaneo BLE.")
        }
    }

    @SuppressLint("MissingPermission")
    private fun finishScan() {
        if (!isScanning) return
        stopScan()
        // Si ya había un sensor conectado, el escaneo para cambiarlo no debe borrar su estado.
        val linked = channelActive
        val idle = !linked && bluetoothGatt == null
        when {
            linked -> {
                setSensorStatus("WT901 conectado", ink, "SENSOR ACTIVO", lime)
                setSensorButton("Cambiar sensor", filled = false)
            }
            bluetoothGatt != null -> {
                setSensorStatus("Conectando…", ink, "CONECTANDO", warning)
                setSensorButton("Buscar otro sensor", filled = false)
            }
            else -> {
                setSensorStatus("Desconectado", secondary, "SIN SENSOR", secondary)
                setSensorButton("Conectar sensor")
            }
        }
        if (nearbyDevices.isEmpty()) {
            if (idle) setSensorStatus("No se encontraron dispositivos", secondary, "SIN SENSOR", secondary)
            toast("Comprueba que el sensor esté encendido y cerca.")
            return
        }
        val all = nearbyDevices.values.map { device ->
            val name = try { device.name } catch (_: SecurityException) { null }
            val displayName = name?.takeIf { it.isNotBlank() }
            val witMotion = nearbyServiceMatch[device.address] == true ||
                (displayName != null && (
                    displayName.contains("WT", ignoreCase = true) ||
                        displayName.contains("WitMotion", ignoreCase = true)
                    ))
            FoundDevice(device, displayName, nearbyRssi[device.address] ?: -127, witMotion)
        }
        val filtered = if (filterWitMotion) all.filter { it.witMotion } else all
        if (filtered.isEmpty()) {
            if (all.isNotEmpty()) {
                if (idle) setSensorStatus("No se ven sensores WitMotion cerca", warning, "SIN SENSOR", secondary)
                toast("Desactiva «Solo sensores WitMotion» en Configuración para ver todos los dispositivos.")
            } else {
                if (idle) setSensorStatus("No se encontraron dispositivos", secondary, "SIN SENSOR", secondary)
                toast("Comprueba que el sensor esté encendido y cerca.")
            }
            return
        }
        // Prioriza sensores WitMotion, luego dispositivos con nombre y por intensidad de señal.
        val found = filtered.sortedWith(
            compareByDescending<FoundDevice> { it.witMotion }
                .thenByDescending { !it.name.isNullOrBlank() }
                .thenByDescending { it.rssi }
        )
        val devices = found.map { it.device }
        val labels = found.map { item ->
            "${item.name ?: "Dispositivo BLE"}  ·  ${item.device.address}  ·  ${item.rssi} dBm"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (filterWitMotion) "Sensores WitMotion cercanos" else "Selecciona tu sensor")
            .setItems(labels) { _, which -> connectTo(devices[which]) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        try { scanner?.stopScan(scanCallback) } catch (_: Exception) { }
        isScanning = false
        handler.removeCallbacks(scanTimeout)
    }

    @SuppressLint("MissingPermission")
    private fun connectTo(device: BluetoothDevice, auto: Boolean = false) {
        try {
            if (!auto) cancelAutoReconnect()
            closeGatt()
            connectedDeviceAddress = device.address
            val resolvedName = try { device.name } catch (_: SecurityException) { null }
            if (!resolvedName.isNullOrBlank()) {
                connectedDeviceName = resolvedName
            } else if (!auto) {
                connectedDeviceName = null
            }
            if (auto) {
                val detail = if (reconnectInProgress) {
                    val attempt = AUTO_RECONNECT_ATTEMPTS - reconnectAttemptsLeft + 1
                    " (intento $attempt de $AUTO_RECONNECT_ATTEMPTS)"
                } else ""
                setSensorStatus(
                    "Reconectando con ${connectedDeviceName ?: "el último sensor"}…$detail",
                    ink, "RECONECTANDO", warning
                )
            } else {
                setSensorStatus("Conectando…", ink, "CONECTANDO", warning)
            }
            setSensorButton(if (reconnectInProgress) "Cancelar reconexión" else "Buscar otro sensor", filled = false)
            val gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) {
                onGattAttemptFailed(
                    "Desconectado", secondary, "SIN SENSOR", secondary,
                    "No se pudo iniciar la conexión Bluetooth."
                )
                return
            }
            bluetoothGatt = gatt
            updateConnectedDeviceLabel()
            updateDisconnectVisibility()
            handler.removeCallbacks(connectionTimeout)
            handler.postDelayed(connectionTimeout, CONNECTION_TIMEOUT_MS)
        } catch (_: SecurityException) {
            onGattAttemptFailed(
                "Desconectado", secondary, "SIN SENSOR", secondary,
                "No se pudo conectar: permiso Bluetooth denegado."
            )
        }
    }

    /** Cierra la conexión GATT actual y cancela el timeout de conexión. */
    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        handler.removeCallbacks(connectionTimeout)
        channelActive = false
        sensorWriteChar = null
        sensorConfigGeneration++
        sensorConfigQueue.clear()
        sensorConfigInProgress = false
        val gatt = bluetoothGatt ?: return
        bluetoothGatt = null
        try { gatt.disconnect() } catch (_: SecurityException) { }
        try { gatt.close() } catch (_: SecurityException) { }
        // Al desconectar el sensor se reinicia el estado de curva para no arrastrar una curva abierta.
        curveDetector.resetSession()
        curveSnapshot = CurveDetector.Snapshot.EMPTY
        previousYaw = Float.NaN
        fusedYawDelta = 0f
        imuCycleLastType = -1
        imuCycleLastElapsed = 0L
        resetPeaks()
    }

    /** Reinicia los máximos alcanzados de roll y pitch (nueva ruta o desconexión). */
    private fun resetPeaks() {
        peakRollMin = Float.NaN
        peakRollMax = Float.NaN
        peakPitchMin = Float.NaN
        peakPitchMax = Float.NaN
        if (::gauge.isInitialized) gauge.setPeakRolls(null, null)
        if (::pitchBar.isInitialized) pitchBar.setPeakPitch(null, null)
    }

    /** Marca la conexión como fallida en la UI y libera el GATT. Puede llamarse desde hilos Binder. */
    private fun failSensor(message: String) {
        handler.post {
            if (bluetoothGatt == null) return@post
            onGattAttemptFailed(message, warning, "ERROR", warning)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Telemetría
    // ---------------------------------------------------------------------------------------------

    /** Hex legible de los primeros 24 bytes de una notificación BLE, sin listas intermedias. */
    private fun notificationHex(bytes: ByteArray): String {
        val count = minOf(bytes.size, 24)
        val sb = StringBuilder(count * 3 + 2)
        for (i in 0 until count) {
            if (i > 0) sb.append(' ')
            val value = bytes[i].toInt() and 0xFF
            sb.append(HEX_LOWER[value ushr 4]).append(HEX_LOWER[value and 0x0F])
        }
        if (bytes.size > 24) sb.append(" …")
        return sb.toString()
    }

    private fun consumeSensorBytes(bytes: ByteArray) {
        rxNotificationCount++
        rxByteCount += bytes.size
        // Solo se muestran los primeros bytes de la última notificación para no saturar la tarjeta.
        lastNotificationHex = notificationHex(bytes)
        val samples = parser.feed(bytes)
        decodedFrameCount += samples.size
        val elapsedNow = SystemClock.elapsedRealtime()
        val fullCount = samples.count { it.type == 0x61 }
        val fullTimes = if (fullCount > 0) planImuBatchTimes(elapsedNow, fullCount) else LongArray(0)
        var fullIndex = 0
        for (sample in samples) {
            latestRawPacket = "0x${sample.type.toString(16).uppercase()} · ${sample.rawHex}"
            val type = sample.type
            if (type == 0x61) {
                // Cada trama 0x61 es una muestra completa por sí sola.
                if (imuCycleLastType >= 0) {
                    emitImuSample(imuCycleLastElapsed)
                    imuCycleLastType = -1
                }
                applySensorSample(sample)
                emitImuSample(fullTimes[fullIndex++])
            } else if (type in 0x51..0x54) {
                // Las tramas de datos de un ciclo llegan en orden creciente de tipo. Un tipo repetido
                // o menor indica que empieza otro ciclo: se emite el ciclo anterior ya completo.
                if (imuCycleLastType >= 0 && type <= imuCycleLastType) {
                    emitImuSample(imuCycleLastElapsed)
                    imuCycleLastType = -1
                }
                applySensorSample(sample)
                imuCycleLastType = type
                imuCycleLastElapsed = elapsedNow
            } else {
                // Tramas auxiliares (hora del chip, puertos, presión, cuaternión...): solo actualizan estado.
                applySensorSample(sample)
            }
        }
        scheduleUiRefresh()
    }

    /** Vuelca una trama del sensor en las variables de telemetría en vivo. */
    private fun applySensorSample(sample: WitMotionParser.Sample) {
        when (sample.type) {
            0x61 -> {
                ax = sample.axG ?: ax; ay = sample.ayG ?: ay; az = sample.azG ?: az
                gx = sample.gxDps ?: gx; gy = sample.gyDps ?: gy; gz = sample.gzDps ?: gz
                rollRaw = sample.rollDeg ?: rollRaw; pitchRaw = sample.pitchDeg ?: pitchRaw; yaw = sample.yawDeg ?: yaw
                applyRollPitchOffsets()
            }
            0x51 -> {
                ax = sample.axG ?: ax; ay = sample.ayG ?: ay; az = sample.azG ?: az
                temperature = sample.temperatureC ?: temperature
            }
            0x50 -> chipTime = sample.chipTime ?: chipTime
            0x52 -> {
                gx = sample.gxDps ?: gx; gy = sample.gyDps ?: gy; gz = sample.gzDps ?: gz
                batteryV = sample.batteryV ?: batteryV
            }
            0x53 -> {
                rollRaw = sample.rollDeg ?: rollRaw; pitchRaw = sample.pitchDeg ?: pitchRaw; yaw = sample.yawDeg ?: yaw
                applyRollPitchOffsets()
                firmwareVersion = sample.firmwareVersion ?: firmwareVersion
            }
            0x54 -> { mx = sample.mxRaw ?: mx; my = sample.myRaw ?: my; mz = sample.mzRaw ?: mz; temperature = sample.temperatureC ?: temperature }
            0x55 -> {
                ports[0] = sample.port0 ?: ports[0]; ports[1] = sample.port1 ?: ports[1]
                ports[2] = sample.port2 ?: ports[2]; ports[3] = sample.port3 ?: ports[3]
            }
            0x56 -> { pressurePa = sample.pressurePa ?: pressurePa; barometricHeightM = sample.barometricHeightM ?: barometricHeightM }
            0x59 -> {
                q0 = sample.q0 ?: q0; q1 = sample.q1 ?: q1
                q2 = sample.q2 ?: q2; q3 = sample.q3 ?: q3
            }
        }
    }

    /**
     * Reparte las marcas de tiempo de un lote de muestras 0x61 recibidas en una misma notificación.
     * Si hay un intervalo fiable desde la emisión anterior, interpola entre ambas; si no, usa ~10 ms
     * por muestra hacia atrás desde la recepción. El resultado es estrictamente creciente.
     */
    private fun planImuBatchTimes(now: Long, count: Int): LongArray {
        val times = LongArray(count)
        val previous = lastImuSampleElapsed
        val delta = now - previous
        var last = previous
        for (i in 0 until count) {
            var t = if (previous > 0L && delta in 1L..2000L) {
                previous + (delta * (i + 1)) / count
            } else {
                now - (count - 1 - i) * 10L
            }
            if (t < 1L) t = 1L
            if (last > 0L && t <= last) t = last + 1L
            times[i] = t
            last = t
        }
        return times
    }

    /**
     * Emite una muestra IMU completa: actualiza el detector de curvas y, si se está grabando,
     * envía una única fila al servicio con una marca de tiempo monotónica.
     */
    private fun emitImuSample(sampleElapsedMs: Long) {
        val rawElapsed = if (sampleElapsedMs > 0L) sampleElapsedMs else SystemClock.elapsedRealtime()
        var elapsed = rawElapsed
        if (lastImuSampleElapsed > 0L && elapsed <= lastImuSampleElapsed) {
            elapsed = lastImuSampleElapsed + 1L
        }
        lastImuSampleElapsed = elapsed
        updateLiveImuDerived(elapsed)
        updateCurveDetector(elapsed)
        if (!recordingActive && !RecorderBridge.isActive) return
        enqueueImuSample(elapsed)
    }

    /**
     * Calcula los derivados que alimentan las gráficas en vivo (vibración, aceleración lateral y
     * módulo de aceleración). No interviene en la grabación ni en el CSV.
     */
    private fun updateLiveImuDerived(sampleElapsedMs: Long) {
        liveVibrationG = liveVibration.addSample(sampleElapsedMs, ax, ay, az)
        liveLateralG = ImuDerived.lateralG(roll)
        liveAccelG = ImuDerived.accelMagnitudeG(ax, ay, az)
    }

    /**
     * Entrega la muestra IMU actual al hilo escritor del servicio (sensor BLE o teléfono).
     * Se encola en O(1): el formateo y la escritura en disco ocurren fuera del hilo principal.
     */
    private fun enqueueImuSample(sampleElapsedMs: Long) {
        val snapshot = curveSnapshot
        RecorderBridge.offerImu(
            ImuRecord(
                wallTimeMs = System.currentTimeMillis(),
                elapsedMs = sampleElapsedMs,
                chipTime = chipTime,
                ax = ax, ay = ay, az = az,
                gx = gx, gy = gy, gz = gz,
                roll = roll, pitch = pitch, yaw = yaw,
                mx = mx, my = my, mz = mz,
                q0 = q0, q1 = q1, q2 = q2, q3 = q3,
                temperature = temperature, battery = batteryV, firmware = firmwareVersion,
                d0 = ports[0], d1 = ports[1], d2 = ports[2], d3 = ports[3],
                pressure = pressurePa, baroHeight = barometricHeightM,
                raw = latestRawPacket,
                yawDelta = fusedYawDelta,
                gzFused = gz,
                gpsBearing = if (gpsFixFresh()) gpsBearing else Float.NaN,
                curveId = if (snapshot.active) snapshot.id else 0,
                curveDirection = snapshot.direction,
                curveAngle = snapshot.angleDeg
            )
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Sensores del teléfono (modo de respaldo si no hay WT901 disponible)
    // ---------------------------------------------------------------------------------------------

    /**
     * Ejes del móvil que actúan como X lógico (derecha de la moto) e Y lógico (avance) para cada
     * postura de montaje; el eje Z lógico (arriba) lo deriva Android como X × Y. Con ese remapeo,
     * `getOrientation` devuelve el rumbo del avance, el cabeceo (pitch) y la inclinación lateral (roll).
     */
    private fun phoneAxisRemap(mount: Int): Pair<Int, Int> = when (mount) {
        PHONE_MOUNT_FLAT_FRONT -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        PHONE_MOUNT_FLAT_BACK -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
        PHONE_MOUNT_LANDSCAPE_LEFT -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
        PHONE_MOUNT_LANDSCAPE_RIGHT -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
        PHONE_MOUNT_UPRIGHT_RIDER -> SensorManager.AXIS_X to SensorManager.AXIS_MINUS_Z
        PHONE_MOUNT_UPRIGHT_FORWARD -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_Z
        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
    }

    private fun phoneMountLabel(mount: Int): String = when (mount) {
        PHONE_MOUNT_FLAT_FRONT -> "Plano · borde superior al frente"
        PHONE_MOUNT_FLAT_BACK -> "Plano · borde superior hacia ti"
        PHONE_MOUNT_LANDSCAPE_LEFT -> "Paisaje · borde superior a la izquierda"
        PHONE_MOUNT_LANDSCAPE_RIGHT -> "Paisaje · borde superior a la derecha"
        PHONE_MOUNT_UPRIGHT_RIDER -> "Vertical · pantalla al rider"
        PHONE_MOUNT_UPRIGHT_FORWARD -> "Vertical · pantalla al frente"
        else -> "Plano · borde superior al frente"
    }

    private fun phoneMountDescription(mount: Int): String = when (mount) {
        PHONE_MOUNT_FLAT_FRONT ->
            "Móvil tumbado con la pantalla hacia arriba y el borde superior mirando al frente de la moto. " +
                "Es la postura equivalente al WT901."
        PHONE_MOUNT_FLAT_BACK ->
            "Móvil tumbado con la pantalla hacia arriba y el borde superior mirando al rider."
        PHONE_MOUNT_LANDSCAPE_LEFT ->
            "Móvil tumbado en horizontal con la pantalla hacia arriba y su borde superior hacia la izquierda de la moto."
        PHONE_MOUNT_LANDSCAPE_RIGHT ->
            "Móvil tumbado en horizontal con la pantalla hacia arriba y su borde superior hacia la derecha de la moto."
        PHONE_MOUNT_UPRIGHT_RIDER ->
            "Móvil de pie en un soporte, con la pantalla mirando al rider y el borde superior hacia arriba."
        PHONE_MOUNT_UPRIGHT_FORWARD ->
            "Móvil de pie, con la pantalla mirando hacia delante y el borde superior hacia arriba."
        else ->
            "Móvil tumbado con la pantalla hacia arriba y el borde superior mirando al frente de la moto."
    }

    private fun updatePhoneMountUi() {
        if (!::phoneMountButton.isInitialized) return
        phoneMountButton.text = "Postura: ${phoneMountLabel(phoneMount)}"
        phoneMountHint.text = phoneMountDescription(phoneMount)
    }

    private fun showPhoneMountDialog() {
        val labels = arrayOf(
            phoneMountLabel(PHONE_MOUNT_FLAT_FRONT),
            phoneMountLabel(PHONE_MOUNT_FLAT_BACK),
            phoneMountLabel(PHONE_MOUNT_LANDSCAPE_LEFT),
            phoneMountLabel(PHONE_MOUNT_LANDSCAPE_RIGHT),
            phoneMountLabel(PHONE_MOUNT_UPRIGHT_RIDER),
            phoneMountLabel(PHONE_MOUNT_UPRIGHT_FORWARD)
        )
        val dialog = AlertDialog.Builder(this)
            .setTitle("Postura del móvil")
            .setSingleChoiceItems(labels, phoneMount) { listDialog, which ->
                setPhoneMount(which)
                listDialog.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .create()
        dialog.show()
    }

    /** Cambia la postura del móvil y reinicia los picos para no mezclar lecturas de ejes distintos. */
    private fun setPhoneMount(mount: Int) {
        val clean = mount.coerceIn(PHONE_MOUNT_FLAT_FRONT, PHONE_MOUNT_UPRIGHT_FORWARD)
        if (clean == phoneMount) return
        phoneMount = clean
        prefs.edit().putInt(KEY_PHONE_MOUNT, clean).apply()
        // El cambio de ejes puede dar un salto brusco: se evita que el detector de curvas lo cuente.
        previousYaw = Float.NaN
        resetPeaks()
        updatePhoneMountUi()
        refreshMetrics()
        toast("Postura del móvil: ${phoneMountLabel(clean)}")
    }

    /**
     * Rumbo del teléfono (vector de rotación con magnetómetro o, si no hay, vector de juego) para
     * la brújula, el CSV y el detector de curvas. No se usa para pitch/roll: los vectores de
     * actitud de algunos móviles (p. ej. MediaTek) dan un sesgo de varios grados respecto a la gravedad.
     */
    private val phoneHeadingListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!phoneSensorsActive || channelActive) return
            val values = event.values
            if (values.size < 3) return
            SensorManager.getRotationMatrixFromVector(phoneHeadingMatrix, values)
            val (axisX, axisY) = phoneAxisRemap(phoneMount)
            SensorManager.remapCoordinateSystem(phoneHeadingMatrix, axisX, axisY, phoneHeadingRemapMatrix)
            SensorManager.getOrientation(phoneHeadingRemapMatrix, phoneHeadingOrientation)
            val azimuth = Math.toDegrees(phoneHeadingOrientation[0].toDouble()).toFloat()
            // El yaw de la app crece en sentido antihorario; el azimut de Android es horario.
            phoneRotationYaw = -azimuth
            if (phoneHeadingUsesMagnetometer) phoneMagneticAzimuth = azimuth
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { }
    }

    /** Gravedad del teléfono (sensor de gravedad o acelerómetro): actitud estable de pitch y roll. */
    private val phoneGravityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!phoneSensorsActive || channelActive) return
            val v = event.values
            if (v.size < 3) return
            updatePhoneAttitude(
                v[0] / SensorManager.GRAVITY_EARTH,
                v[1] / SensorManager.GRAVITY_EARTH,
                v[2] / SensorManager.GRAVITY_EARTH
            )
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { }
    }

    private val phoneAccelListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!phoneSensorsActive || channelActive) return
            val v = event.values
            if (v.size < 3) return
            phoneAxG = v[0] / SensorManager.GRAVITY_EARTH
            phoneAyG = v[1] / SensorManager.GRAVITY_EARTH
            phoneAzG = v[2] / SensorManager.GRAVITY_EARTH
            // Sin sensor de gravedad propio, el acelerómetro también calcula la actitud en reposo.
            if (!phoneGravitySensorActive) updatePhoneAttitude(phoneAxG, phoneAyG, phoneAzG)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { }
    }

    private val phoneGyroListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!phoneSensorsActive || channelActive) return
            val v = event.values
            if (v.size < 3) return
            val toDps = 180.0 / Math.PI
            phoneGxDps = (v[0] * toDps).toFloat()
            phoneGyDps = (v[1] * toDps).toFloat()
            // Giro horario (derecha) positivo, igual que el detector de curvas en vivo.
            phoneGzDps = (-v[2] * toDps).toFloat()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) { }
    }

    /**
     * Calcula roll y pitch a partir de la gravedad en los ejes de la moto según la postura, los
     * suaviza con un paso bajo y publica la muestra con el yaw del rumbo. Convención de la app:
     * roll = giro alrededor del avance y pitch = cabeceo (+ arriba).
     */
    private fun updatePhoneAttitude(ax: Float, ay: Float, az: Float) {
        val attitude = phoneGravityAttitude(ax, ay, az) ?: return
        val rollG = attitude.first
        val pitchG = attitude.second
        phoneSmoothRoll = if (phoneSmoothRoll.isFinite()) {
            phoneSmoothRoll + (rollG - phoneSmoothRoll) * PHONE_GRAVITY_ALPHA
        } else rollG
        phoneSmoothPitch = if (phoneSmoothPitch.isFinite()) {
            phoneSmoothPitch + (pitchG - phoneSmoothPitch) * PHONE_GRAVITY_ALPHA
        } else pitchG
        publishPhoneOrientation(phoneSmoothRoll, phoneSmoothPitch, phoneRotationYaw)
    }

    /**
     * Roll y pitch (grados) de la gravedad medida en ejes del móvil, remapeada a los ejes de la moto.
     * En reposo el acelerómetro (y el sensor de gravedad) miden la reacción al peso, hacia arriba.
     * Devuelve null si la lectura no es fiable (aceleración casi horizontal o invertida).
     */
    private fun phoneGravityAttitude(ax: Float, ay: Float, az: Float): Pair<Float, Float>? {
        if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) return null
        val (axisX, axisY) = phoneAxisRemap(phoneMount)
        val ex = phoneAxisVector(axisX)
        val ey = phoneAxisVector(axisY)
        val ez = floatArrayOf(
            ex[1] * ey[2] - ex[2] * ey[1],
            ex[2] * ey[0] - ex[0] * ey[2],
            ex[0] * ey[1] - ex[1] * ey[0]
        )
        val aRight = ax * ex[0] + ay * ex[1] + az * ex[2]
        val aForward = ax * ey[0] + ay * ey[1] + az * ey[2]
        val aUp = ax * ez[0] + ay * ez[1] + az * ez[2]
        if (aUp <= 0.05f) return null
        // Convención de la app (+ arriba): pitch positivo con el borde superior levantado.
        val roll = Math.toDegrees(atan2(-aRight.toDouble(), aUp.toDouble())).toFloat().coerceIn(-90f, 90f)
        val pitch = Math.toDegrees(atan2(aForward.toDouble(), aUp.toDouble())).toFloat().coerceIn(-90f, 90f)
        return roll to pitch
    }

    /** Vector unitario en ejes del móvil del eje lógico indicado por una constante AXIS_* de Android. */
    private fun phoneAxisVector(axis: Int): FloatArray = when (axis) {
        SensorManager.AXIS_X -> floatArrayOf(1f, 0f, 0f)
        SensorManager.AXIS_Y -> floatArrayOf(0f, 1f, 0f)
        SensorManager.AXIS_Z -> floatArrayOf(0f, 0f, 1f)
        SensorManager.AXIS_MINUS_X -> floatArrayOf(-1f, 0f, 0f)
        SensorManager.AXIS_MINUS_Y -> floatArrayOf(0f, -1f, 0f)
        else -> floatArrayOf(0f, 0f, -1f)
    }

    private fun startPhoneSensors() {
        if (sensorSource != SENSOR_SOURCE_PHONE) return
        if (phoneSensorsActive || channelActive || bluetoothGatt != null) return
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel == null) {
            phoneFallbackStatus = false
            return
        }
        // Actitud: sensor de gravedad del sistema (o acelerómetro). Rumbo: vector de rotación
        // completo (con magnetómetro) o, si no hay, vector de juego.
        val gravity = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val rotation = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val game = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val heading = rotation ?: game
        resetImuStreamState()
        phoneHeadingUsesMagnetometer = rotation != null
        phoneGravitySensorActive = gravity != null
        phoneMagneticAzimuth = Float.NaN
        phoneRotationYaw = Float.NaN
        phoneSmoothRoll = Float.NaN
        phoneSmoothPitch = Float.NaN
        phoneAxG = Float.NaN; phoneAyG = Float.NaN; phoneAzG = Float.NaN
        phoneGxDps = Float.NaN; phoneGyDps = Float.NaN; phoneGzDps = Float.NaN
        // 50 Hz en todos los sensores: la columna de PITCH, el medidor de roll y la brújula reciben
        // lecturas más frecuentes y se mueven con más suavidad.
        val accelRegistered = sensorManager.registerListener(
            phoneAccelListener, accel, SensorManager.SENSOR_DELAY_GAME
        )
        if (!accelRegistered) {
            phoneFallbackStatus = false
            return
        }
        if (gravity != null) {
            sensorManager.registerListener(phoneGravityListener, gravity, SensorManager.SENSOR_DELAY_GAME)
        }
        if (heading != null) {
            sensorManager.registerListener(phoneHeadingListener, heading, SensorManager.SENSOR_DELAY_GAME)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
            sensorManager.registerListener(phoneGyroListener, it, SensorManager.SENSOR_DELAY_GAME)
        }
        phoneSensorsActive = true
        phoneFallbackStatus = true
        showPhoneFallbackStatus()
    }

    private fun stopPhoneSensors() {
        if (!phoneSensorsActive) return
        sensorManager.unregisterListener(phoneHeadingListener)
        sensorManager.unregisterListener(phoneGravityListener)
        sensorManager.unregisterListener(phoneAccelListener)
        sensorManager.unregisterListener(phoneGyroListener)
        phoneGravitySensorActive = false
        phoneSensorsActive = false
        phoneFallbackStatus = false
    }

    private fun ensurePhoneSensors() {
        if (sensorSource != SENSOR_SOURCE_PHONE) return
        if (!phoneSensorsActive) startPhoneSensors()
        if (phoneSensorsActive) showPhoneFallbackStatus()
        else setSensorStatus("Sensores del teléfono no disponibles", warning, "ERROR", warning)
    }

    private fun showPhoneFallbackStatus() {
        if (!phoneSensorsActive || channelActive) return
        phoneFallbackStatus = true
        setSensorStatus("Sensores del teléfono", cyan, "SENSOR MÓVIL", lime)
        setSensorButton("Conectar sensor")
        updateConnectedDeviceLabel()
        updateDisconnectVisibility()
    }

    private fun publishPhoneOrientation(rollDeg: Float, pitchDeg: Float, yawDeg: Float) {
        if (!phoneSensorsActive || channelActive) return
        rollRaw = rollDeg
        pitchRaw = pitchDeg
        yaw = yawDeg
        if (phoneAxG.isFinite()) { ax = phoneAxG; ay = phoneAyG; az = phoneAzG }
        if (phoneGxDps.isFinite()) { gx = phoneGxDps; gy = phoneGyDps; gz = phoneGzDps }
        applyRollPitchOffsets()
        latestRawPacket = "phone"
        chipTime = "phone"
        emitImuSample(SystemClock.elapsedRealtime())
        scheduleUiRefresh()
    }

    /** Limpia el estado IMU y de curvas al cambiar entre WT901 y los sensores del teléfono. */
    private fun resetImuStreamState() {
        ax = Float.NaN; ay = Float.NaN; az = Float.NaN
        gx = Float.NaN; gy = Float.NaN; gz = Float.NaN
        mx = Float.NaN; my = Float.NaN; mz = Float.NaN
        q0 = Float.NaN; q1 = Float.NaN; q2 = Float.NaN; q3 = Float.NaN
        roll = Float.NaN; pitch = Float.NaN; yaw = Float.NaN
        rollRaw = Float.NaN; pitchRaw = Float.NaN
        phoneMagneticAzimuth = Float.NaN
        phoneRotationYaw = Float.NaN
        phoneSmoothRoll = Float.NaN
        phoneSmoothPitch = Float.NaN
        curveDetector.resetSession()
        curveSnapshot = CurveDetector.Snapshot.EMPTY
        previousYaw = Float.NaN
        fusedYawDelta = 0f
        imuCycleLastType = -1
        imuCycleLastElapsed = 0L
        lastImuSampleElapsed = 0L
        liveVibration.clear()
        liveVibrationG = Float.NaN
        liveLateralG = Float.NaN
        liveAccelG = Float.NaN
        chartSmoothRoll = Float.NaN
        chartSmoothPitch = Float.NaN
        liveChartBindings.forEach { it.chart.clear() }
        resetPeaks()
        refreshMetrics()
    }

    private fun normaliseAngleDelta(from: Float, to: Float): Float {
        if (!from.isFinite() || !to.isFinite()) return 0f
        var delta = to - from
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        return delta
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2.0) * sin(dp / 2.0) +
            cos(p1) * cos(p2) * sin(dl / 2.0) * sin(dl / 2.0)
        return (6371000.0 * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))).toFloat()
    }

    private fun gpsBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        var b = Math.toDegrees(atan2(y, x)).toFloat()
        if (b < 0f) b += 360f
        return b
    }

    /** Carga la nivelación de la fuente activa: WT901 y teléfono guardan sus offsets por separado. */
    private fun loadOffsetsForSource() {
        val phone = sensorSource == SENSOR_SOURCE_PHONE
        rollOffsetDeg = prefs.getFloat(if (phone) KEY_ROLL_OFFSET_PHONE else KEY_ROLL_OFFSET, 0f)
        pitchOffsetDeg = prefs.getFloat(if (phone) KEY_PITCH_OFFSET_PHONE else KEY_PITCH_OFFSET, 0f)
        if (::levelOffsetValue.isInitialized) levelOffsetValue.text = levelOffsetLabel()
    }

    /** Guarda la nivelación actual en las claves de la fuente activa. */
    private fun persistOffsetsForSource() {
        val phone = sensorSource == SENSOR_SOURCE_PHONE
        prefs.edit()
            .putFloat(if (phone) KEY_ROLL_OFFSET_PHONE else KEY_ROLL_OFFSET, rollOffsetDeg)
            .putFloat(if (phone) KEY_PITCH_OFFSET_PHONE else KEY_PITCH_OFFSET, pitchOffsetDeg)
            .apply()
    }

    private fun applyRollPitchOffsets() {
        roll = if (rollRaw.isFinite()) normalizeDeg180(rollRaw - rollOffsetDeg) else Float.NaN
        pitch = if (pitchRaw.isFinite()) normalizeDeg180(pitchRaw - pitchOffsetDeg) else Float.NaN
    }

    private fun normalizeDeg180(value: Float): Float {
        var v = value
        while (v > 180f) v -= 360f
        while (v < -180f) v += 360f
        return v
    }

    private fun levelOffsetLabel(): String =
        "Offset actual: roll ${formatSignedDeg(rollOffsetDeg)} · pitch ${formatSignedDeg(pitchOffsetDeg)}"

    private fun formatSignedDeg(value: Float): String =
        String.format(Locale.US, "%+.1f°", value)

    private fun zeroLevel() {
        if (!rollRaw.isFinite() || !pitchRaw.isFinite()) {
            toast("No hay lectura del sensor todavía. Conecta el sensor y espera a recibir datos.")
            return
        }
        rollOffsetDeg = rollRaw
        pitchOffsetDeg = pitchRaw
        persistOffsetsForSource()
        applyRollPitchOffsets()
        // Al recalibrar la referencia también se borran los máximos/mínimos alcanzados anteriores.
        resetPeaks()
        if (::levelOffsetValue.isInitialized) levelOffsetValue.text = levelOffsetLabel()
        refreshMetrics()
        toast("Nivel puesto a 0° (referencia guardada).")
    }

    private fun clearLevel() {
        rollOffsetDeg = 0f
        pitchOffsetDeg = 0f
        persistOffsetsForSource()
        applyRollPitchOffsets()
        if (::levelOffsetValue.isInitialized) levelOffsetValue.text = levelOffsetLabel()
        refreshMetrics()
        toast("Compensación de nivel quitada.")
    }

    private fun updateCurveDetector(sampleElapsedMs: Long) {
        val yawDelta = if (previousYaw.isFinite() && yaw.isFinite()) normaliseAngleDelta(previousYaw, yaw) else 0f
        fusedYawDelta += yawDelta
        curveDetector.process(
            elapsedMs = sampleElapsedMs,
            yawDeg = yaw,
            gyroZDps = gz,
            rollDeg = roll,
            speedKmh = currentSpeedKmh(),
            gpsBearingDeg = if (gpsFixFresh()) gpsBearing else Float.NaN
        )
        curveSnapshot = curveDetector.snapshot()
        previousYaw = yaw
    }

    private fun scheduleUiRefresh() {
        if (!resumed) return
        // En Rutas y Análisis no hay lecturas en vivo que refrescar.
        if (currentScreen != SCREEN_HOME && currentScreen != SCREEN_VIEW && currentScreen != SCREEN_SETTINGS) return
        if (uiRefreshQueued.compareAndSet(false, true)) {
            handler.postDelayed(uiRefreshRunnable, UI_REFRESH_MS)
        }
    }

    private fun updateRxDebugText() {
        if (!::rxDebugValue.isInitialized) return
        val kb = String.format(Locale.US, "%.1f", rxByteCount / 1024f)
        rxDebugValue.text = "$rxNotificationCount notif · $kb KB · $decodedFrameCount tramas\n" +
            "Últimos bytes: $lastNotificationHex"
    }

    private fun registerAppReceiver() {
        val filter = IntentFilter().apply {
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(appReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(appReceiver, filter)
    }

    private fun shareRide(file: File) {
        if (isRecording && file.name == currentRecordingFileName()) {
            toast("Detén la grabación antes de compartir la ruta.")
            return
        }
        try {
            // El FileProvider ya expone files/rides: se comparte el CSV original sin copiarlo a caché.
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Ruta RiderSense-Luky · ${formatRideName(file)}")
                putExtra(Intent.EXTRA_TEXT, "Ruta grabada con RiderSense-Luky. Adjuntado CSV para análisis.")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("Ruta RiderSense-Luky", uri)
            }
            startActivity(Intent.createChooser(intent, "Compartir ruta por"))
        } catch (error: Exception) {
            toast("No se pudo compartir la ruta: ${error.localizedMessage ?: "error"}")
        }
    }

    private fun importRouteRequest() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/csv", "application/csv", "text/comma-separated-values"))
        }
        startActivityForResult(intent, IMPORT_REQUEST)
    }

    private fun importRoute(uri: Uri) {
        val directory = File(filesDir, "rides").apply { mkdirs() }
        if (RouteImport.routeLimitReached(directory)) {
            toast("Has alcanzado el máximo de rutas guardadas (${RouteImport.MAX_ROUTE_FILES}).")
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var destination = File(directory, "Ruta_importada_$stamp.csv")
        var index = 2
        while (destination.exists()) {
            destination = File(directory, "Ruta_importada_${stamp}_$index.csv")
            index++
        }
        val appContext = applicationContext
        Thread({
            val error = RouteImport.copyRouteCsv(appContext, uri, destination)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error != null) {
                    toast("No se pudo importar la ruta: $error")
                } else {
                    refreshRides()
                    toast("Ruta importada: ${formatRideName(destination)}")
                }
            }
        }, "RouteImport").start()
    }

    private fun exportRide(file: File) {
        exportFile = file
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/csv"
            putExtra(Intent.EXTRA_TITLE, file.name)
        }
        startActivityForResult(intent, EXPORT_REQUEST)
    }

    @Deprecated("Uses document picker result API for broad Android 11 compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        if (requestCode == IMPORT_REQUEST) {
            data?.data?.let(::importRoute)
            return
        }
        if (requestCode != EXPORT_REQUEST) return
        val source = exportFile ?: return
        val destination: Uri = data?.data ?: return
        try {
            contentResolver.openOutputStream(destination)?.use { output -> FileInputStream(source).use { it.copyTo(output) } }
            toast(if (source.extension.equals("zip", true)) "Rutas exportadas correctamente." else "Ruta exportada correctamente.")
        } catch (error: Exception) {
            toast("No se pudo exportar la ruta: ${error.localizedMessage ?: "error"}")
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Evaluación del piloto: umbrales, análisis y comparativa
    // ---------------------------------------------------------------------------------------------

    private fun loadThresholds() {
        val defaults = EvalThresholds()
        evalThresholds = EvalThresholds(
            accelHarshMs2 = prefs.getFloat(KEY_EVAL_ACCEL, defaults.accelHarshMs2),
            brakeHarshMs2 = prefs.getFloat(KEY_EVAL_BRAKE, defaults.brakeHarshMs2),
            leanHighDeg = prefs.getFloat(KEY_EVAL_LEAN, defaults.leanHighDeg),
            leanMinSpeedKmh = prefs.getFloat(KEY_EVAL_LEAN_MIN_SPEED, defaults.leanMinSpeedKmh),
            leanRateDps = prefs.getFloat(KEY_EVAL_LEAN_RATE, defaults.leanRateDps),
            speedLimitKmh = prefs.getFloat(KEY_EVAL_SPEED_LIMIT, defaults.speedLimitKmh),
            vibrationHighG = prefs.getFloat(KEY_EVAL_VIBRATION, defaults.vibrationHighG)
        )
    }

    private fun saveThresholds() {
        prefs.edit()
            .putFloat(KEY_EVAL_ACCEL, evalThresholds.accelHarshMs2)
            .putFloat(KEY_EVAL_BRAKE, evalThresholds.brakeHarshMs2)
            .putFloat(KEY_EVAL_LEAN, evalThresholds.leanHighDeg)
            .putFloat(KEY_EVAL_LEAN_MIN_SPEED, evalThresholds.leanMinSpeedKmh)
            .putFloat(KEY_EVAL_LEAN_RATE, evalThresholds.leanRateDps)
            .putFloat(KEY_EVAL_SPEED_LIMIT, evalThresholds.speedLimitKmh)
            .putFloat(KEY_EVAL_VIBRATION, evalThresholds.vibrationHighG)
            .apply()
        updateLiveChartReferences()
    }

    /** Fila con deslizador estándar y valor visible para un umbral de evaluación. */
    private fun addThresholdRow(
        parent: LinearLayout,
        title: String,
        min: Float,
        max: Float,
        step: Float,
        initial: Float,
        defaultValue: Float,
        formatValue: (Float) -> String,
        onChange: (Float) -> Unit
    ) {
        val steps = ((max - min) / step).roundToInt().coerceAtLeast(1)
        val block = column().apply { setPadding(0, dp(12), 0, dp(2)) }
        val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(
            text(title, 12, ink, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val valueView = text(formatValue(initial), 12, lime, true).apply { fontFeatureSettings = "tnum" }
        head.addView(valueView)
        block.addView(head)
        fun valueAt(position: Int): Float = ((min + position * step) * 100f).roundToInt() / 100f
        val seek = SeekBar(this).apply {
            this.max = steps
            progressTintList = ColorStateList.valueOf(lime)
            thumbTintList = ColorStateList.valueOf(lime)
            progressBackgroundTintList = ColorStateList.valueOf(Color.rgb(52, 63, 74))
            setPadding(0, dp(4), 0, dp(4))
        }
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = valueAt(progress)
                valueView.text = formatValue(value)
                if (fromUser) onChange(value)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) { }
            override fun onStopTrackingTouch(bar: SeekBar?) { saveThresholds() }
        }
        seek.progress = ((initial - min) / step).roundToInt().coerceIn(0, steps)
        seek.setOnSeekBarChangeListener(listener)
        block.addView(
            seek,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        parent.addView(block)
        // Permite que "Restablecer valores" devuelva el deslizador y su etiqueta a los valores por defecto.
        thresholdUpdaters.add {
            val position = ((defaultValue - min) / step).roundToInt().coerceIn(0, steps)
            seek.setOnSeekBarChangeListener(null)
            seek.progress = position
            valueView.text = formatValue(valueAt(position))
            seek.setOnSeekBarChangeListener(listener)
        }
    }

    private fun blockColor(block: Int): Int = when (block) {
        RideAnalyzer.BLOCK_SMOOTH -> warning
        RideAnalyzer.BLOCK_CURVES -> violet
        RideAnalyzer.BLOCK_SPEED -> cyan
        RideAnalyzer.BLOCK_VIBRATION -> danger
        else -> secondary
    }

    private fun scoreColor(score: Float): Int = when {
        score >= 85f -> lime
        score >= 70f -> cyan
        score >= 50f -> warning
        else -> danger
    }

    private fun formatAnalysisPts(value: Float): String =
        if (kotlin.math.abs(value - value.roundToInt()) < 0.05f) value.roundToInt().toString()
        else String.format(Locale.getDefault(), "%.1f", value)

    private fun analysisHeader(subtitle: String): LinearLayout {
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(backButton { showScreen(SCREEN_HOME) }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val titleCol = column().apply { setPadding(dp(12), 0, 0, 0) }
        titleCol.addView(text("Análisis", 20, ink, true))
        titleCol.addView(text(subtitle, 11, muted).apply { setPadding(0, dp(2), 0, 0) })
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return header
    }

    private fun analysisRow(label: String, value: String, valueColor: Int = ink): LinearLayout = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        addView(text(label, 12, secondary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(
            text(value, 12, valueColor, true).apply {
                fontFeatureSettings = "tnum"
                gravity = Gravity.END
            }
        )
    }

    /** Abre la ficha de análisis de una ruta y lanza el análisis en segundo plano. */
    private fun openAnalysis(file: File) {
        val token = ++analysisLoadToken
        ++analysisCompareToken
        analysisFile = file
        analysisResult = null
        analysisHighlightMs = null
        analysisChartIndex = 0
        analysisChartView = null
        analysisChartChips.clear()
        analysisChartsCard = null
        analysisEventRows.clear()
        analysisCursorReadout = null
        analysisStatsTitle = null
        analysisWindowStatValues.clear()
        analysisGlobalStatValues.clear()
        analysisEventsToggle = null
        analysisShowMarkers = true
        analysisSeriesLegend = null
        analysisSeriesLegendScroll = null
        analysisPresetButtons.clear()
        comparisonContainer = null
        analysisContent.removeAllViews()
        analysisContent.addView(analysisHeader(formatRideName(file)))
        val loadingCard = card().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(26), dp(18), dp(26))
        }
        val progress = ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(lime)
        }
        loadingCard.addView(progress, LinearLayout.LayoutParams(dp(28), dp(28)))
        loadingCard.addView(
            text("Analizando la ruta…", 13, secondary).apply {
                setPadding(0, dp(12), 0, 0)
                gravity = Gravity.CENTER
            }
        )
        analysisContent.addView(loadingCard, topMargin(28))
        showScreen(SCREEN_ANALYSIS, animate = false)
        val thresholds = evalThresholds
        Thread {
            val result = RideAnalyzer.analyze(file, thresholds, includeCharts = true)
            runOnUiThread {
                if (token != analysisLoadToken || currentScreen != SCREEN_ANALYSIS || analysisFile != file) {
                    return@runOnUiThread
                }
                analysisResult = result
                renderAnalysis(file, result)
            }
        }.start()
    }

    private fun renderAnalysis(file: File, result: RideAnalysis) {
        analysisContent.removeAllViews()
        analysisContent.addView(analysisHeader(formatRideName(file)))

        // --- Tarjeta principal: nota global, perfil y bloques ---
        val mainCard = card()
        mainCard.addView(cardTitle("EVALUACIÓN DEL PILOTO", "0–100"))
        val scoreRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(4))
        }
        val global = result.globalScore
        val globalColor = if (global != null) scoreColor(global) else secondary
        scoreRow.addView(
            text(global?.let { it.roundToInt().toString() } ?: "—", 46, globalColor, true).apply {
                fontFeatureSettings = "tnum"
            }
        )
        scoreRow.addView(
            text("/ 100", 12, muted, true).apply { setPadding(dp(6), 0, 0, dp(10)) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        scoreRow.addView(
            text(result.profile, 11, globalColor, true).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(100).toFloat()
                    setColor(Color.argb(28, Color.red(globalColor), Color.green(globalColor), Color.blue(globalColor)))
                    setStroke(
                        dp(1),
                        Color.argb(120, Color.red(globalColor), Color.green(globalColor), Color.blue(globalColor))
                    )
                }
            }
        )
        mainCard.addView(scoreRow)
        mainCard.addView(
            text(
                if (global != null) "La nota combina suavidad, curvas, velocidad y vibración con los pesos de cada bloque."
                else "No hay datos suficientes para calcular una nota.",
                10, muted
            ).apply { setLineSpacing(dp(2).toFloat(), 1f) }
        )

        result.blocks.forEach { block ->
            val blockColumn = column().apply { setPadding(0, dp(14), 0, 0) }
            val blockHead = row().apply { gravity = Gravity.CENTER_VERTICAL }
            blockHead.addView(
                text(block.title, 12, ink, true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            blockHead.addView(
                text("${(block.weight * 100f).roundToInt()} %", 10, muted, true).apply {
                    setPadding(0, 0, dp(10), 0)
                }
            )
            val score = block.score
            if (score == null) {
                blockHead.addView(text("Sin datos", 11, warning, true))
            } else {
                blockHead.addView(
                    text(score.toString(), 14, scoreColor(score.toFloat()), true).apply {
                        fontFeatureSettings = "tnum"
                    }
                )
            }
            blockColumn.addView(blockHead)
            val track = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(Color.rgb(38, 48, 58))
                }
            }
            if (score != null && score > 0) {
                val barColor = scoreColor(score.toFloat())
                val fill = View(this).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(barColor)
                    }
                }
                track.addView(
                    fill,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, score / 100f)
                )
                if (score < 100) {
                    track.addView(
                        View(this),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (100 - score) / 100f)
                    )
                }
            }
            blockColumn.addView(
                track,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)).apply { topMargin = dp(7) }
            )
            val summary = if (score != null && score < 100) "${block.summary} · −${100 - score} pts"
            else block.summary
            blockColumn.addView(
                text(summary, 10, muted).apply {
                    setPadding(0, dp(6), 0, 0)
                    setLineSpacing(dp(2).toFloat(), 1f)
                }
            )
            mainCard.addView(blockColumn)
        }
        analysisContent.addView(mainCard, topMargin(16))

        // --- Resumen numérico ---
        analysisContent.addView(sectionLabel("RESUMEN"), topMargin(22).apply { bottomMargin = dp(10) })
        val summaryCard = card()
        summaryCard.addView(analysisRow("Duración", formatDuration(result.durationMs)))
        summaryCard.addView(analysisRow("En movimiento", formatDuration(result.movingMs)))
        summaryCard.addView(
            analysisRow("Distancia", String.format(Locale.getDefault(), "%.2f km", result.distanceKm))
        )
        summaryCard.addView(
            analysisRow(
                "Velocidad media",
                result.avgSpeedKmh?.let { String.format(Locale.getDefault(), "%.1f km/h", it) } ?: "—"
            )
        )
        summaryCard.addView(
            analysisRow(
                "Velocidad máxima",
                result.maxSpeedKmh?.let { String.format(Locale.getDefault(), "%.0f km/h", it) } ?: "—"
            )
        )
        summaryCard.addView(
            analysisRow(
                "Inclinación máxima",
                result.maxLeanDeg?.let { String.format(Locale.getDefault(), "%.1f°", it) } ?: "—"
            )
        )
        summaryCard.addView(
            analysisRow(
                "Inclinación p90",
                result.p90LeanDeg?.let { String.format(Locale.getDefault(), "%.1f°", it) } ?: "—"
            )
        )
        summaryCard.addView(analysisRow("Curvas detectadas", result.curveCount.toString()))
        summaryCard.addView(
            analysisRow(
                "Curva máxima",
                result.maxCurveAngleDeg?.let { String.format(Locale.getDefault(), "%.0f°", it) } ?: "—"
            )
        )
        summaryCard.addView(
            analysisRow(
                "Vibración media",
                result.vibrRmsG?.let { String.format(Locale.getDefault(), "%.3f g", it) } ?: "—"
            )
        )
        analysisContent.addView(summaryCard)

        // --- Eventos ---
        analysisContent.addView(
            sectionLabel("EVENTOS · ${result.events.size}"),
            topMargin(22).apply { bottomMargin = dp(10) }
        )
        val eventsCard = card().apply { setPadding(dp(14), dp(10), dp(14), dp(10)) }
        if (result.events.isEmpty()) {
            eventsCard.addView(
                text("Sin eventos destacados con los umbrales actuales.", 12, muted).apply {
                    setPadding(dp(4), dp(8), dp(4), dp(8))
                }
            )
        } else {
            analysisEventRows.clear()
            result.events.forEach { event ->
                val eventRow = row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(9), dp(4), dp(9))
                    isClickable = true
                    background = pressable(Color.TRANSPARENT, 10)
                    contentDescription = "${event.label}: ${event.detail}. Resaltar en la gráfica"
                    setOnClickListener { highlightEvent(event) }
                }
                analysisEventRows.add(event to eventRow)
                eventRow.addView(
                    View(this).apply { background = circle(blockColor(event.block)) },
                    LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) }
                )
                val info = column()
                info.addView(text(event.label, 12, ink, true))
                info.addView(text(event.detail, 10, muted).apply { setPadding(0, dp(2), 0, 0) })
                eventRow.addView(
                    info,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
                )
                eventRow.addView(
                    text(
                        formatDuration(event.timeMs),
                        10, secondary, mono = true
                    )
                )
                val hasPenalty = event.points > 0.01f
                eventRow.addView(
                    text(
                        if (hasPenalty) "−${formatAnalysisPts(event.points)}" else "info",
                        11,
                        if (hasPenalty) danger else muted,
                        true
                    ).apply {
                        setPadding(dp(10), 0, 0, 0)
                        fontFeatureSettings = "tnum"
                    }
                )
                eventsCard.addView(eventRow)
            }
        }
        analysisContent.addView(eventsCard)

        // --- Gráficas de la sesión completa ---
        analysisContent.addView(
            sectionLabel("GRÁFICAS DE LA RUTA"),
            topMargin(22).apply { bottomMargin = dp(10) }
        )
        val chartsCard = card().apply { setPadding(dp(16), dp(14), dp(14), dp(14)) }
        chartsCard.addView(
            text(
                "Toca la gráfica para colocar el cursor y leer el valor; arrástralo para moverlo. " +
                    "Arrastra fuera del cursor para desplazarte, usa pinza o botones para el zoom y el mini-mapa " +
                    "inferior para saltar a otro tramo. Doble toque: ver la ruta completa.",
                10, muted
            ).apply { setLineSpacing(dp(2).toFloat(), 1f) }
        )
        val chipsRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), dp(4), dp(8))
        }
        analysisChartChips.clear()
        listOf("Inclinación", "Velocidad", "A. lateral", "Vibración", "Incl. vs Vel.").forEachIndexed { index, name ->
            val chip = text(name, 9, secondary, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(7), dp(6), dp(7), dp(6))
                isClickable = true
                setOnClickListener {
                    analysisChartIndex = index
                    refreshAnalysisChart()
                }
            }
            analysisChartChips.add(chip)
            chipsRow.addView(
                chip,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(6)
                }
            )
        }
        chartsCard.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(chipsRow)
            }
        )
        val chart = TimeSeriesChartView(this)
        analysisChartView = chart
        chart.onViewportChanged = { updateAnalysisChartReadout() }
        chart.onCursorChanged = { updateAnalysisCursorSelection() }

        fun chartToolButton(label: String, description: String, onClick: () -> Unit): TextView =
            text(label, 10, lime, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = pressable(Color.rgb(19, 25, 31), 10, strokeColor = Color.rgb(62, 76, 88))
                isClickable = true
                contentDescription = description
                setOnClickListener { onClick() }
            }
        val toolsRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(6))
        }
        toolsRow.addView(
            chartToolButton("‹", "Evento anterior") { jumpAnalysisEvent(-1) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(4)
            }
        )
        toolsRow.addView(
            chartToolButton("›", "Evento siguiente") { jumpAnalysisEvent(1) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(6)
            }
        )
        val eventsToggle = text("Eventos", 10, lime, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            contentDescription = "Mostrar u ocultar las marcas de eventos"
            setOnClickListener {
                analysisShowMarkers = !analysisShowMarkers
                styleAnalysisEventsToggle()
                chart.showMarkers = analysisShowMarkers
            }
        }
        analysisEventsToggle = eventsToggle
        toolsRow.addView(eventsToggle)
        toolsRow.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        toolsRow.addView(
            chartToolButton("−", "Alejar") { chart.zoomArchiveOut() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(4)
            }
        )
        toolsRow.addView(
            chartToolButton("100%", "Ver la ruta completa") { chart.resetArchiveZoom() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(4)
            }
        )
        toolsRow.addView(chartToolButton("+", "Acercar") { chart.zoomArchiveIn() })
        chartsCard.addView(toolsRow)
        styleAnalysisEventsToggle()

        val presetsRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        analysisPresetButtons.clear()
        listOf("30 s" to 30_000L, "1 min" to 60_000L, "5 min" to 300_000L, "Todo" to -1L).forEach { (label, spanMs) ->
            val preset = text(label, 9, secondary, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(5), dp(9), dp(5))
                isClickable = true
                setOnClickListener {
                    if (spanMs < 0L) chart.resetArchiveZoom() else chart.setArchiveWindow(spanMs)
                }
            }
            analysisPresetButtons.add(spanMs to preset)
            presetsRow.addView(
                preset,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(4)
                }
            )
        }
        presetsRow.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        chartsCard.addView(presetsRow)

        val actionsRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        fun chartActionButton(label: String, description: String, onClick: () -> Unit): TextView =
            text(label, 10, lime, true).apply {
                gravity = Gravity.CENTER
                background = pressable(Color.rgb(19, 25, 31), 10, strokeColor = Color.rgb(62, 76, 88))
                isClickable = true
                contentDescription = description
                setOnClickListener { onClick() }
            }
        actionsRow.addView(
            chartActionButton("COMPARTIR PNG", "Exportar la gráfica como imagen PNG") {
                shareAnalysisChartPng(chart)
            },
            LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) }
        )
        actionsRow.addView(
            chartActionButton("AMPLIAR", "Ver la gráfica en pantalla completa") {
                openAnalysisChartFullscreen()
            },
            LinearLayout.LayoutParams(0, dp(36), 1f)
        )
        chartsCard.addView(actionsRow)

        chartsCard.addView(
            chart,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(248))
        )

        val seriesLegend = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), 0, 0)
        }
        analysisSeriesLegend = seriesLegend
        val seriesLegendScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(seriesLegend)
        }
        analysisSeriesLegendScroll = seriesLegendScroll
        chartsCard.addView(seriesLegendScroll)

        val cursorReadout = text("Toca la gráfica para leer el valor en un punto.", 11, muted).apply {
            setPadding(dp(2), dp(10), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
            fontFeatureSettings = "tnum"
        }
        analysisCursorReadout = cursorReadout
        chartsCard.addView(cursorReadout)

        val statsTitle = text("", 9, muted, true).apply {
            setPadding(dp(2), dp(10), 0, 0)
            letterSpacing = 0.08f
        }
        analysisStatsTitle = statsTitle
        chartsCard.addView(statsTitle)

        val statsTable = column()
        analysisWindowStatValues.clear()
        analysisGlobalStatValues.clear()
        val statsHeader = row().apply { gravity = Gravity.CENTER_VERTICAL }
        statsHeader.addView(View(this), LinearLayout.LayoutParams(dp(54), dp(1)))
        statsHeader.addView(
            text("VENTANA", 9, muted, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        statsHeader.addView(
            text("RUTA COMPLETA", 9, muted, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        statsTable.addView(statsHeader)
        listOf("MÍN", "MEDIA", "MÁX").forEach { metric ->
            val statRow = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }
            statRow.addView(
                text(metric, 9, muted, true),
                LinearLayout.LayoutParams(dp(54), ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            val windowValue = text("—", 11, ink, true).apply {
                fontFeatureSettings = "tnum"
            }
            val globalValue = text("—", 11, secondary, true).apply {
                fontFeatureSettings = "tnum"
            }
            analysisWindowStatValues.add(windowValue)
            analysisGlobalStatValues.add(globalValue)
            statRow.addView(windowValue, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            statRow.addView(globalValue, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            statsTable.addView(statRow)
        }
        chartsCard.addView(statsTable)

        val markerLegend = row().apply {
            setPadding(dp(2), dp(10), 0, 0)
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            RideAnalyzer.BLOCK_SMOOTH to "Suavidad",
            RideAnalyzer.BLOCK_CURVES to "Curvas",
            RideAnalyzer.BLOCK_SPEED to "Ritmo",
            RideAnalyzer.BLOCK_VIBRATION to "Vibración"
        ).forEach { (block, label) ->
            if (result.events.none { it.block == block }) return@forEach
            markerLegend.addView(
                View(this).apply { background = circle(blockColor(block)) },
                LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(5) }
            )
            markerLegend.addView(
                text(label, 9, secondary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(10)
                }
            )
        }
        if (result.events.isNotEmpty()) chartsCard.addView(markerLegend)
        analysisChartsCard = chartsCard
        analysisContent.addView(chartsCard)

        // --- Comparativa ---
        analysisContent.addView(sectionLabel("COMPARATIVA"), topMargin(22).apply { bottomMargin = dp(10) })
        val compareButton = button("Comparar con otras rutas", Color.TRANSPARENT, lime).apply {
            textSize = 13f
            background = pressable(Color.TRANSPARENT, 14, strokeColor = Color.rgb(62, 76, 88))
            setOnClickListener { openCompareDialog(file) }
        }
        analysisContent.addView(
            compareButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
        )
        val comparison = column()
        comparisonContainer = comparison
        analysisContent.addView(comparison, topMargin(10))

        // --- Fiabilidad y limitaciones ---
        val noteCard = card().apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
        noteCard.addView(cardLabel("FIABILIDAD Y LIMITACIONES"))
        val notes = ArrayList<String>()
        notes.addAll(result.warnings)
        notes.add(
            "La inclinación depende del montaje y la calibración del sensor; el GPS a 1 Hz solo detecta " +
                "aceleradas y frenadas sostenidas (≥ 1 s)."
        )
        notes.add(
            "Análisis orientativo de la conducción: no es un peritaje ni un consejo de seguridad. " +
                "No aumentes la inclinación para mejorar la nota."
        )
        if (result.blocks.any { it.score == null }) {
            notes.add(
                "Los bloques sin datos suficientes se excluyen y su peso se reparte entre los disponibles; " +
                    "se necesita al menos la mitad del peso total para calcular la nota global."
            )
        }
        notes.forEach { note ->
            noteCard.addView(
                text("• $note", 10, if (result.warnings.contains(note)) warning else muted).apply {
                    setPadding(0, dp(8), 0, 0)
                    setLineSpacing(dp(2).toFloat(), 1f)
                }
            )
        }
        analysisContent.addView(noteCard, topMargin(14))

        refreshAnalysisChart()
        analysisScroll.scrollTo(0, 0)
    }

    /** Redibuja la gráfica de análisis con el tipo seleccionado y el resaltado actual. */
    private fun refreshAnalysisChart() {
        val chart = analysisChartView ?: return
        val result = analysisResult ?: return
        analysisChartChips.forEachIndexed { index, chip ->
            val active = index == analysisChartIndex
            chip.background = if (active) {
                pressable(Color.argb(42, 190, 245, 75), 100, Color.argb(120, 190, 245, 75))
            } else {
                pressable(Color.rgb(21, 28, 34), 100, Color.rgb(43, 53, 62))
            }
            chip.setTextColor(if (active) lime else secondary)
        }
        populateAnalysisChart(chart, result, analysisChartIndex, keepViewport = true)
        rebuildAnalysisSeriesLegend()
        updateAnalysisChartReadout()
    }

    /** Define series, colores y escala de cada tipo de gráfica de análisis. */
    private fun configureAnalysisChart(chart: TimeSeriesChartView, index: Int) {
        when (index) {
            0 -> chart.configure(
                listOf(
                    TimeSeriesChartView.Series("Roll", lime),
                    TimeSeriesChartView.Series("Pitch", cyan)
                ),
                decimals = 0, symmetric = true, minSpan = 20f
            )
            1 -> chart.configure(
                listOf(TimeSeriesChartView.Series("Velocidad", lime)),
                decimals = 0, zeroBase = true, minSpan = 10f
            )
            2 -> chart.configure(
                listOf(TimeSeriesChartView.Series("A. lateral", cyan)),
                decimals = 2, zeroBase = true, minSpan = 0.2f
            )
            3 -> chart.configure(
                listOf(TimeSeriesChartView.Series("Vibración", warning)),
                decimals = 3, zeroBase = true, minSpan = 0.05f
            )
            4 -> chart.configure(
                listOf(
                    TimeSeriesChartView.Series("Roll", lime),
                    TimeSeriesChartView.Series("Velocidad", cyan)
                ),
                decimals = 0, symmetric = true, minSpan = 20f,
                dualAxis = true, secondaryDecimals = 0
            )
            else -> chart.configure(
                listOf(TimeSeriesChartView.Series("Vibración", warning)),
                decimals = 3, zeroBase = true, minSpan = 0.05f
            )
        }
    }

    /** Series de datos de la gráfica indicada; la primera es la principal para las estadísticas. */
    private fun analysisChartSeries(data: AnalysisCharts, index: Int): List<FloatArray> = when (index) {
        0 -> listOf(data.roll, data.pitch)
        1 -> listOf(data.speed)
        2 -> listOf(data.lateral)
        4 -> listOf(data.roll, data.speed)
        else -> listOf(data.vibration)
    }

    private fun analysisChartValues(data: AnalysisCharts, index: Int = analysisChartIndex): FloatArray =
        analysisChartSeries(data, index).first()

    /** Límite de velocidad configurado, o null si está desactivado (200 km/h = sin límite). */
    private fun analysisSpeedLimitKmh(): Float? {
        val limit = evalThresholds.speedLimitKmh
        return if (limit.isFinite() && limit > 0f && limit < 200f) limit else null
    }

    /** Carga en la vista los datos, series, sombreados, marcas y líneas de referencia del análisis. */
    private fun populateAnalysisChart(
        chart: TimeSeriesChartView,
        result: RideAnalysis,
        index: Int,
        keepViewport: Boolean
    ) {
        val data = result.charts
        configureAnalysisChart(chart, index)
        val markers = result.events.map { TimeSeriesChartView.Marker(it.timeMs, blockColor(it.block)) }
        chart.curveSpans = if (index == 0 || index == 4) {
            data.curves.map { TimeSeriesChartView.CurveSpan(it.startMs, it.endMs, it.direction) }
        } else emptyList()
        val limit = analysisSpeedLimitKmh()
        chart.referenceLine = if (index == 1 && limit != null) {
            TimeSeriesChartView.ReferenceLine(limit, danger, "Límite ${limit.roundToInt()} km/h")
        } else null
        chart.speedMarks = if (index == 1) {
            result.events.filter {
                it.block == RideAnalyzer.BLOCK_SMOOTH &&
                    (it.kind == RideAnalyzer.KIND_ACCEL || it.kind == RideAnalyzer.KIND_BRAKE)
            }.map { TimeSeriesChartView.SpeedMark(it.timeMs, it.kind == RideAnalyzer.KIND_BRAKE) }
        } else emptyList()
        chart.showMarkers = analysisShowMarkers
        chart.setArchivedData(
            data.timesMs,
            analysisChartSeries(data, index),
            data.spanMs,
            markers,
            keepViewport = keepViewport
        )
        chart.highlightedMarkerMs = analysisHighlightMs
    }

    /** Formatea un valor con la unidad de la gráfica activa. */
    private fun formatAnalysisChartValue(index: Int, value: Float): String {
        if (value.isNaN() || !value.isFinite()) return "—"
        return when (index) {
            0, 4 -> String.format(Locale.getDefault(), "%.0f°", value)
            1 -> String.format(Locale.getDefault(), "%.0f km/h", value)
            2 -> String.format(Locale.getDefault(), "%.2f g", value)
            else -> String.format(Locale.getDefault(), "%.3f g", value)
        }
    }

    /** Etiqueta corta de la serie activa. */
    private fun analysisChartLabel(index: Int): String = when (index) {
        0 -> "Inclinación"
        1 -> "Velocidad"
        2 -> "A. lateral"
        3 -> "Vibración"
        else -> "Incl. vs Vel."
    }

    /** Texto "serie valor" (o "Roll · Pitch" en inclinación) para el cursor y la vista ampliada. */
    private fun formatAnalysisCursorValue(index: Int, values: List<Float>): String = when (index) {
        0 -> "Roll ${formatAnalysisChartValue(0, values.getOrElse(0) { Float.NaN })} · " +
            "Pitch ${formatAnalysisChartValue(0, values.getOrElse(1) { Float.NaN })}"
        4 -> "Roll ${formatAnalysisChartValue(0, values.getOrElse(0) { Float.NaN })} · " +
            "Velocidad ${formatAnalysisChartValue(1, values.getOrElse(1) { Float.NaN })}"
        else -> "${analysisChartLabel(index)} ${formatAnalysisChartValue(index, values.firstOrNull() ?: Float.NaN)}"
    }

    /** Línea del cursor con hora, valores y evento cercano. */
    private fun analysisCursorLine(
        index: Int,
        cursorMs: Long,
        values: List<Float>,
        events: List<AnalysisEvent>
    ): String {
        val nearest = events.minByOrNull { abs(it.timeMs - cursorMs) }
            ?.takeIf { abs(it.timeMs - cursorMs) <= TimeSeriesChartView.HIGHLIGHT_TOLERANCE_MS }
        val base = "${formatDuration(cursorMs)} · ${formatAnalysisCursorValue(index, values)}"
        return if (nearest != null) "$base · Evento: ${nearest.label}" else base
    }

    /** Estadísticas globales (mín, media, máx) de la serie principal. */
    private fun analysisGlobalStats(values: FloatArray): Triple<Float, Float, Float>? {
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        var sum = 0.0
        var count = 0
        for (value in values) {
            if (!value.isFinite()) continue
            lo = kotlin.math.min(lo, value)
            hi = kotlin.math.max(hi, value)
            sum += value
            count++
        }
        return if (count == 0) null else Triple(lo, (sum / count).toFloat(), hi)
    }

    /** Actualiza el texto del cursor y las estadísticas de la ventana visible y de la ruta. */
    private fun updateAnalysisChartReadout() {
        val chart = analysisChartView ?: return
        val result = analysisResult ?: return
        val cursor = chart.cursorTimeMs
        val readout = analysisCursorReadout
        if (readout != null) {
            if (cursor == null) {
                readout.text = "Toca la gráfica para leer el valor en un punto."
                readout.setTextColor(muted)
            } else {
                readout.text = analysisCursorLine(analysisChartIndex, cursor, chart.valuesAt(cursor), result.events)
                readout.setTextColor(ink)
            }
        }
        val seriesNote = if (analysisChartIndex == 0 || analysisChartIndex == 4) "Roll · " else ""
        val stats = chart.windowStats()
        analysisStatsTitle?.text = if (stats == null) {
            "ESTADÍSTICAS · ${seriesNote}Ventana visible sin datos"
        } else {
            "ESTADÍSTICAS · ${seriesNote}Ventana ${formatDuration(stats.startMs)}–${formatDuration(stats.endMs)}"
        }
        val windowValues = if (stats == null) listOf(Float.NaN, Float.NaN, Float.NaN)
        else listOf(stats.minValue, stats.avgValue, stats.maxValue)
        analysisWindowStatValues.forEachIndexed { index, view ->
            view.text = formatAnalysisChartValue(
                analysisChartIndex,
                windowValues.getOrElse(index) { Float.NaN }
            )
        }
        val global = analysisGlobalStats(analysisChartValues(result.charts))
        val globalValues = if (global == null) listOf(Float.NaN, Float.NaN, Float.NaN)
        else listOf(global.first, global.second, global.third)
        analysisGlobalStatValues.forEachIndexed { index, view ->
            view.text = formatAnalysisChartValue(
                analysisChartIndex,
                globalValues.getOrElse(index) { Float.NaN }
            )
        }
        updateAnalysisPresetStyles()
    }

    /** Al mover el cursor sobre un evento, lo resalta también en la lista. */
    private fun updateAnalysisCursorSelection() {
        val result = analysisResult ?: return
        val chart = analysisChartView ?: return
        val cursor = chart.cursorTimeMs
        val nearest = if (cursor != null) {
            result.events.minByOrNull { abs(it.timeMs - cursor) }
                ?.takeIf { abs(it.timeMs - cursor) <= TimeSeriesChartView.HIGHLIGHT_TOLERANCE_MS }
        } else null
        val previous = analysisHighlightMs
        analysisHighlightMs = nearest?.timeMs
        if (chart.highlightedMarkerMs != analysisHighlightMs) chart.highlightedMarkerMs = analysisHighlightMs
        if (previous != analysisHighlightMs) updateAnalysisEventRowStyles()
        updateAnalysisChartReadout()
    }

    /** Aplica el estilo de fila seleccionada a los eventos resaltados. */
    private fun updateAnalysisEventRowStyles() {
        val highlight = analysisHighlightMs
        analysisEventRows.forEach { (event, row) ->
            val selected = highlight != null && abs(event.timeMs - highlight) <= TimeSeriesChartView.HIGHLIGHT_TOLERANCE_MS
            row.background = if (selected) {
                pressable(Color.argb(40, 190, 245, 75), 10, Color.argb(120, 190, 245, 75))
            } else {
                pressable(Color.TRANSPARENT, 10)
            }
        }
    }

    private fun styleAnalysisEventsToggle() {
        val toggle = analysisEventsToggle ?: return
        toggle.background = if (analysisShowMarkers) {
            pressable(Color.argb(42, 190, 245, 75), 100, Color.argb(120, 190, 245, 75))
        } else {
            pressable(Color.rgb(19, 25, 31), 10, strokeColor = Color.rgb(62, 76, 88))
        }
        toggle.setTextColor(if (analysisShowMarkers) lime else muted)
    }

    /** Reconstruye la leyenda de series y capas superpuestas según la gráfica activa. */
    private fun rebuildAnalysisSeriesLegend() {
        val legend = analysisSeriesLegend ?: return
        val scroll = analysisSeriesLegendScroll
        legend.removeAllViews()
        fun addMarker(view: View, label: String, marginEndOfView: Int = 5) {
            legend.addView(
                view,
                LinearLayout.LayoutParams(view.layoutParams?.width ?: dp(7), view.layoutParams?.height ?: dp(7)).apply {
                    marginEnd = dp(marginEndOfView)
                }
            )
            legend.addView(
                text(label, 9, secondary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(10)
                }
            )
        }
        fun addDot(color: Int, label: String) {
            addMarker(View(this).apply { background = circle(color) }, label)
        }
        fun addSwatch(color: Int, label: String) {
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(color)
                    cornerRadius = dp(2).toFloat()
                }
            }
            legend.addView(
                swatch,
                LinearLayout.LayoutParams(dp(12), dp(7)).apply { marginEnd = dp(5) }
            )
            legend.addView(
                text(label, 9, secondary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(10)
                }
            )
        }
        fun addDashed(color: Int, label: String) {
            val line = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(color)
                    cornerRadius = dp(1).toFloat()
                }
            }
            legend.addView(
                line,
                LinearLayout.LayoutParams(dp(14), dp(2)).apply { marginEnd = dp(5) }
            )
            legend.addView(
                text(label, 9, secondary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(10)
                }
            )
        }
        fun addGlyph(symbol: String, color: Int, label: String) {
            legend.addView(
                text(symbol, 8, color, true),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(4)
                }
            )
            legend.addView(
                text(label, 9, secondary),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(10)
                }
            )
        }
        when (analysisChartIndex) {
            0 -> {
                addDot(lime, "Roll")
                addDot(cyan, "Pitch")
                addSwatch(Color.argb(110, 190, 245, 75), "Curva derecha")
                addSwatch(Color.argb(110, 229, 94, 82), "Curva izquierda")
            }
            1 -> {
                addDot(lime, "Velocidad")
                analysisSpeedLimitKmh()?.let { limit -> addDashed(danger, "Límite ${limit.roundToInt()} km/h") }
                val marks = analysisChartView?.speedMarks.orEmpty()
                if (marks.any { !it.braking }) {
                    addGlyph("▲", lime, "Acelerada")
                }
                if (marks.any { it.braking }) {
                    addGlyph("▼", danger, "Frenada")
                }
            }
            2 -> addDot(cyan, "A. lateral")
            3 -> addDot(warning, "Vibración")
            4 -> {
                addDot(lime, "Roll · eje izq.")
                addDot(cyan, "Velocidad · eje der.")
                addSwatch(Color.argb(110, 190, 245, 75), "Curva derecha")
                addSwatch(Color.argb(110, 229, 94, 82), "Curva izquierda")
            }
            else -> addDot(warning, "Vibración")
        }
        scroll?.visibility = if (legend.childCount > 0) View.VISIBLE else View.GONE
    }

    /** Resalta el preset de ventana activo según la duración visible. */
    private fun updateAnalysisPresetStyles() {
        if (analysisPresetButtons.isEmpty()) return
        val chart = analysisChartView ?: return
        val total = analysisResult?.charts?.spanMs ?: 0L
        val current = chart.currentWindowSpanMs()
        analysisPresetButtons.forEach { (spanMs, button) ->
            val full = spanMs < 0L
            val expected = if (full) total else kotlin.math.min(spanMs, total).coerceAtLeast(1L)
            val active = if (total <= 0L) full else current in (expected - 400L)..(expected + 400L)
            button.background = if (active) {
                pressable(Color.argb(42, 190, 245, 75), 100, Color.argb(120, 190, 245, 75))
            } else {
                pressable(Color.rgb(19, 25, 31), 10, strokeColor = Color.rgb(62, 76, 88))
            }
            button.setTextColor(if (active) lime else secondary)
        }
    }

    /** Genera un PNG de la gráfica activa (con su zoom y cursor actuales) y lo comparte. */
    private fun shareAnalysisChartPng(sourceChart: TimeSeriesChartView) {
        val result = analysisResult ?: return
        val file = analysisFile
        if (result.charts.timesMs.isEmpty()) {
            toast("No hay datos para exportar.")
            return
        }
        try {
            val index = analysisChartIndex
            val density = resources.displayMetrics.density
            val widthPx = (540f * density).toInt().coerceAtLeast(720)
            val margin = (22f * density).toInt()
            val chartHeight = (300f * density).toInt()
            val headerHeight = (118f * density).toInt()
            val footerHeight = (130f * density).toInt()
            val heightPx = headerHeight + chartHeight + footerHeight

            val exportChart = TimeSeriesChartView(this)
            populateAnalysisChart(exportChart, result, index, keepViewport = false)
            sourceChart.archiveViewport()?.let { (startMs, spanMs) ->
                exportChart.setArchiveViewportWindow(startMs, spanMs)
            }
            exportChart.cursorTimeMs = sourceChart.cursorTimeMs
            exportChart.highlightedMarkerMs = analysisHighlightMs
            val chartWidth = widthPx - margin * 2
            exportChart.measure(
                View.MeasureSpec.makeMeasureSpec(chartWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(chartHeight, View.MeasureSpec.EXACTLY)
            )
            exportChart.layout(0, 0, chartWidth, chartHeight)

            val snapshot = exportChart.archiveViewport()
            val windowStats = exportChart.windowStats()
            val global = analysisGlobalStats(analysisChartValues(result.charts))
            val scaledDensity = resources.displayMetrics.scaledDensity
            fun sp(value: Float): Float = value * scaledDensity
            fun paint(color: Int, size: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT): Paint =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    textSize = sp(size)
                    textAlign = align
                    typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
                }

            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(12, 16, 20))

            val left = margin.toFloat()
            canvas.drawText("RIDERSENSE-LUKY", left, margin + sp(22f), paint(harleyOrange, 22f, bold = true))
            val routeName = file?.let { formatRideName(it) } ?: "Ruta"
            val routeBaseline = margin + sp(22f) + sp(24f)
            canvas.drawText(routeName, left, routeBaseline, paint(ink, 16f, bold = true))
            val windowText = snapshot?.let { (startMs, spanMs) ->
                if (result.charts.spanMs > 0L && spanMs >= result.charts.spanMs - 500L) {
                    "Ruta completa 00:00–${formatDuration(spanMs)}"
                } else {
                    "Ventana ${formatDuration(startMs)}–${formatDuration(startMs + spanMs)} de " +
                        formatDuration(result.charts.spanMs)
                }
            } ?: formatDuration(result.charts.spanMs)
            val seriesLabel = when (index) {
                0 -> "Inclinación · Roll (lima) y Pitch (cian)"
                1 -> "Velocidad GPS"
                2 -> "Aceleración lateral"
                3 -> "Vibración"
                else -> "Incl. vs Vel. · Roll (lima, eje izq.) y Velocidad (cian, eje der.)"
            }
            canvas.drawText(
                "$seriesLabel · $windowText",
                left, routeBaseline + sp(20f), paint(muted, 11f)
            )
            val chartTop = headerHeight.toFloat()
            canvas.save()
            canvas.translate(left, chartTop)
            exportChart.draw(canvas)
            canvas.restore()

            var y = chartTop + chartHeight + sp(22f)
            val note = if (index == 0 || index == 4) "Roll · " else ""
            canvas.drawText("ESTADÍSTICAS · ${note}Ventana visible", left, y, paint(muted, 9f, bold = true))
            y += sp(20f)
            canvas.drawText(
                if (windowStats == null) "Sin datos" else
                    "mín ${formatAnalysisChartValue(index, windowStats.minValue)} · " +
                        "media ${formatAnalysisChartValue(index, windowStats.avgValue)} · " +
                        "máx ${formatAnalysisChartValue(index, windowStats.maxValue)}",
                left, y, paint(secondary, 11f)
            )
            y += sp(22f)
            canvas.drawText(
                if (global == null) "Ruta completa · sin datos" else
                    "Ruta completa · mín ${formatAnalysisChartValue(index, global.first)} · " +
                        "media ${formatAnalysisChartValue(index, global.second)} · " +
                        "máx ${formatAnalysisChartValue(index, global.third)}",
                left, y, paint(muted, 11f)
            )
            y += sp(24f)
            canvas.drawText("Generado con RiderSense-Luky ${versionLabel()}", left, y, paint(muted, 9f))
            exportChart.cursorTimeMs?.let { cursorMs ->
                canvas.drawText(
                    "Cursor ${formatDuration(cursorMs)}",
                    widthPx - margin.toFloat(), y, paint(muted, 9f, align = Paint.Align.RIGHT)
                )
            }

            val outDir = File(cacheDir, "shared").apply { mkdirs() }
            // Solo se conserva la última gráfica compartida para no acumular PNG en la caché.
            outDir.listFiles { f -> f.isFile && f.name.endsWith(".png", ignoreCase = true) }?.forEach { it.delete() }
            val outFile = File(outDir, "grafica_${file?.nameWithoutExtension ?: "ruta"}.png")
            FileOutputStream(outFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bitmap.recycle()

            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Gráfica RiderSense-Luky · $routeName")
                putExtra(Intent.EXTRA_TEXT, "Gráfica de $routeName generada con RiderSense-Luky.")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = android.content.ClipData.newRawUri("Gráfica RiderSense-Luky", uri)
            }
            startActivity(Intent.createChooser(intent, "Compartir gráfica por"))
        } catch (error: Exception) {
            toast("No se pudo exportar la gráfica: ${error.localizedMessage ?: "error"}")
        }
    }

    /** Serie de una ruta para el índice de métrica de comparación (0 incl., 1 vel., 2 lateral, 3 vibración). */
    private fun comparisonMetricValues(charts: AnalysisCharts, metric: Int): FloatArray = when (metric) {
        0 -> charts.roll
        1 -> charts.speed
        2 -> charts.lateral
        else -> charts.vibration
    }

    /** Remuestrea una serie sobre una rejilla de tiempos común (ms). */
    private fun resampleChartSeriesToTimes(times: LongArray, values: FloatArray, targetTimes: LongArray): FloatArray {
        val out = FloatArray(targetTimes.size) { Float.NaN }
        if (times.isEmpty() || values.isEmpty()) return out
        val last = times.size - 1
        var idx = 0
        for (i in targetTimes.indices) {
            val target = targetTimes[i]
            if (target < times[0] || target > times[last] + 500L) continue
            while (idx < last && times[idx + 1] <= target) idx++
            val leftValue = values.getOrElse(idx) { Float.NaN }
            if (idx < last && times[idx + 1] > target) {
                val rightValue = values.getOrElse(idx + 1) { Float.NaN }
                val gap = times[idx + 1] - times[idx]
                if (leftValue.isFinite() && rightValue.isFinite() && gap in 1L..3000L) {
                    val fraction = (target - times[idx]).toFloat() / gap
                    out[i] = leftValue + (rightValue - leftValue) * fraction
                    continue
                }
            }
            if (leftValue.isFinite() && target - times[idx] <= 1000L) out[i] = leftValue
        }
        return out
    }

    /** Valores de una métrica alineados por distancia (metros) usando la distancia GPS acumulada. */
    private fun distanceAlignedMetricValues(charts: AnalysisCharts, metric: Int, targetMeters: LongArray): FloatArray {
        val out = FloatArray(targetMeters.size) { Float.NaN }
        val dist = charts.distanceKm
        val values = comparisonMetricValues(charts, metric)
        val size = minOf(dist.size, values.size)
        val distances = ArrayList<Float>()
        val metricValues = ArrayList<Float>()
        var lastDistance = Float.NEGATIVE_INFINITY
        for (i in 0 until size) {
            val km = dist[i]
            if (!km.isFinite()) continue
            val meters = km * 1000f
            val value = values.getOrElse(i) { Float.NaN }
            if (meters > lastDistance + 0.01f) {
                distances.add(meters)
                metricValues.add(value)
                lastDistance = meters
            } else if (metricValues.isNotEmpty() && value.isFinite() && meters >= lastDistance - 0.01f) {
                metricValues[metricValues.size - 1] = value
            }
        }
        if (distances.isEmpty()) return out
        val maxDistance = distances[distances.size - 1]
        for (t in targetMeters.indices) {
            val target = targetMeters[t].toFloat()
            if (target > maxDistance) continue
            var lo = 0
            var hi = distances.size - 1
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (distances[mid] < target) lo = mid + 1 else hi = mid
            }
            val right = lo
            if (right == 0) {
                out[t] = metricValues[0]
                continue
            }
            val left = right - 1
            val v0 = metricValues[left]
            val v1 = metricValues[right]
            val d0 = distances[left]
            val d1 = distances[right]
            out[t] = when {
                v0.isFinite() && v1.isFinite() && d1 > d0 -> {
                    val fraction = ((target - d0) / (d1 - d0)).coerceIn(0f, 1f)
                    v0 + (v1 - v0) * fraction
                }
                v1.isFinite() -> v1
                else -> v0
            }
        }
        return out
    }

    private fun maxDistanceMeters(charts: AnalysisCharts): Float {
        var maxDistance = 0f
        for (km in charts.distanceKm) {
            if (km.isFinite() && km * 1000f > maxDistance) maxDistance = km * 1000f
        }
        return maxDistance
    }

    private fun formatDistanceLabel(meters: Long): String =
        if (meters >= 1000L) String.format(Locale.getDefault(), "%.2f km", meters / 1000f)
        else "$meters m"

    /**
     * Para cada muestra de la ruta actual devuelve el índice de la muestra más cercana de la otra ruta
     * si están a menos de [radiusMeters], o -1 si no coinciden geográficamente.
     */
    private fun nearestGeoMatches(current: AnalysisCharts, other: AnalysisCharts, radiusMeters: Float): IntArray {
        val currentSize = minOf(current.timesMs.size, current.lat.size, current.lon.size)
        val result = IntArray(currentSize) { -1 }
        val otherSize = minOf(other.lat.size, other.lon.size)
        if (currentSize == 0 || otherSize == 0) return result
        var latSum = 0.0
        var latCount = 0
        for (i in 0 until currentSize) {
            if (current.lat[i].isFinite() && current.lon[i].isFinite()) {
                latSum += current.lat[i]
                latCount++
            }
        }
        if (latCount == 0) return result
        val cosLat = kotlin.math.cos(Math.toRadians(latSum / latCount))
        val metersPerLat = 110_540.0
        val metersPerLon = 111_320.0 * cosLat
        val otherX = DoubleArray(otherSize)
        val otherY = DoubleArray(otherSize)
        for (j in 0 until otherSize) {
            val lat = other.lat[j]
            val lon = other.lon[j]
            if (lat.isFinite() && lon.isFinite()) {
                otherX[j] = lon * metersPerLon
                otherY[j] = lat * metersPerLat
            } else {
                otherX[j] = Double.NaN
                otherY[j] = Double.NaN
            }
        }
        val radiusSquared = radiusMeters.toDouble() * radiusMeters.toDouble()
        for (i in 0 until currentSize) {
            val lat = current.lat[i]
            val lon = current.lon[i]
            if (!lat.isFinite() || !lon.isFinite()) continue
            val x = lon * metersPerLon
            val y = lat * metersPerLat
            var best = -1
            var bestDistance = Double.MAX_VALUE
            for (j in 0 until otherSize) {
                val xj = otherX[j]
                if (!xj.isFinite()) continue
                val dx = xj - x
                val dy = otherY[j] - y
                val distance = dx * dx + dy * dy
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = j
                }
            }
            if (best >= 0 && bestDistance <= radiusSquared) result[i] = best
        }
        return result
    }

    /** Comparativa gráfica superpuesta entre la ruta actual y las rutas comparadas. */
    private fun openOverlayChartDialog(
        current: File,
        currentResult: RideAnalysis,
        others: List<Pair<File, RideAnalysis>>,
        labels: List<String>? = null
    ) {
        val sessions = listOf(current to currentResult) + others
        if (sessions.size < 2) return
        if (sessions.any { it.second.charts.timesMs.isEmpty() }) {
            toast("No hay datos de gráfica suficientes para comparar.")
            return
        }
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(panelTop, panelBottom)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), harleyStroke)
            }
        }
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        val titleCol = column()
        titleCol.addView(text("Gráficas superpuestas", 15, ink, true))
        titleCol.addView(
            text("Elige métrica y alineación", 9, muted).apply {
                setPadding(0, dp(2), 0, 0)
            }
        )
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(
            text("CERRAR", 11, harleyOrange, true, tracking = 0.08f).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = pressable(Color.TRANSPARENT, 10)
                setOnClickListener { dialog.dismiss() }
            }
        )
        root.addView(header)

        val content = column()
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        val scrollHeight = (resources.displayMetrics.heightPixels * 0.54f).toInt().coerceAtLeast(dp(220))
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight).apply {
                topMargin = dp(2)
            }
        )

        val colors = intArrayOf(lime, cyan, violet, warning)
        val names = sessions.mapIndexed { i, (file, _) ->
            labels?.getOrNull(i) ?: if (i == 0) "Actual" else shortRideName(file)
        }

        val metricChips = mutableListOf<TextView>()
        val alignChips = mutableListOf<TextView>()
        var metric = 0
        var alignMode = 0 // 0 = tiempo, 1 = distancia, 2 = lugar (GPS)
        var render: () -> Unit = {}
        val geoMatches = arrayOfNulls<IntArray>(sessions.size)

        fun chip(label: String, onClick: () -> Unit): TextView = text(label, 9, secondary, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
            isClickable = true
            setOnClickListener { onClick() }
        }
        fun styleChoice(view: TextView, active: Boolean) {
            view.background = if (active) {
                pressable(Color.argb(42, 190, 245, 75), 100, Color.argb(120, 190, 245, 75))
            } else {
                pressable(Color.rgb(21, 28, 34), 100, Color.rgb(43, 53, 62))
            }
            view.setTextColor(if (active) lime else secondary)
        }

        val metricRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(3))
        }
        listOf("Inclinación", "Velocidad", "A. lateral", "Vibración").forEachIndexed { index, label ->
            val choice = chip(label) {
                metric = index
                render()
            }
            metricChips.add(choice)
            metricRow.addView(
                choice,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(4) }
            )
        }
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(metricRow)
        })

        val alignRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        alignRow.addView(
            text("Alinear por", 9, muted, true),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(8) }
        )
        listOf("Tiempo" to 0, "Distancia" to 1, "Lugar (GPS)" to 2).forEach { (label, mode) ->
            val choice = chip(label) {
                alignMode = mode
                render()
            }
            alignChips.add(choice)
            alignRow.addView(
                choice,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(4) }
            )
        }
        content.addView(alignRow)

        val geoNote = text(
            "En modo lugar solo se dibuja la otra ruta en los tramos a menos de " +
                "${GPS_MATCH_RADIUS_M.toInt()} m de la actual.",
            9, muted
        ).apply {
            setPadding(dp(2), 0, 0, dp(4))
            setLineSpacing(dp(2).toFloat(), 1f)
            visibility = View.GONE
        }
        content.addView(geoNote)

        val chart = TimeSeriesChartView(this)
        val chartHeight = (resources.displayMetrics.heightPixels * 0.30f).toInt().coerceAtLeast(dp(200))
        content.addView(
            chart,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, chartHeight)
        )

        val readout = text("Toca la gráfica para leer los valores en un punto.", 10, muted).apply {
            setPadding(dp(2), dp(8), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
            fontFeatureSettings = "tnum"
        }
        content.addView(readout)

        val mapView = RouteMapView(this)
        mapView.setTracks(
            sessions.mapIndexed { i, (_, r) ->
                RouteMapView.Track(r.charts.lat, r.charts.lon, colors[i % colors.size])
            }
        )
        content.addView(
            mapView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(96)).apply {
                topMargin = dp(6)
            }
        )

        val tableScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val table = column().apply { setPadding(0, dp(8), 0, 0) }
        tableScroll.addView(table)
        content.addView(tableScroll)

        fun updateReadout() {
            val cursor = chart.cursorTimeMs
            if (cursor == null) {
                readout.text = "Toca la gráfica para leer los valores en un punto."
                readout.setTextColor(muted)
                return
            }
            val values = chart.valuesAt(cursor)
            val xText = if (alignMode == 1) formatDistanceLabel(cursor) else formatDuration(cursor)
            val parts = values.mapIndexed { i, value ->
                "${names.getOrElse(i) { "" }} ${formatAnalysisChartValue(metric, value)}"
            }
            readout.text = "$xText · " + parts.joinToString(" · ")
            readout.setTextColor(ink)
        }
        chart.onCursorChanged = { updateReadout() }
        chart.onViewportChanged = { updateReadout() }

        fun rebuildTable() {
            table.removeAllViews()
            val labelWidth = 82
            val colWidth = 86
            fun headerCell(value: String, color: Int, width: Int): TextView = text(value, 9, color, true).apply {
                gravity = Gravity.START
                maxLines = 2
                setPadding(dp(3), dp(4), dp(5), dp(4))
                layoutParams = LinearLayout.LayoutParams(dp(width), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            val headerRow = row()
            headerRow.addView(headerCell("MÉTRICA", secondary, labelWidth))
            sessions.forEachIndexed { i, _ ->
                headerRow.addView(headerCell(names[i], colors[i % colors.size], colWidth))
            }
            table.addView(headerRow)
            fun statRow(label: String, stats: List<Float?>) {
                val line = row().apply { gravity = Gravity.CENTER_VERTICAL }
                line.addView(
                    text(label, 9, muted, true).apply { setPadding(dp(3), dp(5), dp(5), dp(5)) },
                    LinearLayout.LayoutParams(dp(labelWidth), ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                stats.forEachIndexed { i, value ->
                    line.addView(
                        text(
                            if (value == null) "—" else formatAnalysisChartValue(metric, value),
                            11, if (i == 0) ink else secondary, true
                        ).apply {
                            fontFeatureSettings = "tnum"
                            setPadding(dp(3), dp(5), dp(5), dp(5))
                        },
                        LinearLayout.LayoutParams(dp(colWidth), ViewGroup.LayoutParams.WRAP_CONTENT)
                    )
                }
                table.addView(line)
            }
            val metricValues = sessions.map { (_, r) -> comparisonMetricValues(r.charts, metric) }
            val averages = metricValues.map { values ->
                var sum = 0.0
                var count = 0
                for (value in values) {
                    if (value.isFinite()) {
                        sum += value
                        count++
                    }
                }
                if (count == 0) null else (sum / count).toFloat()
            }
            val maximums = metricValues.map { values ->
                var top = Float.NEGATIVE_INFINITY
                var count = 0
                for (value in values) {
                    if (value.isFinite()) {
                        if (value > top) top = value
                        count++
                    }
                }
                if (count == 0) null else top
            }
            statRow("Media", averages)
            statRow("Máx", maximums)
            if (alignMode == 2) {
                val baseCharts = sessions[0].second.charts
                val baseSize = minOf(baseCharts.timesMs.size, baseCharts.lat.size, baseCharts.lon.size)
                var gpsPoints = 0
                for (i in 0 until baseSize) {
                    if (baseCharts.lat[i].isFinite() && baseCharts.lon[i].isFinite()) gpsPoints++
                }
                val coverageRow = row().apply { gravity = Gravity.CENTER_VERTICAL }
                coverageRow.addView(
                    text("Coincide GPS", 9, muted, true).apply { setPadding(dp(3), dp(5), dp(5), dp(5)) },
                    LinearLayout.LayoutParams(dp(labelWidth), ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                coverageRow.addView(
                    text(if (gpsPoints == 0) "—" else "100 %", 11, ink, true).apply {
                        fontFeatureSettings = "tnum"
                        setPadding(dp(3), dp(5), dp(5), dp(5))
                    },
                    LinearLayout.LayoutParams(dp(colWidth), ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                for (i in 1 until sessions.size) {
                    val matches = geoMatches[i] ?: IntArray(0)
                    val matched = matches.count { it >= 0 }
                    val percent = if (gpsPoints == 0) null else matched * 100f / gpsPoints
                    coverageRow.addView(
                        text(
                            if (percent == null) "—" else String.format(Locale.getDefault(), "%.0f %%", percent),
                            11, secondary, true
                        ).apply {
                            fontFeatureSettings = "tnum"
                            setPadding(dp(3), dp(5), dp(5), dp(5))
                        },
                        LinearLayout.LayoutParams(dp(colWidth), ViewGroup.LayoutParams.WRAP_CONTENT)
                    )
                }
                table.addView(coverageRow)
            }
        }

        render = {
            metricChips.forEachIndexed { i, choice -> styleChoice(choice, i == metric) }
            alignChips.forEachIndexed { i, choice -> styleChoice(choice, i == alignMode) }
            geoNote.visibility = if (alignMode == 2) View.VISIBLE else View.GONE
            val seriesList = sessions.mapIndexed { i, _ ->
                TimeSeriesChartView.Series(names[i], colors[i % colors.size])
            }
            when (metric) {
                0 -> chart.configure(seriesList, decimals = 0, symmetric = true, minSpan = 20f)
                1 -> chart.configure(seriesList, decimals = 0, zeroBase = true, minSpan = 10f)
                2 -> chart.configure(seriesList, decimals = 2, zeroBase = true, minSpan = 0.2f)
                else -> chart.configure(seriesList, decimals = 3, zeroBase = true, minSpan = 0.05f)
            }
            chart.distanceAxis = alignMode == 1
            chart.showMarkers = false
            when (alignMode) {
                0 -> {
                    val maxSpan = sessions.maxOf { it.second.charts.spanMs }.coerceAtLeast(1L)
                    val step = 500L
                    val count = (maxSpan / step).toInt() + 1
                    val times = LongArray(count) { it * step }
                    val values = sessions.map { (_, r) ->
                        resampleChartSeriesToTimes(r.charts.timesMs, comparisonMetricValues(r.charts, metric), times)
                    }
                    chart.setArchivedData(times, values, maxSpan, emptyList(), keepViewport = false)
                }
                1 -> {
                    val maxMeters = sessions.maxOf { maxDistanceMeters(it.second.charts) }
                    if (maxMeters < 10f) {
                        chart.setArchivedData(
                            LongArray(0), sessions.map { FloatArray(0) }, 1L, emptyList(), keepViewport = false
                        )
                    } else {
                        val span = maxMeters.roundToInt().toLong().coerceAtLeast(1L)
                        val count = minOf(600L, span + 1L).toInt().coerceAtLeast(2)
                        val times = LongArray(count) { span * it / (count - 1) }
                        val values = sessions.map { (_, r) -> distanceAlignedMetricValues(r.charts, metric, times) }
                        chart.setArchivedData(times, values, span, emptyList(), keepViewport = false)
                    }
                }
                else -> {
                    val base = sessions[0].second.charts
                    val times = base.timesMs
                    val values = sessions.mapIndexed { i, (_, r) ->
                        val metricValues = comparisonMetricValues(r.charts, metric)
                        if (i == 0) {
                            metricValues
                        } else {
                            val matches = geoMatches[i]
                                ?: nearestGeoMatches(base, r.charts, GPS_MATCH_RADIUS_M).also { geoMatches[i] = it }
                            FloatArray(times.size) { index ->
                                val match = matches.getOrElse(index) { -1 }
                                if (match >= 0) metricValues.getOrElse(match) { Float.NaN } else Float.NaN
                            }
                        }
                    }
                    chart.setArchivedData(times, values, base.spanMs, emptyList(), keepViewport = false)
                }
            }
            rebuildTable()
            updateReadout()
        }

        render()
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxWidth = resources.displayMetrics.widthPixels - dp(20)
            val width = (resources.displayMetrics.widthPixels * 0.96f).toInt().coerceAtMost(maxWidth)
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    /** Abre la gráfica activa en un diálogo grande con su propio cursor, zoom y mini-mapa. */
    private fun openAnalysisChartFullscreen() {
        val result = analysisResult ?: return
        val mainChart = analysisChartView ?: return
        if (result.charts.timesMs.isEmpty()) {
            toast("No hay datos para ampliar en esta ruta.")
            return
        }
        val index = analysisChartIndex
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(panelTop, panelBottom)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), harleyStroke)
            }
        }
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        val titleCol = column()
        titleCol.addView(text(analysisChartLabel(index), 15, ink, true))
        titleCol.addView(
            text("Doble toque: ver toda la ruta · mini-mapa para desplazarte", 9, muted).apply {
                setPadding(0, dp(2), 0, 0)
            }
        )
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(
            text("CERRAR", 11, harleyOrange, true, tracking = 0.08f).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = pressable(Color.TRANSPARENT, 10)
                setOnClickListener { dialog.dismiss() }
            }
        )
        root.addView(header)

        val dialogChart = TimeSeriesChartView(this)
        populateAnalysisChart(dialogChart, result, index, keepViewport = false)
        mainChart.archiveViewport()?.let { (startMs, spanMs) ->
            dialogChart.setArchiveViewportWindow(startMs, spanMs)
        }
        mainChart.cursorTimeMs?.let { dialogChart.cursorTimeMs = it }

        val dialogReadout = text("", 11, ink).apply {
            setPadding(dp(2), dp(10), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
            fontFeatureSettings = "tnum"
        }
        val dialogStats = text("", 9, secondary).apply {
            setPadding(dp(2), dp(6), 0, 0)
            fontFeatureSettings = "tnum"
        }
        fun updateDialogTexts() {
            val cursor = dialogChart.cursorTimeMs
            if (cursor == null) {
                dialogReadout.text = "Toca la gráfica para leer el valor en un punto."
                dialogReadout.setTextColor(muted)
            } else {
                dialogReadout.text = analysisCursorLine(index, cursor, dialogChart.valuesAt(cursor), result.events)
                dialogReadout.setTextColor(ink)
            }
            val stats = dialogChart.windowStats()
            val seriesNote = if (index == 0 || index == 4) "Roll · " else ""
            dialogStats.text = if (stats == null) {
                "ESTADÍSTICAS · ${seriesNote}Ventana visible sin datos"
            } else {
                "ESTADÍSTICAS · ${seriesNote}Ventana ${formatDuration(stats.startMs)}–${formatDuration(stats.endMs)} · " +
                    "mín ${formatAnalysisChartValue(index, stats.minValue)} · " +
                    "media ${formatAnalysisChartValue(index, stats.avgValue)} · " +
                    "máx ${formatAnalysisChartValue(index, stats.maxValue)}"
            }
        }
        dialogChart.onCursorChanged = { updateDialogTexts() }
        dialogChart.onViewportChanged = { updateDialogTexts() }

        val presetRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(6))
        }
        listOf("30 s" to 30_000L, "1 min" to 60_000L, "5 min" to 300_000L, "Todo" to -1L).forEach { (label, spanMs) ->
            val preset = text(label, 9, lime, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = pressable(Color.rgb(19, 25, 31), 10, strokeColor = Color.rgb(62, 76, 88))
                isClickable = true
                setOnClickListener {
                    if (spanMs < 0L) dialogChart.resetArchiveZoom() else dialogChart.setArchiveWindow(spanMs)
                }
            }
            presetRow.addView(
                preset,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(4)
                }
            )
        }
        presetRow.addView(View(this), LinearLayout.LayoutParams(0, dp(1), 1f))
        presetRow.addView(
            text("COMPARTIR PNG", 9, lime, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = pressable(Color.rgb(19, 25, 31), 10, strokeColor = Color.rgb(62, 76, 88))
                isClickable = true
                contentDescription = "Exportar la gráfica ampliada como imagen PNG"
                setOnClickListener { shareAnalysisChartPng(dialogChart) }
            }
        )
        root.addView(presetRow)

        val chartHeight = (resources.displayMetrics.heightPixels * 0.42f).toInt().coerceAtLeast(dp(240))
        root.addView(
            dialogChart,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, chartHeight)
        )
        root.addView(dialogReadout)
        root.addView(dialogStats)
        updateDialogTexts()

        dialog.setOnDismissListener {
            dialogChart.archiveViewport()?.let { (startMs, spanMs) ->
                mainChart.setArchiveViewportWindow(startMs, spanMs)
            }
            mainChart.cursorTimeMs = dialogChart.cursorTimeMs
        }
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxWidth = resources.displayMetrics.widthPixels - dp(20)
            val width = (resources.displayMetrics.widthPixels * 0.96f).toInt().coerceAtMost(maxWidth)
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    /** Salta al evento anterior o siguiente; da la vuelta al llegar a un extremo. */
    private fun jumpAnalysisEvent(direction: Int) {
        val result = analysisResult ?: return
        val events = result.events
        if (events.isEmpty()) {
            toast("Esta ruta no tiene eventos detectados.")
            return
        }
        val highlighted = analysisHighlightMs
        val cursor = analysisChartView?.cursorTimeMs
        val target = when {
            highlighted != null -> {
                val current = events.indexOfFirst {
                    abs(it.timeMs - highlighted) <= TimeSeriesChartView.HIGHLIGHT_TOLERANCE_MS
                }
                if (current >= 0) {
                    events[((current + direction) % events.size + events.size) % events.size]
                } else if (direction > 0) {
                    events.firstOrNull { it.timeMs > highlighted } ?: events.first()
                } else {
                    events.lastOrNull { it.timeMs < highlighted } ?: events.last()
                }
            }
            cursor != null -> {
                if (direction > 0) {
                    events.firstOrNull { it.timeMs > cursor } ?: events.first()
                } else {
                    events.lastOrNull { it.timeMs < cursor } ?: events.last()
                }
            }
            else -> if (direction > 0) events.first() else events.last()
        }
        highlightEvent(target)
    }

    /** Al tocar un evento se resalta su marca, se centra en la gráfica y se coloca el cursor. */
    private fun highlightEvent(event: AnalysisEvent) {
        analysisHighlightMs = event.timeMs
        analysisChartIndex = when (event.block) {
            RideAnalyzer.BLOCK_SMOOTH -> 1
            RideAnalyzer.BLOCK_CURVES -> 0
            RideAnalyzer.BLOCK_SPEED -> 1
            RideAnalyzer.BLOCK_VIBRATION -> 3
            else -> analysisChartIndex
        }
        val chart = analysisChartView
        if (chart != null) {
            chart.focusArchiveTime(event.timeMs)
            chart.cursorTimeMs = event.timeMs
        }
        refreshAnalysisChart()
        updateAnalysisEventRowStyles()
        updateAnalysisChartReadout()
        val card = analysisChartsCard ?: return
        analysisScroll.post { analysisScroll.smoothScrollTo(0, (card.top + dp(4)).coerceAtLeast(0)) }
    }

    /** Selector múltiple reutilizable para comparar rutas (desde Análisis o desde Rutas). */
    private fun showComparePicker(
        files: List<File>,
        title: String,
        minSelection: Int,
        maxSelection: Int,
        onConfirm: (List<File>) -> Unit
    ) {
        val labels = files.map { formatRideName(it) }.toTypedArray()
        val selected = sortedSetOf<Int>()
        var refreshPositive: (() -> Unit)? = null
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMultiChoiceItems(labels, null) { listDialog, which, isChecked ->
                if (isChecked) {
                    if (selected.size >= maxSelection) {
                        (listDialog as? AlertDialog)?.listView?.setItemChecked(which, false)
                        toast("Máximo $maxSelection rutas para comparar.")
                    } else {
                        selected.add(which)
                    }
                } else {
                    selected.remove(which)
                }
                refreshPositive?.invoke()
            }
            .setPositiveButton("Comparar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        refreshPositive = {
            val button = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            if (button != null) {
                val enabled = selected.size >= minSelection
                button.isEnabled = enabled
                button.alpha = if (enabled) 1f else 0.4f
            }
        }
        dialog.setOnShowListener {
            refreshPositive?.invoke()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (selected.size < minSelection) {
                    val message = if (minSelection <= 1) "Selecciona al menos una ruta."
                    else "Selecciona al menos $minSelection rutas para comparar."
                    toast(message)
                    return@setOnClickListener
                }
                val chosen = selected.map { files[it] }
                dialog.dismiss()
                onConfirm(chosen)
            }
        }
        dialog.show()
    }

    private fun openCompareDialog(current: File) {
        val others = File(filesDir, "rides").listFiles { f -> f.extension.equals("csv", true) }
            ?.filter { it.name != current.name }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        if (others.isEmpty()) {
            toast("No hay otras rutas guardadas para comparar.")
            return
        }
        showComparePicker(
            files = others,
            title = "Comparar con…",
            minSelection = 1,
            maxSelection = 3
        ) { selected -> runComparison(current, selected) }
    }

    /** «Comparar rutas» desde la pantalla Rutas: elige de 2 a 3 sesiones cualesquiera. */
    private fun openRoutesCompareDialog() {
        val files = File(filesDir, "rides").listFiles { f -> f.extension.equals("csv", true) }
            ?.filter { it.name != currentRecordingFileName() }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        if (files.size < 2) {
            toast("Necesitas al menos dos rutas para comparar.")
            return
        }
        showComparePicker(
            files = files,
            title = "Comparar rutas",
            minSelection = 2,
            maxSelection = 3
        ) { selected -> runRoutesComparison(selected) }
    }

    private fun runComparison(current: File, files: List<File>) {
        val container = comparisonContainer ?: return
        container.removeAllViews()
        container.addView(
            text(
                "Comparando ${files.size} ${if (files.size == 1) "ruta" else "rutas"}…",
                11, muted
            ).apply { setPadding(dp(4), dp(4), dp(4), 0) }
        )
        val token = ++analysisCompareToken
        val thresholds = evalThresholds
        val currentResult = analysisResult ?: return
        Thread {
            val others = files.map { it to RideAnalyzer.analyze(it, thresholds, includeCharts = true) }
            runOnUiThread {
                if (token != analysisCompareToken || currentScreen != SCREEN_ANALYSIS) return@runOnUiThread
                renderComparison(current, currentResult, others)
            }
        }.start()
    }

    /** Comparativa independiente de Análisis: se abre en su propio diálogo desde Rutas. */
    private fun runRoutesComparison(files: List<File>) {
        if (files.size < 2) return
        comparisonDialog?.dismiss()
        val token = ++routesCompareToken
        val thresholds = evalThresholds
        val dialog = Dialog(this)
        comparisonDialog = dialog
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(panelTop, panelBottom)
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), harleyStroke)
            }
        }
        val header = row().apply { gravity = Gravity.CENTER_VERTICAL }
        val titleCol = column()
        titleCol.addView(text("Comparativa de rutas", 15, ink, true))
        titleCol.addView(
            text("${files.size} sesiones · notas y métricas", 9, muted).apply {
                setPadding(0, dp(2), 0, 0)
            }
        )
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(
            text("CERRAR", 11, harleyOrange, true, tracking = 0.08f).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = pressable(Color.TRANSPARENT, 10)
                setOnClickListener { dialog.dismiss() }
            }
        )
        root.addView(header)
        val content = column()
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        val scrollHeight = (resources.displayMetrics.heightPixels * 0.62f).toInt().coerceAtLeast(dp(240))
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight).apply {
                topMargin = dp(6)
            }
        )
        content.addView(
            text(
                "Comparando ${files.size} rutas…",
                12, muted
            ).apply { setPadding(dp(4), dp(18), dp(4), dp(18)) }
        )
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            if (comparisonDialog === dialog) comparisonDialog = null
            if (token == routesCompareToken) ++routesCompareToken
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxWidth = resources.displayMetrics.widthPixels - dp(20)
            val width = (resources.displayMetrics.widthPixels * 0.96f).toInt().coerceAtMost(maxWidth)
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        Thread {
            val results = files.map { it to RideAnalyzer.analyze(it, thresholds, includeCharts = true) }
            runOnUiThread {
                if (token != routesCompareToken || !dialog.isShowing || isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                content.removeAllViews()
                content.addView(
                    buildComparisonCard(
                        current = files.first(),
                        currentResult = results.first().second,
                        others = results.drop(1),
                        labels = files.map { shortRideName(it) },
                        referenceLabel = "la primera ruta"
                    )
                )
            }
        }.start()
    }

    private fun renderComparison(
        current: File,
        currentResult: RideAnalysis,
        others: List<Pair<File, RideAnalysis>>
    ) {
        val container = comparisonContainer ?: return
        container.removeAllViews()
        container.addView(
            buildComparisonCard(
                current = current,
                currentResult = currentResult,
                others = others,
                labels = listOf("Actual") + others.map { shortRideName(it.first) },
                referenceLabel = "la ruta actual"
            )
        )
    }

    /** Construye la tarjeta comparativa reutilizada por Análisis y por Rutas. */
    private fun buildComparisonCard(
        current: File,
        currentResult: RideAnalysis,
        others: List<Pair<File, RideAnalysis>>,
        labels: List<String>,
        referenceLabel: String
    ): LinearLayout {
        val card = card().apply { setPadding(dp(14), dp(14), dp(12), dp(14)) }
        val sessions = listOf(current to currentResult) + others
        val colWidth = 82
        val labelWidth = 96
        fun cell(
            value: String,
            widthDp: Int,
            color: Int,
            bold: Boolean,
            alignEnd: Boolean = true,
            size: Int = 10
        ): TextView = text(value, size, color, bold).apply {
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)
            gravity = if (alignEnd) Gravity.END else Gravity.START
            maxLines = 2
            fontFeatureSettings = "tnum"
            setPadding(dp(3), dp(6), dp(3), dp(6))
        }
        val table = column()
        val headerRow = row()
        headerRow.addView(cell("MÉTRICA", labelWidth, secondary, true, alignEnd = false, size = 9))
        sessions.forEachIndexed { index, (file, _) ->
            val label = labels.getOrNull(index) ?: if (index == 0) "Actual" else shortRideName(file)
            headerRow.addView(cell(label, colWidth, if (index == 0) lime else ink, true, alignEnd = false, size = 9))
        }
        table.addView(headerRow)
        table.addView(
            View(this).apply { setBackgroundColor(divider) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        )

        fun addRow(title: String, values: List<String>, colors: List<Int>, bold: Boolean = false) {
            val r = row()
            r.addView(cell(title, labelWidth, secondary, false, alignEnd = false))
            values.forEachIndexed { index, value ->
                r.addView(cell(value, colWidth, colors.getOrElse(index) { ink }, bold))
            }
            table.addView(r)
            table.addView(
                View(this).apply { setBackgroundColor(Color.rgb(31, 40, 48)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            )
        }

        // Solo las notas se marcan como mejores o peores; velocidad e inclinación no se valoran aquí.
        fun compareColor(other: Float?, reference: Float?): Int = when {
            other == null || reference == null -> muted
            other > reference + 0.5f -> lime
            other < reference - 0.5f -> danger
            else -> ink
        }
        val globalValues = sessions.map { (_, r) -> r.globalScore?.roundToInt()?.toString() ?: "—" }
        val globalColors = sessions.mapIndexed { index, (_, r) ->
            if (index == 0) ink else compareColor(r.globalScore, currentResult.globalScore)
        }
        addRow("Nota", globalValues, globalColors, bold = true)
        addRow("Perfil", sessions.map { it.second.profile }, sessions.map { ink })
        currentResult.blocks.forEachIndexed { bIndex, block ->
            val reference = currentResult.blocks.getOrNull(bIndex)?.score?.toFloat()
            val values = sessions.map { (_, r) -> r.blocks.getOrNull(bIndex)?.score?.toString() ?: "—" }
            val colors = sessions.mapIndexed { index, (_, r) ->
                if (index == 0) ink else compareColor(r.blocks.getOrNull(bIndex)?.score?.toFloat(), reference)
            }
            addRow(block.title, values, colors)
        }
        addRow("Duración", sessions.map { formatDuration(it.second.durationMs) }, sessions.map { ink })
        addRow(
            "Distancia",
            sessions.map { String.format(Locale.getDefault(), "%.2f km", it.second.distanceKm) },
            sessions.map { ink }
        )
        addRow(
            "Vel. media",
            sessions.map {
                it.second.avgSpeedKmh?.let { v -> String.format(Locale.getDefault(), "%.1f km/h", v) } ?: "—"
            },
            sessions.map { ink }
        )
        addRow(
            "Vel. máx",
            sessions.map {
                it.second.maxSpeedKmh?.let { v -> String.format(Locale.getDefault(), "%.0f km/h", v) } ?: "—"
            },
            sessions.map { ink }
        )
        addRow(
            "Incl. máx",
            sessions.map {
                it.second.maxLeanDeg?.let { v -> String.format(Locale.getDefault(), "%.1f°", v) } ?: "—"
            },
            sessions.map { ink }
        )
        addRow("Curvas", sessions.map { it.second.curveCount.toString() }, sessions.map { ink })
        addRow("Eventos", sessions.map { it.second.events.size.toString() }, sessions.map { ink })

        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(table)
        }
        card.addView(scroll)
        card.addView(
            text(
                "Desliza en horizontal para ver todas las rutas. Verde: mejor que $referenceLabel; " +
                    "rojo: peor. Solo se comparan las notas; velocidad e inclinación se muestran sin valorar.",
                9, muted
            ).apply {
                setPadding(dp(3), dp(8), dp(3), 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
        )
        if (others.isNotEmpty()) {
            card.addView(
                button("Ver gráficas superpuestas", Color.TRANSPARENT, lime).apply {
                    textSize = 13f
                    background = pressable(Color.TRANSPARENT, 14, strokeColor = Color.rgb(62, 76, 88))
                    setOnClickListener { openOverlayChartDialog(current, currentResult, others, labels) }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                    topMargin = dp(10)
                }
            )
        }
        return card
    }

    private fun shortRideName(file: File): String {
        val raw = file.nameWithoutExtension
            .removePrefix("RiderSense_")
            .let { name ->
                val prefix = rideNameRegex.matchEntire(name)
                prefix?.groupValues?.get(2) ?: name
            }
        return try {
            val parsed = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(raw)
            if (parsed == null) raw.take(12)
            else SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(parsed.time))
        } catch (_: Exception) {
            raw.take(12)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Constructores visuales
    // ---------------------------------------------------------------------------------------------

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(panelTop, panelBottom)).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), stroke)
        }
        elevation = dp(2).toFloat()
    }

    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun text(
        value: String,
        size: Int,
        color: Int,
        bold: Boolean = false,
        tracking: Float = 0f,
        mono: Boolean = false
    ) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        letterSpacing = tracking
        typeface = when {
            mono -> Typeface.MONOSPACE
            bold -> Typeface.create("sans-serif", Typeface.BOLD)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        includeFontPadding = true
    }

    private fun sectionLabel(value: String) = text(value, 11, secondary, true, tracking = 0.14f).apply {
        setPadding(dp(4), 0, 0, 0)
    }

    private fun cardLabel(value: String) = text(value, 10, secondary, true, tracking = 0.12f)

    private fun cardTitle(label: String, trailing: String?): LinearLayout = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(
            text(label, 9, secondary, true, tracking = 0.08f).apply { maxLines = 1 },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (trailing != null) {
            addView(
                text(trailing, 9, lime, true, tracking = 0.06f).apply { maxLines = 1 },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
            )
        }
    }

    /** Fila "eje · valor" dentro de una tarjeta; devuelve la vista del valor para actualizarla. */
    private fun axisRow(parent: LinearLayout, axis: String): TextView {
        val value = text("—", 15, ink, true).apply {
            gravity = Gravity.END
            fontFeatureSettings = "tnum"
        }
        val line = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, 0)
            addView(text(axis, 11, muted, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
        }
        parent.addView(line)
        return value
    }

    /** Bloque centrado de etiqueta + valor para la fila de pitch/brújula/GPS bajo el medidor. */
    private fun statBlock(parent: LinearLayout, label: String): TextView {
        val col = column().apply { gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(text(label, 9, muted, true, tracking = 0.14f))
        val value = text("—", 16, ink, true).apply {
            setPadding(0, dp(4), 0, 0)
            fontFeatureSettings = "tnum"
        }
        col.addView(value)
        parent.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return value
    }

    private fun button(label: String, fill: Int, ink: Int) = Button(this).apply {
        text = label
        textSize = 14f
        isAllCaps = false
        letterSpacing = 0.02f
        setTextColor(ink)
        background = pressable(fill, 15)
        minHeight = dp(48)
        minimumHeight = dp(48)
        minWidth = 0
        minimumWidth = 0
        stateListAnimator = null
        gravity = Gravity.CENTER
    }

    private fun pressable(fill: Int, radius: Int, strokeColor: Int? = null): Drawable {
        val shape = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.argb(56, 255, 255, 255)), shape, null)
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    /** Interruptor con colores lima/gris; el callback se dispara solo con cambios del usuario. */
    private fun settingsSwitch(initial: Boolean, onChange: (Boolean) -> Unit): Switch {
        val control = Switch(this)
        control.isChecked = initial
        control.thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(lime, Color.rgb(124, 138, 150))
        )
        control.trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Color.argb(105, 190, 245, 75), Color.rgb(52, 63, 74))
        )
        control.setOnCheckedChangeListener { _, checked -> onChange(checked) }
        return control
    }

    /** Fila con título y descripción a la izquierda e interruptor a la derecha. */
    private fun switchRow(title: String, subtitle: String, control: View): LinearLayout = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        val info = column()
        info.addView(text(title, 13, ink, true))
        info.addView(text(subtitle, 10, muted).apply {
            setPadding(0, dp(3), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        addView(control)
    }

    /** Fila "etiqueta · valor" de la tarjeta Acerca de. */
    private fun aboutRow(label: String, value: String): LinearLayout = row().apply {
        setPadding(0, dp(5), 0, dp(5))
        addView(text(label, 11, muted), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(
            text(value, 11, ink, true).apply {
                gravity = Gravity.END
                maxLines = 2
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.6f)
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun topMargin(value: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(value)
        }

    private fun halfParams(first: Boolean) =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            if (first) marginEnd = dp(5) else marginStart = dp(5)
        }

    private fun format(value: Float): String = if (value.isNaN()) "—" else String.format(Locale.getDefault(), "%.1f", value)

    private fun formatAngle(value: Float): String = if (value.isNaN()) "—" else String.format(Locale.getDefault(), "%.1f°", value)

    /**
     * Rumbo 0-360° para la brújula (0 = norte, 90 = este).
     * El yaw del WT901 se invierte porque su ángulo crece en sentido antihorario. En el teléfono se
     * usa el azimut magnético del vector de rotación completo con el mismo signo que en la V-1.5
     * (-azimut): girando a la derecha los grados aumentan y a la izquierda disminuyen. Si el móvil
     * no tiene magnetómetro, se recurre al yaw del vector de actitud.
     */
    private fun magneticHeadingDeg(): Float {
        val raw: Float
        if (sensorSource == SENSOR_SOURCE_PHONE) {
            val azimuth = phoneMagneticAzimuth
            raw = if (azimuth.isFinite()) -azimuth else yaw
        } else {
            raw = -yaw
        }
        if (!raw.isFinite()) return Float.NaN
        return (((raw % 360f) + 360f) % 360f)
    }

    private fun formatHeading(heading: Float): String {
        if (heading.isNaN()) return "—"
        val degrees = heading.roundToInt().mod(360)
        return String.format(Locale.US, "%03d°", degrees)
    }

    private fun formatFixed(value: Float, decimals: Int): String =
        if (value.isNaN()) "—" else String.format(Locale.getDefault(), "%.${decimals}f", value)

    private fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000L
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        else String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    /** Nombra rutas nuevas y antiguas con rider + fecha. */
    private fun formatRideName(file: File): String {
        val raw = file.nameWithoutExtension
        val newName = rideNameRegex.matchEntire(raw)
        val oldName = raw.removePrefix("RiderSense_")
        val rider = newName?.groupValues?.get(1)?.replace('_', ' ')?.trim()
        val stamp = newName?.groupValues?.get(2) ?: oldName
        return try {
            val parsed = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(stamp)
            val date = if (parsed == null) raw.replace('_', ' ')
                else SimpleDateFormat("d MMM yyyy · HH:mm", Locale.getDefault()).format(Date(parsed.time))
            if (!rider.isNullOrBlank()) "$rider · $date" else date
        } catch (_: Exception) {
            raw.replace('_', ' ')
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    }

    private fun formatStorage(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    }

    private fun portText(value: Int): String = if (value < 0) "—" else value.toString()

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    /** Resultado de escaneo ya clasificado para el selector de sensores. */
    private data class FoundDevice(
        val device: BluetoothDevice,
        val name: String?,
        val rssi: Int,
        val witMotion: Boolean
    )

    /** Gráficas disponibles en «Ver → Gráficas», en el orden en que se muestran. */
    private enum class LiveChart(val id: String, val title: String, val label: String, val unit: String) {
        INCLINATION("incl", "INCLINACIÓN", "Inclinación (Roll y Pitch)", "±90°"),
        SPEED("speed", "VELOCIDAD GPS", "Velocidad GPS", "km/h"),
        LATERAL("lateral", "A. LATERAL", "Aceleración lateral", "g"),
        VIBRATION("vibration", "VIBRACIÓN", "Vibración", "g"),
        ACCEL("accel", "ACELERÓMETRO", "Acelerómetro (módulo)", "g"),
        GYRO("gyro", "GIROSCOPIO", "Giroscopio (eje Z)", "°/s")
    }

    /** Vistas asociadas a una gráfica en vivo para actualizarla sin buscarlas por la jerarquía. */
    private data class LiveChartBinding(
        val id: LiveChart,
        val card: LinearLayout,
        val chart: TimeSeriesChartView,
        val value: TextView
    )

    /** Tarjeta y texto de valor actual que devuelve el constructor de tarjetas de gráfica. */
    private data class ChartCardParts(val card: LinearLayout, val value: TextView)

    companion object {
        private const val PERMISSIONS_REQUEST = 7
        /** Radio (m) para considerar que dos rutas pasan por el mismo punto geográfico. */
        private const val GPS_MATCH_RADIUS_M = 45f
        private const val EXPORT_REQUEST = 8
        private const val IMPORT_REQUEST = 9
        private const val ACTION_SCAN = "scan"
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val ACTION_GPS = "gps"
        private const val ACTION_LIVE_GPS = "live_gps"
        private const val CONNECTION_TIMEOUT_MS = 10_000L
        private const val AUTO_RECONNECT_ATTEMPTS = 2
        private const val AUTO_RECONNECT_RETRY_DELAY_MS = 1_500L
        /** Refresco de la interfaz en vivo en Inicio/Ver/Configuración: 66 ms (≈15 Hz). */
        private const val UI_REFRESH_MS = 66L
        /** Paso bajo de la actitud por gravedad del teléfono (≈0,15 s de respuesta a 50 Hz). */
        private const val PHONE_GRAVITY_ALPHA = 0.25f
        /** Periodo de muestreo de las gráficas en vivo: 50 ms (20 Hz). */
        private const val SAMPLE_INTERVAL_MS = 50L
        /** Cada cuántas muestras (2 × 50 ms) se repintan las gráficas y se refrescan los textos. */
        private const val CHART_REFRESH_TICKS = 2
        /** Peso de la muestra nueva en el suavizado exponencial del trazo de inclinación. */
        private const val CHART_SMOOTH_ALPHA = 0.35f
        /** Gráficas activas por defecto en «Ver → Gráficas» y preferencia donde se guarda la selección. */
        private const val DEFAULT_VIEW_CHARTS = "incl,speed,lateral,vibration"
        private const val KEY_VIEW_CHARTS = "view_charts"
        private const val SCREEN_HOME = 0
        private const val SCREEN_VIEW = 1
        private const val SCREEN_SETTINGS = 2
        private const val SCREEN_ANALYSIS = 3
        private const val SCREEN_ROUTES = 4
        private const val VIEW_MODE_CHART = 0
        private const val VIEW_MODE_TEXT = 1
        private const val SETTINGS_SECTION_RIDER = 0
        private const val SETTINGS_SECTION_SENSOR = 1
        private const val SETTINGS_SECTION_EVAL = 2
        // Preferencias propias de la interfaz (comparten el archivo de RideRecorderService).
        private const val KEY_AUTO_RECONNECT = "auto_reconnect"
        private const val KEY_FILTER_WITMOTION = "filter_witmotion"
        private const val KEY_LIVE_GPS = "live_gps"
        private const val KEY_ROLL_OFFSET = "roll_offset_deg"
        private const val KEY_PITCH_OFFSET = "pitch_offset_deg"
        private const val KEY_ROLL_OFFSET_PHONE = "roll_offset_deg_phone"
        private const val KEY_PITCH_OFFSET_PHONE = "pitch_offset_deg_phone"
        // Postura de montaje del móvil cuando la fuente es Teléfono.
        private const val KEY_PHONE_MOUNT = "phone_mount"
        private const val PHONE_MOUNT_FLAT_FRONT = 0
        private const val PHONE_MOUNT_FLAT_BACK = 1
        private const val PHONE_MOUNT_LANDSCAPE_LEFT = 2
        private const val PHONE_MOUNT_LANDSCAPE_RIGHT = 3
        private const val PHONE_MOUNT_UPRIGHT_RIDER = 4
        private const val PHONE_MOUNT_UPRIGHT_FORWARD = 5
        private const val KEY_SENSOR_SOURCE = "sensor_source"
        private const val SENSOR_SOURCE_BLE = 0
        private const val SENSOR_SOURCE_PHONE = 1
        private const val KEY_WT_RATE_HZ = "wt_rate_hz"
        private const val KEY_WT_AXIS6 = "wt_axis6"
        private const val KEY_WT_CONTENT = "wt_content_mask"
        private const val WT_CMD_GAP_MS = 140L
        private val WT_UNLOCK = byteArrayOf(0xFF.toByte(), 0xAA.toByte(), 0x69, 0x88.toByte(), 0xB5.toByte())
        private val WT_SAVE = byteArrayOf(0xFF.toByte(), 0xAA.toByte(), 0x00, 0x00, 0x00)
        private fun wtRegisterCommand(register: Int, value: Int): ByteArray = byteArrayOf(
            0xFF.toByte(), 0xAA.toByte(), register.toByte(),
            (value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte()
        )
        private const val KEY_RIDER_NAME = "rider_name"
        private const val KEY_RIDER_BIKE = "rider_bike"
        private const val KEY_MAX_LEAN_ANGLE = "max_lean_angle_deg"
        private const val KEY_LAST_DEVICE_ADDRESS = "last_device_address"
        private const val KEY_LAST_DEVICE_NAME = "last_device_name"
        // Umbrales de la evaluación del piloto.
        private const val KEY_EVAL_ACCEL = "eval_accel_harsh_ms2"
        private const val KEY_EVAL_BRAKE = "eval_brake_harsh_ms2"
        private const val KEY_EVAL_LEAN = "eval_lean_high_deg"
        private const val KEY_EVAL_LEAN_MIN_SPEED = "eval_lean_min_speed_kmh"
        private const val KEY_EVAL_LEAN_RATE = "eval_lean_rate_dps"
        private const val KEY_EVAL_SPEED_LIMIT = "eval_speed_limit_kmh"
        private const val KEY_EVAL_VIBRATION = "eval_vibration_high_g"
        private val SENSOR_SERVICE_UUID: java.util.UUID = java.util.UUID.fromString("0000ffe5-0000-1000-8000-00805f9a34fb")
        private val SENSOR_NOTIFY_UUID: java.util.UUID = java.util.UUID.fromString("0000ffe4-0000-1000-8000-00805f9a34fb")
        private val SENSOR_WRITE_UUID: java.util.UUID = java.util.UUID.fromString("0000ffe9-0000-1000-8000-00805f9a34fb")
        private val CCCD_UUID: java.util.UUID = java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
