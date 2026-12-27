package np.com.manjultamrakar.collector.canvas

data class Pointer(val id: Long, val position: Vec)

enum class Handle { SCALE, ROTATE }

sealed interface Target {
    data object Empty : Target
    data object Surface : Target
    data class Element(val id: String, val movable: Boolean) : Target

    data class Grip(val handle: Handle, val center: Vec) : Target
}

sealed interface Gesture {
    data class Tap(val at: Vec, val target: Target) : Gesture
    data class DoubleTap(val at: Vec, val target: Target) : Gesture
    data class LongPress(val at: Vec, val target: Target) : Gesture
    data object TwoFingerTap : Gesture

    data object PanStart : Gesture

    data class Pan(val pan: Vec, val centroid: Vec, val zoom: Double) : Gesture
    data class PanEnd(val velocity: Vec) : Gesture

    data object TransformStart : Gesture

    data class Transform(val pan: Vec, val centroid: Vec, val zoom: Double, val rotation: Double) : Gesture
    data object TransformEnd : Gesture
    data object TransformCancel : Gesture

    data class StrokeStart(val at: Vec) : Gesture
    data class Stroke(val at: Vec) : Gesture
    data object StrokeEnd : Gesture
    data object StrokeCancel : Gesture
}

class GestureMachine(
    private val slop: Double,
    private val hit: (Vec) -> Target,
    private val emit: (Gesture) -> Unit,
) {
    private enum class Mode { IDLE, PRESSED, CAMERA, TRANSFORM, GRIP, STROKE, SPENT }

    private var mode = Mode.IDLE
    private var target: Target = Target.Empty
    private var previous: List<Pointer> = emptyList()
    private val origins = HashMap<Long, Vec>()
    private var startedAt = 0L
    private var peak = 0
    private var lastTapAt = Long.MIN_VALUE / 2
    private var lastTap = Vec.Zero
    private val trail = ArrayDeque<Pair<Long, Vec>>()
    private var travelled = Vec.Zero

    val deadline: Long? get() = if (mode == Mode.PRESSED && peak == 1 && target != Target.Surface) startedAt + LONG_PRESS_MS else null

    val isIdle get() = mode == Mode.IDLE

    fun onFrame(time: Long, pointers: List<Pointer>) {
        if (pointers.isEmpty()) {
            if (mode != Mode.IDLE) release(time)
            return
        }
        for (p in pointers) if (p.id !in origins) origins[p.id] = p.position
        when (mode) {
            Mode.IDLE -> {
                mode = Mode.PRESSED
                startedAt = time
                peak = pointers.size
                target = hit(pointers.first().position)
                trail.clear()
                travelled = Vec.Zero
            }
            Mode.PRESSED -> {
                if (pointers.size > peak) {
                    peak = pointers.size
                    if (peak == 2 && !target.isMovable) hit(pointers.last().position).let { if (it.isMovable) target = it }
                }
                val reach = if (target == Target.Surface && pointers.size == 1) slop * STROKE_SLOP else slop
                if (pointers.any { (it.position - origins.getValue(it.id)).length > reach }) begin(pointers)
            }
            Mode.STROKE -> if (pointers.size > 1) {
                if (time - startedAt <= SECOND_FINGER_MS) {
                    emit(Gesture.StrokeCancel)
                    emit(Gesture.PanStart)
                    mode = Mode.CAMERA
                } else {
                    emit(Gesture.StrokeEnd)
                    mode = Mode.SPENT
                }
            }
            else -> Unit
        }
        if (mode == Mode.STROKE) pointers.first().let { p -> if (previous.none { it == p }) emit(Gesture.Stroke(p.position)) }
        if (mode == Mode.CAMERA || mode == Mode.TRANSFORM || mode == Mode.GRIP) advance(time, pointers)
        previous = pointers
        origins.keys.retainAll(pointers.mapTo(HashSet()) { it.id })
    }

    fun onTime(time: Long) {
        val due = deadline ?: return
        if (time < due) return
        mode = Mode.SPENT
        emit(Gesture.LongPress(origins.values.first(), target))
    }

    fun cancel() {
        when (mode) {
            Mode.CAMERA -> emit(Gesture.PanEnd(Vec.Zero))
            Mode.TRANSFORM, Mode.GRIP -> emit(Gesture.TransformCancel)
            Mode.STROKE -> emit(Gesture.StrokeCancel)
            else -> Unit
        }
        reset()
    }

    private val Target.isMovable get() = this is Target.Element && movable

    private fun begin(pointers: List<Pointer>) {
        val t = target
        mode = when {
            t is Target.Grip && pointers.size == 1 -> Mode.GRIP
            t is Target.Surface && pointers.size == 1 -> Mode.STROKE
            t.isMovable -> Mode.TRANSFORM
            else -> Mode.CAMERA
        }
        emit(
            when (mode) {
                Mode.CAMERA -> Gesture.PanStart
                Mode.STROKE -> Gesture.StrokeStart(origins.getValue(pointers.first().id))
                else -> Gesture.TransformStart
            },
        )
        previous = pointers.map { Pointer(it.id, origins.getValue(it.id)) }
    }

    private fun advance(time: Long, pointers: List<Pointer>) {
        if (mode == Mode.GRIP) return grip(pointers)
        val before = previous.filter { p -> pointers.any { it.id == p.id } }
        if (before.isEmpty()) return
        val now = before.map { p -> pointers.first { it.id == p.id } }
        val c0 = before.centroid()
        val c1 = now.centroid()
        var zoom = 1.0
        var rotation = 0.0
        if (before.size >= 2) {
            val v0 = before[1].position - before[0].position
            val v1 = now[1].position - now[0].position
            if (v0.length > 1 && v1.length > 1) {
                zoom = v1.length / v0.length
                rotation = normalizeDegrees(angleDegrees(v1) - angleDegrees(v0))
            }
        }
        val pan = c1 - c0
        travelled += pan
        trail.addLast(time to travelled)
        while (trail.size > 2 && time - trail.first().first > VELOCITY_MS) trail.removeFirst()
        if (pan == Vec.Zero && zoom == 1.0 && rotation == 0.0) return
        emit(if (mode == Mode.CAMERA) Gesture.Pan(pan, c1, zoom) else Gesture.Transform(pan, c1, zoom, rotation))
    }

    private fun grip(pointers: List<Pointer>) {
        val grip = target as Target.Grip
        val from = previous.firstOrNull() ?: return
        val to = pointers.firstOrNull { it.id == from.id } ?: return
        val v0 = from.position - grip.center
        val v1 = to.position - grip.center
        if (v0.length < 1 || v1.length < 1 || v0 == v1) return
        emit(
            when (grip.handle) {
                Handle.SCALE -> Gesture.Transform(Vec.Zero, grip.center, v1.length / v0.length, 0.0)
                Handle.ROTATE -> Gesture.Transform(Vec.Zero, grip.center, 1.0, normalizeDegrees(angleDegrees(v1) - angleDegrees(v0)))
            },
        )
    }

    private fun release(time: Long) {
        when (mode) {
            Mode.PRESSED -> tap(time)
            Mode.CAMERA -> emit(Gesture.PanEnd(velocity(time)))
            Mode.TRANSFORM, Mode.GRIP -> emit(Gesture.TransformEnd)
            Mode.STROKE -> emit(Gesture.StrokeEnd)
            else -> Unit
        }
        reset()
    }

    private fun tap(time: Long) {
        val at = previous.first().position
        when {
            peak == 2 -> if (time - startedAt <= TWO_FINGER_TAP_MS) emit(Gesture.TwoFingerTap)
            peak > 2 -> Unit
            target != Target.Surface && time - lastTapAt <= DOUBLE_TAP_MS && (at - lastTap).length <= slop * 4 -> {
                lastTapAt = Long.MIN_VALUE / 2
                emit(Gesture.DoubleTap(at, target))
            }
            else -> {
                lastTapAt = time
                lastTap = at
                emit(Gesture.Tap(at, target))
            }
        }
    }

    private fun velocity(time: Long): Vec {
        val recent = trail.filter { time - it.first <= VELOCITY_MS }
        if (recent.size < 2) return Vec.Zero
        val dt = recent.last().first - recent.first().first
        if (dt <= 0) return Vec.Zero
        return (recent.last().second - recent.first().second) * (1000.0 / dt)
    }

    private fun reset() {
        mode = Mode.IDLE
        previous = emptyList()
        origins.clear()
        peak = 0
    }

    private fun List<Pointer>.centroid(): Vec {
        var x = 0.0
        var y = 0.0
        for (p in this) { x += p.position.x; y += p.position.y }
        return Vec(x / size, y / size)
    }

    companion object {
        const val LONG_PRESS_MS = 420L
        const val DOUBLE_TAP_MS = 280L
        const val TWO_FINGER_TAP_MS = 260L
        const val VELOCITY_MS = 90L
        const val SECOND_FINGER_MS = 220L
        const val STROKE_SLOP = .2
    }
}
