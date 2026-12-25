package com.tamrakar.collector.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.tamrakar.collector.app.LocalGraph
import com.tamrakar.collector.canvas.Camera
import com.tamrakar.collector.design.Choice
import com.tamrakar.collector.design.CoverShapePicker
import com.tamrakar.collector.design.MorphIconButton
import com.tamrakar.collector.design.SectionLabel
import com.tamrakar.collector.design.ThemePicker
import com.tamrakar.collector.model.CanvasElement
import com.tamrakar.collector.model.CanvasPattern
import com.tamrakar.collector.rendering.ElementScope
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

/** Front to back, including hidden and locked elements that the canvas itself cannot reach. */
@Composable
fun LayersSheet(editor: EditorState, onDismiss: () -> Unit) {
    val layers = remember(editor.document) { editor.document.drawOrder().asReversed() }
    ModalBottomSheet(onDismiss) {
        Text("Layers", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineMedium)
        if (layers.isEmpty()) Text("Nothing here yet.", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(layers, key = { it.id }) { e ->
                val on = e.id in editor.selection
                Surface(
                    { editor.select(setOf(e.id)) }, Modifier.fillMaxWidth().semantics { selected = on }.animateItem(),
                    shape = RoundedCornerShape(if (on) 28.dp else 12.dp),
                    color = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Thumbnail(editor, e)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.type.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
                            Text("${e.transform.scaledWidth.roundToInt()} × ${e.transform.scaledHeight.roundToInt()}", style = MaterialTheme.typography.labelMedium)
                        }
                        MorphIconButton(if (e.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (e.locked) "Unlock" else "Lock", { editor.setAttributes(setOf(e.id)) { it.copy(locked = !it.locked) } })
                        MorphIconButton(if (e.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, if (e.visible) "Hide" else "Show", { editor.setAttributes(setOf(e.id)) { it.copy(visible = !it.visible) } })
                    }
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(editor: EditorState, e: CanvasElement) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(colors.surface)) {
        editor.images.version
        val longest = max(e.transform.width, e.transform.height)
        val camera = Camera(0.0, 0.0, size.width * .9 / longest, size.width.toDouble(), size.height.toDouble())
        drawIntoCanvas {
            val scope = ElementScope(it, editor.images::get, colors.outlineVariant, colors.outline)
            editor.renderer.drawElement(scope, camera, e.copy(opacity = 1f), e.transform.copy(x = 0.0, y = 0.0, scale = 1.0, rotation = 0.0))
        }
    }
}

internal val Papers = listOf(0xFFFFFFFF, 0xFFFFF6E5, 0xFFFBE4DC, 0xFFFFE08A, 0xFFD9EBC8, 0xFFCFE4FF, 0xFFE3D9FF, 0xFFB08968, 0xFF33413A, 0xFF22262E, 0xFF000000)

@Composable
fun AppearanceSheet(editor: EditorState, onDismiss: () -> Unit) {
    val look = editor.document.appearance
    ModalBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Make it yours", style = MaterialTheme.typography.headlineMedium)
            SectionLabel("Paper")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Paper(null, look.background == null) { editor.setAppearance(look.copy(background = null)) }
                Papers.forEach { argb -> Paper(argb, look.background == argb) { editor.setAppearance(look.copy(background = argb)) } }
            }
            SectionLabel("Pattern")
            Choice(CanvasPattern.entries, look.pattern, { it.name.lowercase().replaceFirstChar(Char::uppercase) }, { editor.setAppearance(look.copy(pattern = it)) })
            SectionLabel("Colour theme")
            ThemePicker(look.theme, { editor.setAppearance(look.copy(theme = it)) })
            SectionLabel("Cover shape")
            CoverShapePicker(look.cover, { editor.setAppearance(look.copy(cover = it)) })
        }
    }
}

@Composable
internal fun Paper(argb: Long?, on: Boolean, automatic: String = "Auto", automaticLabel: String = "Match theme", onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = if (on) MaterialShapes.Cookie9Sided.toShape() else MaterialShapes.Circle.toShape()
    val fill = argb?.let { Color(it) } ?: colors.surface
    Box(
        Modifier.size(56.dp).clip(shape).background(fill).border(if (on) 3.dp else 1.dp, if (on) colors.primary else colors.outlineVariant, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = if (argb == null) automaticLabel else "Paper colour ${argb.toString(16).drop(2)}"; selected = on },
        contentAlignment = Alignment.Center,
    ) {
        if (argb == null) Text(automatic, style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
        else if (on) Icon(Icons.Rounded.Check, null, tint = if (fill.red + fill.green + fill.blue > 1.5f) Color.Black else Color.White)
    }
}

/** Exact, one-handed control of everything the two-finger gestures do. */
@Composable
fun InspectorSheet(editor: EditorState, onDismiss: () -> Unit) {
    val e = editor.selected.singleOrNull()
    if (e == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    ModalBottomSheet(onDismiss, scrimColor = Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Adjust", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                if (editor.canExport(e)) MorphIconButton(Icons.Rounded.IosShare, "Export", { onDismiss(); editor.startExport() }, tonal = true)
                MorphIconButton(if (e.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (e.locked) "Unlock" else "Lock", { editor.toggleLock() }, tonal = true)
            }
            // Saved when the thumb is let go, so one drag is one step of history.
            Adjust("Opacity", "%", e.opacity * 100, 5f..100f, e.id, !e.locked) { v -> editor.setAttributes(setOf(e.id)) { it.copy(opacity = v / 100) } }
            Adjust("Rotation", "°", e.transform.rotation.toFloat(), -180f..180f, e.id, !e.locked) { editor.rotateTo(e.id, it.toDouble()) }
            Adjust("Size", "%", (e.transform.scale * 100).toFloat(), 10f..400f, e.id, !e.locked) { v -> editor.setTransform(e.id) { it.copy(scale = v / 100.0) } }
        }
    }
}

@Composable
private fun Adjust(label: String, unit: String, value: Float, range: ClosedFloatingPointRange<Float>, key: String, enabled: Boolean, onDone: (Float) -> Unit) {
    var shown by remember(key, value) { mutableFloatStateOf(value) }
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text("${shown.roundToInt()}$unit", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    }
    Slider(shown.coerceIn(range), { shown = it }, Modifier.semantics { contentDescription = label }, enabled, valueRange = range, onValueChangeFinished = { onDone(shown) })
}

/** Live numbers for this canvas. Refreshes twice a second so that it does not disturb what it measures. */
@Composable
fun DebugInspector(editor: EditorState, modifier: Modifier) {
    val graph = LocalGraph.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(500); tick++ } }
    tick
    val m = editor.meter
    val i = graph.images
    fun ms(v: Float) = "${(v * 10).roundToInt() / 10f} ms"
    val lookups = (i.hits + i.misses).coerceAtLeast(1)
    val lines = listOf(
        "frame ${ms(m.lastIntervalMs)}", "draw ${ms(m.lastDrawMs)}", "query ${ms(m.lastQueryMs)}",
        "shown ${m.visible} / ${m.total}", "cache ${i.bytes shr 20} / ${i.budget shr 20} MB",
        "hits ${i.hits * 100 / lookups}%", "loading ${i.pendingCount}",
        "x ${editor.camera.x.roundToInt()}  y ${editor.camera.y.roundToInt()}", "zoom ${editor.zoomPercent}%",
    )
    // A plain box, unlike a Surface, lets touches through to the canvas.
    Box(modifier.padding(8.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .78f))) {
        Text(lines.joinToString("\n"), Modifier.padding(10.dp), Color.White, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
    }
}
