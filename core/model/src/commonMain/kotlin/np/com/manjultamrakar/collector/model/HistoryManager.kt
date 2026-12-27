package np.com.manjultamrakar.collector.model

class HistoryManager(operations: Iterable<CanvasOperation> = emptyList(), private val actorId: String? = null) {
    private class Step(val op: CanvasOperation, var done: OperationPayload)

    private val undo = ArrayDeque<Step>()
    private val redo = ArrayDeque<Step>()

    init {
        operations.forEach(::observe)
    }

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun observe(op: CanvasOperation) {
        if (actorId != null && op.actorId != actorId) return
        when (op.role) {
            OperationRole.EDIT -> {
                redo.clear()
                if (op.payload.isEmpty) return
                undo.addLast(Step(op, op.payload))
                if (undo.size > LIMIT) undo.removeFirst()
            }
            OperationRole.UNDO -> shift(undo, redo, op.targetId)
            OperationRole.REDO -> shift(redo, undo, op.targetId)
            OperationRole.META -> Unit
        }
        settle(op)
    }

    fun settle(op: CanvasOperation) {
        val id = if (op.role == OperationRole.EDIT) op.id else op.targetId
        val step = step(id) ?: return
        val done = step.done
        step.done = when (op.role) {
            OperationRole.EDIT, OperationRole.REDO -> op.payload
            OperationRole.UNDO -> when (val undone = op.payload) {
                is ElementsRemoved -> if (done is ElementsAdded) done.copy(elements = undone.elements) else done
                is ElementsReplaced -> undone.inverse()
                else -> done
            }
            OperationRole.META -> done
        }
        if (step.done.isEmpty) {
            undo.remove(step)
            redo.remove(step)
        }
    }

    fun payloadFor(role: OperationRole, targetId: String): OperationPayload? =
        step(targetId)?.done?.let { if (role == OperationRole.UNDO) it.inverse() else it }

    fun nextUndo(): Pair<CanvasOperation, OperationPayload>? = undo.lastOrNull()?.let { it.op to it.done.inverse() }

    fun nextRedo(): Pair<CanvasOperation, OperationPayload>? = redo.lastOrNull()?.let { it.op to it.done }

    private fun step(id: String?) = undo.lastOrNull { it.op.id == id } ?: redo.lastOrNull { it.op.id == id }

    private fun shift(from: ArrayDeque<Step>, to: ArrayDeque<Step>, id: String?) {
        val index = from.indexOfLast { it.op.id == id }
        if (index >= 0) to.addLast(from.removeAt(index))
    }

    companion object {
        const val LIMIT = 200
    }
}
