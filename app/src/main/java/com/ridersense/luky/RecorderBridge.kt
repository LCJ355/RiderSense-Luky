package com.ridersense.luky

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Datos de una muestra IMU que se entregan al hilo escritor del servicio de grabación.
 * Sustituye al Intent con ~40 extras que se enviaba por Broadcast a 100 Hz.
 */
data class ImuRecord(
    val wallTimeMs: Long,
    val elapsedMs: Long,
    val chipTime: String,
    val ax: Float, val ay: Float, val az: Float,
    val gx: Float, val gy: Float, val gz: Float,
    val roll: Float, val pitch: Float, val yaw: Float,
    val mx: Float, val my: Float, val mz: Float,
    val q0: Float, val q1: Float, val q2: Float, val q3: Float,
    val temperature: Float, val battery: Float, val firmware: Int,
    val d0: Int, val d1: Int, val d2: Int, val d3: Int,
    val pressure: Long, val baroHeight: Float,
    val raw: String, val yawDelta: Float, val gzFused: Float, val gpsBearing: Float,
    val curveId: Int, val curveDirection: String, val curveAngle: Float
)

/** Elementos que consume el hilo escritor del servicio de grabación. */
sealed interface RecordItem {
    data class Imu(val record: ImuRecord) : RecordItem

    data class Gps(
        val wallTimeMs: Long,
        val elapsedMs: Long,
        val lat: Double,
        val lon: Double,
        val accuracy: Float,
        val speedKmh: Float,
        val altitude: Double,
        val hasAltitude: Boolean
    ) : RecordItem

    /** Centinela de fin de cola: el escritor vacía lo pendiente y cierra el archivo. */
    data object End : RecordItem
}

/**
 * Puente en proceso entre la Activity (telemetría) y RideRecorderService (escritura CSV).
 * La Activity y el servicio comparten proceso, así que no hacen falta Broadcast ni Intents para
 * el flujo de alta frecuencia: encolar es O(1) y el formateo/escritura ocurre en un hilo dedicado.
 * El [Listener] recibe los avisos de estado y ubicación (baja frecuencia) para actualizar la UI.
 */
object RecorderBridge {
    interface Listener {
        fun onRecordingChanged(recording: Boolean, file: String?)
        fun onRecordingError(message: String)
        fun onLocationUpdate(lat: Double, lon: Double, speedKmh: Float, accuracy: Float)
    }

    private const val MAX_QUEUE = 4096
    private val queue = LinkedBlockingQueue<RecordItem>(MAX_QUEUE)

    @Volatile
    var listener: Listener? = null

    @Volatile
    var isActive: Boolean = false
        private set

    @Volatile
    private var stopping: Boolean = false

    /** Muestras descartadas por cola llena (atasco de almacenamiento); se registra al parar. */
    @Volatile
    var droppedItems: Long = 0L
        private set

    fun activate() {
        queue.clear()
        droppedItems = 0L
        stopping = false
        isActive = true
    }

    fun deactivate() {
        isActive = false
        queue.clear()
        stopping = false
    }

    fun offerImu(record: ImuRecord) {
        if (!isActive) return
        if (!queue.offer(RecordItem.Imu(record))) droppedItems++
    }

    fun offerGps(item: RecordItem.Gps) {
        if (!isActive) return
        if (!queue.offer(item)) droppedItems++
    }

    /** Pide al escritor que termine tras vaciar la cola; despierta el poll con el centinela. */
    fun requestStop() {
        isActive = false
        stopping = true
        queue.offer(RecordItem.End)
    }

    /** Espera hasta [timeoutMs] por el siguiente elemento; null si no hay nada todavía. */
    fun take(timeoutMs: Long = 500L): RecordItem? {
        val item = queue.poll(timeoutMs, TimeUnit.MILLISECONDS)
        if (item != null) return item
        if (stopping && queue.isEmpty()) return RecordItem.End
        return null
    }
}
