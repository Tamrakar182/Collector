package np.com.manjultamrakar.collector.editor

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.exp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import np.com.manjultamrakar.collector.app.WHEEL_STEP
import np.com.manjultamrakar.collector.canvas.Gesture
import np.com.manjultamrakar.collector.canvas.Vec

private const val REST_MS = 160L
private const val ZOOM_PER_POINT = .004
private const val LARGEST_TURN = 100.0

internal fun Modifier.wheelNavigation(editor: EditorState) = pointerInput(editor) {
    coroutineScope {
        var rest: Job? = null
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type != PointerEventType.Scroll || editor.session != null) continue
                val change = event.changes.first()
                val turn = Vec(change.scrollDelta.x.toDouble(), change.scrollDelta.y.toDouble()) * WHEEL_STEP.toDouble()
                val keys = event.keyboardModifiers
                val at = Vec(change.position.x.toDouble(), change.position.y.toDouble())
                if (rest?.isActive != true) editor.onGesture(Gesture.PanStart)
                editor.onGesture(
                    when {
                        keys.isCtrlPressed || keys.isMetaPressed ->
                            Gesture.Pan(Vec.Zero, at, exp(-turn.y.coerceIn(-LARGEST_TURN, LARGEST_TURN) * ZOOM_PER_POINT))
                        keys.isShiftPressed && turn.x == 0.0 -> Gesture.Pan(Vec(-turn.y, 0.0) * density.toDouble(), at, 1.0)
                        else -> Gesture.Pan(turn * -density.toDouble(), at, 1.0)
                    },
                )
                change.consume()
                rest?.cancel()
                rest = launch {
                    delay(REST_MS)
                    editor.onGesture(Gesture.PanEnd(Vec.Zero))
                }
            }
        }
    }
}
