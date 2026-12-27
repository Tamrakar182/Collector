package np.com.manjultamrakar.collector.links

import java.net.HttpURLConnection
import java.net.URI
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okio.Buffer
import okio.IOException
import okio.buffer
import okio.source

internal actual class ChunkCipher actual constructor(key: ByteArray) {
    private val key = SecretKeySpec(key, "AES")

    private fun cipher(mode: Int, nonce: ByteArray, label: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(128, nonce))
        updateAAD(label)
    }

    actual fun seal(nonce: ByteArray, plain: ByteArray, label: ByteArray): ByteArray = cipher(Cipher.ENCRYPT_MODE, nonce, label).doFinal(plain)

    actual fun open(nonce: ByteArray, sealed: ByteArray, label: ByteArray): ByteArray? = try {
        cipher(Cipher.DECRYPT_MODE, nonce, label).doFinal(sealed)
    } catch (_: GeneralSecurityException) {
        null
    }
}

internal actual fun secureBytes(count: Int) = ByteArray(count).also(SecureRandom()::nextBytes)

actual class PlatformTransport : HttpTransport {
    actual override suspend fun send(request: HttpRequest): HttpAnswer = coroutineScope {
        val connection = URI(request.url).toURL().openConnection() as HttpURLConnection
        val answer = async(Dispatchers.IO) { connection.exchange(request) }
        try {
            answer.await()
        } catch (e: CancellationException) {
            connection.disconnect()
            throw e
        }
    }

    private fun HttpURLConnection.exchange(request: HttpRequest): HttpAnswer = try {
        requestMethod = request.method
        connectTimeout = REQUEST_SECONDS * 500
        readTimeout = REQUEST_SECONDS * 1000
        useCaches = false
        instanceFollowRedirects = false
        request.bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
        request.body?.let { body ->
            doOutput = true
            setRequestProperty("Content-Type", "application/octet-stream")
            setFixedLengthStreamingMode(body.size)
            outputStream.use { it.write(body) }
        }
        val status = responseCode
        val from = if (status >= 400) errorStream else inputStream
        val body = Buffer()
        from?.source()?.buffer()?.use { source ->
            while (source.read(body, 64L * 1024) != -1L) if (body.size > LARGEST_ANSWER) throw IOException("Too long")
        }
        HttpAnswer(status, body.readByteArray())
    } finally {
        disconnect()
    }
}
