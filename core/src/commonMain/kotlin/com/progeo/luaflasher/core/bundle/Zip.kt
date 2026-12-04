package com.progeo.luaflasher.core.bundle

import com.progeo.luaflasher.core.io.u16
import com.progeo.luaflasher.core.io.u32
import okio.Buffer
import okio.Inflater
import okio.InflaterSource
import okio.use

/** A zip that cannot be read: damaged, encrypted, Zip64 or with an unknown compression. */
internal class ZipFormatException(message: String) : Exception(message)

/** One entry of a zip: where its data is and what it must give. */
internal class ZipItem(
    val name: String,
    private val method: Int,
    private val crc: Long,
    private val compressedSize: Long,
    private val size: Long,
    private val dataOffset: Int,
) {
    val isDirectory: Boolean get() = name.endsWith("/")

    /**
     * The entry's content. [budget] is how many bytes it may have at most; more throws [TooLarge]
     * before it is all in memory. Checks the size and CRC-32 from the zip.
     */
    fun read(zip: ByteArray, budget: Long): ByteArray {
        val out = Buffer()
        when (method) {
            STORED -> {
                if (compressedSize > budget) throw TooLarge()
                out.write(zip, dataOffset, compressedSize.toInt())
                Unit
            }
            DEFLATED -> try {
                InflaterSource(Buffer().write(zip, dataOffset, compressedSize.toInt()), Inflater(true)).use { source ->
                    while (source.read(out, CHUNK) != -1L) if (out.size > budget) throw TooLarge()
                }
                Unit
            } catch (e: TooLarge) {
                throw e
            } catch (e: Exception) {
                throw ZipFormatException("$name: ${e.message ?: "invalid deflate data"}")
            }
            else -> throw ZipFormatException("$name: unsupported compression method $method")
        }
        val bytes = out.readByteArray()
        if (bytes.size.toLong() != size) throw ZipFormatException("$name: size ${bytes.size}, expected $size")
        if (Crc32.of(bytes) != crc) throw ZipFormatException("$name: invalid entry CRC")
        return bytes
    }

    /** The entry is bigger than the budget given to [read]. */
    class TooLarge : Exception()

    private companion object {
        const val STORED = 0
        const val DEFLATED = 8
        const val CHUNK = 16L * 1024
    }
}

/**
 * Reads the entries of a zip held in memory, through its central directory (APPNOTE.TXT).
 * Only what bundles use: stored and deflated entries, no encryption, no Zip64 (bundles stay far
 * below 4 GB). Not a zip at all gives no entries.
 */
internal object ZipReader {
    private const val EOCD = 0x06054b50L
    private const val CENTRAL = 0x02014b50L
    private const val LOCAL = 0x04034b50L

    fun items(zip: ByteArray): List<ZipItem> {
        val eocd = findEndOfCentralDirectory(zip) ?: return emptyList()
        val count = zip.u16(eocd + 10)
        val directorySize = zip.u32(eocd + 12)
        val directoryOffset = zip.u32(eocd + 16)
        if (count == 0xFFFF || directorySize == 0xFFFFFFFFL || directoryOffset == 0xFFFFFFFFL) throw ZipFormatException("Zip64 is not supported")
        if (directoryOffset + directorySize > eocd) throw ZipFormatException("central directory outside the file")
        val items = ArrayList<ZipItem>(count)
        var p = directoryOffset.toInt()
        repeat(count) {
            need(zip, p, 46)
            if (zip.u32(p) != CENTRAL) throw ZipFormatException("invalid central directory entry")
            val flags = zip.u16(p + 8)
            val method = zip.u16(p + 10)
            val crc = zip.u32(p + 16)
            val compressedSize = zip.u32(p + 20)
            val size = zip.u32(p + 24)
            val nameLength = zip.u16(p + 28)
            val extraLength = zip.u16(p + 30)
            val commentLength = zip.u16(p + 32)
            val localOffset = zip.u32(p + 42)
            need(zip, p + 46, nameLength)
            val name = zip.copyOfRange(p + 46, p + 46 + nameLength).decodeToString()
            if (flags and 1 != 0) throw ZipFormatException("$name: encrypted")
            if (compressedSize == 0xFFFFFFFFL || size == 0xFFFFFFFFL || localOffset == 0xFFFFFFFFL) throw ZipFormatException("Zip64 is not supported")
            val local = localOffset.toInt()
            need(zip, local, 30)
            if (zip.u32(local) != LOCAL) throw ZipFormatException("$name: invalid local header")
            val dataOffset = local + 30 + zip.u16(local + 26) + zip.u16(local + 28)
            if (dataOffset.toLong() + compressedSize > directoryOffset) throw ZipFormatException("$name: data outside the file")
            items += ZipItem(name, method, crc, compressedSize, size, dataOffset)
            p += 46 + nameLength + extraLength + commentLength
        }
        return items
    }

    /** The offset of the end-of-central-directory record: the last one, at most 64 KiB of comment behind it. */
    private fun findEndOfCentralDirectory(zip: ByteArray): Int? {
        if (zip.size < 22) return null
        val lowest = maxOf(0, zip.size - 22 - 0xFFFF)
        for (i in zip.size - 22 downTo lowest) {
            if (zip.u32(i) == EOCD && i + 22 + zip.u16(i + 20) == zip.size) return i
        }
        return null
    }

    private fun need(zip: ByteArray, offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset.toLong() + length > zip.size) throw ZipFormatException("truncated")
    }
}

/** CRC-32 (IEEE 802.3, as zip uses it). */
internal object Crc32 {
    private val table = LongArray(256) { n ->
        var c = n.toLong()
        repeat(8) { c = if (c and 1L != 0L) 0xEDB88320L xor (c ushr 1) else c ushr 1 }
        c
    }

    fun of(data: ByteArray): Long {
        var c = 0xFFFFFFFFL
        for (b in data) c = table[((c xor b.toLong()) and 0xFF).toInt()] xor (c ushr 8)
        return c xor 0xFFFFFFFFL
    }
}
