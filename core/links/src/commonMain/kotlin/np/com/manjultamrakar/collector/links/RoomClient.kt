package np.com.manjultamrakar.collector.links

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import okio.Buffer
import okio.FileSystem
import okio.IOException
import okio.Path

enum class RoomState { CONNECTING, CATCHING_UP, LIVE, OFFLINE, FULL, ENDED }

class RoomEdit(val id: String, val body: ByteArray, val photos: Set<String> = emptySet())

interface RoomDocument {
    val number: Long

    suspend fun waiting(): List<RoomEdit>

    suspend fun receive(first: Long, edits: List<RoomEdit>)

    suspend fun forget(id: String)

    suspend fun snapshot(): RoomSnapshot

    suspend fun restore(snapshot: RoomSnapshot)

    suspend fun photo(id: String): Path?
}

class RoomClient(
    private val server: String,
    private val address: RoomAddress,
    private val document: RoomDocument,
    files: FileSystem,
    private val sockets: Sockets = PlatformSockets(),
    private val http: HttpTransport = PlatformTransport(),
    private val snapshotEvery: Long = 500,
) {
    private val objects = RoomObjects(server, address, files, http)
    private val stored = HashSet<String>()
    private val seal = LinkSeal(address.id, address.copySecret, "log")
    private val presenceSeal = LinkSeal(address.id, address.copySecret, PRESENCE)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val mutableState = MutableStateFlow(RoomState.CONNECTING)
    val state: StateFlow<RoomState> = mutableState.asStateFlow()

    private val wakes = Channel<Unit>(Channel.CONFLATED)
    private val hereChanges = Channel<Unit>(Channel.CONFLATED)
    private var here: ByteArray? = null
    private val mutablePeople = MutableStateFlow<Map<Long, ByteArray>>(emptyMap())
    val people: StateFlow<Map<Long, ByteArray>> = mutablePeople.asStateFlow()

    fun changed() { changes.trySend(Unit) }

    fun retry() { wakes.trySend(Unit) }

    fun show(presence: ByteArray) {
        here = presence
        hereChanges.trySend(Unit)
    }

    suspend fun run() {
        var failures = 0
        while (true) {
            mutableState.value = if (failures == 0) RoomState.CONNECTING else RoomState.OFFLINE
            try {
                Connection().run()
            } catch (e: SocketClosed) {
                if (e.code in Trimmed && startOver()) continue
                if (e.code in Final || (e.code == HTTP_GONE && isGone())) {
                    mutableState.value = RoomState.ENDED
                    throw LinkException(if (e.code == NOT_ALLOWED || e.code == HTTP_NOT_ALLOWED) LinkProblem.WRONG_KEY else LinkProblem.GONE, e)
                }
            } catch (_: IOException) {
            }
            if (reachedLive) failures = 0
            reachedLive = false
            mutableState.value = RoomState.OFFLINE
            wakes.tryReceive()
            withTimeoutOrNull((FIRST_WAIT_MS shl minOf(failures++, LONGEST_STEP)).milliseconds) { wakes.receive() }
        }
    }

    private var reachedLive = false

    private suspend fun startOver(): Boolean {
        val snapshot = try {
            objects.newestSnapshot()
        } catch (e: LinkException) {
            if (e.problem == LinkProblem.WRONG_KEY) throw e
            return false
        }
        if (snapshot.number <= document.number) return false
        document.restore(snapshot)
        return true
    }

    private suspend fun isGone() = try {
        http.send(HttpRequest("GET", "$server/api/shares/${address.id}")).status == HTTP_GONE
    } catch (_: IOException) {
        false
    }

    private inner class Connection {
        private val sent = HashMap<String, RoomEdit>()
        private var isLive = false
        private var refused = false
        private lateinit var socket: Socket
        private lateinit var work: CoroutineScope

        private val uploads = Channel<Upload>(Channel.UNLIMITED)
        private var isUploading = false

        suspend fun run(): Unit = coroutineScope {
            val url = "${server.replaceFirst("http", "ws")}/api/shares/${address.id}/live?after=${document.number}"
            work = this
            socket = withTimeoutOrNull(OPEN_MS) { sockets.open(url, address.token) } ?: throw IOException("Timed out")
            mutableState.value = RoomState.CATCHING_UP
            launch { showMyself() }
            try {
                while (true) select {
                    socket.incoming.onReceiveCatching { frame ->
                        val first = frame.getOrNull() ?: throw frame.exceptionOrNull() ?: IOException("Closed")
                        val frames = arrayListOf(first)
                        while (frames.size < BATCH) frames += socket.incoming.tryReceive().getOrNull() ?: break
                        hear(frames)
                    }
                    changes.onReceive { sendWaiting() }
                    uploads.onReceive { upload ->
                        isUploading = false
                        if (upload.photo != null && upload.problem == null) stored += upload.photo
                        if (upload.problem in Lasting) refused = true
                        if (upload.problem == null || refused) sendWaiting()
                    }
                }
            } finally {
                coroutineContext.cancelChildren()
                socket.close()
                mutablePeople.value = emptyMap()
            }
        }

        private suspend fun hear(frames: List<ByteArray>) {
            val edits = ArrayList<RoomEdit>()
            var ending: Long? = null
            suspend fun flush() {
                if (edits.isNotEmpty()) document.receive(document.number + 1, edits.toList())
                edits.clear()
            }
            var isSnapshotDue = false
            for (frame in frames) {
                val source = Buffer().write(frame)
                val kind = if (frame.size < HEADER) UNKNOWN else source.readByte()
                val number = if (frame.size < HEADER) 0 else source.readLong()
                if (kind == HERE || kind == LEFT) {
                    meet(kind, number, source)
                    continue
                }
                val id = if (source.size >= ID) nameOf(source.readByteArray(ID)) else ""
                when (kind) {
                    EDIT, ACCEPTED -> {
                        val expected = document.number + edits.size + 1
                        if (number < expected) {
                            if (kind == ACCEPTED && sent.remove(id) != null) document.forget(id)
                            continue
                        }
                        if (number > expected) throw IOException("Edits are missing")
                        val body = if (kind == EDIT) seal.openNamed(id, source.readByteArray()) else sent[id]?.body
                        edits += RoomEdit(id, body ?: throw LinkException(LinkProblem.WRONG_KEY))
                        sent -= id
                        if (kind == ACCEPTED && number % snapshotEvery == 0L) isSnapshotDue = true
                    }
                    REFUSED -> refused = true
                    CAUGHT_UP -> { flush(); ending = number }
                }
            }
            flush()
            if (isSnapshotDue) document.snapshot().let { snapshot ->
                work.launch { try { objects.storeSnapshot(snapshot) } catch (_: LinkException) { } }
            }
            ending?.let { last ->
                if (document.number < last) return socket.send(byteArrayOf(MORE))
                if (!isLive) hereChanges.trySend(Unit)
                isLive = true
                reachedLive = true
            }
            if (isLive) sendWaiting()
        }

        private fun meet(kind: Byte, who: Long, source: Buffer) {
            if (kind == LEFT) return mutablePeople.update { it - who }
            val presence = presenceSeal.openNamed(PRESENCE, source.readByteArray()) ?: return
            if (who !in mutablePeople.value) hereChanges.trySend(Unit)
            mutablePeople.update { it + (who to presence) }
        }

        private suspend fun showMyself() {
            var isIntroduced = false
            for (change in hereChanges) {
                val presence = here ?: continue
                if (!isLive || !address.canEdit || (isIntroduced && people.value.isEmpty())) continue
                socket.send(byteArrayOf(HERE) + presenceSeal.sealNamed(PRESENCE, presence))
                isIntroduced = true
                delay(HERE_EVERY_MS)
            }
        }

        private suspend fun sendWaiting() {
            if (!isLive) return
            mutableState.value = if (refused) RoomState.FULL else RoomState.LIVE
            if (refused || !address.canEdit) return
            for (edit in document.waiting()) {
                if (edit.id in sent) continue
                if (sent.size >= IN_FLIGHT) return
                edit.photos.firstOrNull { it !in stored }?.let { return upload(it) }
                if (edit.body.size > LARGEST_EDIT) {
                    refused = true
                    mutableState.value = RoomState.FULL
                    return
                }
                pace()
                sent[edit.id] = edit
                socket.send(byteArrayOf(EDIT) + bytesOf(edit.id) + seal.sealNamed(edit.id, edit.body))
            }
        }

        private fun upload(photo: String) {
            if (isUploading) return
            isUploading = true
            work.launch {
                val problem = try {
                    document.photo(photo)?.let { objects.storePhoto(photo, it) }
                    null
                } catch (e: LinkException) {
                    if (e.problem !in Lasting) delay(UPLOAD_AGAIN_MS)
                    e.problem
                }
                uploads.send(Upload(photo.takeIf { problem == null }, problem))
                if (problem != null) changed()
            }
        }

        private var burst = BURST
        private var paced = TimeSource.Monotonic.markNow()

        private suspend fun pace() {
            val earned = (paced.elapsedNow().inWholeMilliseconds / PACE_MS).toInt()
            if (earned > 0) {
                burst = minOf(BURST, burst + earned)
                paced = TimeSource.Monotonic.markNow()
            }
            if (burst > 0) burst-- else delay(PACE_MS)
        }
    }

    private class Upload(val photo: String?, val problem: LinkProblem?)

    private companion object {
        const val UNKNOWN: Byte = 0
        const val EDIT: Byte = 1
        const val ACCEPTED: Byte = 2
        const val REFUSED: Byte = 3
        const val CAUGHT_UP: Byte = 4
        const val MORE: Byte = 5
        const val HERE: Byte = 6
        const val LEFT: Byte = 7
        const val PRESENCE = "here"
        const val HERE_EVERY_MS = 350L
        const val HEADER = 9
        const val ID = 16L
        const val BATCH = 200
        const val LARGEST_EDIT = CHUNK - SEAL
        const val IN_FLIGHT = 50
        const val BURST = 150
        const val PACE_MS = 60L
        const val OPEN_MS = 20_000L
        const val FIRST_WAIT_MS = 500L
        const val LONGEST_STEP = 6
        const val NOT_ALLOWED = 4403
        const val HTTP_NOT_ALLOWED = 403
        const val HTTP_GONE = 404
        const val UPLOAD_AGAIN_MS = 5_000L
        val Trimmed = setOf(410, 4410)
        val Lasting = setOf(LinkProblem.FULL, LinkProblem.TOO_LARGE, LinkProblem.WRONG_KEY)
        val Final = setOf(4404, NOT_ALLOWED, HTTP_NOT_ALLOWED)

        @OptIn(ExperimentalUuidApi::class)
        fun nameOf(id: ByteArray) = Uuid.fromByteArray(id).toString()

        @OptIn(ExperimentalUuidApi::class)
        fun bytesOf(id: String) = Uuid.parse(id).toByteArray()
    }
}
