package com.ridersense.luky

/** Arrays primitivos de crecimiento dinámico para evitar el boxing de ArrayList<Long/Float>. */
internal class LongBuffer(initialCapacity: Int = 1024) {
    private var data = LongArray(initialCapacity)
    private var size = 0

    fun add(value: Long) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): LongArray = data.copyOf(size)
}

internal class FloatBuffer(initialCapacity: Int = 1024) {
    private var data = FloatArray(initialCapacity)
    private var size = 0

    fun add(value: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

internal class DoubleBuffer(initialCapacity: Int = 512) {
    private var data = DoubleArray(initialCapacity)
    private var size = 0

    fun add(value: Double) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): DoubleArray = data.copyOf(size)
}
