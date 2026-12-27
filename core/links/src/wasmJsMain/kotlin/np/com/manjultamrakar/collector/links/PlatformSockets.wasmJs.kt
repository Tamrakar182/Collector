@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.links

import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import np.com.manjultamrakar.collector.web.toJs
import np.com.manjultamrakar.collector.web.toKotlin
import okio.IOException
import org.khronos.webgl.Uint8Array

private external interface BrowserSocket : JsAny {
    val readyState: Int
    fun send(message: Uint8Array)
    fun close()
}

private fun connect(
    url: String, bearer: String?, onOpen: () -> Unit, onMessage: (Uint8Array) -> Unit, onClose: (Int) -> Unit,
): BrowserSocket = js(
    """{
        const socket = new WebSocket(url, bearer ? ["collector.1", "bearer." + bearer] : ["collector.1"]);
        socket.binaryType = "arraybuffer";
        socket.onopen = () => onOpen();
        socket.onmessage = (event) => { if (typeof event.data !== "string") onMessage(new Uint8Array(event.data)); };
        socket.onclose = (event) => onClose(event.code);
        return socket;
    }""",
)

actual class PlatformSockets : Sockets {
    actual override suspend fun open(url: String, bearer: String?): Socket = suspendCancellableCoroutine { waiting ->
        val messages = Channel<ByteArray>(Channel.UNLIMITED)
        var hasHeard = false
        lateinit var socket: BrowserSocket
        socket = connect(
            url, bearer,
            onOpen = { if (waiting.isActive) waiting.resume(OpenSocket(socket, messages)) { _, _, _ -> socket.close() } },
            onMessage = {
                hasHeard = true
                messages.trySend(it.toKotlin())
            },
            onClose = { code ->
                val cause = when {
                    code < REFUSED -> IOException("Connection lost")
                    hasHeard -> SocketClosed(code)
                    else -> SocketClosed(code - REFUSED)
                }
                messages.close(cause)
                if (waiting.isActive) waiting.resumeWithException(cause)
            },
        )
        waiting.invokeOnCancellation { socket.close() }
    }

    private class OpenSocket(private val socket: BrowserSocket, override val incoming: Channel<ByteArray>) : Socket {
        override suspend fun send(message: ByteArray) {
            if (socket.readyState != OPEN) throw IOException("Not connected")
            socket.send(message.toJs())
        }

        override fun close() = socket.close()
    }

    private companion object {
        const val OPEN = 1
        const val REFUSED = 4000
    }
}
