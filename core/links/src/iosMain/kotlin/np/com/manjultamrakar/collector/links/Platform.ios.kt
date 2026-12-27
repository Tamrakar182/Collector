@file:OptIn(ExperimentalForeignApi::class, DelicateCryptographyApi::class)

package np.com.manjultamrakar.collector.links

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.DelicateCryptographyApi
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.providers.cryptokit.CryptoKit
import dev.whyoleg.cryptography.random.CryptographyRandom
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.IOException
import platform.Foundation.HTTPBody
import platform.Foundation.HTTPMethod
import platform.Foundation.HTTPShouldHandleCookies
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setValue
import platform.posix.memcpy

internal actual class ChunkCipher actual constructor(key: ByteArray) {
    private val cipher = CryptographyProvider.CryptoKit.get(AES.GCM).keyDecoder().decodeFromByteArrayBlocking(AES.Key.Format.RAW, key).cipher()

    actual fun seal(nonce: ByteArray, plain: ByteArray, label: ByteArray): ByteArray = cipher.encryptWithIvBlocking(nonce, plain, label)

    actual fun open(nonce: ByteArray, sealed: ByteArray, label: ByteArray): ByteArray? = try {
        cipher.decryptWithIvBlocking(nonce, sealed, label)
    } catch (_: Exception) {
        null
    }
}

internal actual fun secureBytes(count: Int): ByteArray = CryptographyRandom.nextBytes(count)

actual class PlatformTransport : HttpTransport {
    private val session = NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.ephemeralSessionConfiguration.apply { timeoutIntervalForRequest = REQUEST_SECONDS.toDouble() },
    )

    actual override suspend fun send(request: HttpRequest): HttpAnswer = suspendCancellableCoroutine { waiting ->
        val call = NSMutableURLRequest(uRL = NSURL(string = request.url)).apply {
            HTTPMethod = request.method
            HTTPShouldHandleCookies = false
            request.bearer?.let { setValue("Bearer $it", forHTTPHeaderField = "Authorization") }
            request.body?.let {
                HTTPBody = it.toData()
                setValue("application/octet-stream", forHTTPHeaderField = "Content-Type")
            }
        }
        val task = session.dataTaskWithRequest(call) { data, response, error ->
            val status = (response as? NSHTTPURLResponse)?.statusCode
            when {
                !waiting.isActive -> Unit
                error != null || status == null -> waiting.resumeWithException(IOException("Request failed"))
                (data?.length ?: 0u) > LARGEST_ANSWER.toULong() -> waiting.resumeWithException(IOException("Too long"))
                else -> waiting.resume(HttpAnswer(status.toInt(), data?.toBytes() ?: ByteArray(0)))
            }
        }
        waiting.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

internal fun ByteArray.toData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

internal fun NSData.toBytes(): ByteArray = ByteArray(length.toInt()).also { out ->
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
}
