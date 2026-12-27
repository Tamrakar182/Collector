package np.com.manjultamrakar.collector.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class CanvasOperation(
    val id: String,
    val documentId: String,
    val actorId: String,
    val lamport: Long,
    val timestamp: Long,
    val payload: OperationPayload,
    val role: OperationRole = OperationRole.EDIT,
    val targetId: String? = null,
    val version: Int = CURRENT_VERSION,
    val assetIds: Set<String> = emptySet(),
) {
    companion object {
        const val CURRENT_VERSION = 1

        val Order: Comparator<CanvasOperation> =
            compareBy({ it.lamport }, { it.actorId }, { it.id })
    }
}

@Serializable
enum class OperationRole {
    EDIT, UNDO, REDO,

    META,
}

@Serializable
sealed interface OperationPayload {
    val elementIds: List<String>

    fun inverse(): OperationPayload

    val kind: String

    val isEmpty: Boolean get() = elementIds.isEmpty()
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

@Serializable
@SerialName("removed")
data class ElementsRemoved(val elements: List<CanvasElement>) : OperationPayload {
    override val elementIds get() = elements.map { it.id }
    override fun inverse() = ElementsAdded(elements, AddSource.RESTORE)
    override val kind get() = "elements_removed"
}

@Serializable
data class TransformChange(val id: String, val before: ElementTransform, val after: ElementTransform)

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

@Serializable
@SerialName("replaced")
data class ElementsReplaced(val before: List<CanvasElement>, val after: List<CanvasElement>) : OperationPayload {
    override val elementIds get() = (before + after).map { it.id }.distinct()
    override fun inverse() = ElementsReplaced(after, before)
    override val kind get() = "elements_replaced"
}

@Serializable
data class ContentChange(val id: String, val before: JsonObject, val after: JsonObject)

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
data class GroupChange(val id: String, val before: String?, val after: String?)

@Serializable
@SerialName("grouped")
data class GroupsChanged(val changes: List<GroupChange>) : OperationPayload {
    override val elementIds get() = changes.map { it.id }
    override fun inverse() = GroupsChanged(changes.map { GroupChange(it.id, it.after, it.before) })
    override val kind get() = "groups_changed"
}

@Serializable
@SerialName("appearance")
data class AppearanceChanged(val before: DocumentAppearance, val after: DocumentAppearance) : OperationPayload {
    override val elementIds get() = emptyList<String>()
    override fun inverse() = AppearanceChanged(after, before)
    override val isEmpty get() = before == after
    override val kind get() = "appearance_changed"
}

@Serializable
@SerialName("renamed")
data class DocumentRenamed(val before: String, val after: String) : OperationPayload {
    override val elementIds get() = emptyList<String>()
    override fun inverse() = DocumentRenamed(after, before)
    override val isEmpty get() = before == after
    override val kind get() = "document_renamed"
}

@Serializable
data class MotionPath(val pivotX: Double, val pivotY: Double, val samples: List<MotionSample>) {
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

@Serializable
data class MotionSample(val t: Long, val dx: Double, val dy: Double, val scale: Double = 1.0, val rotation: Double = 0.0)
