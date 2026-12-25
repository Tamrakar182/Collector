package com.tamrakar.collector.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tamrakar.collector.app.PlatformBackHandler
import com.tamrakar.collector.design.Choice
import com.tamrakar.collector.design.MorphIconButton
import com.tamrakar.collector.design.SectionLabel
import com.tamrakar.collector.imaging.ExportFrame
import com.tamrakar.collector.imaging.ExportSource
import kotlin.math.min
import kotlin.math.roundToInt

/** Full-screen: choose the size and background of a picture of one piece, then save or send it. */
@Composable
fun ExportScreen(editor: EditorState, state: ExportState) {
    PlatformBackHandler { editor.endExport() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            // Side by side when lying down, so the preview keeps a useful size.
            if (maxWidth > maxHeight) Row {
                PreviewArea(state, Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.weight(1f)) {
                    TopRow(editor)
                    Options(editor, state, Modifier.weight(1f))
                    Actions(state)
                }
            } else {
                val most = maxHeight * .45f
                Column {
                    TopRow(editor)
                    PreviewArea(state, Modifier.weight(1f).fillMaxWidth())
                    Options(editor, state, Modifier.heightIn(max = most))
                    Actions(state)
                }
            }
        }
    }
}

@Composable
private fun TopRow(editor: EditorState) = Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
    MorphIconButton(Icons.Rounded.Close, "Cancel", { editor.endExport() })
    Text("Export", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun PreviewArea(state: ExportState, modifier: Modifier) = Box(modifier.padding(horizontal = 24.dp, vertical = 8.dp), Alignment.Center) {
    state.source?.let { Preview(it, state, Modifier.fillMaxSize()) }
    if (state.source == null || state.busy) LoadingIndicator()
}

@Composable
private fun Actions(state: ExportState) = Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
    val ready = state.source != null && state.frame != null && !state.busy
    if (state.canShare) FilledTonalButton({ state.share() }, ButtonDefaults.shapes(), Modifier.weight(1f), ready) { Label(Icons.Rounded.IosShare, "Share") }
    if (state.canSave) Button({ state.save() }, ButtonDefaults.shapes(), Modifier.weight(1f), ready) { Label(Icons.Rounded.SaveAlt, "Save") }
}

@Composable
private fun Label(icon: ImageVector, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(18.dp))
    Text(text, maxLines = 1)
}

@Composable
private fun Options(editor: EditorState, state: ExportState, modifier: Modifier) = Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
    val side = Modifier.padding(horizontal = 24.dp)
    SectionLabel("Background", side)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp), Arrangement.spacedBy(8.dp)) {
        Paper(null, state.background == null, "None", "No background") { state.background = null }
        // The collection's own paper first, then the usual ones.
        (listOfNotNull(editor.document.appearance.background) + Papers).distinct().forEach { argb ->
            Paper(argb, state.background == argb) { state.background = argb }
        }
    }
    SectionLabel("Canvas size", side)
    Choice(ExportShape.entries, state.shape, { it.label }, state::choose, side)
    Row(side.padding(top = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Pixels("Width", state.width, state::typeWidth, Modifier.weight(1f))
        Text("×", style = MaterialTheme.typography.titleLarge)
        Pixels("Height", state.height, state::typeHeight, Modifier.weight(1f))
    }
    if (state.source != null && state.frame == null) {
        Text(
            "Each side can be ${ExportFrame.MIN_SIDE} to ${ExportFrame.MAX_SIDE} pixels.", side.padding(top = 4.dp),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
        )
    }
    Row(side.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Margin", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text("${(state.margin * 100).roundToInt()}%", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    }
    // Further in than the rest: at 0% the handle would otherwise be where Android's back gesture starts.
    Slider(state.margin, { state.margin = it }, Modifier.padding(horizontal = 48.dp).semantics { contentDescription = "Margin" }, valueRange = 0f..MAX_MARGIN)
}

@Composable
private fun Pixels(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) = OutlinedTextField(
    value, onChange, modifier, label = { Text(label) }, suffix = { Text("px") }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
)

/** Laid out by the same rule as the file. Squares show through where it will be transparent. */
@Composable
private fun Preview(source: ExportSource, state: ExportState, modifier: Modifier) {
    val light = Color(0xFFF2F2F2)
    val dark = Color(0xFFD0D0D0)
    Canvas(modifier.semantics { contentDescription = "Preview" }) {
        val frame = state.frame ?: return@Canvas
        val k = min(size.width / frame.width, size.height / frame.height)
        val w = frame.width * k
        val h = frame.height * k
        withTransform({ translate((size.width - w) / 2, (size.height - h) / 2) }) {
            clipRect(0f, 0f, w, h) {
                val background = state.background
                if (background != null) drawRect(Color(background), size = Size(w, h)) else {
                    drawRect(light, size = Size(w, h))
                    val cell = 10.dp.toPx()
                    for (row in 0..(h / cell).toInt()) for (column in (row % 2)..(w / cell).toInt() step 2) {
                        drawRect(dark, Offset(column * cell, row * cell), Size(cell, cell))
                    }
                }
                val at = frame.place(source.width, source.height, state.margin)
                val image = source.preview
                withTransform({
                    translate(at.left * k, at.top * k)
                    scale((at.right - at.left) * k / image.width, (at.bottom - at.top) * k / image.height, Offset.Zero)
                }) { drawImage(image, filterQuality = FilterQuality.Medium) }
            }
        }
    }
}

private const val MAX_MARGIN = .4f
