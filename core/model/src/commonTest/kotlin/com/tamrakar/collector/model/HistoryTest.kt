package com.tamrakar.collector.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Minimal in-memory log, doing what the storage layer does. */
private class Log {
    var state = DocumentState("d", "Untitled")
    val ops = ArrayList<CanvasOperation>()
    val history = HistoryManager()

    fun append(payload: OperationPayload, role: OperationRole = OperationRole.EDIT, target: String? = null) {
        val op = CanvasOperation("op${ops.size}", "d", "me", state.lamport + 1, 1000L + ops.size, payload, role, target)
        ops += op
        state = OperationReducer.reduce(state, op).state
        history.observe(op)
    }

    fun undo() = history.nextUndo()?.let { (op, p) -> append(p, OperationRole.UNDO, op.id) }
    fun redo() = history.nextRedo()?.let { (op, p) -> append(p, OperationRole.REDO, op.id) }
}

private fun element(id: String, z: Double = 1.0) = CanvasElement(
    id, "photo", 1, ElementTransform(0.0, 0.0, 100.0, 50.0), z,
    PhotoType.encode(PhotoContent("hash", 100, 50)), createdAt = 1, modifiedAt = 1,
)

/** modifiedAt says when, not what, so it is not part of "the same picture". */
private fun DocumentState.content() = Triple(title, appearance, elements.mapValues { it.value.copy(modifiedAt = 0) })

class HistoryTest {
    @Test fun undoAppendsInsteadOfErasing() {
        val log = Log()
        log.append(ElementsAdded(listOf(element("a"))))
        log.undo()
        assertTrue(log.state.elements.isEmpty())
        assertEquals(2, log.ops.size)
        log.redo()
        assertEquals(setOf("a"), log.state.elements.keys)
        assertEquals(3, log.ops.size)
    }

    @Test fun newEditClearsRedo() {
        val log = Log()
        log.append(ElementsAdded(listOf(element("a"))))
        log.undo()
        log.append(ElementsAdded(listOf(element("b"))))
        assertFalse(log.history.canRedo)
    }

    @Test fun renameIsRecordedButNotUndone() {
        val log = Log()
        log.append(ElementsAdded(listOf(element("a"))))
        log.append(DocumentRenamed("Untitled", "Trip"), OperationRole.META)
        log.undo()
        assertEquals("Trip", log.state.title)
        assertTrue(log.state.elements.isEmpty())
    }

    @Test fun randomSessionsReplayExactlyAndUndoFully() {
        repeat(40) { seed ->
            val random = Random(seed)
            val log = Log()
            val start = log.state.content()
            repeat(120) { step ->
                val ids = log.state.elements.keys.toList()
                when (random.nextInt(8)) {
                    0, 1 -> log.append(ElementsAdded(listOf(element("e$step", step.toDouble()))))
                    2 -> if (ids.isNotEmpty()) log.append(ElementsRemoved(listOf(log.state.elements.getValue(ids.random(random)))))
                    3 -> if (ids.isNotEmpty()) {
                        val e = log.state.elements.getValue(ids.random(random))
                        log.append(ElementsTransformed(listOf(TransformChange(e.id, e.transform, e.transform.copy(x = random.nextDouble(), rotation = 30.0)))))
                    }
                    4 -> if (ids.isNotEmpty()) {
                        val e = log.state.elements.getValue(ids.random(random))
                        log.append(LayersChanged(listOf(LayerChange(e.id, e.z, random.nextDouble()))))
                    }
                    5 -> log.append(AppearanceChanged(log.state.appearance, log.state.appearance.copy(background = random.nextLong(100))))
                    6 -> log.undo()
                    7 -> log.redo()
                }
            }
            // Replaying the serialized log gives exactly the live document.
            val json = log.ops.map { CollectorJson.encodeToString(CanvasOperation.serializer(), it) }
            val decoded = json.map { CollectorJson.decodeFromString(CanvasOperation.serializer(), it) }
            assertEquals(log.state, OperationReducer.replay(DocumentState("d", "Untitled"), decoded))

            // Resuming from any middle state gives the same result as from the beginning.
            val middle = OperationReducer.replay(DocumentState("d", "Untitled"), decoded.take(50))
            assertEquals(log.state, OperationReducer.replay(middle, decoded.drop(50)))

            // History rebuilt after a restart can still undo everything.
            val restarted = HistoryManager(decoded)
            assertEquals(log.history.canUndo, restarted.canUndo)
            assertEquals(log.history.nextRedo()?.first?.id, restarted.nextRedo()?.first?.id)
            while (log.history.canUndo) log.undo()
            assertEquals(start, log.state.content())
        }
    }

    @Test fun editsToMissingElementsAreIgnored() {
        val state = DocumentState("d", "t")
        val t = ElementTransform(0.0, 0.0, 1.0, 1.0)
        val op = CanvasOperation("1", "d", "me", 1, 1, ElementsTransformed(listOf(TransformChange("gone", t, t.copy(x = 4.0)))))
        val result = OperationReducer.reduce(state, op)
        assertTrue(result.state.elements.isEmpty() && result.upserted.isEmpty())
    }

    @Test fun reversedPathStartsAtRestAndEndsWhereTheGestureBegan() {
        val path = MotionPath(10.0, 10.0, listOf(MotionSample(0, 0.0, 0.0), MotionSample(100, 5.0, -3.0, 2.0, 90.0)))
        val back = path.reversed()
        assertEquals(MotionSample(0, 0.0, 0.0), back.samples.first())
        assertEquals(MotionSample(100, -5.0, 3.0, 0.5, -90.0), back.samples.last())
        assertEquals(15.0, back.pivotX)
    }
}

class ElementRegistryTest {
    private val registry = ElementRegistry(listOf(PhotoType))

    @Test fun unknownTypesSurviveARoundTrip() {
        val content = buildJsonObject { put("future", "value"); put("n", 3) }
        val alien = element("x").copy(type = "hologram", schemaVersion = 9, content = content)
        val back = CollectorJson.decodeFromString(CanvasElement.serializer(), CollectorJson.encodeToString(CanvasElement.serializer(), alien))
        assertEquals(alien, back)
        assertNull(registry.decode(back))
    }

    @Test fun newerAndMalformedContentFallsBack() {
        assertNull(registry.decode(element("x").copy(schemaVersion = 2)))
        assertNull(registry.decode(element("x").copy(content = JsonObject(emptyMap()))))
    }

    @Test fun oldContentIsMigratedStepByStep() {
        val v3 = ElementType("photo", 3, PhotoContent.serializer()) { from, c ->
            when (from) {
                1 -> JsonObject((c - "hash") + ("asset" to c.getValue("hash")))
                else -> JsonObject((c - "asset") + ("assetId" to c.getValue("asset")))
            }
        }
        val old = JsonObject(mapOf("hash" to JsonPrimitive("abc"), "pixelWidth" to JsonPrimitive(4), "pixelHeight" to JsonPrimitive(2)))
        assertEquals(PhotoContent("abc", 4, 2), v3.decode(old, from = 1))
    }
}
