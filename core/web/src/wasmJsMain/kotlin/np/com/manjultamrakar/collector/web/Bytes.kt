@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalWasmInterop::class, UnsafeWasmMemoryApi::class)

package np.com.manjultamrakar.collector.web

import kotlin.wasm.ExperimentalWasmInterop
import kotlin.wasm.unsafe.Pointer
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.wasmMemory
import kotlin.wasm.unsafe.withScopedMemoryAllocator
import org.khronos.webgl.Uint8Array

private const val STEP = 64 * 1024

private fun put(memory: JsAny, to: Uint8Array, at: Int, pointer: Int, count: Int): Unit =
    js("{ to.set(new Uint8Array(memory.buffer, pointer, count), at); }")

private fun take(memory: JsAny, from: Uint8Array, at: Int, pointer: Int, count: Int): Unit =
    js("{ new Uint8Array(memory.buffer, pointer, count).set(from.subarray(at, at + count)); }")

fun ByteArray.toJs(): Uint8Array {
    val out = Uint8Array(size)
    inSteps(size) { at, count, pointer ->
        val whole = count and 3.inv()
        for (i in 0 until whole step 4) {
            val k = at + i
            (pointer + i).storeInt(
                (this[k].toInt() and 255) or (this[k + 1].toInt() and 255 shl 8) or (this[k + 2].toInt() and 255 shl 16) or (this[k + 3].toInt() shl 24),
            )
        }
        for (i in whole until count) (pointer + i).storeByte(this[at + i])
        put(wasmMemory, out, at, pointer.address.toInt(), count)
    }
    return out
}

fun Uint8Array.toKotlin(): ByteArray {
    val out = ByteArray(length)
    inSteps(length) { at, count, pointer ->
        take(wasmMemory, this, at, pointer.address.toInt(), count)
        val whole = count and 3.inv()
        for (i in 0 until whole step 4) {
            val v = (pointer + i).loadInt()
            val k = at + i
            out[k] = v.toByte()
            out[k + 1] = (v shr 8).toByte()
            out[k + 2] = (v shr 16).toByte()
            out[k + 3] = (v shr 24).toByte()
        }
        for (i in whole until count) out[at + i] = (pointer + i).loadByte()
    }
    return out
}

private inline fun inSteps(size: Int, step: (at: Int, count: Int, pointer: Pointer) -> Unit) {
    if (size == 0) return
    withScopedMemoryAllocator { memory ->
        val pointer = memory.allocate(minOf(STEP, size))
        for (at in 0 until size step STEP) step(at, minOf(STEP, size - at), pointer)
    }
}
