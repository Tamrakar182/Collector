package np.com.manjultamrakar.collector.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import np.com.manjultamrakar.collector.app.PlatformBackHandler
import np.com.manjultamrakar.collector.design.Choice
import np.com.manjultamrakar.collector.design.LocalReducedMotion
import np.com.manjultamrakar.collector.design.MorphIconButton
import np.com.manjultamrakar.collector.design.ValueSlider

@Composable
fun CutoutScreen(editor: EditorState, state: CutoutState) {
    PlatformBackHandler { if (state.step == CutStep.STYLE) state.back() else editor.endCutout() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        AnimatedContent(state.step) { step ->
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                if (step == CutStep.SELECT) SelectStep(editor, state) else StyleStep(state)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SelectStep(editor: EditorState, state: CutoutState) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MorphIconButton(Icons.Rounded.Close, "Cancel", { editor.endCutout() })
        Text(if (state.isEditing) "Edit cutout" else "Cut out", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
        MorphIconButton(Icons.AutoMirrored.Rounded.Undo, "Undo", { state.undo() }, enabled = state.canUndo)
        MorphIconButton(Icons.Rounded.Deselect, "Clear selection", { state.clear() }, enabled = !state.isEmpty)
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        MaskCanvas(state, Modifier.fillMaxSize())
        val note = when {
            state.image == null -> null
            state.finding -> "Looking for things to cut out"
            else -> state.hint
        }
        androidx.compose.animation.AnimatedVisibility(note != null || state.working > 0, Modifier.align(Alignment.TopCenter).padding(12.dp)) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer, shadowElevation = 2.dp) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    if (state.working > 0) LoadingIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.primary)
                    note?.let { Text(it, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        AnimatedVisibility(state.tool != CutTool.PICK) {
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Text("Brush", style = MaterialTheme.typography.titleSmall)
                ValueSlider(state.brush, { state.brush = it }, Modifier.weight(1f).semantics { contentDescription = "Brush size" }, range = 6f..60f)
            }
        }
        Choice(
            CutTool.entries.filter { it != CutTool.PICK || state.canPick }, state.tool,
            { when (it) { CutTool.PICK -> "Tap to pick"; CutTool.KEEP -> "Paint"; CutTool.ERASE -> "Erase" } }, { state.tool = it },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (state.pieces > 1) Toggle("${state.pieces} separate stickers", state.separate) { state.separate = !state.separate }
            }
            val isReady = !state.isEmpty && state.working == 0 && !state.placing
            if (state.isEditing) {
                TextButton({ state.next() }, ButtonDefaults.shapes(), enabled = isReady) { Text("Style") }
                Button({ state.save() }, ButtonDefaults.shapes(), enabled = isReady) { Text("Save") }
            } else {
                Button({ state.next() }, ButtonDefaults.shapes(), enabled = isReady) { Text("Next") }
            }
        }
    }
}

@Composable
private fun Toggle(text: String, on: Boolean, onClick: () -> Unit) =
    FilterChip(on, onClick, { Text(text) }, leadingIcon = if (on) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null, shape = RoundedCornerShape(50))

@Composable
private fun MaskCanvas(state: CutoutState, modifier: Modifier) {
    val density = LocalDensity.current.density
    val image = state.image
    var size by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var stroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val paintColor = if (state.tool == CutTool.ERASE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    fun scale() = if (image == null || size.width == 0) 1f else min(size.width / image.width.toFloat(), size.height / image.height.toFloat()) * .94f * zoom
    fun origin(): Offset {
        val s = scale()
        return Offset(size.width / 2f + pan.x - (image?.width ?: 0) * s / 2, size.height / 2f + pan.y - (image?.height ?: 0) * s / 2)
    }
    fun toImage(p: Offset) = (p - origin()) / scale()

    Canvas(
        modifier.clipToBounds().onSizeChanged { size = it }
            .semantics { contentDescription = "Photo. Tap something to keep it, or paint over it." }
            .pointerInput(image) {
                if (image == null) return@pointerInput
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val tool = state.tool
                    val path = arrayListOf(down.position)
                    var several = false
                    var moved = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val held = event.changes.filter { it.pressed }
                            if (held.isEmpty()) break
                            if (held.size > 1) {
                                several = true
                                stroke = emptyList()
                            }
                            val at = held[0].position
                            if ((at - down.position).getDistance() > slop) moved = true
                            if (several || (tool == CutTool.PICK && moved)) {
                                val by = event.calculateZoom()
                                val next = (zoom * by).coerceIn(1f, 12f)
                                val centre = event.calculateCentroid() - Offset(size.width / 2f, size.height / 2f)
                                if (centre.x.isFinite()) pan = centre - (centre - pan) * (next / zoom) + event.calculatePan()
                                zoom = next
                                val limit = Offset(size.width * zoom / 2, size.height * zoom / 2)
                                pan = Offset(pan.x.coerceIn(-limit.x, limit.x), pan.y.coerceIn(-limit.y, limit.y))
                            } else if (tool != CutTool.PICK) {
                                path += at
                                stroke = path.toList()
                            }
                            event.changes.forEach { it.consume() }
                        }
                        if (!several) {
                            if (tool != CutTool.PICK) {
                                state.paint(path.map(::toImage), state.brush * density / scale(), keep = tool == CutTool.KEEP)
                            } else if (!moved) toImage(down.position).let { state.tap(it.x, it.y) }
                        }
                    } finally {
                        stroke = emptyList()
                    }
                }
            },
    ) {
        if (image == null) return@Canvas
        val s = scale()
        val o = origin()
        withTransform({ translate(o.x, o.y); scale(s, s, Offset.Zero) }) {
            drawImage(image)
            state.veil?.let { drawImage(it) }
        }
        if (stroke.isNotEmpty()) {
            val line = Path().apply { moveTo(stroke[0].x, stroke[0].y); stroke.forEach { lineTo(it.x, it.y) }; lineTo(stroke.last().x + .1f, stroke.last().y) }
            drawPath(line, paintColor, alpha = .55f, style = Stroke(state.brush * density * 2 * .8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.StyleStep(state: CutoutState) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MorphIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to selecting", { state.back() })
        Text(if (state.samples.size > 1) "Style ${state.samples.size} stickers" else "Style", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
        Button({ state.place() }, ButtonDefaults.shapes(), enabled = !state.placing) { Text(if (state.isEditing) "Save" else "Place") }
    }
    val pop = remember { Animatable(.7f) }
    val still = LocalReducedMotion.current
    LaunchedEffect(state.style.finish) {
        if (still) return@LaunchedEffect pop.snapTo(1f).let {}
        pop.snapTo(.86f)
        pop.animateTo(1f, spring(dampingRatio = .45f, stiffness = 380f))
    }
    Row(Modifier.weight(1f).fillMaxWidth().padding(24.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        for (sample in state.samples.take(4)) {
            Box(Modifier.weight(1f), Alignment.Center) { rememberStyled(sample, state.style)?.let { Image(it, "Preview", Modifier.fillMaxSize()) } }
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        StylePicker(state.samples.firstOrNull(), state.style) { state.style = it }
        if (!state.isEditing) Box(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) { Toggle("Keep the photo too", state.keepPhoto) { state.keepPhoto = !state.keepPhoto } }
    }
}
