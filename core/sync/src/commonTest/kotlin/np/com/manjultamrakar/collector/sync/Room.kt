package np.com.manjultamrakar.collector.sync

import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.HistoryManager
import np.com.manjultamrakar.collector.model.OperationPayload
import np.com.manjultamrakar.collector.model.OperationRole

class Room {
    val log = ArrayList<String>()
    private val ids = HashSet<String>()

    fun receive(op: CanvasOperation) {
        if (ids.add(op.id)) log += CollectorJson.encodeToString(CanvasOperation.serializer(), op)
    }
}

class Device(val name: String, start: DocumentState, private val room: Room) {
    private var history = HistoryManager(actorId = name)
    private var document = SharedDocument(start, 0, emptyList(), history)
    private val waiting = ArrayList<CanvasOperation>()
    private var made = 0
    val settled = ArrayList<CanvasOperation>()
    val agreed get() = document.agreed
    val shown get() = document.shown
    val isWaiting get() = document.isWaiting
    val canUndo get() = history.canUndo
    val steps get() = history.nextUndo()?.let { it.first.id to it.second } to history.nextRedo()?.let { it.first.id to it.second }

    fun edit(payload: OperationPayload, role: OperationRole = OperationRole.EDIT, target: String? = null) {
        made++
        val op = CanvasOperation("$name$made", shown.id, name, shown.lamport + 1, 1000L + made, payload, role, target)
        waiting += op
        document.edit(op)
    }

    fun undo() = history.nextUndo()?.let { (op, payload) -> edit(payload, OperationRole.UNDO, op.id) }
    fun redo() = history.nextRedo()?.let { (op, payload) -> edit(payload, OperationRole.REDO, op.id) }

    fun send(most: Int = Int.MAX_VALUE) = document.sendable.take(most).forEach(room::receive)

    fun receive(most: Int = Int.MAX_VALUE, repeated: Int = 0) {
        val from = maxOf(0, settled.size - repeated)
        val operations = room.log.subList(from, minOf(room.log.size.toLong(), settled.size + most.toLong()).toInt())
            .map { CollectorJson.decodeFromString(CanvasOperation.serializer(), it) }
        val agreement = document.receive(from + 1L, operations)
        settled += agreement.settled
        waiting.removeAll { op -> agreement.settled.any { it.id == op.id } }
        agreement.revised?.let { waiting[0] = it }
        check(shown == agreed.with(waiting))
    }

    fun restart() {
        val before = shown
        history = HistoryManager(settled + waiting, actorId = name)
        document = SharedDocument(agreed, settled.size.toLong(), waiting, history)
        check(shown == before)
    }
}

fun finish(devices: List<Device>) {
    while (devices.any { it.isWaiting }) for (d in devices) { d.send(); d.receive() }
    devices.forEach { it.receive() }
}
