package np.com.manjultamrakar.collector.storage

import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue
import np.com.manjultamrakar.collector.model.*

class SharedStorageTest {
    private val root = Files.createTempDirectory("shared").toFile()
    @AfterTest fun tearDown() { root.deleteRecursively() }

    private fun note(id: String, x: Double = 0.0) = CanvasElement(
        id, "note", 1, ElementTransform(x, 0.0, 100.0, 60.0), 1.0, NoteType.encode(NoteContent("hi")), createdAt = 1, modifiedAt = 1,
    )

    private inner class Phone(name: String, start: DocumentState, val room: MutableList<CanvasOperation>) {
        private val dir = File(root, name).apply { mkdirs() }
        private val registry = ElementRegistry(BuiltInTypes)
        var store = open()
        val id = store.receive(start) { }.id
        lateinit var opened: OpenDocument
        val shared get() = opened.shared!!
        val shown get() = shared.shown

        init {
            store.share(id, Membership("room-$id", "https://x.test", "secret"))
            restart()
        }

        private fun open() = DocumentStore(DatabaseFactory(dir.path).collector(), registry)

        fun restart() {
            store = open()
            opened = store.open(id)!!
        }

        fun edit(payload: OperationPayload, role: OperationRole = OperationRole.EDIT, target: String? = null) {
            val op = store.operation(shown, payload, role, target)
            store.wait(op, shared.edit(op).state)
        }

        fun undo() = opened.history.nextUndo()?.let { (op, p) -> edit(p, OperationRole.UNDO, op.id) }
        fun redo() = opened.history.nextRedo()?.let { (op, p) -> edit(p, OperationRole.REDO, op.id) }
        fun send(most: Int = 99) = shared.sendable.take(most).forEach { op -> if (room.none { it.id == op.id }) room += op }
        fun receive(most: Int = 999) {
            val from = shared.number.toInt()
            store.agree(shared.receive(from + 1L, room.subList(from, minOf(room.size, from + most)).toList()))
        }
    }

    @Test fun sharedCanvasesSurviveRestartsAndEndEqual() = repeat(6) { seed ->
        val random = Random(seed)
        val start = DocumentState("d$seed", "Trip", elements = listOf(note("s1"), note("s2", 300.0)).associateBy { it.id })
        val room = ArrayList<CanvasOperation>()
        val phones = listOf("a$seed", "b$seed").map { Phone(it, start, room) }
        repeat(120) { step ->
            val phone = phones.random(random)
            val e = phone.shown.elements.values.sortedBy { it.id }.randomOrNull(random)
            when (random.nextInt(12)) {
                0, 1 -> phone.edit(ElementsAdded(listOf(note("$step", step * 10.0))))
                2, 3 -> if (e != null) phone.edit(ElementsTransformed(listOf(TransformChange(e.id, e.transform, e.transform.copy(x = random.nextDouble(900.0))))))
                4 -> if (e != null) phone.edit(ElementsRemoved(listOf(e)))
                5 -> phone.edit(DocumentRenamed(phone.shown.title, "Trip $step"), OperationRole.META)
                6 -> phone.undo()
                7 -> phone.redo()
                8 -> phone.send(random.nextInt(4))
                9 -> phone.receive(random.nextInt(5))
                else -> {
                    val shown = phone.shown
                    val agreed = phone.shared.agreed
                    val next = phone.opened.history.nextUndo()?.second
                    phone.restart()
                    assertEquals(shown, phone.shown)
                    assertEquals(agreed, phone.shared.agreed)
                    assertEquals(next, phone.opened.history.nextUndo()?.second)
                    assertEquals(agreed, phone.store.rebuild(phone.id))
                    val log = ArrayList<CanvasOperation>()
                    phone.store.forEachOperation(phone.id) { log += CollectorJson.decodeFromString(CanvasOperation.serializer(), it) }
                    assertEquals(shown, OperationReducer.replay(start, log))
                    val row = phone.store.summaries().single()
                    assertEquals(shown.title to shown.elements.size, row.title to row.elementCount)
                }
            }
        }
        while (phones.any { it.shared.isWaiting }) phones.forEach { it.send(); it.receive() }
        phones.forEach { it.receive(); it.restart() }
        assertEquals(phones[0].shown, phones[1].shown)
        assertEquals(phones[0].store.operations(phones[0].id), phones[1].store.operations(phones[1].id))
    }

    @Test fun savingAnAgreementTwiceOrOutOfOrderIsRefused() {
        val room = ArrayList<CanvasOperation>()
        val phone = Phone("p", DocumentState("d", "t"), room)
        repeat(3) { phone.edit(ElementsAdded(listOf(note("$it")))) }
        phone.send()
        val first = phone.shared.receive(1, room.take(1))
        val second = phone.shared.receive(2, room.drop(1))
        assertFails { phone.store.agree(second) }
        phone.store.agree(first)
        phone.store.agree(first)
        phone.store.agree(second)
        assertEquals(3, phone.store.operationCount("d"))
        phone.restart()
        assertEquals(setOf("0", "1", "2"), phone.shown.elements.keys)
        assertFails { phone.shared.receive(5, emptyList()) }
    }

    @Test fun ordinarySavingIsRefusedOnceShared() {
        val phone = Phone("p", DocumentState("d", "t"), ArrayList())
        val op = phone.store.operation(phone.shown, ElementsAdded(listOf(note("a"))))
        assertFails { phone.store.append(op, OperationReducer.reduce(phone.shown, op)) }
        assertEquals(0, phone.store.operationCount("d"))
        phone.store.rename("d", "New")
        assertEquals("New", phone.store.open("d")!!.state.title)
        assertEquals("t", phone.store.open("d")!!.shared!!.agreed.title)
    }

    @Test fun joiningAndStartingOverFromASnapshot() {
        val picture = CanvasElement("p", "photo", 1, ElementTransform(0.0, 0.0, 9.0, 9.0), 2.0, PhotoType.encode(PhotoContent("far", 9, 9)), createdAt = 1, modifiedAt = 1)
        val state = DocumentState("theirs", "Trip", elements = listOf(note("a"), picture).associateBy { it.id }, lamport = 40)
        val phone = Phone("p", DocumentState("d", "t"), ArrayList())
        val id = phone.store.join(state, 12, Membership("room", "https://x.test", "secret"))
        val opened = phone.store.open(id)!!
        assertEquals(state.copy(id = id), opened.state)
        assertEquals(12, opened.shared!!.number)
        assertEquals(opened.state, phone.store.rebuild(id))
        assertEquals("secret", opened.membership!!.secret)
        assertEquals(id, phone.store.memberOf("room"))
        assertTrue(!opened.history.canUndo)

        val shared = opened.shared
        for (name in listOf("mine", "lost")) phone.store.operation(shared.shown, ElementsAdded(listOf(note(name)))).let { phone.store.wait(it, shared.edit(it).state) }
        val later = state.copy(elements = listOf(note("b"), note("mine")).associateBy { it.id }, lamport = 90)
        shared.restore(later, 700)
        phone.store.restore(shared.agreed, shared.number, shared.shown)
        val first = shared.sendable.first().id
        phone.store.forget(id, first, shared.forget(first), shared.shown)
        val again = phone.store.open(id)!!
        assertEquals(setOf("b", "mine", "lost"), again.state.elements.keys)
        assertEquals(shared.shown, again.state)
        assertEquals(1, again.shared!!.sendable.size)
        assertEquals(700, again.shared.number)
        assertEquals(shared.agreed, phone.store.rebuild(id))
        phone.store.leave(id)
        val own = phone.store.open(id)!!
        assertEquals(null, own.shared)
        assertEquals(null, own.membership)
        assertEquals(again.state.copy(lamport = own.state.lamport), own.state)
        assertEquals(own.state, phone.store.rebuild(id))
        val op = phone.store.operation(own.state, ElementsAdded(listOf(note("after"))))
        phone.store.append(op, np.com.manjultamrakar.collector.model.OperationReducer.reduce(own.state, op))
        assertEquals(4, phone.store.open(id)!!.state.elements.size)
    }

    @Test fun canvasesFromTheFirstReleaseOpenUnchanged() {
        val file = File(root, "collector.db")
        File("src/commonMain/sqldelight/collector/schemas/1.db").copyTo(file)
        val base = DocumentState("d", "Old")
        val op = CanvasOperation("o", "d", "me", 1, 5, ElementsAdded(listOf(note("a"))))
        val after = OperationReducer.reduce(base, op).state
        fun <T> json(serializer: kotlinx.serialization.KSerializer<T>, value: T) = CollectorJson.encodeToString(serializer, value)
        DriverManager.getConnection("jdbc:sqlite:$file").use { c ->
            fun run(sql: String, vararg values: Any?) = c.prepareStatement(sql).use { s -> values.forEachIndexed { i, v -> s.setObject(i + 1, v) }; s.execute() }
            run("INSERT INTO document(id, title, appearance, lamport, element_count, created_at, modified_at) VALUES ('d', 'Old', '{}', 1, 1, 1, 5)")
            run("INSERT INTO checkpoint VALUES ('d', 0, 0, ?)", json(DocumentState.serializer(), base))
            run("INSERT INTO operation VALUES (1, 'o', 'd', 'me', 1, 5, 1, 'EDIT', 'elements_added', NULL)")
            run("INSERT INTO operation_part VALUES (1, 0, ?)", json(CanvasOperation.serializer(), op))
            run("INSERT INTO element VALUES ('d', 'a', ?)", json(CanvasElement.serializer(), after.elements.getValue("a")))
            run("PRAGMA user_version = 1")
        }
        val store = DocumentStore(DatabaseFactory(root.path).collector(), ElementRegistry(BuiltInTypes))
        val opened = store.open("d")!!
        assertEquals(after, opened.state)
        assertEquals(after, store.rebuild("d"))
        assertTrue(opened.history.canUndo)
        assertNull(opened.shared)
        val undo = store.operation(opened.state, opened.history.nextUndo()!!.second, OperationRole.UNDO, "o")
        store.append(undo, OperationReducer.reduce(opened.state, undo))
        assertTrue(store.open("d")!!.state.elements.isEmpty())
    }
}
