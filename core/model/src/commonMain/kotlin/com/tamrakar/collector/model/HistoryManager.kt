package com.tamrakar.collector.model

/**
 * Which edits undo and redo would act on. This is only a view of the log: it is rebuilt by feeding
 * past operations through [observe], and dropping it loses nothing.
 */
class HistoryManager(operations: Iterable<CanvasOperation> = emptyList()) {
    private val undo = ArrayDeque<CanvasOperation>()
    private val redo = ArrayDeque<CanvasOperation>()

    init {
        operations.forEach(::observe)
    }

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun observe(op: CanvasOperation) {
        when (op.role) {
            OperationRole.EDIT -> {
                undo.addLast(op)
                if (undo.size > LIMIT) undo.removeFirst()
                redo.clear()
            }
            OperationRole.UNDO -> shift(undo, redo, op.targetId)
            OperationRole.REDO -> shift(redo, undo, op.targetId)
            OperationRole.META -> Unit
        }
    }

    /** The edit to take back and the payload that does it. The caller appends it as UNDO. */
    fun nextUndo(): Pair<CanvasOperation, OperationPayload>? = undo.lastOrNull()?.let { it to it.payload.inverse() }

    fun nextRedo(): Pair<CanvasOperation, OperationPayload>? = redo.lastOrNull()?.let { it to it.payload }

    private fun shift(from: ArrayDeque<CanvasOperation>, to: ArrayDeque<CanvasOperation>, id: String?) {
        val index = from.indexOfLast { it.id == id }
        if (index >= 0) to.addLast(from.removeAt(index))
    }

    companion object {
        const val LIMIT = 200
    }
}
