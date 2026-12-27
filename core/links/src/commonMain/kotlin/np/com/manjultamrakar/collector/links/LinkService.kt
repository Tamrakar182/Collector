package np.com.manjultamrakar.collector.links

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.ByteString
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

enum class LinkProblem { OFFLINE, BUSY, FULL, TOO_LARGE, GONE, WRONG_KEY, UNEXPECTED }

class LinkException(val problem: LinkProblem, cause: Throwable? = null) : Exception(problem.name, cause)

class OpenedRoom(val address: RoomAddress, val owner: String, val expires: Long, val bytes: Long)

class PublishedLink(val address: LinkAddress, val owner: String, val expires: Long, val bytes: Long)

class LinkService(val server: String, private val files: FileSystem, http: HttpTransport = PlatformTransport()) {
    private val calls = LinkCalls(http)

    @Serializable
    private class Wish(val bytes: Long, val days: Int, val editors: String? = null)

    @Serializable
    private class Created(val id: String, val owner: String, val expires: Long, val chunks: Int)

    @Serializable
    private class Share(val bytes: Long, val chunks: Int)

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    suspend fun publish(file: Path, days: Int, onProgress: (Float) -> Unit = {}): PublishedLink =
        publish(file, days, LinkSeal.newSecret(), editors = null, onProgress)

    suspend fun openRoom(file: Path, days: Int, onProgress: (Float) -> Unit = {}): OpenedRoom {
        val secret = LinkSeal.newSecret()
        val copy = publish(file, days, RoomAddress.copySecretOf(secret), RoomAddress.editorsOf(secret), onProgress)
        return OpenedRoom(RoomAddress.forEditing(copy.address.id, secret), copy.owner, copy.expires, copy.bytes)
    }

    suspend fun download(room: RoomAddress, to: Path, onProgress: (Float) -> Unit = {}) = download(LinkAddress(room.id, room.copySecret), to, onProgress)

    private suspend fun publish(file: Path, days: Int, secret: ByteString, editors: String?, onProgress: (Float) -> Unit): PublishedLink {
        val size = files.metadata(file).size ?: throw LinkException(LinkProblem.UNEXPECTED)
        val count = chunksOf(size, CHUNK)
        val sealed = size + count.toLong() * SEAL
        val wish = json.encodeToString(Wish.serializer(), Wish(sealed, days, editors)).encodeToByteArray()
        val created = calls.decode(Created.serializer(), calls.send(HttpRequest("POST", "$server/api/shares", wish), attempts = 1))
        if (created.chunks != count) throw LinkException(LinkProblem.UNEXPECTED)
        val address = LinkAddress(created.id, secret)
        try {
            val seal = LinkSeal(address.id, address.secret, LinkSeal.DOCUMENT)
            files.source(file).buffer().use { source ->
                for (i in 0 until count) {
                    val last = i == count - 1
                    val plain = source.readByteArray(if (last) size - i.toLong() * CHUNK else CHUNK.toLong())
                    calls.send(HttpRequest("PUT", "${pathOf(address.id)}/${LinkSeal.DOCUMENT}/$i", seal.seal(i, last, plain), created.owner))
                    onProgress((i + 1f) / count)
                }
            }
            calls.send(HttpRequest("POST", "${pathOf(address.id)}/publish", ByteArray(0), created.owner), accepts = ALREADY_PUBLISHED)
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                withTimeoutOrNull(CLEANUP_MS) {
                    try { revoke(address.id, created.owner) } catch (_: LinkException) { }
                }
            }
            throw e
        }
        return PublishedLink(address, created.owner, if (days == UNUSED_DAYS) WHILE_USED else created.expires, sealed)
    }

    suspend fun revoke(id: String, owner: String) {
        try {
            calls.send(HttpRequest("DELETE", pathOf(id), bearer = owner))
        } catch (e: LinkException) {
            if (e.problem != LinkProblem.GONE) throw e
        }
    }

    suspend fun download(address: LinkAddress, to: Path, onProgress: (Float) -> Unit = {}) {
        val share = calls.decode(Share.serializer(), calls.send(HttpRequest("GET", pathOf(address.id))))
        if (share.bytes !in 1..LARGEST || share.chunks != chunksOf(share.bytes, CHUNK + SEAL)) throw LinkException(LinkProblem.UNEXPECTED)
        val seal = LinkSeal(address.id, address.secret, LinkSeal.DOCUMENT)
        files.sink(to).buffer().use { sink ->
            for (i in 0 until share.chunks) {
                val sealed = calls.send(HttpRequest("GET", "${pathOf(address.id)}/${LinkSeal.DOCUMENT}/$i"))
                sink.write(seal.open(i, i == share.chunks - 1, sealed) ?: throw LinkException(LinkProblem.WRONG_KEY))
                onProgress((i + 1f) / share.chunks)
            }
        }
    }

    private fun pathOf(id: String) = "$server/api/shares/$id"

    companion object {
        const val UNUSED_DAYS = 90
        const val WHILE_USED = Long.MAX_VALUE
        private const val CLEANUP_MS = 5_000L
        private const val LARGEST = 256L shl 20
        private const val ALREADY_PUBLISHED = 409
    }
}
