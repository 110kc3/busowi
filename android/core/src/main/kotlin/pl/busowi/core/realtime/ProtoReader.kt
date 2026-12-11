package pl.busowi.core.realtime

class ProtoFormatException(message: String) : RuntimeException(message)

class ProtoReader(private val bytes: ByteArray, start: Int = 0, private val end: Int = bytes.size) {
    private var position = start

    fun hasMore(): Boolean = position < end

    fun readTag(): Int = readVarint().toInt()

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            if (position >= end) throw ProtoFormatException("truncated varint")
            val byte = bytes[position++].toInt()
            result = result or ((byte and 0x7F).toLong() shl shift)
            if (byte and 0x80 == 0) return result
            shift += 7
        }
        throw ProtoFormatException("varint too long")
    }

    fun readInt32(): Int = readVarint().toInt()

    fun readMessage(): ProtoReader {
        val length = readLength()
        val child = ProtoReader(bytes, position, position + length)
        position += length
        return child
    }

    fun readString(): String {
        val length = readLength()
        val value = String(bytes, position, length, Charsets.UTF_8)
        position += length
        return value
    }

    fun skip(tag: Int) {
        when (tag and 0x7) {
            WIRE_VARINT -> readVarint()
            WIRE_FIXED64 -> advance(8)
            WIRE_LENGTH_DELIMITED -> advance(readLength())
            WIRE_FIXED32 -> advance(4)
            else -> throw ProtoFormatException("unsupported wire type ${tag and 0x7}")
        }
    }

    private fun readLength(): Int {
        val length = readVarint()
        if (length < 0 || position + length > end) throw ProtoFormatException("length out of bounds")
        return length.toInt()
    }

    private fun advance(count: Int) {
        if (position + count > end) throw ProtoFormatException("field out of bounds")
        position += count
    }

    companion object {
        const val WIRE_VARINT = 0
        const val WIRE_FIXED64 = 1
        const val WIRE_LENGTH_DELIMITED = 2
        const val WIRE_FIXED32 = 5
    }
}

fun fieldNumber(tag: Int): Int = tag ushr 3
