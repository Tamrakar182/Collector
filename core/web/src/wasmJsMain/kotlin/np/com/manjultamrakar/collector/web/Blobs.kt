@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.web

import org.khronos.webgl.Uint8Array
import org.w3c.files.Blob

private fun blobOf(bytes: Uint8Array): Blob = js("new Blob([bytes])")

private fun contentOf(blob: Blob): Uint8Array? = js(
    """{
        const address = URL.createObjectURL(blob);
        try {
            const request = new XMLHttpRequest();
            request.open("GET", address, false);
            request.overrideMimeType("text/plain; charset=x-user-defined");
            request.send();
            const text = request.responseText;
            if (text.length !== blob.size) return null;
            const bytes = new Uint8Array(text.length);
            for (let i = 0; i < text.length; i++) bytes[i] = text.charCodeAt(i);
            return bytes;
        } catch (e) {
            return null;
        } finally {
            URL.revokeObjectURL(address);
        }
    }""",
)

private fun sizeOf(blob: Blob): Double = js("blob.size")

val Blob.length get() = sizeOf(this).toLong()

fun ByteArray.toBlob() = blobOf(toJs())

fun Blob.readNow(): ByteArray? = contentOf(this)?.toKotlin()
