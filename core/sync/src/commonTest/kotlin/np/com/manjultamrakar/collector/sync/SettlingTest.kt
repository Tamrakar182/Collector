package np.com.manjultamrakar.collector.sync

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import np.com.manjultamrakar.collector.canvas.Connectors
import np.com.manjultamrakar.collector.model.*

private fun box(id: String, x: Double = 0.0, y: Double = 0.0, z: Double = 1.0) = CanvasElement(
    id, "note", 1, ElementTransform(x, y, 100.0, 60.0), z, NoteType.encode(NoteContent("hello")), createdAt = 1, modifiedAt = 1,
)

private fun line(id: String, from: CanvasElement, to: CanvasElement): CanvasElement {
    val content = LineContent(startId = from.id, endId = to.id)
    val free = ElementTransform(0.0, 0.0, 50.0, 25.0)
    val boxes = mapOf(from.id to from.transform, to.id to to.transform)
    return CanvasElement(id, "line", 1, Connectors.route(free, content, boxes::get), 5.0, LineType.encode(content), createdAt = 1, modifiedAt = 1)
}

private class Pair2(vararg elements: CanvasElement) {
    val start = DocumentState("d", "t", elements = elements.associateBy { it.id })
    val room = Room()
    val a = Device("a", start, room)
    val b = Device("b", start, room)
    val end get() = a.shown

    fun meet() {
        finish(listOf(a, b))
        assertEquals(a.shown, b.shown)
        assertEquals(a.settled, b.settled)
        assertEquals(a.shown, OperationReducer.replay(start, a.settled))
    }
}

private fun Device.now(id: String) = shown.elements.getValue(id)

private fun Device.move(id: String, change: (ElementTransform) -> ElementTransform) {
    val before = now(id).transform
    val after = change(before)
    val changes = arrayListOf(TransformChange(id, before, after))
    for (e in shown.elements.values) {
        val content = e.takeIf { it.type == "line" && it.id != id && !it.locked }?.let { LineType.decode(it.content, 1) } ?: continue
        if (content.startId != id && content.endId != id) continue
        val routed = Connectors.route(e.transform, content) { if (it == id) after else shown.elements[it]?.transform }
        if (routed != e.transform) changes += TransformChange(e.id, e.transform, routed)
    }
    edit(ElementsTransformed(changes))
}

private fun Device.write(id: String, change: (NoteContent) -> NoteContent) {
    val before = now(id).content
    edit(ContentChanged(listOf(ContentChange(id, before, NoteType.encode(change(NoteType.decode(before, 1)!!))))))
}

private fun Device.restyle(id: String, width: Double, change: (NoteContent) -> NoteContent) {
    val e = now(id)
    val after = e.copy(content = NoteType.encode(change(NoteType.decode(e.content, 1)!!)), transform = e.transform.copy(width = width), modifiedAt = 7)
    edit(ElementsReplaced(listOf(e), listOf(after)))
}

private fun Device.remove(id: String) = edit(ElementsRemoved(listOf(now(id))))
private fun Device.note(id: String) = NoteType.decode(now(id).content, 1)!!

class SettlingTest {
    @Test fun movingAndTurningAndResizingTogetherKeepsAll() = with(Pair2(box("n"))) {
        a.move("n") { it.copy(x = 50.0, y = 20.0) }
        b.move("n") { it.copy(rotation = 30.0) }
        b.move("n") { it.copy(scale = 2.0) }
        meet()
        assertEquals(ElementTransform(50.0, 20.0, 100.0, 60.0, 30.0, 2.0), end.elements.getValue("n").transform)
    }

    @Test fun aPlaceIsNeverMixedFromTwoPeople() = with(Pair2(box("n"))) {
        a.move("n") { it.copy(x = 50.0) }
        b.move("n") { it.copy(y = 70.0) }
        meet()
        assertEquals(0.0 to 70.0, end.elements.getValue("n").transform.let { it.x to it.y })
    }

    @Test fun differentContentKeysAndAttributesAreKept() = with(Pair2(box("n"))) {
        a.write("n") { it.copy(text = "bye") }
        b.write("n") { it.copy(color = 5) }
        a.edit(AttributesChanged(listOf(AttributeChange("n", ElementAttributes(1f, true, false), ElementAttributes(.5f, true, false)))))
        b.edit(AttributesChanged(listOf(AttributeChange("n", ElementAttributes(1f, true, false), ElementAttributes(1f, true, true)))))
        meet()
        assertEquals(NoteContent("bye", color = 5), a.note("n"))
        assertEquals(ElementAttributes(.5f, true, true), end.elements.getValue("n").attributes)
    }

    @Test fun textThatChangesSizeDoesNotUndoAMove() = with(Pair2(box("n"))) {
        a.move("n") { it.copy(x = 50.0) }
        b.restyle("n", 180.0) { it.copy(text = "much longer") }
        meet()
        assertEquals(50.0 to 180.0, end.elements.getValue("n").transform.let { it.x to it.width })
        assertEquals("much longer", a.note("n").text)
        a.undo(); meet()
        assertEquals(0.0 to 180.0, end.elements.getValue("n").transform.let { it.x to it.width })
        b.undo(); meet()
        assertEquals(start.elements.getValue("n").copy(modifiedAt = 0), end.elements.getValue("n").copy(modifiedAt = 0))
    }

    @Test fun theLaterOfTwoEditsToOneFieldWins() = with(Pair2(box("n"))) {
        a.write("n") { it.copy(text = "a") }
        b.write("n") { it.copy(text = "b") }
        b.send(); a.send()
        meet()
        assertEquals("a", a.note("n").text)
    }

    @Test fun defaultsCanBeSetAndRestored() = with(Pair2(box("n"))) {
        a.write("n") { it.copy(size = 30f) }
        meet()
        b.write("n") { it.copy(size = 20f) }
        a.write("n") { it.copy(color = 9) }
        meet()
        assertEquals(NoteContent("hello", color = 9), a.note("n"))
    }

    @Test fun deletingWinsAndUndoingItKeepsTheOtherEdit() = with(Pair2(box("n"))) {
        a.move("n") { it.copy(x = 50.0) }
        b.remove("n")
        a.send()
        meet()
        assertTrue(end.elements.isEmpty())
        b.undo(); meet()
        assertEquals(50.0, end.elements.getValue("n").transform.x)
    }

    @Test fun editingSomethingDeletedDoesNothing() = with(Pair2(box("n"))) {
        b.remove("n"); b.send()
        a.restyle("n", 180.0) { it.copy(text = "late") }
        meet()
        assertTrue(end.elements.isEmpty())
        assertFalse(a.canUndo)
    }

    @Test fun whenBothDeleteOnlyTheFirstCanBringItBack() = with(Pair2(box("n"))) {
        a.remove("n"); b.remove("n")
        a.send()
        meet()
        assertFalse(b.canUndo)
        a.undo(); meet()
        assertEquals(setOf("n"), end.elements.keys)
    }

    @Test fun addingSomethingThatIsBackAlreadyKeepsItAsItIs() = with(Pair2(box("n"))) {
        b.write("n") { it.copy(text = "theirs") }
        b.send()
        a.edit(ElementsAdded(listOf(box("n")), AddSource.RESTORE))
        meet()
        assertEquals("theirs", a.note("n").text)
    }

    @Test fun undoLeavesWhatSomeoneElseChangedSince() = with(Pair2(box("n"))) {
        a.move("n") { it.copy(x = 50.0, rotation = 10.0) }
        meet()
        b.move("n") { it.copy(x = 90.0) }
        meet()
        a.undo(); meet()
        assertEquals(90.0 to 0.0, end.elements.getValue("n").transform.let { it.x to it.rotation })
        a.redo(); meet()
        assertEquals(90.0 to 10.0, end.elements.getValue("n").transform.let { it.x to it.rotation })
    }

    @Test fun undoBeforeTheServerAnswersGoesBackToTheOtherEdit() = with(Pair2(box("n"))) {
        b.move("n") { it.copy(x = 30.0) }
        b.send()
        a.move("n") { it.copy(x = 50.0) }
        a.undo()
        meet()
        assertEquals(30.0, end.elements.getValue("n").transform.x)
        a.redo(); meet()
        assertEquals(50.0, end.elements.getValue("n").transform.x)
    }

    @Test fun redoingAnAddKeepsWhatOthersDidToIt() = with(Pair2()) {
        a.edit(ElementsAdded(listOf(box("n"))))
        meet()
        b.write("n") { it.copy(text = "theirs") }
        meet()
        a.undo(); meet()
        assertTrue(end.elements.isEmpty())
        a.redo(); meet()
        assertEquals("theirs", a.note("n").text)
    }

    @Test fun cuttingTheSamePhotoTwiceKeepsBothCuts() = with(Pair2(box("photo"))) {
        a.edit(ElementsReplaced(listOf(a.now("photo")), listOf(box("cutA"))))
        b.edit(ElementsReplaced(listOf(b.now("photo")), listOf(box("cutB"))))
        a.send()
        meet()
        assertEquals(setOf("cutA", "cutB"), end.elements.keys)
        b.undo(); meet()
        assertEquals(setOf("cutA"), end.elements.keys)
        a.undo(); meet()
        assertEquals(setOf("photo"), end.elements.keys)
    }

    @Test fun aStickerCutIsOneFieldAndItsStyleAnother() {
        val sticker = StickerContent("c0", 10, 10, "s", 100, 100, "m0", CropRect(.0, .0, .5, .5))
        val e = box("n").copy(type = "sticker", content = StickerType.encode(sticker))
        with(Pair2(e)) {
            fun change(to: StickerContent) = ContentChanged(listOf(ContentChange("n", e.content, StickerType.encode(to))))
            a.edit(change(sticker.copy(cutId = "c1", maskId = "m1", cutWidth = 20)))
            b.edit(change(sticker.copy(cutId = "c2", maskId = "m2")))
            b.edit(ContentChanged(listOf(ContentChange("n", b.now("n").content, StickerType.encode(sticker.copy(cutId = "c2", maskId = "m2", style = StickerStyle(StickerFinish.HOLO)))))))
            a.send()
            meet()
            assertEquals(sticker.copy(cutId = "c2", maskId = "m2", style = StickerStyle(StickerFinish.HOLO)), StickerType.decode(a.now("n").content, 1))
        }
    }

    @Test fun anAttachedLineEndsAtBothBoxesAfterBothMove() {
        val left = box("l")
        val right = box("r", x = 400.0)
        with(Pair2(left, right, line("line", left, right))) {
            a.move("l") { it.copy(y = -300.0) }
            b.move("r") { it.copy(y = 300.0) }
            meet()
            assertJoined("line")
            a.undo(); meet()
            assertJoined("line")
            assertEquals(0.0, a.now("l").transform.y)
        }
    }

    @Test fun aLineDrawnWhileItsBoxMovesStillReachesIt() {
        val left = box("l")
        val right = box("r", x = 400.0)
        for (lineFirst in listOf(true, false)) with(Pair2(left, right)) {
            a.move("l") { it.copy(y = -300.0) }
            b.edit(ElementsAdded(listOf(line("line", left, right))))
            if (lineFirst) b.send() else a.send()
            meet()
            assertJoined("line")
            a.undo(); meet()
            assertJoined("line")
        }
    }

    private fun Pair2.assertJoined(id: String) {
        val e = a.now(id)
        val routed = Connectors.route(e.transform, LineType.decode(e.content, 1)!!) { a.now(it).transform }
        for ((x, y) in listOf(e.transform.x to routed.x, e.transform.y to routed.y, e.transform.width to routed.width, e.transform.rotation to routed.rotation)) {
            assertEquals(x, y, .01)
        }
    }

    @Test fun aloneNothingIsRewritten() = repeat(60) { seed ->
        val random = Random(seed)
        val room = Room()
        val device = Device("a", DocumentState("d", "t"), room)
        repeat(100) { act(device, random, it) }
        val asMade = device.shown
        finish(listOf(device))
        assertEquals(asMade, device.shown)
        val sent = room.log.map { CollectorJson.decodeFromString(CanvasOperation.serializer(), it) }
        assertEquals(asMade, OperationReducer.replay(DocumentState("d", "t"), sent))
    }

    @Test fun everyoneEndsEqualWhateverTheNetworkDoes() = repeat(250) { seed ->
        val random = Random(seed)
        val room = Room()
        val start = DocumentState("d", "t", elements = listOf(box("s1"), box("s2", 300.0), line("s3", box("s1"), box("s2", 300.0))).associateBy { it.id })
        val devices = List(2 + seed % 3) { Device("abcd"[it].toString(), start, room) }
        repeat(150) { step ->
            val device = devices.random(random)
            when (random.nextInt(10)) {
                in 0..5 -> act(device, random, step)
                6 -> device.send(random.nextInt(4))
                7 -> device.receive(random.nextInt(6), repeated = random.nextInt(4))
                8 -> { device.send(); device.receive() }
                else -> device.restart()
            }
        }
        finish(devices)
        for (d in devices) {
            assertEquals(devices[0].agreed, d.agreed, "seed $seed")
            assertEquals(d.agreed, d.shown, "seed $seed")
            assertEquals(devices[0].settled, d.settled, "seed $seed")
            assertEquals(d.agreed, OperationReducer.replay(start, d.settled), "seed $seed")
            val steps = d.steps
            d.restart()
            assertEquals(steps, d.steps, "seed $seed")
        }
    }

    private fun act(d: Device, random: Random, step: Int) {
        val ids = d.shown.elements.keys.sorted()
        val boxes = ids.filter { d.now(it).type == "note" }
        val id = ids.randomOrNull(random)
        val note = boxes.randomOrNull(random)
        val fresh = "${d.name}-$step"
        when (random.nextInt(14)) {
            0, 1 -> d.edit(ElementsAdded(listOf(box(fresh, random.nextDouble(900.0), random.nextDouble(900.0), step.toDouble()))))
            2 -> if (boxes.size > 1) boxes.shuffled(random).let { (l, r) -> d.edit(ElementsAdded(listOf(line(fresh, d.now(l), d.now(r))))) }
            3 -> if (id != null) d.remove(id)
            4, 5 -> if (note != null) d.move(note) { it.copy(x = random.nextDouble(900.0), y = random.nextDouble(900.0)) }
            6 -> if (note != null) d.move(note) { it.copy(rotation = random.nextInt(360).toDouble()) }
            7 -> if (note != null) d.write(note) { it.copy(text = fresh) }
            8 -> if (note != null) d.restyle(note, random.nextDouble(50.0, 300.0)) { it.copy(size = random.nextInt(10, 40).toFloat()) }
            9 -> if (note != null) d.edit(ElementsReplaced(listOf(d.now(note)), listOf(box(fresh), box("$fresh+"))))
            10 -> if (id != null) d.now(id).let { d.edit(LayersChanged(listOf(LayerChange(id, it.z, random.nextInt(9) + .5)))) }
            11 -> if (random.nextBoolean()) d.shown.appearance.let { d.edit(AppearanceChanged(it, it.copy(background = random.nextLong(99)))) }
                else if (id != null) d.now(id).let { d.edit(GroupsChanged(listOf(GroupChange(id, it.groupId, if (it.groupId == null) fresh else null)))) }
            12 -> d.undo()
            13 -> d.redo()
        }
    }
}
