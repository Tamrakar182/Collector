package np.com.manjultamrakar.collector.links

import kotlinx.coroutines.delay
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okio.IOException

internal fun chunksOf(bytes: Long, chunk: Int) = ((bytes + chunk - 1) / chunk).toInt()

internal class LinkCalls(private val http: HttpTransport) {
    private val json = Json { ignoreUnknownKeys = true }

    fun <T> decode(serializer: KSerializer<T>, body: ByteArray): T = try {
        json.decodeFromString(serializer, body.decodeToString())
    } catch (e: SerializationException) {
        throw LinkException(LinkProblem.UNEXPECTED, e)
    }

    suspend fun send(request: HttpRequest, attempts: Int = ATTEMPTS, accepts: Int? = null): ByteArray {
        for (attempt in 1..attempts) {
            val answer = try {
                http.send(request)
            } catch (e: IOException) {
                if (attempt == attempts) throw LinkException(LinkProblem.OFFLINE, e)
                null
            }
            if (answer != null) {
                if (answer.status in 200..299 || answer.status == accepts) return answer.body
                val problem = when (answer.status) {
                    404 -> LinkProblem.GONE
                    413 -> LinkProblem.TOO_LARGE
                    429 -> LinkProblem.BUSY
                    507 -> LinkProblem.FULL
                    in 500..599 -> LinkProblem.BUSY
                    else -> LinkProblem.UNEXPECTED
                }
                if (answer.status !in 500..506 || attempt == attempts) throw LinkException(problem)
            }
            delay(FIRST_WAIT_MS shl (attempt - 1))
        }
        throw LinkException(LinkProblem.OFFLINE)
    }

    private companion object {
        const val ATTEMPTS = 4
        const val FIRST_WAIT_MS = 500L
    }
}
