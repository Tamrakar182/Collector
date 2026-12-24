package com.tamrakar.collector.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** One meaningful edit. Immutable once written; the ordered list of these is the document. */
@Serializable
data class CanvasOperation(
    val id: String,
    val documentId: String,
    val actorId: String,
    /** Lamport clock: greater than that of every operation this actor had seen. */
    val lamport: Long,
    val timestamp: Long,
    val payload: OperationPayload,
    val role: OperationRole = OperationRole.EDIT,
    /** For UNDO and REDO: the EDIT whose effect is being taken back or reapplied. */
    val targetId: String? = null,
    val version: Int = CURRENT_VERSION,
    /** Assets this operation needs in order to be replayed, even after its elements are gone. */
    val assetIds: Set<String> = emptySet(),
) {
    companion object {
        const val CURRENT_VERSION = 1

        /** Total order that does not depend on wall clocks agreeing. */
        val Order: Comparator<CanvasOperation> =
            compareBy({ it.lamport }, { it.actorId }, { it.id })
    }
}

@Serializable
enum class OperationRole {
    EDIT, UNDO, REDO,

    /** Recorded in history but not something undo should walk through, such as a rename. */
    META,
}

@Serializable
sealed interface OperationPayload {
    /** Elements touched, in no particular order. */
    val elementIds: List<String>

    /** The payload that takes this one back. */
    fun inverse(): OperationPayload

    /** Short stable name, used for storage and analytics. */
    val kind: String
}

@Serializable
@SerialName("added")
data class ElementsAdded(val elements: List<CanvasElement>, val source: AddSource = AddSource.CREATE) : OperationPayload {
    override val elementIds get() = elements.map { it.id }
    override fun inverse() = ElementsRemoved(elements)
    override val kind get() = "elements_added"
}

@Serializable
enum class AddSource { CREATE, IMPORT, DUPLICATE, RESTORE }

/** Carries the full elements, so history can bring them back and replay can show them leave. */
@Serializable
@SerialName("removed")
data class ElementsRemoved(val elements: List<CanvasElement>) : OperationPayload {
    override val elementIds get() = elements.map { it.id }
    override fun inverse() = ElementsAdded(elements, AddSource.RESTORE)
    override val kind get() = "elements_removed"
}

@Serializable
data class TransformChange(val id: String, val before: ElementTransform, val after: ElementTransform)

/**
 * A finished move, rotate or resize. [path] is a thinned recording of the gesture for replay;
 * the result never depends on it.
 */
@Serializable
@SerialName("transformed")
data class ElementsTransformed(
    val changes: List<TransformChange>,
    val path: MotionPath? = null,
) : OperationPayload {
    override val elementIds get() = changes.map { it.id }
    override fun inverse() = ElementsTransformed(
        changes.map { TransformChange(it.id, before = it.after, after = it.before) },
        path?.reversed(),
    )
    override val kind get() = "elements_transformed"
}

@Serializable
data class AttributeChange(val id: String, val before: ElementAttributes, val after: ElementAttributes)

@Serializable
@SerialName("attributes")
data class AttributesChanged(val changes: List<AttributeChange>) : OperationPayload {
    override val elementIds get() = changes.map { it.id }
    override fun inverse() = AttributesChanged(changes.map { AttributeChange(it.id, it.after, it.before) })
    override val kind get() = "attributes_changed"
}

/**
 * One set of elements takes the place of another in a single step, such as a photo becoming the
 * stickers cut from it. An id may be on both sides, which keeps that element's identity.
 */
@Serializable
@SerialName("replaced")
data class ElementsReplaced(val before: List<CanvasElement>, val after: List<CanvasElement>) : OperationPayload {
    override val elementIds get() = (before + after).map { it.id }.distinct()
    override fun inverse() = ElementsReplaced(after, before)
    override val kind get() = "elements_replaced"
}

@Serializable
data class ContentChange(val id: String, val before: JsonObject, val after: JsonObject)

/** Changes what an element is, not where it is. Both sides use the element's current schema version. */
@Serializable
@SerialName("content")
data class ContentChanged(val changes: List<ContentChange>) : OperationPayload {
    override val elementIds get() = changes.map { it.id }
    override fun inverse() = ContentChanged(changes.map { ContentChange(it.id, it.after, it.before) })
    override val kind get() = "content_changed"
}

@Serializable
data class LayerChange(val id: String, val before: Double, val after: Double)

@Serializable
@SerialName("layers")
data class LayersChanged(val changes: List<LayerChange>) : OperationPayload {
    override val elementIds get() = changes.map { it.id }
    override fun inverse() = LayersChanged(changes.map { LayerChange(it.id, it.after, it.before) })
    override val kind get() = "layers_changed"
}

@Serializable
@SerialName("appearance")
data class AppearanceChanged(val before: DocumentAppearance, val after: DocumentAppearance) : OperationPayload {
    override val elementIds get() = emptyList<String>()
    override fun inverse() = AppearanceChanged(after, before)
    override val kind get() = "appearance_changed"
}

@Serializable
@SerialName("renamed")
data class DocumentRenamed(val before: String, val after: String) : OperationPayload {
    override val elementIds get() = emptyList<String>()
    override fun inverse() = DocumentRenamed(after, before)
    override val kind get() = "document_renamed"
}

/** Cumulative gesture transform about a fixed pivot, sampled over time. */
@Serializable
data class MotionPath(val pivotX: Double, val pivotY: Double, val samples: List<MotionSample>) {
    /** Plays the same journey backwards, expressed relative to where it ended. */
    fun reversed(): MotionPath {
        val end = samples.lastOrNull() ?: return this
        return MotionPath(
            pivotX + end.dx, pivotY + end.dy,
            samples.asReversed().map {
                MotionSample(end.t - it.t, it.dx - end.dx, it.dy - end.dy, it.scale / end.scale, it.rotation - end.rotation)
            },
        )
    }
}

/** [t] is milliseconds from the start; the rest is relative to the start. */
@Serializable
data class MotionSample(val t: Long, val dx: Double, val dy: Double, val scale: Double = 1.0, val rotation: Double = 0.0)
