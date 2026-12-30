package np.com.manjultamrakar.collector.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Texture
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import kotlin.math.ln
import np.com.manjultamrakar.collector.design.Choice
import np.com.manjultamrakar.collector.design.MorphIconButton
import np.com.manjultamrakar.collector.design.SectionLabel
import np.com.manjultamrakar.collector.design.ValueSlider
import np.com.manjultamrakar.collector.model.ElementContent
import np.com.manjultamrakar.collector.model.LineContent
import np.com.manjultamrakar.collector.model.LinkContent
import np.com.manjultamrakar.collector.model.NoteContent
import np.com.manjultamrakar.collector.model.PenKind
import np.com.manjultamrakar.collector.design.ShapeGrid
import np.com.manjultamrakar.collector.design.spoken
import np.com.manjultamrakar.collector.model.ScrapContent
import np.com.manjultamrakar.collector.model.ShapeContent
import np.com.manjultamrakar.collector.rendering.ScrapShelf
import np.com.manjultamrakar.collector.rendering.drawScrap
import np.com.manjultamrakar.collector.rendering.naturalRatio
import np.com.manjultamrakar.collector.rendering.usualColor
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.rounded.Attachment
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.max
import kotlin.math.min
import np.com.manjultamrakar.collector.model.ShapeKind
import np.com.manjultamrakar.collector.model.StrokeContent
import np.com.manjultamrakar.collector.model.TapeContent
import np.com.manjultamrakar.collector.model.TapePattern
import np.com.manjultamrakar.collector.model.TextContent
import np.com.manjultamrakar.collector.rendering.inkOn
import np.com.manjultamrakar.collector.rendering.shapePath

internal val NoteColors = listOf(0xFFFFE08A, 0xFFFFC9B5, 0xFFFFC2DC, 0xFFD9EBC8, 0xFFBFE3F2, 0xFFDCD0FF, 0xFFFFFFFF, 0xFF33413A)

private enum class DrawMode(val label: String) { PEN("Pen"), HIGHLIGHTER("Highlighter"), ERASER("Eraser") }
private enum class LineLook(val label: String, val start: Boolean, val end: Boolean, val dashed: Boolean) {
    ARROW("Arrow", false, true, false), BOTH("Both ends", true, true, false), LINE("Line", false, false, false), DASHED("Dashed", false, false, true), DASHED_ARROW("Dashed arrow", false, true, true);

    fun applyTo(line: LineContent) = line.copy(startHead = start, endHead = end, dashed = dashed)

    companion object {
        fun of(line: LineContent) = entries.firstOrNull { it.applyTo(line) == line } ?: ARROW
    }
}

@Composable
fun CreateBar(editor: EditorState) {
    val tools = editor.tools
    var linking by remember { mutableStateOf(false) }
    if (linking) LinkDialog({ linking = false }) { tools.use(null); tools.addLink(it); linking = false }
    HorizontalFloatingToolbar(expanded = true, colors = FloatingToolbarDefaults.standardFloatingToolbarColors(), expandedShadowElevation = 4.dp) { Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) {
        MorphIconButton(Icons.Rounded.TextFields, "Text", { tools.startWriting(TextContent("")) })
        MorphIconButton(Icons.AutoMirrored.Rounded.StickyNote2, "Sticky note", { tools.startWriting(NoteContent("")) })
        ToolButton(Icons.Rounded.Draw, "Draw", tools.tool == CanvasTool.DRAW || tools.tool == CanvasTool.ERASE) { tools.use(if (it) CanvasTool.DRAW else null) }
        ToolButton(Icons.Rounded.Category, "Shapes", tools.tool == CanvasTool.SHAPE) { tools.use(if (it) CanvasTool.SHAPE else null) }
        ToolButton(Icons.Rounded.NorthEast, "Arrows and lines", tools.tool == CanvasTool.LINE) { tools.use(if (it) CanvasTool.LINE else null) }
        ToolButton(Icons.Rounded.Texture, "Tape", tools.tool == CanvasTool.TAPE) { tools.use(if (it) CanvasTool.TAPE else null) }
        ToolButton(Icons.Rounded.Attachment, "Scraps", tools.tool == CanvasTool.SCRAP) { tools.use(if (it) CanvasTool.SCRAP else null) }
        MorphIconButton(Icons.Rounded.AddLink, "Link", { linking = true })
    }
        MorphIconButton(Icons.Rounded.Close, "Close tools", tools::close)
    }
}

@Composable
private fun LinkDialog(onDismiss: () -> Unit, onAdd: (LinkContent) -> Unit) {
    var address by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    val url = LinkContent.addressOf(address)
    val add = { if (url != null) onAdd(LinkContent(url, title.trim())) }
    AlertDialog(
        onDismiss,
        confirmButton = { TextButton(add, enabled = url != null) { Text("Add") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
        title = { Text("Add a link") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    address, { address = it.take(LinkContent.MAX_URL) }, label = { Text("Address") }, singleLine = true, shape = RoundedCornerShape(20.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
                OutlinedTextField(title, { title = it.take(120) }, label = { Text("Title (optional)") }, singleLine = true, shape = RoundedCornerShape(20.dp))
            }
        },
    )
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    IconToggleButton(on, onChange, IconButtonDefaults.toggleableShapes(), colors = IconButtonDefaults.filledIconToggleButtonColors(containerColor = Color.Transparent)) {
        Icon(icon, label, tint = if (on) MaterialTheme.colorScheme.onPrimary else LocalContentColor.current)
    }

@Composable
fun ToolOptions(editor: EditorState, modifier: Modifier = Modifier) {
    val tools = editor.tools
    val tool = tools.tool ?: return
    Surface(modifier.padding(horizontal = 12.dp), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
            when (tool) {
                CanvasTool.DRAW, CanvasTool.ERASE -> {
                    val mode = if (tool == CanvasTool.ERASE) DrawMode.ERASER else if (tools.highlighting) DrawMode.HIGHLIGHTER else DrawMode.PEN
                    Choice(DrawMode.entries, mode, { it.label }, {
                        if (it != DrawMode.ERASER) tools.highlighting = it == DrawMode.HIGHLIGHTER
                        tools.use(if (it == DrawMode.ERASER) CanvasTool.ERASE else CanvasTool.DRAW)
                    })
                    if (tool == CanvasTool.DRAW) StrokeStyle(tools.stroke) { if (tools.highlighting) tools.marker = it else tools.pen = it }
                }
                CanvasTool.LINE -> LineStyle(tools.line, bending = false) { tools.line = it }
                CanvasTool.TAPE -> TapeStyle(tools.tape) { tools.tape = it }
                CanvasTool.SCRAP -> ScrapPicker(tools)
                CanvasTool.SHAPE -> {
                    InkRow(tools.shape.color, Inks, automatic = true) { tools.shape = tools.shape.copy(color = it) }
                    ShapeRow(null, tools.shape.color) { tools.addShape(tools.shape.copy(kind = it)) }
                }
            }
        }
    }
}

@Composable
fun InkRow(chosen: Long?, inks: List<Long>, automatic: Boolean, automaticLabel: String = "Match the paper", onChoose: (Long?) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        if (automatic) AutomaticInk(chosen == null, automaticLabel) { onChoose(null) }
        for (ink in inks) Ink(ink, ink == chosen) { onChoose(ink) }
    }

@Composable
private fun AutomaticInk(on: Boolean, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = if (on) MaterialShapes.Cookie9Sided.toShape() else MaterialShapes.Circle.toShape()
    Box(
        Modifier.size(48.dp).clip(shape).background(colors.onSurface).border(if (on) 3.dp else 1.dp, if (on) colors.primary else colors.outlineVariant, shape)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label; selected = on },
        Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, null, tint = colors.surface) else Text("Auto", color = colors.surface, style = MaterialTheme.typography.labelSmall) }
}

@Composable
private fun ShapeRow(chosen: ShapeKind?, color: Long?, onChoose: (ShapeKind) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill = color?.let { Color(it) } ?: colors.onSurface
    ShapeGrid(ShapeKind.entries, chosen, rows = 2, cell = 56.dp) { kind ->
        val on = kind == chosen
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(if (on) 28.dp else 16.dp)).background(if (on) colors.primaryContainer else colors.surfaceContainerHighest)
                .clickable(role = if (chosen == null) Role.Button else Role.RadioButton) { onChoose(kind) }
                .semantics { contentDescription = kind.spoken(); if (chosen != null) selected = on },
            Alignment.Center,
        ) {
            val path = with(LocalDensity.current) {
                remember(kind, density) {
                    val stretch = naturalRatio(kind).toFloat()
                    val side = 32.dp.toPx()
                    shapePath(kind, side * min(1f, stretch), side / max(1f, stretch))
                }
            }
            Canvas(Modifier.size(32.dp)) { translate(size.width / 2, size.height / 2) { drawPath(path, fill) } }
        }
    }
}

@Composable
private fun ScrapPicker(tools: CreativeTools) {
    val colors = MaterialTheme.colorScheme
    Choice(ScrapShelf.entries, tools.shelf, { it.label }, { tools.shelf = it })
    InkRow(tools.scrapColor, ScrapInks, automatic = true, automaticLabel = "Usual colours") { tools.scrapColor = it }
    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(tools.shelf.kinds, key = { it.name }) { kind ->
            val art = remember(kind, tools.scrapColor) { drawScrap(kind, Color(tools.scrapColor ?: kind.usualColor)) }
            Box(
                Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)).background(colors.surfaceDim)
                    .clickable(role = Role.Button) { tools.addScrap(kind) }.semantics { contentDescription = kind.spoken() },
                Alignment.Center,
            ) { Canvas(Modifier.size(62.dp)) { drawScrap(art) } }
        }
    }
}

private val ScrapInks = (NoteColors + Inks).distinct()

@Composable
private fun StrokeStyle(stroke: StrokeContent, onChange: (StrokeContent) -> Unit) {
    InkRow(stroke.color, Inks, automatic = stroke.pen == PenKind.PEN) { onChange(stroke.copy(color = it)) }
    Measure("Width", stroke.width, if (stroke.pen == PenKind.PEN) 1f..24f else 8f..48f) { onChange(stroke.copy(width = it)) }
}

@Composable
private fun LineStyle(line: LineContent, bending: Boolean, onChange: (LineContent) -> Unit) {
    Choice(LineLook.entries, LineLook.of(line), { it.label }, { onChange(it.applyTo(line)) })
    InkRow(line.color, Inks, automatic = true) { onChange(line.copy(color = it)) }
    Measure("Width", line.width, 1f..24f) { onChange(line.copy(width = it)) }
    if (bending) Measure("Bend", line.bend, -.5f..0.5f) { onChange(line.copy(bend = if (kotlin.math.abs(it) < .03f) 0f else it)) }
}

@Composable
private fun TapeStyle(tape: TapeContent, onChange: (TapeContent) -> Unit) {
    Choice(TapePattern.entries, tape.pattern, { it.spoken() }, { onChange(tape.copy(pattern = it)) })
    InkRow(tape.color, Inks, automatic = false) { onChange(tape.copy(color = it ?: tape.color)) }
    Toggle("See-through", tape.sheer) { onChange(tape.copy(sheer = it)) }
}

@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Switch(on, onChange, Modifier.semantics { contentDescription = label })
    }

@Composable
private fun Measure(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: (Float) -> Unit) {
    var shown by remember(value) { mutableFloatStateOf(value) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        ValueSlider(shown.coerceIn(range), { shown = it }, Modifier.weight(1f).semantics { contentDescription = label }, range = range, onDone = { onDone((shown * 100).toInt() / 100f) })
    }
}

@Composable
fun CreativeStyleSheet(editor: EditorState, onDismiss: () -> Unit) {
    val tools = editor.tools
    val items = editor.selected.filter { !it.locked && tools.contentOf(it) != null }
    val first = items.firstOrNull()
    val content = first?.let(tools::contentOf)
    if (first == null || content == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val alike = items.filter { it.type == first.type }
    ModalBottomSheet(onDismiss, scrimColor = Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), Arrangement.spacedBy(12.dp)) {
            Text("Style", style = MaterialTheme.typography.headlineMedium)
            CreativeStyle(content, { tools.restyle(alike) { (it as LineContent).copy(startId = null, endId = null) } }) { next -> tools.restyle(alike) { carryStyle(next, it) } }
            if (alike.size == 1 && (content is ShapeContent || content is TapeContent)) {
                val range = if (content is TapeContent) ln(1f)..ln(20f) else ln(.25f)..ln(4f)
                Measure("Proportions", ln(tools.proportions(first)), range) { tools.setProportions(first, exp(it)) }
            }
        }
    }
}

@Composable
private fun CreativeStyle(content: ElementContent, onDetach: () -> Unit, onChange: (ElementContent) -> Unit) {
    when (content) {
        is TextContent -> {
            WritingStyle(content, onChange)
            SectionLabel("Background")
            InkRow(content.background, NoteColors, automatic = false) { onChange(content.copy(background = if (it == content.background) null else it)) }
        }
        is NoteContent -> WritingStyle(content, onChange)
        is ShapeContent -> {
            ShapeRow(content.kind, content.color) { onChange(content.copy(kind = it)) }
            InkRow(content.color, Inks, automatic = true) { onChange(content.copy(color = it)) }
            Toggle("Filled", content.filled) { onChange(content.copy(filled = it)) }
            if (!content.filled) Measure("Line width", content.strokeWidth, 1f..30f) { onChange(content.copy(strokeWidth = it)) }
        }
        is LineContent -> {
            LineStyle(content, bending = true, onChange)
            if (content.startId != null || content.endId != null) TextButton(onDetach) { Text("Detach from what it points to") }
        }
        is TapeContent -> TapeStyle(content, onChange)
        is StrokeContent -> StrokeStyle(content, onChange)
        is ScrapContent -> InkRow(content.color, ScrapInks, automatic = false) { onChange(content.copy(color = it ?: content.color)) }
        is LinkContent -> InkRow(content.color, NoteColors, automatic = false) { onChange(content.copy(color = it ?: content.color)) }
        else -> Unit
    }
}

internal fun carryStyle(from: ElementContent, to: ElementContent): ElementContent = when {
    from is TextContent && to is TextContent -> from.copy(text = to.text)
    from is NoteContent && to is NoteContent -> from.copy(text = to.text)
    from is StrokeContent && to is StrokeContent -> if (from.pen == to.pen) from.copy(points = to.points) else to.copy(color = from.color ?: to.color)
    from is ShapeContent && to is ShapeContent -> from
    from is LineContent && to is LineContent -> from.copy(startId = to.startId, endId = to.endId)
    from is LinkContent && to is LinkContent -> to.copy(color = from.color)
    from is TapeContent && to is TapeContent -> from
    from is ScrapContent && to is ScrapContent -> to.copy(color = from.color)
    else -> to
}
