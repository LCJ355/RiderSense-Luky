package com.ridersense.luky

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Importación de rutas CSV con límites: tamaño máximo, comprobación de que el archivo es una ruta
 * de RiderSense (cabecera esperada, sin bytes nulos) y número máximo de rutas almacenadas.
 */
object RouteImport {
    /** Tamaño máximo de un CSV importado (50 MB; una ruta de varias horas ocupa bastante menos). */
    const val MAX_ROUTE_BYTES = 50L * 1024L * 1024L
    /** Número máximo de CSV en files/rides para evitar llenar el almacenamiento con importaciones. */
    const val MAX_ROUTE_FILES = 300
    private const val HEADER_PROBE_BYTES = 512

    /** True si la carpeta de rutas ya alcanzó el máximo de archivos permitido. */
    fun routeLimitReached(directory: File): Boolean {
        val count = directory.listFiles { file -> file.isFile && file.extension.equals("csv", ignoreCase = true) }?.size ?: 0
        return count >= MAX_ROUTE_FILES
    }

    /**
     * Copia la URI a [destination] validando formato y tamaño. Devuelve null si la copia fue
     * correcta o un mensaje de error legible; en caso de fallo no deja el destino a medias.
     */
    fun copyRouteCsv(
        context: Context,
        uri: Uri,
        destination: File,
        maxBytes: Long = MAX_ROUTE_BYTES
    ): String? {
        var input: BufferedInputStream? = null
        var output: FileOutputStream? = null
        var success = false
        try {
            val scheme = uri.scheme?.lowercase()
            if (scheme != "content" && scheme != "file") return "Origen de archivo no permitido"
            val stream = context.contentResolver.openInputStream(uri) ?: return "No se pudo abrir el archivo"
            input = BufferedInputStream(stream, 64 * 1024)
            input.mark(HEADER_PROBE_BYTES + 1)
            val probe = ByteArray(HEADER_PROBE_BYTES)
            var read = 0
            while (read < probe.size) {
                val n = input.read(probe, read, probe.size - read)
                if (n < 0) break
                read += n
            }
            input.reset()
            if (read <= 0) return "El archivo está vacío"
            var firstLineEnd = read
            for (i in 0 until read) {
                if (probe[i] == '\n'.code.toByte() || probe[i] == '\r'.code.toByte()) {
                    firstLineEnd = i
                    break
                }
            }
            for (i in 0 until firstLineEnd) {
                if (probe[i] == 0.toByte()) return "El archivo no parece una ruta CSV de RiderSense-Luky"
            }
            val header = String(probe, 0, firstLineEnd, Charsets.UTF_8)
            if (!header.contains("timestamp_ms") || !header.contains("elapsed_realtime_ms")) {
                return "El archivo no parece una ruta CSV de RiderSense-Luky"
            }
            output = FileOutputStream(destination)
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    return "El archivo supera el tamaño máximo permitido (${maxBytes / (1024 * 1024)} MB)"
                }
                output.write(buffer, 0, n)
            }
            output.flush()
            success = true
            return null
        } catch (error: Exception) {
            return error.localizedMessage ?: "No se pudo leer el archivo"
        } finally {
            try { output?.close() } catch (_: Exception) { }
            try { input?.close() } catch (_: Exception) { }
            if (!success) destination.delete()
        }
    }
}
