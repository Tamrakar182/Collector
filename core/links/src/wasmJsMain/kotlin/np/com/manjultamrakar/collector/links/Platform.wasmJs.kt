@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.links

import kotlin.js.Promise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.await
import np.com.manjultamrakar.collector.web.toJs
import np.com.manjultamrakar.collector.web.toKotlin
import okio.IOException
import org.khronos.webgl.Uint8Array

@JsModule("@noble/ciphers/aes.js")
private external object Aes {
    fun gcm(key: Uint8Array, nonce: Uint8Array, label: Uint8Array): Gcm
}

private external interface Gcm : JsAny {
    fun encrypt(plain: Uint8Array): Uint8Array
}

private fun opened(cipher: Gcm, sealed: Uint8Array): Uint8Array? = js("{ try { return cipher.decrypt(sealed); } catch (e) { return null; } }")

internal actual class ChunkCipher actual constructor(key: ByteArray) {
    private val key = key.toJs()

    actual fun seal(nonce: ByteArray, plain: ByteArray, label: ByteArray): ByteArray =
        Aes.gcm(key, nonce.toJs(), label.toJs()).encrypt(plain.toJs()).toKotlin()

    actual fun open(nonce: ByteArray, sealed: ByteArray, label: ByteArray): ByteArray? =
        opened(Aes.gcm(key, nonce.toJs(), label.toJs()), sealed.toJs())?.toKotlin()
}

private fun random(count: Int): Uint8Array = js("crypto.getRandomValues(new Uint8Array(count))")

internal actual fun secureBytes(count: Int): ByteArray = random(count).toKotlin()

private external interface Answer : JsAny {
    val status: Int
    val body: Uint8Array
}

private external interface Stop : JsAny {
    fun abort()
}

private fun newStop(): Stop = js("new AbortController()")

private fun exchange(method: String, url: String, body: Uint8Array?, bearer: String?, stop: Stop, limit: Int, wait: Int): Promise<Answer> = js(
    """(async () => {
        const headers = {};
        if (bearer) headers.authorization = "Bearer " + bearer;
        if (body) headers["content-type"] = "application/octet-stream";
        const response = await fetch(url, {
            method, headers, body: body ?? undefined, signal: AbortSignal.any([stop.signal, AbortSignal.timeout(wait)]),
            credentials: "omit", cache: "no-store", redirect: "error", referrerPolicy: "no-referrer",
        });
        if (Number(response.headers.get("content-length")) > limit) throw new Error("Too long");
        const answer = new Uint8Array(await response.arrayBuffer());
        if (answer.length > limit) throw new Error("Too long");
        return { status: response.status, body: answer };
    })()""",
)

actual class PlatformTransport : HttpTransport {
    actual override suspend fun send(request: HttpRequest): HttpAnswer {
        val stop = newStop()
        try {
            val answer = exchange(request.method, request.url, request.body?.toJs(), request.bearer, stop, LARGEST_ANSWER, REQUEST_SECONDS * 1000).await<Answer>()
            return HttpAnswer(answer.status, answer.body.toKotlin())
        } catch (e: CancellationException) {
            stop.abort()
            throw e
        } catch (_: Throwable) {
            throw IOException("Request failed")
        }
    }
}
