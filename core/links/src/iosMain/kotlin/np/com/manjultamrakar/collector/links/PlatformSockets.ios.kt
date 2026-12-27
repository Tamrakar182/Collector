@file:OptIn(ExperimentalForeignApi::class)

package np.com.manjultamrakar.collector.links

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.IOException
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionWebSocketCloseCode
import platform.Foundation.NSURLSessionWebSocketCloseCodeNormalClosure
import platform.Foundation.NSURLSessionWebSocketDelegateProtocol
import platform.Foundation.NSURLSessionWebSocketMessage
import platform.Foundation.NSURLSessionWebSocketTask
import platform.Foundation.setValue
import platform.darwin.NSObject

actual class PlatformSockets : Sockets {
    actual override suspend fun open(url: String, bearer: String?): Socket = suspendCancellableCoroutine { waiting ->
        val messages = Channel<ByteArray>(Channel.UNLIMITED)
        val request = NSMutableURLRequest(uRL = NSURL(string = url)).apply {
            bearer?.let { setValue("Bearer $it", forHTTPHeaderField = "Authorization") }
        }
        val session = NSURLSession.sessionWithConfiguration(
            NSURLSessionConfiguration.ephemeralSessionConfiguration, Listener(waiting, messages), delegateQueue = null,
        )
        val task = session.webSocketTaskWithRequest(request).apply { maximumMessageSize = LARGEST_ANSWER.toLong() }
        waiting.invokeOnCancellation { session.invalidateAndCancel() }
        task.resume()
    }

    private class Listener(
        private val waiting: CancellableContinuation<Socket>,
        private val messages: Channel<ByteArray>,
    ) : NSObject(), NSURLSessionWebSocketDelegateProtocol {
        override fun URLSession(session: NSURLSession, webSocketTask: NSURLSessionWebSocketTask, didOpenWithProtocol: String?) {
            listen(webSocketTask)
            waiting.resume(OpenSocket(session, webSocketTask, messages)) { _, _, _ -> session.invalidateAndCancel() }
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            val closed = (task as? NSURLSessionWebSocketTask)?.closeCode?.takeIf { it > 0 }
            val refused = (task.response as? NSHTTPURLResponse)?.statusCode?.takeIf { it != SWITCHED }
            val cause = (closed ?: refused)?.let { SocketClosed(it.toInt()) } ?: IOException("Connection lost")
            messages.close(cause)
            if (waiting.isActive) waiting.resumeWithException(cause)
            session.finishTasksAndInvalidate()
        }

        private fun listen(task: NSURLSessionWebSocketTask) {
            task.receiveMessageWithCompletionHandler { message, _ ->
                message?.data?.let { messages.trySend(it.toBytes()) }
                if (message != null) listen(task)
            }
        }
    }

    private class OpenSocket(
        private val session: NSURLSession,
        private val task: NSURLSessionWebSocketTask,
        override val incoming: Channel<ByteArray>,
    ) : Socket {
        override suspend fun send(message: ByteArray): Unit = suspendCancellableCoroutine { waiting ->
            task.sendMessage(NSURLSessionWebSocketMessage(message.toData())) { error ->
                if (!waiting.isActive) return@sendMessage
                if (error == null) waiting.resume(Unit) else waiting.resumeWithException(IOException("Not connected"))
            }
        }

        override fun close() {
            task.cancelWithCloseCode(NSURLSessionWebSocketCloseCodeNormalClosure, reason = null)
            session.finishTasksAndInvalidate()
        }
    }

    private companion object { const val SWITCHED = 101L }
}
