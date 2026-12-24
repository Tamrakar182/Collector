package com.tamrakar.collector.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.tamrakar.collector.canvas.GestureMachine
import com.tamrakar.collector.canvas.Handle
import com.tamrakar.collector.canvas.Pointer
import com.tamrakar.collector.canvas.Vec
import com.tamrakar.collector.canvas.corners
import com.tamrakar.collector.design.LocalReducedMotion
import com.tamrakar.collector.rendering.ElementScope
import com.tamrakar.collector.rendering.drawPattern
import kotlin.math.max

/**
 * The drawing surface. Camera, selection and gesture state are read only while drawing, so moving
 * things redraws this one node and recomposes nothing.
 */
@Composable
fun CanvasView(editor: EditorState, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val still = LocalReducedMotion.current
    val machine = remember(editor, density) { GestureMachine(8.0 * density, editor::hit, editor::onGesture) }
    val count = editor.document.elements.size
    SideEffect {
        editor.motionContext = scope.coroutineContext.minusKey(kotlinx.coroutines.Job)
        editor.reducedMotion = still
        editor.haptic = {
            haptics.performHapticFeedback(
                when (it) {
                    Haptic.SELECT -> HapticFeedbackType.SegmentTick
                    Haptic.SNAP -> HapticFeedbackType.SegmentFrequentTick
                    Haptic.LONG_PRESS -> HapticFeedbackType.LongPress
                    Haptic.UNDO -> HapticFeedbackType.Confirm
                },
            )
        }
    }
    Canvas(
        modifier
            .semantics { contentDescription = "Canvas with $count pieces. Open Layers to reach each one." }
            .onSizeChanged { editor.onViewport(it.width, it.height, density) }
            .pointerInput(machine) {
                awaitEachGesture {
                    var lastTime = 0L
                    try {
                        while (true) {
                            val wait = machine.deadline
                            val event = if (wait == null) awaitPointerEvent(PointerEventPass.Main) else {
                                val left = wait - lastTime
                                try {
                                    withTimeout(left.coerceAtLeast(1)) { awaitPointerEvent(PointerEventPass.Main) }
                                } catch (_: PointerEventTimeoutCancellationException) {
                                    machine.onTime(wait)
                                    continue
                                }
                            }
                            lastTime = event.changes.maxOf { it.uptimeMillis }
                            machine.onFrame(lastTime, event.changes.filter { it.pressed }.map { Pointer(it.id.value, Vec(it.position.x.toDouble(), it.position.y.toDouble())) })
                            event.changes.forEach { if (it.pressed != it.previousPressed || !machine.isIdle) it.consume() }
                            if (event.changes.none { it.pressed }) break
                        }
                    } finally {
                        // Reached with fingers still down only when the system takes the gesture away.
                        if (!machine.isIdle) machine.cancel()
                    }
                }
            },
    ) {
        val camera = editor.camera
        if (!camera.hasViewport || camera.zoom == 0.0) return@Canvas
        val started = editor.meter.now()
        val appearance = editor.document.appearance
        val background = appearance.background?.let { Color(it) } ?: colors.surface
        drawRect(background)
        val ink = if (background.luminanceIsDark()) Color.White.copy(alpha = .2f) else Color.Black.copy(alpha = .16f)
        drawPattern(camera, appearance.pattern, ink, density)

        editor.sessionTick
        editor.images.version
        editor.images.beginFrame()
        val session = editor.session
        val view = camera.visible
        val arriving = editor.arriving
        val pop = if (arriving.isEmpty()) 1f else editor.arrival
        var drawn = 0
        drawIntoCanvas { canvas ->
            val element = ElementScope(canvas, editor.images::get, colors.onSurface.copy(alpha = .1f), colors.outline)
            for (e in editor.visibleElements()) {
                val held = session?.transforms?.get(e.id)
                if (held == null && !e.transform.nearlyIn(view)) continue
                editor.renderer.drawElement(
                    element, camera, e, held ?: e.transform,
                    pop = if (e.id in arriving) .6f + .4f * pop else 1f,
                    lift = if (held != null) density else 0f,
                )
                drawn++
            }
        }
        drawSelection(editor, colors.primary, colors.surface, density)
        session?.guides?.forEach { g ->
            val a = if (g.vertical) Vec(g.at, g.from) else Vec(g.from, g.at)
            val b = if (g.vertical) Vec(g.at, g.to) else Vec(g.to, g.at)
            drawLine(colors.tertiary, camera.toScreen(a).offset(), camera.toScreen(b).offset(), 1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * density, 4 * density)))
        }
        editor.meter.visible = drawn
        editor.meter.total = editor.document.elements.size
        editor.meter.drawn(started)
    }
}

private fun Vec.offset() = Offset(x.toFloat(), y.toFloat())

internal fun Color.luminanceIsDark() = red * .3f + green * .59f + blue * .11f < .5f

/** Cheap rejection using the bounding circle, which needs no trigonometry. */
private fun com.tamrakar.collector.model.ElementTransform.nearlyIn(view: com.tamrakar.collector.canvas.Rect): Boolean {
    val r = (scaledWidth + scaledHeight) / 2
    return x + r >= view.left && x - r <= view.right && y + r >= view.top && y - r <= view.bottom
}

private fun DrawScope.drawSelection(editor: EditorState, color: Color, knob: Color, density: Float) {
    if (editor.selection.isEmpty()) return
    val camera = editor.camera
    fun outline(corners: List<Vec>, width: Float, effect: PathEffect? = null) {
        val path = Path()
        corners.forEachIndexed { i, c ->
            val p = camera.toScreen(c)
            if (i == 0) path.moveTo(p.x.toFloat(), p.y.toFloat()) else path.lineTo(p.x.toFloat(), p.y.toFloat())
        }
        path.close()
        drawPath(path, color, style = Stroke(width * density, pathEffect = effect))
    }
    val items = editor.selected
    if (items.size > 1) for (e in items.take(200)) if (e.visible) outline(editor.transformOf(e).corners(), 1.25f)
    val frame = editor.selectionCorners() ?: return
    val locked = items.all { it.locked }
    outline(frame, 2f, if (items.size > 1 || locked) PathEffect.dashPathEffect(floatArrayOf(8 * density, 6 * density)) else null)
    // Handles would only be in the way while the fingers are already doing the work.
    if (editor.session != null) return
    val handles = editor.handles()
    val rotate = handles.firstOrNull { it.first == Handle.ROTATE }?.second
    if (rotate != null) {
        val foot = camera.toScreen((frame[2] + frame[3]) / 2.0)
        drawLine(color, foot.offset(), rotate.offset(), 2 * density)
    }
    for ((kind, at) in handles) {
        val r = (if (kind == Handle.ROTATE) 9f else 7f) * density
        drawCircle(color, r, at.offset())
        drawCircle(if (kind == Handle.ROTATE) color else knob, max(0f, r - 2 * density), at.offset())
    }
}
