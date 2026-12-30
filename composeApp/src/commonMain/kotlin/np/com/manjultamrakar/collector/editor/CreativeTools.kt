package np.com.manjultamrakar.collector.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.sqrt
import kotlin.time.Clock
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.canvas.Connectors
import np.com.manjultamrakar.collector.canvas.Gesture
import np.com.manjultamrakar.collector.canvas.Strokes
import np.com.manjultamrakar.collector.canvas.Vec
import np.com.manjultamrakar.collector.canvas.contains
import np.com.manjultamrakar.collector.canvas.toLocal
import np.com.manjultamrakar.collector.model.AddSource
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.ContentChange
import np.com.manjultamrakar.collector.model.ContentChanged
import np.com.manjultamrakar.collector.model.ElementContent
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsRemoved
import np.com.manjultamrakar.collector.model.ElementsReplaced
import np.com.manjultamrakar.collector.model.LineContent
import np.com.manjultamrakar.collector.model.LineType
import np.com.manjultamrakar.collector.model.LinkContent
import np.com.manjultamrakar.collector.model.NoteContent
import np.com.manjultamrakar.collector.model.PenKind
import np.com.manjultamrakar.collector.model.PhotoContent
import np.com.manjultamrakar.collector.model.ScrapContent
import np.com.manjultamrakar.collector.model.ScrapKind
import np.com.manjultamrakar.collector.model.ShapeContent
import np.com.manjultamrakar.collector.rendering.ScrapShelf
import np.com.manjultamrakar.collector.rendering.drawScrap
import np.com.manjultamrakar.collector.rendering.naturalRatio
import np.com.manjultamrakar.collector.rendering.usualColor
import androidx.compose.ui.graphics.Color
import np.com.manjultamrakar.collector.model.StickerContent
import np.com.manjultamrakar.collector.model.StrokeContent
import np.com.manjultamrakar.collector.model.StrokeType
import np.com.manjultamrakar.collector.model.TapeType
import np.com.manjultamrakar.collector.model.TapeContent
import np.com.manjultamrakar.collector.model.TextContent
import np.com.manjultamrakar.collector.model.encodeCreative
import np.com.manjultamrakar.collector.rendering.TextStage
import np.com.manjultamrakar.collector.storage.newId

enum class CanvasTool(val onSurface: Boolean) { DRAW(true), ERASE(true), LINE(true), TAPE(true), SHAPE(false), SCRAP(false) }

class Writing(val element: CanvasElement?, content: ElementContent) {
    var content by mutableStateOf(content)
}

class CreativeTools(private val graph: AppGraph, private val editor: EditorState) {
    var open by mutableStateOf(false)
        private set
    var tool by mutableStateOf<CanvasTool?>(null)
        private set
    var writing by mutableStateOf<Writing?>(null)
        private set

    var pen by mutableStateOf(StrokeContent(emptyList()))
    var marker by mutableStateOf(StrokeContent(emptyList(), PenKind.HIGHLIGHTER, 0xFFFFD166, 18f))
    var highlighting by mutableStateOf(false)
    var line by mutableStateOf(LineContent())
    var tape by mutableStateOf(TapeContent())
    var shape by mutableStateOf(ShapeContent(np.com.manjultamrakar.collector.model.ShapeKind.ROUNDED, 0xFFFF8A3D))

    var shelf by mutableStateOf(ScrapShelf.PAPER)
    var scrapColor by mutableStateOf<Long?>(null)

    val stroke get() = if (highlighting) marker else pen
    val drawsOnSurface get() = tool?.onSurface == true

    val trail = ArrayList<Vec>()
    var trailTick by mutableIntStateOf(0)
        private set
    var preview: CanvasElement? = null
        private set
    var erased: Set<String> = emptySet()
        private set

    private var drawing = newId()

    fun show() {
        editor.select(emptySet())
        open = true
    }

    fun use(next: CanvasTool?) {
        dropTrail()
        if (next != null && next.onSurface) editor.select(emptySet())
        if (next == CanvasTool.DRAW && tool != CanvasTool.ERASE) drawing = newId()
        tool = next
    }

    fun close() {
        use(null)
        open = false
    }

    fun back(): Boolean = when {
        writing != null -> { writing = null; true }
        tool != null -> { use(null); true }
        open -> { close(); true }
        else -> false
    }

    fun onSurface(gesture: Gesture) {
        when (gesture) {
            is Gesture.Tap -> tap(editor.camera.toWorld(gesture.at))
            is Gesture.StrokeStart -> { dropTrail(); extend(gesture.at) }
            is Gesture.Stroke -> extend(gesture.at)
            Gesture.StrokeEnd -> finish()
            Gesture.StrokeCancel -> dropTrail()
            else -> Unit
        }
    }

    private fun tap(at: Vec) {
        when (tool) {
            CanvasTool.DRAW -> { trail += at; finish() }
            CanvasTool.ERASE -> { trail += at; erase(at); finish() }
            else -> Unit
        }
    }

    private fun extend(at: Vec) {
        val world = editor.camera.toWorld(at)
        val from = trail.lastOrNull()
        trail += world
        when (tool) {
            CanvasTool.ERASE -> eraseAlong(from ?: world, world)
            CanvasTool.LINE, CanvasTool.TAPE -> preview = if (trail.size > 1) spanning(trail.first(), world) else null
            else -> Unit
        }
        trailTick++
    }

    private fun dropTrail() {
        trail.clear()
        preview = null
        erased = emptySet()
        trailTick++
    }

    private fun finish() {
        when (tool) {
            CanvasTool.DRAW -> addStroke()
            CanvasTool.ERASE -> {
                val gone = erased.mapNotNull { editor.document.elements[it] }
                if (gone.isNotEmpty()) {
                    editor.commit(ElementsRemoved(gone))
                    graph.analytics.track("stroke.erased", documentId = editor.document.id) { "count" to gone.size }
                }
            }
            CanvasTool.LINE, CanvasTool.TAPE -> preview?.takeIf { it.transform.width >= SHORTEST }?.let { place(attached(it.copy(id = newId()))) }
            else -> Unit
        }
        dropTrail()
    }

    private fun addStroke() {
        val unit = editor.worldPerPoint
        val style = stroke
        val placed = Strokes.place(trail.map { it / unit }, style.width.toDouble(), TOLERANCE) ?: return
        val t = placed.transform
        place(element(style.copy(points = placed.points), t.copy(x = t.x * unit, y = t.y * unit, scale = unit)).copy(groupId = drawing))
    }

    private fun spanning(from: Vec, to: Vec): CanvasElement {
        val unit = editor.worldPerPoint
        val length = (to - from).length / unit
        val content: ElementContent = if (tool == CanvasTool.TAPE) tape else line
        val height = if (tool == CanvasTool.TAPE) TAPE_HEIGHT else line.heightFor(length)
        return element(content, Strokes.span(from, to, height).copy(width = length, scale = unit), PREVIEW)
    }

    private fun attached(line: CanvasElement): CanvasElement {
        val content = contentOf(line) as? LineContent ?: return line
        val start = anchorAt(trail.first())
        val end = anchorAt(trail.last())?.takeIf { it.id != start?.id }
        if (start == null && end == null) return line
        val routed = Connectors.route(line.transform, start?.transform, end?.transform, Connectors.GAP * line.transform.scale, content::heightFor)
        return line.copy(transform = routed, content = LineType.encode(content.copy(startId = start?.id, endId = end?.id)))
    }

    private fun anchorAt(at: Vec): CanvasElement? =
        editor.near(at, 0.0).filter { it.visible && it.type !in Unanchored && it.transform.contains(at) }.maxWithOrNull(CanvasElement.DrawOrder)

    private fun place(element: CanvasElement) {
        editor.commit(ElementsAdded(listOf(element), AddSource.CREATE))
        track("creative.added", element.type)
    }

    private fun element(content: ElementContent, transform: ElementTransform, id: String = newId()): CanvasElement {
        val encoded = checkNotNull(encodeCreative(content))
        val now = now()
        return CanvasElement(
            id = id, type = encoded.type.name, schemaVersion = encoded.version, transform = transform,
            z = editor.document.topZ + 1, content = encoded.json, createdAt = now, modifiedAt = now,
        )
    }

    private fun eraseAlong(from: Vec, to: Vec) {
        val reach = ERASER * editor.worldPerPoint
        val steps = ((to - from).length / reach).toInt().coerceIn(1, 200)
        for (i in 1..steps) erase(from + (to - from) * (i.toDouble() / steps))
    }

    private fun erase(at: Vec) {
        val reach = ERASER * editor.worldPerPoint
        val touched = editor.near(at, reach).filter { it.id !in erased && !it.locked && it.visible }.filter { e ->
            val stroke = graph.registry.decode(e) as? StrokeContent ?: return@filter false
            Strokes.touches(stroke.points, e.transform.toLocal(at), reach / e.transform.scale + stroke.width / 2)
        }
        if (touched.isNotEmpty()) erased = erased + touched.map { it.id }
    }

    fun addShape(content: ShapeContent) {
        shape = content
        val stretch = sqrt(naturalRatio(content.kind))
        addAtCentre(content, SHAPE_SIDE * stretch, SHAPE_SIDE / stretch)
    }

    fun addScrap(kind: ScrapKind) {
        val content = ScrapContent(kind, scrapColor ?: kind.usualColor)
        val art = drawScrap(kind, Color(content.color))
        addAtCentre(content, art.width.toDouble(), art.height.toDouble())
    }

    private fun addAtCentre(content: ElementContent, width: Double, height: Double) {
        val at = editor.camera.visible.center
        val added = element(content, ElementTransform(at.x, at.y, width, height, scale = editor.worldPerPoint))
        editor.add(listOf(added), AddSource.CREATE)
        track("creative.added", added.type)
    }

    fun addLink(content: LinkContent) = addAtCentre(content, LINK_WIDTH, LINK_HEIGHT)

    fun linkOf(e: CanvasElement) = contentOf(e) as? LinkContent

    fun opened() = graph.analytics.track("link.opened", documentId = editor.document.id)

    fun startWriting(content: ElementContent) {
        use(null)
        writing = Writing(null, content)
    }

    fun canWrite(e: CanvasElement) = !e.locked && contentOf(e).let { it is TextContent || it is NoteContent }

    fun edit(e: CanvasElement) {
        if (canWrite(e)) writing = Writing(e, contentOf(e) ?: return)
    }

    fun endWriting(save: Boolean) {
        val session = writing ?: return
        writing = null
        if (!save) return
        val content = session.content
        val blank = when (content) {
            is TextContent -> content.text.isBlank()
            is NoteContent -> content.text.isBlank()
            else -> true
        }
        val current = session.element?.let { editor.document.elements[it.id] }
        if (current == null) {
            if (blank) return
            val (width, height) = sizeOf(content, null) ?: return
            addAtCentre(content, width, height)
        } else if (blank) {
            editor.commit(ElementsRemoved(listOf(current)))
        } else {
            restyle(listOf(current)) { content }
        }
    }

    fun contentOf(e: CanvasElement): ElementContent? =
        graph.registry.decode(e)?.takeIf { it !is PhotoContent && it !is StickerContent }

    fun restyle(elements: List<CanvasElement>, change: (ElementContent) -> ElementContent) {
        val now = now()
        val pairs = elements.filter { !it.locked }.mapNotNull { e ->
            val before = contentOf(e) ?: return@mapNotNull null
            val after = change(before)
            if (after == before) return@mapNotNull null
            val size = if (before is ShapeContent && after is ShapeContent) reshaped(before, after, e.transform) else sizeOf(after, e.transform)
            val transform = if (size == null) e.transform else e.transform.copy(width = size.first, height = size.second)
            val encoded = checkNotNull(encodeCreative(after))
            e to e.copy(content = encoded.json, schemaVersion = encoded.version, transform = transform, modifiedAt = now)
        }
        if (pairs.isEmpty()) return
        editor.commit(
            if (pairs.all { (a, b) -> a.transform == b.transform && a.schemaVersion == b.schemaVersion }) ContentChanged(pairs.map { (a, b) -> ContentChange(a.id, a.content, b.content) })
            else ElementsReplaced(pairs.map { it.first }, pairs.map { it.second }),
        )
        track("creative.styled", pairs.first().first.type)
    }

    private fun sizeOf(content: ElementContent, current: ElementTransform?): Pair<Double, Double>? = when (content) {
        is TextContent -> graph.text.sizeOf(content)
        is NoteContent -> (current?.width ?: TextStage.NOTE_SIDE).let { side -> graph.text.heightOf(content, side)?.let { side to it } }
        is LineContent -> current?.let { it.width to content.heightFor(it.width) }
        is StrokeContent -> current?.let { bounds(content) }
        else -> null
    }

    private fun reshaped(before: ShapeContent, after: ShapeContent, current: ElementTransform): Pair<Double, Double>? {
        if (before.kind == after.kind) return null
        val stretch = sqrt(naturalRatio(after.kind) / naturalRatio(before.kind))
        return current.width * stretch to current.height / stretch
    }

    private fun bounds(stroke: StrokeContent): Pair<Double, Double> {
        fun span(offset: Int): Double {
            val values = stroke.points.filterIndexed { i, _ -> i % 2 == offset }
            return (values.max() - values.min() + stroke.width).toDouble()
        }
        return span(0) to span(1)
    }

    fun proportions(e: CanvasElement) = (e.transform.width / e.transform.height).toFloat()

    fun setProportions(e: CanvasElement, ratio: Float) = editor.setTransform(e.id) {
        val area = it.width * it.height
        it.copy(width = sqrt(area * ratio), height = sqrt(area / ratio))
    }

    private fun track(name: String, type: String) = graph.analytics.track(name, documentId = editor.document.id) { token("type", type) }
    private fun now() = Clock.System.now().toEpochMilliseconds()

    companion object {
        const val PREVIEW = "preview"
        const val LINK_WIDTH = 240.0
        const val LINK_HEIGHT = 76.0
        val Unanchored = setOf(LineType.name, StrokeType.name, TapeType.name)
        const val ERASER = 12.0
        const val SHORTEST = 12.0
        const val TOLERANCE = .35
        const val TAPE_HEIGHT = 34.0
        const val SHAPE_SIDE = 150.0
    }
}
