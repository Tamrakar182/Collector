package com.tamrakar.collector.model

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class StickerModelTest {
    private val photo = CanvasElement(
        "p", "photo", 1, ElementTransform(40.0, -10.0, 300.0, 200.0, 33.0, 1.7), 1.0,
        PhotoType.encode(PhotoContent("photo", 300, 200)), createdAt = 1, modifiedAt = 1,
    )
    private val content = StickerContent("cut", 10, 10, "photo", 300, 200, "mask", CropRect(.1, .2, .6, .5))
    private fun op(p: OperationPayload, n: Long) = CanvasOperation("o$n", "d", "me", n, n, p)

    @Test fun replacingIsOneReversibleStep() {
        val a = photo.copy(id = "a", type = "sticker", content = StickerType.encode(content))
        val start = DocumentState("d", "t", elements = mapOf("p" to photo))
        val swap = ElementsReplaced(listOf(photo), listOf(a, a.copy(id = "b")))
        val cut = OperationReducer.reduce(start, op(swap, 1))
        assertEquals(setOf("a", "b"), cut.state.elements.keys)
        assertEquals(setOf("p"), cut.removed)
        assertEquals(start.elements, OperationReducer.reduce(cut.state, op(swap.inverse(), 2)).state.elements)
    }

    @Test fun recuttingKeepsTheElement() {
        val r = OperationReducer.reduce(DocumentState("d", "t", elements = mapOf("p" to photo)), op(ElementsReplaced(listOf(photo), listOf(photo.copy(z = 9.0))), 1))
        assertEquals(9.0, r.state.elements.getValue("p").z)
        assertTrue(r.removed.isEmpty())
    }

    @Test fun contentChangesAndGoesBackAndSurvivesStorage() {
        val s = photo.copy(type = "sticker", content = StickerType.encode(content))
        val styled = StickerType.encode(content.copy(style = StickerStyle(StickerFinish.HOLO, shadow = .5f)))
        val change = ContentChanged(listOf(ContentChange("p", s.content, styled)))
        val json = CollectorJson.encodeToString(OperationPayload.serializer(), change)
        assertEquals<OperationPayload>(change, CollectorJson.decodeFromString(OperationPayload.serializer(), json))
        val after = OperationReducer.reduce(DocumentState("d", "t", elements = mapOf("p" to s)), op(change, 1)).state
        assertEquals(StickerFinish.HOLO, (ElementRegistry(BuiltInTypes).decode(after.elements.getValue("p")) as StickerContent).style.finish)
        assertEquals(s.content, OperationReducer.reduce(after, op(change.inverse(), 2)).state.elements.getValue("p").content)
    }

    @Test fun croppingAndBackIsExactEvenWhenTurned() {
        val t = photo.transform
        val back = t.cropped(content.crop).uncropped(content.crop)
        for ((x, y) in listOf(t.x to back.x, t.y to back.y, t.width to back.width, t.height to back.height)) assertTrue(abs(x - y) < 1e-9)
    }

    @Test fun styleKeysTellStylesApart() {
        val outline = StickerStyle(StickerFinish.OUTLINE)
        assertNotEquals(outline.key, outline.copy(color = 0xFF000000).key)
        // A colour the finish does not use must not cause a second copy.
        assertEquals(StickerStyle(StickerFinish.MONO).key, StickerStyle(StickerFinish.MONO, 0xFF000000).key)
        assertEquals(outline, StickerStyle.ofKey(outline.key))
        assertTrue(outline.key.all { it.isLetterOrDigit() || it == '_' })
    }
}
