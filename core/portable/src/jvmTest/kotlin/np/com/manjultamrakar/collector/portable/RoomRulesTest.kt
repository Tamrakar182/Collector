package np.com.manjultamrakar.collector.portable

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import np.com.manjultamrakar.collector.model.BuiltInTypes
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.CollectorJson
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementRegistry
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsTransformed
import np.com.manjultamrakar.collector.model.PhotoContent
import np.com.manjultamrakar.collector.model.PhotoType
import np.com.manjultamrakar.collector.model.TransformChange

class RoomRulesTest {
    private val rules = RoomRules(ElementRegistry(BuiltInTypes))
    private val box = ElementTransform(0.0, 0.0, 10.0, 10.0)
    private fun photo(id: String, at: ElementTransform = box, side: Int = 5) =
        CanvasElement(id, PhotoType.name, 1, at, 1.0, PhotoType.encode(PhotoContent("a", side, side)), createdAt = 1, modifiedAt = 1)
    private fun op(payload: np.com.manjultamrakar.collector.model.OperationPayload) = CanvasOperation("o", "d", "a", 1, 1, payload)
    private val state = DocumentState("d", "t", elements = mapOf("p" to photo("p")))

    @Test fun ordinaryEditsPassAndHostileOnesDoNot() {
        assertTrue(rules.allows(state, op(ElementsAdded(listOf(photo("q"))))))
        assertTrue(rules.allows(state, op(ElementsTransformed(listOf(TransformChange("p", box, box.copy(x = 5.0)))))))
        assertFalse(rules.allows(state, op(ElementsTransformed(listOf(TransformChange("p", box, box.copy(x = 1e300)))))))
        assertFalse(rules.allows(state, op(ElementsAdded(listOf(photo("q", side = 0))))))
        assertFalse(rules.allows(state, op(ElementsAdded(listOf(photo("x".repeat(500)))))))
    }

    @Test fun statesAndOperationsAreReadCarefully() {
        fun json(s: DocumentState) = CollectorJson.encodeToString(DocumentState.serializer(), s)
        assertEquals(state, rules.readState(json(state)))
        assertNull(rules.readState(json(state.copy(elements = mapOf("other" to photo("p"))))))
        assertNull(rules.readState(json(state.copy(elements = mapOf("p" to photo("p", box.copy(width = -1.0)))))))
        assertNull(rules.readState("[".repeat(5000)))
        assertNull(rules.readOperation("{}"))
        assertNotNull(rules.readOperation(CollectorJson.encodeToString(CanvasOperation.serializer(), op(ElementsAdded(emptyList())))))
        assertEquals("Ann", rules.nameOf(" An\u202En\n"))
    }
}
