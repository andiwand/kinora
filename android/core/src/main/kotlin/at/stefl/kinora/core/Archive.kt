package at.stefl.kinora.core

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * A ZIP file whose parts can be read in any order. A Google Takeout has some 20,000 files and
 * gigabytes in them; reading it from front to back to find a few would take minutes.
 *
 * Not for files above 4 GB (Zip64). Then, and for anything that is no ZIP file, [open] is null.
 */
class Archive
private constructor(private val channel: SeekableByteChannel, val entries: List<Entry>) {
    data class Entry(
        val name: String,
        internal val method: Int,
        /** In bytes. */
        val packed: Long,
        internal val header: Long,
    ) {
        /** Without the folders, which have other names in other languages. */
        val file: String
            get() = name.substringAfterLast('/')
    }

    /** One at a time: they share the place where the file is read. */
    fun open(entry: Entry): InputStream {
        val head = channel.read(entry.header, 30) ?: throw IOException(entry.name)
        if (head.getInt(0) != LOCAL) throw IOException(entry.name)
        val start = entry.header + 30 + head.short(26) + head.short(28)
        val packed = Part(start, start + entry.packed)
        return when (entry.method) {
            0 -> packed
            8 -> Unpacked(packed)
            else -> throw IOException("${entry.name}: method ${entry.method}")
        }
    }

    private class Unpacked(input: InputStream) :
        InflaterInputStream(input, Inflater(true), 64 * 1024) {
        override fun close() {
            super.close()
            inf.end()
        }
    }

    private inner class Part(private var at: Long, private val end: Long) : InputStream() {
        private val one = ByteArray(1)

        override fun read(): Int = if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (at >= end) return -1
            channel.position(at)
            val count =
                channel.read(
                    ByteBuffer.wrap(bytes, offset, minOf(length.toLong(), end - at).toInt())
                )
            if (count > 0) at += count
            return count
        }
    }

    companion object {
        private const val LOCAL = 0x04034b50
        private const val CENTRAL = 0x02014b50
        private const val END = 0x06054b50

        private fun ByteBuffer.short(at: Int) = getShort(at).toInt() and 0xffff

        private fun ByteBuffer.int(at: Int) = getInt(at).toLong() and 0xffffffffL

        private fun SeekableByteChannel.read(from: Long, length: Int): ByteBuffer? {
            if (from < 0 || from + length > size()) return null
            val buffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN)
            position(from)
            while (buffer.hasRemaining()) if (read(buffer) < 0) return null
            buffer.flip()
            return buffer
        }

        fun open(channel: SeekableByteChannel): Archive? {
            // The end has a comment of up to 64 kB after it.
            val length = minOf(channel.size(), 22L + 0xffff).toInt()
            val tail = channel.read(channel.size() - length, length) ?: return null
            val end = (length - 22 downTo 0).firstOrNull { tail.getInt(it) == END } ?: return null
            val count = tail.short(end + 10)
            val size = tail.int(end + 12)
            val from = tail.int(end + 16)
            if (count == 0xffff || from == 0xffffffffL || size > Int.MAX_VALUE) return null
            val list = channel.read(from, size.toInt()) ?: return null
            val entries = ArrayList<Entry>(count)
            var at = 0
            repeat(count) {
                if (at + 46 > size || list.getInt(at) != CENTRAL) return null
                val name = ByteArray(list.short(at + 28))
                if (at + 46 + name.size > size) return null
                list.position(at + 46)
                list.get(name)
                entries +=
                    Entry(
                        name.decodeToString(),
                        list.short(at + 10),
                        list.int(at + 20),
                        list.int(at + 42),
                    )
                at += 46 + name.size + list.short(at + 30) + list.short(at + 32)
            }
            return Archive(channel, entries)
        }
    }
}
