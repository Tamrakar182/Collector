package np.com.manjultamrakar.collector.links

import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import np.com.manjultamrakar.collector.model.*
import np.com.manjultamrakar.collector.sync.SharedDocument
import okio.Buffer
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toOkioPath

private class Canvas(val name: String, private val files: FileSystem = FileSystem.SYSTEM) : RoomDocument {
    val photos = HashMap<String, Path>()
    var restored = 0
    var forgotten = 0
    val history = HistoryManager(actorId = name)
    val document = SharedDocument(DocumentState("d", "t"), 0, emptyList(), history)
    val log = ArrayList<CanvasOperation>()
    private var made = 0L
    override val number get() = document.number
    override suspend fun waiting() = document.sendable.map { RoomEdit(it.id, CollectorJson.encodeToString(CanvasOperation.serializer(), it).encodeToByteArray(), it.assetIds) }
    override suspend fun receive(first: Long, edits: List<RoomEdit>) {
        val operations = edits.map { e -> CollectorJson.decodeFromString(CanvasOperation.serializer(), e.body.decodeToString()).also { check(it.id == e.id) } }
        log += document.receive(first, operations).settled
    }

    override suspend fun forget(id: String) { document.forget(id); forgotten++ }
    override suspend fun snapshot() =
        RoomSnapshot(number, CollectorJson.encodeToString(DocumentState.serializer(), document.agreed).encodeToByteArray())
    override suspend fun restore(snapshot: RoomSnapshot) {
        document.restore(CollectorJson.decodeFromString(DocumentState.serializer(), snapshot.body.decodeToString()), snapshot.number)
        restored++
    }
    override suspend fun photo(id: String) = photos[id]

    fun edit(payload: OperationPayload, role: OperationRole = OperationRole.EDIT, target: String? = null, photos: Set<String> = emptySet()) {
        document.edit(CanvasOperation(UUID.randomUUID().toString(), "d", name, ++made, made, payload, role, target, assetIds = photos))
    }

    fun act(random: Random) {
        val e = document.shown.elements.values.sortedBy { it.id }.randomOrNull(random)
        when (random.nextInt(6)) {
            0, 1 -> edit(ElementsAdded(listOf(note("$name$made"))))
            2 -> if (e != null) edit(ElementsTransformed(listOf(TransformChange(e.id, e.transform, e.transform.copy(x = random.nextDouble(900.0))))))
            3 -> if (e != null) edit(ElementsRemoved(listOf(e)))
            4 -> history.nextUndo()?.let { (op, p) -> edit(p, OperationRole.UNDO, op.id) }
            5 -> history.nextRedo()?.let { (op, p) -> edit(p, OperationRole.REDO, op.id) }
        }
    }
}

private fun note(id: String, text: String = "hi") = CanvasElement(
    id, "note", 1, ElementTransform(0.0, 0.0, 100.0, 60.0), 1.0, NoteType.encode(NoteContent(text)), createdAt = 1, modifiedAt = 1,
)

private class FakeRoom(private val random: Random, var losses: Double) : Sockets, HttpTransport {
    val objects = HashMap<String, ByteArray>()
    var trimmed = 0
    val log = ArrayList<Pair<List<Byte>, ByteArray>>()
    private val lines = ArrayList<Line>()
    var opened = 0

    private fun frame(kind: Int, number: Int, vararg parts: ByteArray) =
        Buffer().writeByte(kind).writeLong(number.toLong()).apply { parts.forEach(::write) }.readByteArray()

    override suspend fun open(url: String, bearer: String?): Socket {
        opened++
        if (url.substringAfter("after=").toInt() < trimmed) throw SocketClosed(410)
        if (random.nextDouble() < losses) throw IOException("lost")
        assertTrue(url.startsWith("wss://x.test/api/shares/"))
        return Line(url.substringAfter("after=").toInt()).also { lines += it; it.page() }
    }

    override suspend fun send(request: HttpRequest): HttpAnswer {
        if (random.nextDouble() < losses) throw IOException("lost")
        val (kind, id) = request.url.substringAfter("/api/shares/").substringBefore('?').split('/').drop(1).let { it.getOrNull(0) to it.getOrNull(1) }
        fun ok(text: String) = HttpAnswer(200, text.encodeToByteArray())
        val newest = objects.keys.filter { it.startsWith("snapshot/") }.maxByOrNull { it.substringAfter('/').toInt() }
        return when {
            request.method == "POST" -> ok("""{"ready":${"$kind/$id" in objects},"attempt":1}""")
            request.method == "PUT" -> {
                objects["$kind/$id"] = request.body!!
                if (kind == "snapshot" && newest != null) trimmed = maxOf(trimmed, newest.substringAfter('/').toInt())
                ok("""{"ready":true}""")
            }
            kind == "snapshot" && id == null -> if (newest == null) HttpAnswer(404, ByteArray(0)) else
                ok("""{"number":${newest.substringAfter('/')},"bytes":${objects.getValue(newest).size},"chunks":1}""")
            request.url.endsWith("/0") -> HttpAnswer(200, objects.getValue("$kind/$id"))
            else -> objects["$kind/$id"]?.let { ok("""{"bytes":${it.size},"chunks":1}""") } ?: HttpAnswer(404, ByteArray(0))
        }
    }

    private inner class Line(private var at: Int) : Socket {
        override val incoming = Channel<ByteArray>(Channel.UNLIMITED)
        private var isCaughtUp = false

        fun page() {
            if (at < trimmed) { lines -= this; incoming.close(SocketClosed(4410)); return }
            repeat(minOf(3, log.size - at)) { at++; incoming.trySend(frame(1, at, log[at - 1].first.toByteArray(), log[at - 1].second)) }
            isCaughtUp = at == log.size
            incoming.trySend(frame(4, log.size))
        }

        override suspend fun send(message: ByteArray) {
            if (this !in lines) throw IOException("lost")
            if (random.nextDouble() < losses) return drop()
            if (message[0] == 5.toByte()) return page()
            val id = message.copyOfRange(1, 17).toList()
            val known = log.indexOfFirst { it.first == id }
            if (known >= 0) { incoming.trySend(frame(2, known + 1, id.toByteArray())); return }
            log += id to message.copyOfRange(17, message.size)
            val isAnswerLost = random.nextDouble() < losses
            for (line in lines.toList()) if (line.isCaughtUp) {
                if (line !== this) line.incoming.trySend(frame(1, log.size, id.toByteArray(), log.last().second))
                else if (!isAnswerLost) incoming.trySend(frame(2, log.size, id.toByteArray()))
            }
            if (isAnswerLost) drop()
        }

        private fun drop() { lines -= this; incoming.close(IOException("lost")) }
        override fun close() { lines -= this }
    }
}

private object RoomClientProbe {
    fun sealed(address: RoomAddress, op: CanvasOperation): Pair<List<Byte>, ByteArray> {
        val body = CollectorJson.encodeToString(CanvasOperation.serializer(), op).encodeToByteArray()
        val id = UUID.fromString(op.id).let { Buffer().writeLong(it.mostSignificantBits).writeLong(it.leastSignificantBits).readByteArray() }
        return id.toList() to LinkSeal(address.id, address.copySecret, "log").sealNamed(op.id, body)
    }
}

class RoomClientTest {
    private val secret = LinkSeal.newSecret()
    private val address = RoomAddress.forEditing("r".repeat(43), secret)

    @Test fun everyoneAgreesOverABadConnection() = repeat(20) { seed ->
        runTest {
            val random = Random(seed)
            val room = FakeRoom(random, losses = .08)
            val people = List(3) { Canvas("abc"[it].toString()) }
            val clients = people.map { RoomClient("https://x.test", address, it, FileSystem.SYSTEM, room, room, snapshotEvery = 25) }
            val jobs = clients.map { launch { it.run() } }
            repeat(120) {
                val i = random.nextInt(3)
                people[i].act(random)
                clients[i].changed()
                delay(random.nextLong(200))
            }
            room.losses = 0.0
            while (people.any { it.document.isWaiting || it.number < room.log.size }) delay(1_000)
            jobs.forEach { it.cancelAndJoin() }
            assertTrue(room.opened > 3)
            for (p in people) {
                assertEquals(people[0].document.shown, p.document.shown)
                if (people.all { it.restored == 0 }) assertEquals(people[0].log, p.log)
            }
        }
    }

    @Test fun someoneAwayForLongStartsFromASnapshot() = runTest {
        val room = FakeRoom(Random(3), .0)
        fun client(canvas: Canvas) = RoomClient("https://x.test", address, canvas, FileSystem.SYSTEM, room, room, snapshotEvery = 20)
        suspend fun work(canvas: Canvas, until: () -> Boolean) {
            val job = launch { client(canvas).run() }
            while (!until()) delay(100)
            job.cancelAndJoin()
        }
        val a = Canvas("a")
        val b = Canvas("b")
        b.edit(ElementsAdded(listOf(note("mine"))))
        work(b) { !b.document.isWaiting }
        b.edit(ElementsAdded(listOf(note("sent"))))
        room.log += room.log.first().let { RoomClientProbe.sealed(address, b.document.sendable.single()) }
        b.edit(ElementsAdded(listOf(note("later"))))
        repeat(70) { a.edit(ElementsAdded(listOf(note("a$it")))) }
        work(a) { !a.document.isWaiting && room.trimmed > 2 }
        work(b) { !b.document.isWaiting && b.number.toInt() == room.log.size }
        work(a) { a.number == b.number }
        assertEquals(1, b.restored)
        assertEquals(1, b.forgotten)
        assertEquals(a.document.shown, b.document.shown)
        assertEquals(73, b.document.shown.elements.size)
    }

    @Test fun anEditWaitsForItsPhotos() = runTest {
        val room = FakeRoom(Random(1), .0)
        val file = java.nio.file.Files.createTempFile("photo", "").toFile()
        file.writeBytes(ByteArray(5000) { it.toByte() })
        val a = Canvas("a").apply { photos["p1"] = file.toOkioPath() }
        a.edit(ElementsAdded(listOf(note("before"))))
        a.edit(ElementsAdded(listOf(note("with"))), photos = setOf("p1", "gone"))
        a.edit(ElementsAdded(listOf(note("after"))))
        room.losses = 1.0
        val job = launch { RoomClient("https://x.test", address, a, FileSystem.SYSTEM, room, { r -> if (r.method == "PUT" && room.log.size > 1) error("late"); room.send(r) }).run() }
        delay(3_000)
        assertEquals(0, room.log.size)
        room.losses = 0.0
        while (a.document.isWaiting) delay(100)
        job.cancelAndJoin()
        val got = java.nio.file.Files.createTempFile("got", "").toFile()
        RoomObjects("https://x.test", address.forWatching(), FileSystem.SYSTEM, room).fetchPhoto("p1", got.toOkioPath())
        assertTrue(got.readBytes().contentEquals(file.readBytes()))
        assertTrue(room.objects.keys.none { "p1" in it })
    }

    @Test fun editAndViewLinksDiffer() {
        val server = "https://x.test"
        val read = RoomAddress.parse("Join: ${address.on(server)}", server)!!
        assertEquals(address.token, read.token)
        assertEquals(address.copySecret, read.copySecret)
        assertNull(LinkAddress.parse(address.on(server), server))
        val watching = RoomAddress.forWatching(LinkAddress.parse(address.forWatching().on(server), server)!!)
        assertNull(watching.token)
        assertEquals(address.copySecret, watching.copySecret)
        assertNull(RoomAddress.parse(watching.on(server), server))
        assertEquals(address.token!!.length, 64)
    }

    @Test fun anotherKeyReadsNothingAndStops() = runTest {
        val room = FakeRoom(Random(1), .0)
        val a = Canvas("a").apply { edit(ElementsAdded(listOf(note("n")))) }
        val job = launch { RoomClient("https://x.test", address, a, FileSystem.SYSTEM, room, room).run() }
        while (a.document.isWaiting) delay(10)
        job.cancelAndJoin()
        val stranger = RoomAddress.forEditing(address.id, LinkSeal.newSecret())
        assertEquals(LinkProblem.WRONG_KEY, assertFailsWith<LinkException> { RoomClient("https://x.test", stranger, Canvas("b"), FileSystem.SYSTEM, room, room).run() }.problem)
    }

    @Test fun aRoomIsOnlyGoneWhenTheServerIsSure() = runTest {
        val room = FakeRoom(Random(1), .0)
        var refusals = 0
        val sockets = Sockets { url, bearer -> if (refusals++ < 3) throw SocketClosed(404) else room.open(url, bearer) }
        val client = RoomClient("https://x.test", address, Canvas("a"), FileSystem.SYSTEM, sockets, { HttpAnswer(200, ByteArray(0)) })
        val job = launch { client.run() }
        client.state.first { it == RoomState.LIVE }
        job.cancelAndJoin()
        refusals = 0
        val ended = RoomClient("https://x.test", address, Canvas("a"), FileSystem.SYSTEM, sockets, { HttpAnswer(404, ByteArray(0)) })
        assertEquals(LinkProblem.GONE, assertFailsWith<LinkException> { ended.run() }.problem)
    }

    @Test fun workingTogetherOnARealServer() {
        val server = System.getenv("COLLECTOR_TEST_SERVER") ?: return
        runBlocking { withTimeout(60_000) { live(server) } }
    }

    private suspend fun CoroutineScope.live(server: String) {
        val folder = java.nio.file.Files.createTempDirectory("room").toFile().toOkioPath()
        val service = LinkService(server, FileSystem.SYSTEM)
        FileSystem.SYSTEM.write(folder / "copy") { writeUtf8(CollectorJson.encodeToString(DocumentState.serializer(), DocumentState("d", "t"))) }
        FileSystem.SYSTEM.write(folder / "photo") { write(ByteArray(2_500_000) { (it * 7).toByte() }) }
        val room = service.openRoom(folder / "copy", 1)
        val joined = RoomAddress.parse(room.address.on(server), server)!!
        val objects = RoomObjects(server, joined, FileSystem.SYSTEM)
        assertEquals("t", CollectorJson.decodeFromString(DocumentState.serializer(), objects.newestSnapshot().body.decodeToString()).title)
        val random = Random(5)
        val people = List(3) { Canvas("abc"[it].toString()) }
        val clients = people.map { RoomClient(server, joined, it, FileSystem.SYSTEM, snapshotEvery = 60) }
        fun start(i: Int): Job = launch { clients[i].run() }
        repeat(400) { people[2].act(random) }
        people[0].photos["p"] = folder / "photo"
        people[0].edit(ElementsAdded(listOf(note("photo"))), photos = setOf("p"))
        val jobs = MutableList(3) { start(it) }
        repeat(100) { step ->
            val i = random.nextInt(2)
            people[i].act(random)
            clients[i].changed()
            if (step % 25 == 24) { jobs[i].cancelAndJoin(); jobs[i] = start(i) }
            delay(20)
        }
        while (people.any { it.document.isWaiting } || people.map { it.number }.toSet().size > 1) delay(50)
        for (p in people) assertEquals(people[0].document.shown, p.document.shown)
        objects.fetchPhoto("p", folder / "fetched")
        assertEquals(FileSystem.SYSTEM.read(folder / "photo") { readByteString() }, FileSystem.SYSTEM.read(folder / "fetched") { readByteString() })
        val late = Canvas("late").apply { edit(ElementsAdded(listOf(note("late")))) }
        val joining = launch { RoomClient(server, joined, late, FileSystem.SYSTEM).run() }
        while (late.document.isWaiting || people.any { it.number < late.number }) delay(20)
        joining.cancelAndJoin()
        assertEquals(1, late.restored)
        for (p in people) assertEquals(late.document.shown, p.document.shown)
        println("agreed on ${people[0].number} edits")
        val watcher = Canvas("w").apply { edit(ElementsAdded(listOf(note("no")))) }
        val watching = RoomClient(server, room.address.forWatching(), watcher, FileSystem.SYSTEM)
        clients[0].show("anna".encodeToByteArray())
        clients[1].show("ben".encodeToByteArray())
        assertEquals("ben", clients[0].people.first { p -> p.values.any { it.decodeToString() == "ben" } }.values.single().decodeToString())
        clients[1].people.first { p -> p.values.any { it.decodeToString() == "anna" } }
        jobs[1].cancelAndJoin()
        clients[0].people.first { it.isEmpty() }
        jobs[1] = start(1)
        clients[0].people.first { p -> p.values.any { it.decodeToString() == "ben" } }
        val watch = launch { watching.run() }
        while (watcher.number < people[0].number) delay(20)
        watching.state.first { it == RoomState.LIVE }
        assertTrue(watcher.document.isWaiting)
        assertEquals(people[0].document.agreed, watcher.document.agreed)
        watch.cancelAndJoin()
        jobs.forEach { it.cancelAndJoin() }
        val ended = launch { assertEquals(LinkProblem.GONE, assertFailsWith<LinkException> { clients[0].run() }.problem) }
        clients[0].state.first { it == RoomState.LIVE }
        service.revoke(room.address.id, room.owner)
        ended.join()
        assertEquals(RoomState.ENDED, clients[0].state.value)
        folder.toFile().deleteRecursively()
    }
}
