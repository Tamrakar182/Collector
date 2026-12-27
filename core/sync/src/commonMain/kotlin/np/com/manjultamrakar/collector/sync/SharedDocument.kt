package np.com.manjultamrakar.collector.sync

import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.HistoryManager
import np.com.manjultamrakar.collector.model.OperationReducer
import np.com.manjultamrakar.collector.model.Reduction

class Agreement(
    val number: Long,
    val settled: List<CanvasOperation>,
    val touched: Set<String>,
    val agreed: DocumentState,
    val shown: DocumentState,
    val revised: CanvasOperation?,
)

class SharedDocument(
    agreed: DocumentState,
    number: Long,
    waiting: List<CanvasOperation>,
    private val history: HistoryManager,
) {
    private val waiting = ArrayDeque(waiting)

    var agreed = agreed
        private set
    var number = number
        private set
    var shown = agreed.with(this.waiting)
        private set

    val isWaiting get() = waiting.isNotEmpty()

    val sendable: List<CanvasOperation>
        get() = waiting.withIndex().takeWhile { (i, op) -> i == 0 || op.targetId == null }.map { it.value }

    fun edit(op: CanvasOperation): Reduction {
        waiting.addLast(op)
        history.observe(op)
        return OperationReducer.reduce(shown, op.settledOn(shown)).also { shown = it.state }
    }

    fun receive(
        first: Long,
        operations: List<CanvasOperation>,
        allows: (DocumentState, CanvasOperation) -> Boolean = { _, _ -> true },
    ): Agreement {
        require(first <= number + 1) { "Operations ${number + 1} to ${first - 1} are missing" }
        val settled = ArrayList<CanvasOperation>()
        val touched = HashSet<String>()
        var revised: CanvasOperation? = null
        var isShownStale = false
        for (op in operations.drop((number + 1 - first).toInt())) {
            val fitted = op.copy(documentId = agreed.id).settledOn(agreed).let { if (allows(agreed, it)) it else it.copy(payload = Nothing) }
            val reduction = OperationReducer.reduce(agreed, fitted)
            agreed = reduction.state
            number++
            settled += fitted
            touched += reduction.upserted
            touched += reduction.removed
            val place = waiting.indexOfFirst { it.id == op.id }
            if (place != 0) isShownStale = true
            if (place < 0) continue
            waiting.removeAt(place)
            history.settle(fitted)
            revised = revisedFirst()
            if (revised != null) isShownStale = true
        }
        if (isShownStale) shown = agreed.with(waiting)
        return Agreement(number, settled, touched, agreed, shown, revised)
    }

    fun restore(state: DocumentState, number: Long) {
        require(number > this.number) { "Only newer states can be restored" }
        agreed = state.copy(id = agreed.id)
        this.number = number
        shown = agreed.with(waiting)
    }

    fun forget(id: String): CanvasOperation? {
        val place = waiting.indexOfFirst { it.id == id }
        if (place < 0) return null
        waiting.removeAt(place)
        val revised = revisedFirst()
        shown = agreed.with(waiting)
        return revised
    }

    private fun revisedFirst(): CanvasOperation? {
        val op = waiting.firstOrNull() ?: return null
        val payload = history.payloadFor(op.role, op.targetId ?: return null) ?: return null
        if (payload == op.payload) return null
        return op.copy(payload = payload).also { waiting[0] = it }
    }
}

private val Nothing = ElementsAdded(emptyList())

fun DocumentState.with(waiting: Iterable<CanvasOperation>): DocumentState =
    waiting.fold(this) { state, op -> OperationReducer.reduce(state, op.settledOn(state)).state }
