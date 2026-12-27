@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.portable

import np.com.manjultamrakar.collector.web.toJs
import np.com.manjultamrakar.collector.web.toKotlin
import okio.Buffer
import okio.IOException
import okio.Sink
import okio.Source
import org.khronos.webgl.Uint8Array

private external interface Stream : JsAny

@JsModule("fflate")
private external object Fflate : JsAny

private fun packer(library: Fflate, level: Int, onData: (Uint8Array) -> Unit): Stream = js("new library.Deflate({ level }, (data) => onData(data))")

private fun unpacker(library: Fflate, onData: (Uint8Array) -> Unit): Stream = js("new library.Inflate((data) => onData(data))")

private fun push(to: Stream, data: Uint8Array, last: Boolean): Boolean = js("{ try { to.push(data, last); return true; } catch (e) { return false; } }")

private const val STEP = 8192L

internal actual fun deflating(sink: Sink, level: Int): Sink = object : Sink by sink {
    private val packer = packer(Fflate, level) { data -> data.toKotlin().let { sink.write(Buffer().write(it), it.size.toLong()) } }
    private var isOpen = true

    override fun write(source: Buffer, byteCount: Long) {
        if (!push(packer, source.readByteArray(byteCount).toJs(), last = false)) throw IOException("Not compressed")
    }

    override fun close() {
        if (!isOpen) return
        isOpen = false
        try {
            if (!push(packer, Uint8Array(0), last = true)) throw IOException("Not compressed")
        } finally {
            sink.close()
        }
    }
}

internal actual fun inflating(source: Source): Source = object : Source by source {
    private val ready = Buffer()
    private val unpacker = unpacker(Fflate) { ready.write(it.toKotlin()) }
    private var isDone = false

    override fun read(sink: Buffer, byteCount: Long): Long {
        while (ready.size == 0L && !isDone) {
            val packed = Buffer()
            isDone = source.read(packed, STEP) == -1L
            if (!push(unpacker, packed.readByteArray().toJs(), isDone)) throw IOException("Damaged")
        }
        return ready.read(sink, byteCount)
    }
}
