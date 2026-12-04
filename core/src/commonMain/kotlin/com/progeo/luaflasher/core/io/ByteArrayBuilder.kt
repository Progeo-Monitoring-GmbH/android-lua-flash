package com.progeo.luaflasher.core.io

/** A growing byte array (the common-code stand-in for java.io.ByteArrayOutputStream). */
class ByteArrayBuilder(initialCapacity: Int = 32) {
    private var bytes = ByteArray(maxOf(initialCapacity, 16))
    private var count = 0

    fun size(): Int = count

    /** Appends the low 8 bits of [b]. */
    fun write(b: Int) {
        ensure(count + 1)
        bytes[count++] = b.toByte()
    }

    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size - offset) {
        require(offset >= 0 && length >= 0 && offset + length <= data.size) { "range $offset+$length of ${data.size}" }
        ensure(count + length)
        data.copyInto(bytes, count, offset, offset + length)
        count += length
    }

    fun reset() {
        count = 0
    }

    fun toByteArray(): ByteArray = bytes.copyOf(count)

    private fun ensure(capacity: Int) {
        if (capacity > bytes.size) bytes = bytes.copyOf(maxOf(capacity, bytes.size * 2))
    }
}
