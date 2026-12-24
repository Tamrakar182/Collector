package com.tamrakar.collector.model

import kotlinx.serialization.Serializable

/** A document at one point in its history. */
@Serializable
data class DocumentState(
    val id: String,
    val title: String,
    val appearance: DocumentAppearance = DocumentAppearance(),
    val elements: Map<String, CanvasElement> = emptyMap(),
    val lamport: Long = 0,
) {
    fun drawOrder(): List<CanvasElement> = elements.values.sortedWith(CanvasElement.DrawOrder)
    val topZ get() = elements.values.maxOfOrNull { it.z } ?: 0.0
}

/** [upserted] and [removed] let storage and the spatial index update only what changed. */
class Reduction(val state: DocumentState, val upserted: Set<String>, val removed: Set<String>)

/**
 * Pure and total: the same operations in the same order always give the same document, and an
 * operation about an element that no longer exists is ignored rather than failing.
 */
object OperationReducer {
    fun reduce(state: DocumentState, op: CanvasOperation): Reduction {
        val next = state.copy(lamport = maxOf(state.lamport, op.lamport))
        return when (val p = op.payload) {
            is ElementsAdded -> Reduction(
                next.copy(elements = state.elements + p.elements.associateBy { it.id }),
                p.elements.mapTo(HashSet()) { it.id }, emptySet(),
            )
            is ElementsRemoved -> {
                val gone = p.elements.mapTo(HashSet()) { it.id }.apply { retainAll(state.elements.keys) }
                Reduction(next.copy(elements = state.elements - gone), emptySet(), gone)
            }
            is ElementsTransformed -> patch(next, op, p.changes, { it.id }) { e, c -> e.copy(transform = c.after) }
            is AttributesChanged -> patch(next, op, p.changes, { it.id }) { e, c ->
                e.copy(opacity = c.after.opacity, visible = c.after.visible, locked = c.after.locked)
            }
            is ElementsReplaced -> {
                val kept = p.after.mapTo(HashSet()) { it.id }
                val gone = p.before.mapNotNullTo(HashSet()) { it.id.takeIf { id -> id !in kept && id in state.elements } }
                Reduction(next.copy(elements = state.elements - gone + p.after.associateBy { it.id }), kept, gone)
            }
            is ContentChanged -> patch(next, op, p.changes, { it.id }) { e, c -> e.copy(content = c.after) }
            is LayersChanged -> patch(next, op, p.changes, { it.id }) { e, c -> e.copy(z = c.after) }
            is AppearanceChanged -> Reduction(next.copy(appearance = p.after), emptySet(), emptySet())
            is DocumentRenamed -> Reduction(next.copy(title = p.after), emptySet(), emptySet())
        }
    }

    fun replay(from: DocumentState, operations: Iterable<CanvasOperation>): DocumentState =
        operations.fold(from) { state, op -> reduce(state, op).state }

    private inline fun <C> patch(
        state: DocumentState,
        op: CanvasOperation,
        changes: List<C>,
        id: (C) -> String,
        apply: (CanvasElement, C) -> CanvasElement,
    ): Reduction {
        val elements = HashMap(state.elements)
        val touched = HashSet<String>()
        for (change in changes) {
            val key = id(change)
            val element = elements[key] ?: continue
            elements[key] = apply(element, change).copy(modifiedAt = op.timestamp)
            touched += key
        }
        return Reduction(state.copy(elements = elements), touched, emptySet())
    }
}
