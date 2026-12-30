package np.com.manjultamrakar.collector.links

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.Buffer
import okio.BufferedSink
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path
import okio.Source
import okio.buffer
import okio.use

class RoomSnapshot(val number: Long, val body: ByteArray)

class RoomObjects(
    server: String,
    private val address: RoomAddress,
    private val files: FileSystem,
    http: HttpTransport = PlatformTransport(),
) {
    @Serializable
    private class Size(val bytes: Long)

    @Serializable
    private class Begun(val ready: Boolean, val attempt: Int = 0)

    @Serializable
    private class Stored(val bytes: Long, val chunks: Int, val number: Long = 0)

    private val calls = LinkCalls(http)
    private val json = Json { ignoreUnknownKeys = true }
    private val root = "$server/api/shares/${address.id}"
    private val names = LinkSeal.derive(address.id, address.copySecret, "names")
    private val pacing = Mutex()
    private var nextCall = TimeSource.Monotonic.markNow() - BURST_MS.milliseconds

    suspend fun storePhoto(id: String, file: Path) = store("asset/${nameOf(id)}", files.metadata(file).size ?: 0) { files.source(file) }

    suspend fun fetchPhoto(id: String, to: Path) {
        val name = "asset/${nameOf(id)}"
        val stored = decode(Stored.serializer(), call(HttpRequest("GET", "$root/$name")))
        files.sink(to).buffer().use { fetch(name, stored, it) }
    }

    suspend fun storeSnapshot(snapshot: RoomSnapshot) =
        store("snapshot/${snapshot.number}", snapshot.body.size.toLong()) { Buffer().write(snapshot.body) }

    suspend fun newestSnapshot(): RoomSnapshot {
        val stored = try {
            decode(Stored.serializer(), call(HttpRequest("GET", "$root/snapshot")))
        } catch (e: LinkException) {
            if (e.problem != LinkProblem.GONE) throw e
            null
        }
        val body = Buffer()
        if (stored == null) fetch(LinkSeal.DOCUMENT, decode(Stored.serializer(), call(HttpRequest("GET", root))), body)
        else fetch("snapshot/${stored.number}", stored, body)
        return RoomSnapshot(stored?.number ?: 0, body.readByteArray())
    }

    private fun nameOf(id: String) = id.encodeUtf8().hmacSha256(names).hex()

    private suspend fun store(name: String, size: Long, open: () -> Source) {
        if (size == 0L) throw LinkException(LinkProblem.UNEXPECTED)
        val count = chunksOf(size, CHUNK)
        val wish = json.encodeToString(Size.serializer(), Size(size + count.toLong() * SEAL)).encodeToByteArray()
        val begun = decode(Begun.serializer(), call(HttpRequest("POST", "$root/$name", wish, address.token)))
        if (begun.ready) return
        val seal = LinkSeal(address.id, address.copySecret, name)
        open().buffer().use { source ->
            for (i in 0 until count) {
                val last = i == count - 1
                val plain = source.readByteArray(if (last) size - i.toLong() * CHUNK else CHUNK.toLong())
                call(HttpRequest("PUT", "$root/$name/$i?attempt=${begun.attempt}", seal.seal(i, last, plain), address.token))
            }
        }
    }

    private suspend fun fetch(name: String, stored: Stored, to: BufferedSink) {
        if (stored.bytes !in 1..LARGEST || stored.chunks != chunksOf(stored.bytes, CHUNK + SEAL)) throw LinkException(LinkProblem.UNEXPECTED)
        val seal = LinkSeal(address.id, address.copySecret, name)
        for (i in 0 until stored.chunks) {
            val sealed = call(HttpRequest("GET", "$root/$name/$i"))
            to.write(seal.open(i, i == stored.chunks - 1, sealed) ?: throw LinkException(LinkProblem.WRONG_KEY))
        }
    }

    private suspend fun call(request: HttpRequest): ByteArray {
        for (attempt in 1..BUSY_ATTEMPTS) {
            pace()
            try {
                return calls.send(request)
            } catch (e: LinkException) {
                if (e.problem != LinkProblem.BUSY || attempt == BUSY_ATTEMPTS) throw e
                delay(BUSY_MS)
            }
        }
        throw LinkException(LinkProblem.BUSY)
    }

    private suspend fun pace() {
        val turn = pacing.withLock {
            val earliest = TimeSource.Monotonic.markNow() - BURST_MS.milliseconds
            maxOf(nextCall, earliest).also { nextCall = it + PACE_MS.milliseconds }
        }
        delay(-turn.elapsedNow())
    }

    private fun <T> decode(serializer: KSerializer<T>, body: ByteArray): T = calls.decode(serializer, body)

    private companion object {
        const val PACE_MS = 220L
        const val BURST_MS = PACE_MS * 20
        const val BUSY_MS = 11_000L
        const val BUSY_ATTEMPTS = 6
        const val LARGEST = 256L shl 20
    }
}
