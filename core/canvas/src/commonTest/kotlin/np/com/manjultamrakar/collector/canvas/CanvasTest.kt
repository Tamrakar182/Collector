package np.com.manjultamrakar.collector.canvas

import kotlinx.serialization.json.JsonObject
import np.com.manjultamrakar.collector.model.*
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.*

private fun near(expected: Double, actual: Double, eps: Double = 1e-6) =
    assertTrue(abs(expected - actual) <= eps, "expected $expected, was $actual")

private fun near(expected: Vec, actual: Vec, eps: Double = 1e-6) { near(expected.x, actual.x, eps); near(expected.y, actual.y, eps) }

private fun element(id: String, t: ElementTransform) =
    CanvasElement(id, "x", 1, t, 0.0, JsonObject(emptyMap()), createdAt = 0, modifiedAt = 0)

class CameraTest {
    private val camera = Camera(120.0, -40.0, 2.5, 1080.0, 2400.0)

    @Test fun screenAndWorldAreInverse() = near(Vec(33.0, 77.0), camera.toScreen(camera.toWorld(Vec(33.0, 77.0))))

    @Test fun zoomKeepsThePointUnderTheFingers() {
        val focus = Vec(300.0, 1900.0)
        val world = camera.toWorld(focus)
        near(world, camera.zoomedBy(3.0, focus).toWorld(focus))
        near(world, camera.zoomedBy(1e9, focus).toWorld(focus))
        near(world, camera.zoomedBy(1e-9, focus).toWorld(focus))
    }

    @Test fun panMovesContentWithTheFinger() {
        val world = camera.toWorld(Vec(100.0, 100.0))
        near(Vec(140.0, 90.0), camera.pannedBy(Vec(40.0, -10.0)).toScreen(world))
    }

    @Test fun stableFarFromTheOrigin() {
        val far = camera.copy(x = 1e10, y = -1e10)
        near(Vec(1.5, 2.5), far.toScreen(far.toWorld(Vec(1.5, 2.5))), 1e-4)
        val gap = far.screenX(1e10 + 0.4) - far.screenX(1e10)
        near(1.0, gap, 1e-4)
    }

    @Test fun fitCentresInsideThePadding() {
        val fit = camera.fitting(Rect(0.0, 0.0, 100.0, 100.0), Camera.Insets(40.0, 200.0, 40.0, 400.0), 40.0)
        val topLeft = fit.toScreen(Vec(0.0, 0.0))
        val bottomRight = fit.toScreen(Vec(100.0, 100.0))
        near(40.0, topLeft.x)
        near(1040.0, bottomRight.x)
        near(topLeft.y - 200, 2000 - bottomRight.y)
    }

    @Test fun gridStaysInRangeAndAnchoredToTheWorld() {
        for (zoom in listOf(.01, .3, 1.0, 7.0, 64.0)) {
            val c = camera.copy(zoom = zoom)
            val g = GridScale.of(c, 32.0, 24.0)
            assertTrue(g.step in 24.0..48.0)
            assertTrue(g.startX <= 0 && g.startX > -g.step - 1e-6)
            val columns = c.toWorld(Vec(g.startX, 0.0)).x / (g.step / zoom)
            near(kotlin.math.round(columns), columns, 1e-6)
        }
    }
}

class GeometryTest {
    @Test fun rotatedHitTestFollowsTheShape() {
        val t = ElementTransform(100.0, 100.0, 200.0, 20.0, rotation = 90.0)
        assertTrue(t.contains(Vec(100.0, 190.0)))
        assertFalse(t.contains(Vec(190.0, 100.0)))
        val b = t.bounds()
        near(20.0, b.width); near(200.0, b.height)
    }

    @Test fun localCoordinatesUndoTheTransform() {
        val t = ElementTransform(5.0, 6.0, 40.0, 20.0, rotation = 30.0, scale = 2.0)
        near(Vec(-20.0, -10.0), t.toLocal(t.corners()[0]))
    }

    @Test fun similarityStepsMatchOneBigStep() {
        var s = Similarity(Vec(1e9, 1e9))
        val about = Vec(1e9 + 50, 1e9)
        repeat(90) { s = s.then(about, Vec.Zero, 1.0, 1.0) }
        near(Vec(1e9 + 50, 1e9 - 50), s.apply(Vec(1e9, 1e9)), 1e-4)
        near(about, s.apply(about), 1e-4)
    }
}

class SpatialIndexTest {
    @Test fun matchesBruteForceThroughChanges() {
        val random = Random(7)
        val index = SpatialIndex<Int>()
        val truth = HashMap<Int, Rect>()
        fun rect(): Rect {
            val x = random.nextDouble(-5e4, 5e4); val y = random.nextDouble(-5e4, 5e4)
            val size = if (random.nextInt(20) == 0) 9000.0 else 80.0
            return Rect(x, y, x + random.nextDouble(size), y + random.nextDouble(size))
        }
        repeat(4_000) { i ->
            val key = random.nextInt(1_500)
            if (random.nextInt(4) == 0) { index.remove(key); truth.remove(key) } else rect().let { index.put(key, it); truth[key] = it }
            if (i % 40 == 0) {
                val area = rect().inflate(random.nextDouble(20_000.0))
                assertEquals<Set<Int>>(truth.filterValues { it.overlaps(area) }.keys, index.query(area, HashSet()).toSet())
            }
        }
        assertEquals(truth.size, index.size)
    }
}

class SnappingTest {
    @Test fun alignsToTheNearestEdge() {
        val snap = Snapping.align(Rect(103.0, 0.0, 203.0, 50.0), listOf(Rect(100.0, 300.0, 180.0, 400.0)), 5.0)
        near(Vec(-3.0, 0.0), snap.move)
        assertEquals(Guide(true, 100.0, 0.0, 400.0), snap.guides.single())
    }

    @Test fun rotationSnapsOnlyWhenClose() {
        near(2.0, Snapping.rotation(43.0)!!)
        assertNull(Snapping.rotation(30.0))
    }
}

class TransformSessionTest {
    private val photo = element("a", ElementTransform(0.0, 0.0, 100.0, 100.0))

    @Test fun snappingLetsGoWithoutDrift() {
        val s = TransformSession(listOf(photo), 0, listOf(Rect(150.0, 500.0, 250.0, 600.0)))
        s.update(10, Vec.Zero, Vec(98.0, 0.0), 1.0, 0.0, 5.0)
        near(100.0, s.transforms.getValue("a").x)
        s.update(20, Vec.Zero, Vec(30.0, 0.0), 1.0, 0.0, 5.0)
        near(128.0, s.transforms.getValue("a").x)
    }

    @Test fun finishDescribesTheWholeGesture() {
        val s = TransformSession(listOf(photo), 1000)
        repeat(20) { s.update(1000L + it * 16, Vec.Zero, Vec(1.0, 0.0), 1.0, 0.0, 0.0) }
        val op = s.finish(1400)!!
        near(20.0, op.changes.single().after.x)
        assertTrue(op.path!!.samples.size in 5..10)
        near(20.0, op.path!!.samples.last().dx)
        assertEquals(op.path!!.samples.sortedBy { it.t }, op.path!!.samples)
    }

    @Test fun nothingMovedMeansNothingToSave() = assertNull(TransformSession(listOf(photo), 0).finish(5))

    @Test fun cannotShrinkToNothing() {
        val s = TransformSession(listOf(photo), 0)
        repeat(50) { s.update(it.toLong(), Vec.Zero, Vec.Zero, .2, 0.0, 0.0) }
        near(TransformSession.MIN_SIZE, s.transforms.getValue("a").scaledWidth)
    }
}

class GestureMachineTest {
    private val out = ArrayList<Gesture>()
    private var target: Target = Target.Empty
    private val machine = GestureMachine(10.0, { target }, { out += it })
    private fun at(vararg p: Pair<Double, Double>) = p.mapIndexed { i, (x, y) -> Pointer(i.toLong(), Vec(x, y)) }
    private fun panned() = out.filterIsInstance<Gesture.Pan>().fold(Vec.Zero) { a, g -> a + g.pan }

    @Test fun tapThenDoubleTap() {
        machine.onFrame(0, at(5.0 to 5.0)); machine.onFrame(50, emptyList())
        machine.onFrame(150, at(6.0 to 5.0)); machine.onFrame(200, emptyList())
        assertIs<Gesture.Tap>(out[0]); assertIs<Gesture.DoubleTap>(out[1]); assertEquals(2, out.size)
    }

    @Test fun slowSecondTapIsJustATap() {
        machine.onFrame(0, at(5.0 to 5.0)); machine.onFrame(50, emptyList())
        machine.onFrame(900, at(5.0 to 5.0)); machine.onFrame(950, emptyList())
        assertTrue(out.all { it is Gesture.Tap })
    }

    @Test fun longPressThenLiftDoesNothingMore() {
        machine.onFrame(0, at(5.0 to 5.0))
        machine.onTime(100); assertTrue(out.isEmpty())
        machine.onTime(machine.deadline!!)
        machine.onFrame(600, at(90.0 to 5.0)); machine.onFrame(700, emptyList())
        assertIs<Gesture.LongPress>(out.single())
    }

    @Test fun panCoversTheFullDistanceIncludingSlop() {
        machine.onFrame(0, at(0.0 to 0.0))
        machine.onFrame(16, at(8.0 to 0.0)); assertTrue(out.isEmpty())
        machine.onFrame(32, at(20.0 to 0.0)); machine.onFrame(48, at(50.0 to 4.0))
        near(Vec(50.0, 4.0), panned())
    }

    @Test fun addingAndLiftingAFingerDoesNotJump() {
        machine.onFrame(0, at(0.0 to 0.0)); machine.onFrame(16, at(30.0 to 0.0))
        machine.onFrame(32, at(30.0 to 0.0, 500.0 to 800.0))
        machine.onFrame(48, listOf(Pointer(1, Vec(500.0, 800.0))))
        machine.onFrame(64, listOf(Pointer(1, Vec(510.0, 800.0))))
        near(Vec(40.0, 0.0), panned())
    }

    @Test fun pinchZoomsAroundTheCentroid() {
        machine.onFrame(0, at(100.0 to 100.0, 200.0 to 100.0))
        machine.onFrame(16, at(50.0 to 100.0, 250.0 to 100.0))
        val pan = out.filterIsInstance<Gesture.Pan>().single()
        near(2.0, pan.zoom); near(Vec(150.0, 100.0), pan.centroid); near(Vec.Zero, pan.pan)
    }

    @Test fun twoFingersOnTheSelectionTransformIt() {
        target = Target.Element("a", movable = true)
        machine.onFrame(0, at(100.0 to 100.0, 200.0 to 100.0))
        machine.onFrame(16, at(150.0 to 50.0, 150.0 to 150.0))
        val t = out.filterIsInstance<Gesture.Transform>().single()
        near(90.0, t.rotation); near(1.0, t.zoom)
        machine.onFrame(32, emptyList())
        assertEquals(Gesture.TransformEnd, out.last())
    }

    @Test fun draggingSomethingUnselectedPans() {
        target = Target.Element("a", movable = false)
        machine.onFrame(0, at(0.0 to 0.0)); machine.onFrame(16, at(40.0 to 0.0))
        assertEquals(Gesture.PanStart, out.first())
    }

    @Test fun twoFingerTap() {
        machine.onFrame(0, at(0.0 to 0.0)); machine.onFrame(20, at(0.0 to 0.0, 90.0 to 0.0))
        machine.onFrame(90, at(0.0 to 0.0)); machine.onFrame(100, emptyList())
        assertEquals(listOf<Gesture>(Gesture.TwoFingerTap), out)
    }

    @Test fun gripScalesAndRotatesAboutTheCentre() {
        target = Target.Grip(Handle.SCALE, Vec(0.0, 0.0))
        machine.onFrame(0, at(100.0 to 0.0)); machine.onFrame(16, at(200.0 to 0.0)); machine.onFrame(30, emptyList())
        near(2.0, out.filterIsInstance<Gesture.Transform>().fold(1.0) { a, g -> a * g.zoom })
        out.clear()
        target = Target.Grip(Handle.ROTATE, Vec(0.0, 0.0))
        machine.onFrame(100, at(100.0 to 0.0)); machine.onFrame(116, at(0.0 to 100.0))
        near(90.0, out.filterIsInstance<Gesture.Transform>().sumOf { it.rotation })
    }

    @Test fun flingOnlyWhenStillMoving() {
        machine.onFrame(0, at(0.0 to 0.0))
        for (i in 1..6) machine.onFrame(i * 10L, at(i * 20.0 to 0.0))
        machine.onFrame(65, emptyList())
        near(2000.0, (out.last() as Gesture.PanEnd).velocity.x, 1.0)
        machine.onFrame(1000, at(0.0 to 0.0)); machine.onFrame(1010, at(50.0 to 0.0)); machine.onFrame(1500, emptyList())
        assertEquals(Gesture.PanEnd(Vec.Zero), out.last())
    }

    @Test fun cancelDiscardsATransform() {
        target = Target.Element("a", movable = true)
        machine.onFrame(0, at(0.0 to 0.0)); machine.onFrame(16, at(40.0 to 0.0)); machine.cancel()
        assertEquals(Gesture.TransformCancel, out.last()); assertTrue(machine.isIdle)
    }

    private fun strokes() = out.filter { it is Gesture.StrokeStart || it is Gesture.Stroke }

    @Test fun oneFingerOnTheSurfaceDrawsFromWhereItLanded() {
        target = Target.Surface
        machine.onFrame(0, at(5.0 to 5.0)); machine.onFrame(16, at(9.0 to 5.0)); machine.onFrame(32, at(20.0 to 8.0)); machine.onFrame(48, emptyList())
        assertEquals(listOf(Gesture.StrokeStart(Vec(5.0, 5.0)), Gesture.Stroke(Vec(9.0, 5.0)), Gesture.Stroke(Vec(20.0, 8.0)), Gesture.StrokeEnd), out)
        assertNull(machine.deadline)
    }

    @Test fun anEarlySecondFingerTurnsAStrokeIntoAPan() {
        target = Target.Surface
        machine.onFrame(0, at(0.0 to 0.0)); machine.onFrame(16, at(9.0 to 0.0)); machine.onFrame(60, at(9.0 to 0.0, 100.0 to 0.0))
        machine.onFrame(80, at(29.0 to 0.0, 120.0 to 0.0)); machine.onFrame(90, emptyList())
        assertTrue(Gesture.StrokeCancel in out && Gesture.StrokeEnd !in out)
        near(20.0, panned().x)
    }

    @Test fun aLateSecondFingerKeepsTheStroke() {
        target = Target.Surface
        machine.onFrame(0, at(0.0 to 0.0)); machine.onFrame(16, at(9.0 to 0.0)); machine.onFrame(600, at(60.0 to 0.0)); machine.onFrame(620, at(60.0 to 0.0, 100.0 to 0.0))
        machine.onFrame(700, emptyList())
        assertEquals(Gesture.StrokeEnd, out.last())
        assertEquals(3, strokes().size)
    }

    @Test fun quickTapsOnTheSurfaceAreAllTaps() {
        target = Target.Surface
        for (t in listOf(0L, 100L)) { machine.onFrame(t, at(0.0 to 0.0)); machine.onFrame(t + 20, emptyList()) }
        assertEquals(2, out.count { it is Gesture.Tap })
    }
}

class StrokesTest {
    private val wave = List(400) { Vec(1e6 + it * .5, 50 * kotlin.math.sin(it / 40.0)) }

    @Test fun simplifyingStaysWithinTheTolerance() {
        val kept = Strokes.simplify(wave, .5)
        assertTrue(kept.size < 60, "kept ${kept.size}")
        for (p in wave) assertTrue(kept.zipWithNext().any { (a, b) -> Strokes.distanceToSegment(p, a, b) <= .5 + 1e-9 })
        assertEquals(wave.first(), kept.first()); assertEquals(wave.last(), kept.last())
    }

    @Test fun placedStrokeIsCentredAndTouchableAlongItself() {
        val placed = assertNotNull(Strokes.place(wave, 4.0, .5))
        val t = placed.transform
        for (p in wave) assertTrue(Strokes.touches(placed.points, t.toLocal(p), 1.0))
        assertFalse(Strokes.touches(placed.points, Vec(t.width / 2, -t.height / 2), 4.0))
        near(199.5 + 4, t.width, 1e-6)
    }

    @Test fun aDotHasTheSizeOfThePen() {
        val dot = assertNotNull(Strokes.place(listOf(Vec(3.0, 4.0)), 6.0, 1.0))
        assertEquals(ElementTransform(3.0, 4.0, 6.0, 6.0), dot.transform)
        assertTrue(Strokes.touches(dot.points, Vec.Zero, 1.0))
    }

    @Test fun tinyStrokesKeepTheirShape() {
        val tiny = wave.map { Vec((it.x - 1e6) * 1e-3, it.y * 1e-3) }
        val placed = assertNotNull(Strokes.place(tiny, .004, .0005))
        for (p in tiny) assertTrue(Strokes.touches(placed.points, placed.transform.toLocal(p), .002))
    }

    @Test fun spanRunsFromOneEndToTheOther() {
        val c = Strokes.span(Vec(10.0, 10.0), Vec(10.0, 110.0), 20.0).corners()
        near(Vec(10.0, 10.0), (c[0] + c[3]) / 2.0)
        near(Vec(10.0, 110.0), (c[1] + c[2]) / 2.0)
    }
}

class ConnectorsTest {
    private val line = Strokes.span(Vec(0.0, 0.0), Vec(100.0, 0.0), 10.0)
    private val box = ElementTransform(300.0, 0.0, 100.0, 40.0)

    @Test fun endsAreTheMiddlesOfTheShortSides() {
        val (a, b) = Connectors.ends(Strokes.span(Vec(5.0, 5.0), Vec(5.0, 65.0), 8.0))
        near(Vec(5.0, 5.0), a); near(Vec(5.0, 65.0), b)
    }

    @Test fun anAttachedEndStopsShortOfTheBox() {
        val (a, b) = Connectors.ends(Connectors.route(line, null, box, 6.0) { 10.0 })
        near(Vec(0.0, 0.0), a); near(Vec(244.0, 0.0), b)
    }

    @Test fun bothEndsFollowAndKeepTheScale() {
        val scaled = line.copy(width = 50.0, scale = 2.0)
        val routed = Connectors.route(scaled, box.copy(x = 0.0, rotation = 90.0), box, 0.0) { 10.0 }
        val (a, b) = Connectors.ends(routed)
        near(Vec(20.0, 0.0), a); near(Vec(250.0, 0.0), b); near(2.0, routed.scale)
    }

    @Test fun overlappingBoxesLeaveTheLineAlone() =
        assertEquals(line, Connectors.route(line, box, box.copy(x = 310.0), 6.0) { 10.0 })
}
