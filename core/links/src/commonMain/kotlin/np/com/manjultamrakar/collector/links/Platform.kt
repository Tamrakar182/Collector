package np.com.manjultamrakar.collector.links

import kotlinx.coroutines.channels.ReceiveChannel
import okio.IOException

internal expect class ChunkCipher(key: ByteArray) {
    fun seal(nonce: ByteArray, plain: ByteArray, label: ByteArray): ByteArray

    fun open(nonce: ByteArray, sealed: ByteArray, label: ByteArray): ByteArray?
}

internal expect fun secureBytes(count: Int): ByteArray

class HttpRequest(val method: String, val url: String, val body: ByteArray? = null, val bearer: String? = null)

class HttpAnswer(val status: Int, val body: ByteArray)

fun interface HttpTransport {
    @Throws(IOException::class, kotlin.coroutines.cancellation.CancellationException::class)
    suspend fun send(request: HttpRequest): HttpAnswer
}

expect class PlatformTransport() : HttpTransport {
    override suspend fun send(request: HttpRequest): HttpAnswer
}

internal const val REQUEST_SECONDS = 60
internal const val LARGEST_ANSWER = 2 * 1024 * 1024

class SocketClosed(val code: Int) : IOException("Closed with $code")

interface Socket {
    val incoming: ReceiveChannel<ByteArray>

    @Throws(IOException::class, kotlin.coroutines.cancellation.CancellationException::class)
    suspend fun send(message: ByteArray)

    fun close()
}

fun interface Sockets {
    @Throws(IOException::class, kotlin.coroutines.cancellation.CancellationException::class)
    suspend fun open(url: String, bearer: String?): Socket
}

expect class PlatformSockets() : Sockets {
    override suspend fun open(url: String, bearer: String?): Socket
}

internal const val PING_SECONDS = 30L
