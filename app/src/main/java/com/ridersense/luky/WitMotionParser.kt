package com.ridersense.luky

import java.util.Locale

/**
 * Decodifica las tramas estándar WitMotion 0x55 de 11 bytes y las muestras completas 0x61 de 20.
 * Usa un búfer ByteArray compacto (sin boxing ni removeAt(0)) para el flujo de 100 Hz del BLE.
 */
class WitMotionParser {
    data class Sample(
        val type: Int,
        val axG: Float? = null, val ayG: Float? = null, val azG: Float? = null,
        val gxDps: Float? = null, val gyDps: Float? = null, val gzDps: Float? = null,
        val rollDeg: Float? = null, val pitchDeg: Float? = null, val yawDeg: Float? = null,
        val mxRaw: Float? = null, val myRaw: Float? = null, val mzRaw: Float? = null,
        val q0: Float? = null, val q1: Float? = null, val q2: Float? = null, val q3: Float? = null,
        val temperatureC: Float? = null, val batteryV: Float? = null, val firmwareVersion: Int? = null,
        val port0: Int? = null, val port1: Int? = null, val port2: Int? = null, val port3: Int? = null,
        val pressurePa: Long? = null, val barometricHeightM: Float? = null,
        val chipTime: String? = null,
        val rawHex: String = ""
    )

    private var buffer = ByteArray(INITIAL_BUFFER)
    private var size = 0

    fun feed(bytes: ByteArray): List<Sample> {
        append(bytes)
        val output = ArrayList<Sample>(4)
        while (size >= 2) {
            var header = -1
            for (i in 0 until size) {
                if (buffer[i] == HEADER) {
                    header = i
                    break
                }
            }
            if (header < 0) {
                size = 0
                break
            }
            if (header > 0) discard(header)
            if (size < 2) break
            val type = buffer[1].toInt() and 0xFF
            val frameSize = when {
                type == PACKET_61 -> FRAME_SIZE_61
                type in 0x50..0x5F -> FRAME_SIZE
                else -> {
                    discard(1)
                    continue
                }
            }
            if (size < frameSize) break
            if (type != PACKET_61) {
                var checksum = 0
                for (i in 0 until frameSize - 1) checksum += buffer[i].toInt() and 0xFF
                if ((checksum and 0xFF) != (buffer[frameSize - 1].toInt() and 0xFF)) {
                    discard(1)
                    continue
                }
            }
            val frame = IntArray(frameSize) { buffer[it].toInt() and 0xFF }
            discard(frameSize)
            val sample = decode(type, frame).copy(rawHex = toHex(frame, frameSize))
            output.add(sample)
        }
        return output
    }

    private fun append(bytes: ByteArray) {
        if (size + bytes.size > buffer.size) {
            var newSize = buffer.size
            while (newSize < size + bytes.size) newSize *= 2
            buffer = buffer.copyOf(newSize)
        }
        System.arraycopy(bytes, 0, buffer, size, bytes.size)
        size += bytes.size
    }

    /** Descarta los primeros [count] bytes pendientes compactando el resto al inicio. */
    private fun discard(count: Int) {
        if (count >= size) {
            size = 0
            return
        }
        System.arraycopy(buffer, count, buffer, 0, size - count)
        size -= count
    }

    private fun toHex(frame: IntArray, count: Int): String {
        val chars = CharArray(count * 2)
        var j = 0
        for (i in 0 until count) {
            val value = frame[i] and 0xFF
            chars[j++] = HEX_CHARS[value ushr 4]
            chars[j++] = HEX_CHARS[value and 0x0F]
        }
        return String(chars)
    }

    private fun decode(type: Int, f: IntArray): Sample {
        val x = signed16(f[3], f[2])
        val y = signed16(f[5], f[4])
        val z = signed16(f[7], f[6])
        val w = signed16(f[9], f[8])
        return when (type) {
            PACKET_61 -> Sample(
                type,
                axG = signed16(f[5], f[4]) * 16f / 32768f,
                ayG = signed16(f[3], f[2]) * 16f / 32768f,
                azG = signed16(f[7], f[6]) * 16f / 32768f,
                gxDps = signed16(f[11], f[10]) * 2000f / 32768f,
                gyDps = signed16(f[9], f[8]) * 2000f / 32768f,
                gzDps = signed16(f[13], f[12]) * 2000f / 32768f,
                rollDeg = signed16(f[17], f[16]) * 180f / 32768f,
                pitchDeg = signed16(f[15], f[14]) * 180f / 32768f,
                yawDeg = signed16(f[19], f[18]) * 180f / 32768f
            )
            0x50 -> Sample(type, chipTime = String.format(Locale.US, "20%02d-%02d-%02d %02d:%02d:%02d.%03d", f[2], f[3], f[4], f[5], f[6], f[7], unsigned16(f[9], f[8])))
            0x51 -> Sample(
                type, axG = x * 16f / 32768f, ayG = y * 16f / 32768f, azG = z * 16f / 32768f,
                temperatureC = w / 100f
            )
            0x52 -> Sample(
                type, gxDps = x * 2000f / 32768f, gyDps = y * 2000f / 32768f,
                gzDps = z * 2000f / 32768f, batteryV = unsigned16(f[9], f[8]) / 100f
            )
            0x53 -> Sample(
                type, rollDeg = x * 180f / 32768f, pitchDeg = y * 180f / 32768f,
                yawDeg = z * 180f / 32768f, firmwareVersion = unsigned16(f[9], f[8])
            )
            0x54 -> Sample(
                type, mxRaw = x.toFloat(), myRaw = y.toFloat(), mzRaw = z.toFloat(),
                temperatureC = w / 100f
            )
            0x55 -> Sample(type, port0 = unsigned16(f[3], f[2]), port1 = unsigned16(f[5], f[4]), port2 = unsigned16(f[7], f[6]), port3 = unsigned16(f[9], f[8]))
            0x56 -> Sample(
                type,
                pressurePa = unsigned32(f, 2),
                barometricHeightM = signed32(f, 6) / 100f
            )
            // Este modelo no incorpora GNSS: los tipos 0x57/0x58/0x5A, si apareciesen,
            // se preservan sin interpretar para no confundirlos con el GPS del teléfono.
            0x59 -> Sample(type, q0 = x / 32768f, q1 = y / 32768f, q2 = z / 32768f, q3 = w / 32768f)
            else -> Sample(type) // Extensiones/modelos específicos: su frame íntegro queda en rawHex.
        }
    }

    private fun signed16(high: Int, low: Int): Int {
        val value = ((high and 0xFF) shl 8) or (low and 0xFF)
        return if (value >= 0x8000) value - 0x10000 else value
    }

    private fun unsigned16(high: Int, low: Int): Int = ((high and 0xFF) shl 8) or (low and 0xFF)

    private fun unsigned32(frame: IntArray, offset: Int): Long =
        (frame[offset].toLong() and 0xFF) or
            ((frame[offset + 1].toLong() and 0xFF) shl 8) or
            ((frame[offset + 2].toLong() and 0xFF) shl 16) or
            ((frame[offset + 3].toLong() and 0xFF) shl 24)

    private fun signed32(frame: IntArray, offset: Int): Int = unsigned32(frame, offset).toInt()

    companion object {
        private val HEADER = 0x55.toByte()
        private const val FRAME_SIZE = 11
        private const val PACKET_61 = 0x61
        private const val FRAME_SIZE_61 = 20
        private const val INITIAL_BUFFER = 256
        private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
    }
}
