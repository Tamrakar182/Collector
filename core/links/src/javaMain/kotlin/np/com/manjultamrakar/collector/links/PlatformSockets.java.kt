package np.com.manjultamrakar.collector.links

import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.IOException

actual class PlatformSockets : Sockets {
    private val client by lazy { OkHttpClient.Builder().pingInterval(PING_SECONDS, TimeUnit.SECONDS).followRedirects(false).build() }

    actual override suspend fun open(url: String, bearer: String?): Socket = suspendCancellableCoroutine { waiting ->
        val request = Request.Builder().url(url).apply { bearer?.let { header("Authorization", "Bearer $it") } }.build()
        val messages = Channel<ByteArray>(Channel.UNLIMITED)
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = waiting.resume(OpenSocket(webSocket, messages)) { _, _, _ -> webSocket.cancel() }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) { messages.trySend(bytes.toByteArray()) }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                messages.close(SocketClosed(code))
                webSocket.close(NORMAL, null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val cause = response?.let { SocketClosed(it.code) } ?: IOException(t)
                messages.close(cause)
                if (waiting.isActive) waiting.resumeWithException(cause)
            }
        })
        waiting.invokeOnCancellation { socket.cancel() }
    }

    private class OpenSocket(private val socket: WebSocket, override val incoming: Channel<ByteArray>) : Socket {
        override suspend fun send(message: ByteArray) {
            if (!socket.send(message.toByteString())) throw IOException("Not connected")
        }

        override fun close() {
            if (!socket.close(NORMAL, null)) socket.cancel()
        }
    }

    private companion object { const val NORMAL = 1000 }
}
