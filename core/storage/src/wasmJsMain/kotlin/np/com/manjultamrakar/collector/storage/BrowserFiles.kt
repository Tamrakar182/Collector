package np.com.manjultamrakar.collector.storage

import kotlin.time.Clock
import np.com.manjultamrakar.collector.web.length
import np.com.manjultamrakar.collector.web.readNow
import np.com.manjultamrakar.collector.web.toBlob
import okio.Buffer
import okio.FileHandle
import okio.FileMetadata
import okio.FileNotFoundException
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Sink
import okio.Source
import okio.Timeout
import org.w3c.files.Blob

internal class BrowserFiles(private val onChange: (path: Path, content: Blob?) -> Unit) : FileSystem() {
    private class Entry(val content: Blob?, val changedAt: Long)

    private val entries = HashMap<Path, Entry>()
    private var latest: Pair<Blob, ByteArray>? = null

    fun restore(path: Path, content: Blob) {
        path.parent?.let(::createDirectories)
        entries[path] = Entry(content, now())
    }

    fun blob(path: Path): Blob = entries[path.normalized()]?.content ?: throw FileNotFoundException("No such file")

    private fun now() = Clock.System.now().toEpochMilliseconds()

    private fun read(path: Path): ByteArray {
        val blob = blob(path)
        latest?.let { (known, bytes) -> if (known === blob) return bytes }
        val bytes = blob.readNow() ?: throw IOException("Unreadable")
        latest = blob to bytes
        return bytes
    }

    private fun write(path: Path, bytes: ByteArray) {
        val blob = bytes.toBlob()
        latest = blob to bytes
        put(path, blob)
    }

    private fun put(path: Path, blob: Blob) {
        if (path.parent?.let(::isFolder) == false) throw FileNotFoundException("No such folder")
        entries[path] = Entry(blob, now())
        onChange(path, blob)
    }

    private fun isFolder(path: Path) = path.isRoot || entries[path]?.let { it.content == null } == true

    override fun canonicalize(path: Path): Path = path.normalized().also { if (metadataOrNull(it) == null) throw FileNotFoundException("No such file") }

    override fun metadataOrNull(path: Path): FileMetadata? {
        val at = path.normalized()
        if (isFolder(at)) return FileMetadata(isDirectory = true)
        val entry = entries[at] ?: return null
        return FileMetadata(isRegularFile = true, size = entry.content!!.length, lastModifiedAtMillis = entry.changedAt)
    }

    override fun list(dir: Path): List<Path> = listOrNull(dir) ?: throw FileNotFoundException("No such folder")

    override fun listOrNull(dir: Path): List<Path>? {
        val at = dir.normalized()
        return if (isFolder(at)) entries.keys.filter { it.parent == at }.map { dir / it.name }.sorted() else null
    }

    override fun openReadOnly(file: Path): FileHandle = Handle(read(file))

    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle {
        val at = file.normalized()
        if (mustCreate && at in entries) throw IOException("Already exists")
        if (at !in entries) if (mustExist) throw FileNotFoundException("No such file") else write(at, ByteArray(0))
        return Handle(read(at)) { write(at, it) }
    }

    override fun source(file: Path): Source = Buffer().write(read(file))

    override fun sink(file: Path, mustCreate: Boolean): Sink = Writer(file.normalized(), Buffer(), mustCreate)

    override fun appendingSink(file: Path, mustExist: Boolean): Sink {
        val at = file.normalized()
        if (mustExist || at in entries) return Writer(at, Buffer().write(read(at)), false)
        return Writer(at, Buffer(), false)
    }

    override fun createDirectory(dir: Path, mustCreate: Boolean) {
        val at = dir.normalized()
        if (at in entries || at.isRoot) {
            if (mustCreate || !isFolder(at)) throw IOException("Already exists")
            return
        }
        if (at.parent?.let(::isFolder) == false) throw FileNotFoundException("No such folder")
        entries[at] = Entry(null, now())
    }

    override fun atomicMove(source: Path, target: Path) {
        val from = source.normalized()
        val blob = blob(from)
        put(target.normalized(), blob)
        if (from != target.normalized()) delete(from)
    }

    override fun delete(path: Path, mustExist: Boolean) {
        val at = path.normalized()
        val entry = entries[at] ?: if (mustExist) throw FileNotFoundException("No such file") else return
        if (entry.content == null && entries.keys.any { it.parent == at }) throw IOException("Not empty")
        entries.remove(at)
        if (entry.content != null) onChange(at, null)
    }

    override fun createSymlink(source: Path, target: Path) = throw IOException("Not supported")

    private inner class Writer(private val path: Path, private val written: Buffer, mustCreate: Boolean) : Sink {
        private var isOpen = true

        init {
            if (mustCreate && path in entries) throw IOException("Already exists")
            write(path, ByteArray(0))
        }

        override fun write(source: Buffer, byteCount: Long) {
            check(isOpen) { "closed" }
            written.write(source, byteCount)
        }

        override fun flush() = Unit
        override fun timeout() = Timeout.NONE

        override fun close() {
            if (!isOpen) return
            isOpen = false
            write(path, written.readByteArray())
        }
    }

    private class Handle(private var bytes: ByteArray, private val onClose: ((ByteArray) -> Unit)? = null) : FileHandle(readWrite = onClose != null) {
        private var size = bytes.size

        override fun protectedRead(fileOffset: Long, array: ByteArray, arrayOffset: Int, byteCount: Int): Int {
            if (fileOffset >= size) return -1
            val count = minOf(byteCount.toLong(), size - fileOffset).toInt()
            bytes.copyInto(array, arrayOffset, fileOffset.toInt(), fileOffset.toInt() + count)
            return count
        }

        override fun protectedWrite(fileOffset: Long, array: ByteArray, arrayOffset: Int, byteCount: Int) {
            val end = fileOffset + byteCount
            if (end > size) protectedResize(end)
            array.copyInto(bytes, fileOffset.toInt(), arrayOffset, arrayOffset + byteCount)
        }

        override fun protectedFlush() = Unit

        override fun protectedResize(size: Long) {
            if (size > LARGEST) throw IOException("Too large")
            bytes = if (size > bytes.size) bytes.copyOf(maxOf(size, minOf(bytes.size * 2L, LARGEST)).toInt()) else bytes.copyOf()
            if (size < this.size) bytes.fill(0, size.toInt(), this.size)
            this.size = size.toInt()
        }

        override fun protectedSize() = size.toLong()

        override fun protectedClose() { onClose?.invoke(bytes.copyOf(size)) }
    }

    private companion object { const val LARGEST = 1L shl 30 }
}
