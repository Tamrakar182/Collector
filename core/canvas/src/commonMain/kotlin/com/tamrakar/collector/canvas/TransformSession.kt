package com.tamrakar.collector.canvas

import com.tamrakar.collector.model.CanvasElement
import com.tamrakar.collector.model.ElementTransform
import com.tamrakar.collector.model.ElementsTransformed
import com.tamrakar.collector.model.MotionPath
import com.tamrakar.collector.model.MotionSample
import com.tamrakar.collector.model.TransformChange
import kotlin.math.abs
import kotlin.math.max

/**
 * One uninterrupted manipulation of a selection. The raw finger motion is accumulated separately
 * from what is shown, so snapping can grab and let go without the content drifting off the finger.
 */
class TransformSession(
    elements: List<CanvasElement>,
    private val startedAt: Long,
    /** Bounds of nearby things worth lining up with; empty turns alignment off. */
    private val neighbours: List<Rect> = emptyList(),
) {
    private val before: Map<String, ElementTransform> = elements.associate { it.id to it.transform }
    private val startBounds = requireNotNull(elements.unionBounds())
    private val largest = before.values.maxOf { max(it.scaledWidth, it.scaledHeight) }
    private val smallest = before.values.minOf { max(it.scaledWidth, it.scaledHeight) }
    private val singleRotation = before.values.singleOrNull()?.rotation
    private var raw = Similarity(startBounds.center)
    private val samples = arrayListOf(MotionSample(0, 0.0, 0.0))

    var shown = raw
        private set
    var guides: List<Guide> = emptyList()
        private set
    var rotationSnapped = false
        private set

    /** Current placement of everything in the session. */
    var transforms: Map<String, ElementTransform> = before
        private set

    /** [about] and [move] are in world units. Returns true when a new snap engaged. */
    fun update(time: Long, about: Vec, move: Vec, zoom: Double, rotation: Double, tolerance: Double): Boolean {
        val limited = zoom.coerceIn(MIN_SIZE / (smallest * raw.scale), MAX_SIZE / (largest * raw.scale))
        raw = raw.then(about, move, limited, rotation)

        var next = raw
        val turned = abs(raw.rotation) > .01
        val correction = if (turned) Snapping.rotation((singleRotation ?: 0.0) + raw.rotation) else null
        if (correction != null) next = next.copy(rotation = raw.rotation + correction)

        val wasSnapped = rotationSnapped
        val oldGuides = guides
        rotationSnapped = correction != null
        guides = emptyList()
        if (neighbours.isNotEmpty()) {
            val snap = Snapping.align(boundsUnder(next), neighbours, tolerance)
            next = next.copy(offset = next.offset + snap.move)
            guides = snap.guides
        }
        shown = next
        transforms = before.mapValues { next.apply(it.value) }

        val t = time - startedAt
        if (t - samples.last().t >= SAMPLE_MS && samples.size < MAX_SAMPLES) samples += sample(t)
        return (rotationSnapped && !wasSnapped) || guides.any { g -> oldGuides.none { it.vertical == g.vertical && it.at == g.at } }
    }

    /** The operation to save, or null when nothing actually moved. */
    fun finish(time: Long): ElementsTransformed? {
        val changes = before.map { (id, t) -> TransformChange(id, t, transforms.getValue(id)) }.filter { it.before != it.after }
        if (changes.isEmpty()) return null
        val end = sample((time - startedAt).coerceAtLeast(samples.last().t + 1))
        return ElementsTransformed(changes, MotionPath(shown.pivot.x, shown.pivot.y, samples + end))
    }

    private fun boundsUnder(s: Similarity): Rect {
        var out: Rect? = null
        for (t in before.values) s.apply(t).bounds().let { b -> out = out?.union(b) ?: b }
        return out!!
    }

    private fun sample(t: Long) = MotionSample(t, shown.offset.x, shown.offset.y, shown.scale, shown.rotation)

    companion object {
        /** Longest side, in world units. */
        const val MIN_SIZE = 4.0
        const val MAX_SIZE = 1_000_000.0
        const val SAMPLE_MS = 50L
        const val MAX_SAMPLES = 240
    }
}
