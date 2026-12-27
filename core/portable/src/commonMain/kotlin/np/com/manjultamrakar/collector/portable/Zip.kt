package np.com.manjultamrakar.collector.portable

import okio.Buffer
import okio.BufferedSink
import okio.Closeable
import okio.FileHandle
import okio.ForwardingSource
import okio.IOException
import okio.Sink
import okio.Source
import okio.buffer
import okio.use

internal expect fun deflating(sink: Sink, level: Int): Sink

internal expect fun inflating(source: Source): Source

internal class Crc32 {
    private var state = -1

    val value: Long get() = state.inv().toLong() and 0xFFFFFFFFL

    fun update(bytes: ByteArray) {
        var c = state
        for (b in bytes) c = Table[(c xor b.toInt()) and 255] xor (c ushr 8)
        state = c
    }

    private companion object {
        val Table = IntArray(256) { n -> (0 until 8).fold(n) { c, _ -> if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 } }
    }
}

private const val LOCAL = 0x04034b50
private const val CENTRAL = 0x02014b50
private const val END = 0x06054b50
private const val LOCAL_BYTES = 30
private const val CENTRAL_BYTES = 46
private const val END_BYTES = 22
private const val STORED = 0
private const val DEFLATED = 8
private const val NEW_YEAR_1980 = 0x21
private const val MAX_OFFSET = 0xFFFFFFFEL
private const val MAX_ENTRIES = 0xFFFE

internal class ZipWriter(private val handle: FileHandle) : Closeable {
    private class Written(val name: String, val method: Int, val crc: Long, val compressed: Long, val size: Long, val at: Long)

    private val written = ArrayList<Written>()
    private var end = 0L

    fun entry(name: String, compress: Boolean, write: (BufferedSink) -> Unit): Long {
        if (written.size == MAX_ENTRIES) fail(PortableProblem.TOO_LARGE, "entries")
        val at = end
        val dataAt = at + LOCAL_BYTES + name.encodeToByteArray().size
        val raw = CountingSink(handle.sink(dataAt))
        val target: Sink = if (compress) deflating(raw, LEVEL) else raw
        val checked = CheckedSink(target)
        checked.buffer().use(write)
        end = dataAt + raw.count
        if (end > MAX_OFFSET || checked.count > MAX_OFFSET) fail(PortableProblem.TOO_LARGE, "archive")
        val done = Written(name, if (compress) DEFLATED else STORED, checked.crc.value, raw.count, checked.count, at)
        put(at, Buffer().writeIntLe(LOCAL).describe(done).writeShortLe(0).writeUtf8(name))
        written += done
        return done.size
    }

    fun finish(): Long {
        val at = end
        val directory = Buffer()
        for (w in written) {
            directory.writeIntLe(CENTRAL).writeShortLe(20).describe(w)
                .writeShortLe(0).writeShortLe(0).writeShortLe(0).writeShortLe(0).writeIntLe(0).writeIntLe(w.at.toInt()).writeUtf8(w.name)
        }
        val size = directory.size
        directory.writeIntLe(END).writeShortLe(0).writeShortLe(0).writeShortLe(written.size).writeShortLe(written.size)
            .writeIntLe(size.toInt()).writeIntLe(at.toInt()).writeShortLe(0)
        val total = at + directory.size
        if (total > MAX_OFFSET) fail(PortableProblem.TOO_LARGE, "archive")
        put(at, directory)
        handle.flush()
        return total
    }

    private fun Buffer.describe(w: Written) = writeShortLe(20).writeShortLe(0).writeShortLe(w.method).writeShortLe(0).writeShortLe(NEW_YEAR_1980)
        .writeIntLe(w.crc.toInt()).writeIntLe(w.compressed.toInt()).writeIntLe(w.size.toInt()).writeShortLe(w.name.encodeToByteArray().size)

    private fun put(at: Long, bytes: Buffer) = handle.write(at, bytes, bytes.size)

    override fun close() = handle.close()

    private class CountingSink(private val delegate: Sink) : Sink by delegate {
        var count = 0L

        override fun write(source: Buffer, byteCount: Long) {
            delegate.write(source, byteCount)
            count += byteCount
        }
    }

    private class CheckedSink(private val delegate: Sink) : Sink by delegate {
        val crc = Crc32()
        var count = 0L

        override fun write(source: Buffer, byteCount: Long) {
            val bytes = source.readByteArray(byteCount)
            crc.update(bytes)
            count += byteCount
            delegate.write(Buffer().write(bytes), byteCount)
        }
    }

    private companion object {
        const val LEVEL = 6
    }
}

internal class ZipEntry(val name: String, val size: Long, val method: Int, val crc: Long, val compressed: Long, val at: Long) {
    var dataAt = 0L
}

internal class ZipReader(private val handle: FileHandle, private val limits: PortableLimits) : Closeable {
    val entries: Map<String, ZipEntry> = readDirectory()

    private fun readDirectory(): Map<String, ZipEntry> {
        val size = handle.size()
        if (size > limits.archiveBytes) fail(PortableProblem.TOO_LARGE, "archive")
        if (size < END_BYTES || read(0, 4).readIntLe() != LOCAL) fail(PortableProblem.NOT_COLLECTOR, "zip")
        val tailAt = maxOf(0, size - END_BYTES - 0xFFFF)
        val tail = read(tailAt, size - tailAt).readByteArray()
        val endAt = (tail.size - END_BYTES downTo 0).firstOrNull { i ->
            Buffer().write(tail, i, 4).readIntLe() == END && i + END_BYTES + word(tail, i + 20) == tail.size
        } ?: fail(PortableProblem.DAMAGED, "truncated")
        val end = Buffer().write(tail, endAt + 4, END_BYTES - 4)
        val disk = end.word()
        val firstDisk = end.word()
        val here = end.word()
        val count = end.word()
        val directoryBytes = end.long()
        val directoryAt = end.long()
        if (disk != 0 || firstDisk != 0 || here != count) fail(PortableProblem.DAMAGED, "disks")
        if (count > limits.entries) fail(PortableProblem.TOO_LARGE, "entries")
        if (directoryAt + directoryBytes != tailAt + endAt || directoryBytes > count.toLong() * (CENTRAL_BYTES + MAX_EXTRA)) fail(PortableProblem.DAMAGED, "directory")

        val directory = read(directoryAt, directoryBytes)
        val found = LinkedHashMap<String, ZipEntry>()
        var total = 0L
        repeat(count) {
            if (directory.size < CENTRAL_BYTES || directory.readIntLe() != CENTRAL) fail(PortableProblem.DAMAGED, "directory")
            directory.skip(4)
            val flags = directory.word()
            val method = directory.word()
            directory.skip(4)
            val crc = directory.long()
            val compressed = directory.long()
            val full = directory.long()
            val nameBytes = directory.word()
            val rest = directory.word() + directory.word()
            directory.skip(8)
            val at = directory.long()
            if (directory.size < nameBytes + rest) fail(PortableProblem.DAMAGED, "directory")
            val name = directory.readUtf8(nameBytes.toLong())
            directory.skip(rest.toLong())
            if (!isSafe(name)) fail(PortableProblem.UNSAFE, "path")
            if (flags and 1 != 0 || (method != STORED && method != DEFLATED)) fail(PortableProblem.DAMAGED, "method")
            if (method == STORED && compressed != full) fail(PortableProblem.DAMAGED, "size")
            if (full > limits.entryBytes) fail(PortableProblem.TOO_LARGE, "entry")
            if (full > limits.ratioFreeBytes && full > compressed * limits.ratio) fail(PortableProblem.UNSAFE, "ratio")
            total += full
            if (total > limits.totalBytes) fail(PortableProblem.TOO_LARGE, "total")
            if (found.put(name, ZipEntry(name, full, method, crc, compressed, at)) != null) fail(PortableProblem.UNSAFE, "duplicate")
        }
        var free = 0L
        for (entry in found.values.sortedBy { it.at }) {
            if (entry.at < free || entry.at + LOCAL_BYTES > directoryAt) fail(PortableProblem.UNSAFE, "overlap")
            val local = read(entry.at, LOCAL_BYTES.toLong())
            if (local.readIntLe() != LOCAL) fail(PortableProblem.DAMAGED, "header")
            local.skip(22)
            val nameBytes = local.word()
            entry.dataAt = entry.at + LOCAL_BYTES + nameBytes + local.word()
            free = entry.dataAt + entry.compressed
            if (free > directoryAt) fail(PortableProblem.UNSAFE, "overlap")
            if (read(entry.at + LOCAL_BYTES, nameBytes.toLong()).readUtf8() != entry.name) fail(PortableProblem.UNSAFE, "name")
        }
        return found
    }

    fun source(entry: ZipEntry): Source {
        val raw = Window(handle.source(entry.dataAt), entry.compressed)
        return Checked(if (entry.method == STORED) raw else inflating(raw), entry)
    }

    override fun close() = handle.close()

    private fun read(at: Long, count: Long): Buffer {
        val out = Buffer()
        while (out.size < count) if (handle.read(at + out.size, out, count - out.size) == -1L) fail(PortableProblem.DAMAGED, "truncated")
        return out
    }

    private class Window(delegate: Source, private var left: Long) : ForwardingSource(delegate) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            if (left == 0L) return -1
            val n = super.read(sink, minOf(byteCount, left))
            if (n == -1L) fail(PortableProblem.DAMAGED, "truncated")
            left -= n
            return n
        }
    }

    private class Checked(delegate: Source, private val entry: ZipEntry) : ForwardingSource(delegate) {
        private val crc = Crc32()
        private val chunk = Buffer()
        private var seen = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            val n = try {
                super.read(chunk, byteCount)
            } catch (e: IOException) {
                fail(PortableProblem.DAMAGED, "compression", e)
            }
            if (n == -1L) {
                if (seen != entry.size || crc.value != entry.crc) fail(PortableProblem.DAMAGED, "checksum")
                return -1
            }
            seen += n
            if (seen > entry.size) fail(PortableProblem.UNSAFE, "size")
            val bytes = chunk.readByteArray()
            crc.update(bytes)
            sink.write(bytes)
            return n
        }
    }

    private companion object {
        const val MAX_EXTRA = 1024

        fun isSafe(name: String) = name.isNotEmpty() && name.length <= 255 && !name.startsWith('/') && name.none { it == '\\' || it == ':' || it.isISOControl() } &&
            name.removeSuffix("/").split('/').none { it.isEmpty() || it == "." || it == ".." }

        fun word(bytes: ByteArray, at: Int) = (bytes[at].toInt() and 255) or (bytes[at + 1].toInt() and 255 shl 8)
        fun Buffer.word() = readShortLe().toInt() and 0xFFFF
        fun Buffer.long() = readIntLe().toLong() and 0xFFFFFFFFL
    }
}
