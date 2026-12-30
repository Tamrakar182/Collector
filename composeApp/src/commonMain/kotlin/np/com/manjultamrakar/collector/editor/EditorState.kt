package np.com.manjultamrakar.collector.editor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.app.PickedPhoto
import np.com.manjultamrakar.collector.canvas.Camera
import np.com.manjultamrakar.collector.canvas.Connectors
import np.com.manjultamrakar.collector.canvas.Gesture
import np.com.manjultamrakar.collector.canvas.Handle
import np.com.manjultamrakar.collector.canvas.Rect
import np.com.manjultamrakar.collector.canvas.SpatialIndex
import np.com.manjultamrakar.collector.canvas.Strokes
import np.com.manjultamrakar.collector.canvas.Target
import np.com.manjultamrakar.collector.canvas.TransformSession
import np.com.manjultamrakar.collector.canvas.Vec
import np.com.manjultamrakar.collector.canvas.bounds
import np.com.manjultamrakar.collector.canvas.contains
import np.com.manjultamrakar.collector.canvas.corners
import np.com.manjultamrakar.collector.canvas.normalizeDegrees
import np.com.manjultamrakar.collector.canvas.toLocal
import np.com.manjultamrakar.collector.canvas.unionBounds
import np.com.manjultamrakar.collector.model.AddSource
import np.com.manjultamrakar.collector.model.AppearanceChanged
import np.com.manjultamrakar.collector.model.AttributeChange
import np.com.manjultamrakar.collector.model.AttributesChanged
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.ContentChange
import np.com.manjultamrakar.collector.model.ContentChanged
import np.com.manjultamrakar.collector.model.DocumentAppearance
import np.com.manjultamrakar.collector.model.DocumentRenamed
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementAttributes
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsRemoved
import np.com.manjultamrakar.collector.model.ElementsReplaced
import np.com.manjultamrakar.collector.model.StickerContent
import np.com.manjultamrakar.collector.model.StickerStyle
import np.com.manjultamrakar.collector.model.StickerType
import np.com.manjultamrakar.collector.model.ElementsTransformed
import np.com.manjultamrakar.collector.model.LayerChange
import np.com.manjultamrakar.collector.model.LayersChanged
import np.com.manjultamrakar.collector.model.OperationPayload
import np.com.manjultamrakar.collector.model.OperationReducer
import np.com.manjultamrakar.collector.model.OperationRole
import np.com.manjultamrakar.collector.model.PhotoContent
import np.com.manjultamrakar.collector.model.PhotoType
import np.com.manjultamrakar.collector.model.StrokeContent
import np.com.manjultamrakar.collector.model.LineContent
import np.com.manjultamrakar.collector.model.LineType
import np.com.manjultamrakar.collector.model.GroupChange
import np.com.manjultamrakar.collector.model.GroupsChanged
import np.com.manjultamrakar.collector.model.TransformChange
import np.com.manjultamrakar.collector.sharing.LiveCanvas
import np.com.manjultamrakar.collector.storage.Asset
import np.com.manjultamrakar.collector.storage.OpenDocument
import np.com.manjultamrakar.collector.storage.Viewport
import np.com.manjultamrakar.collector.storage.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.time.Clock

enum class LayerMove { FRONT, FORWARD, BACKWARD, BACK }
enum class Haptic { SELECT, SNAP, LONG_PRESS, UNDO }

class EditorState(private val graph: AppGraph, opened: OpenDocument) {
    private val scope = CoroutineScope(graph.scope.coroutineContext + SupervisorJob(graph.scope.coroutineContext[Job]))
    private val history = opened.history
    private val shared = opened.shared
    private val index = SpatialIndex<String>()
    val images get() = graph.images
    val renderer get() = graph.renderer
    val meter = FrameMeter(graph.analytics, opened.state.id)
    val tools = CreativeTools(graph, this)

    var document by mutableStateOf(opened.state)
        private set
    var canUndo by mutableStateOf(history.canUndo)
        private set
    var canRedo by mutableStateOf(history.canRedo)
        private set
    var selection by mutableStateOf<Set<String>>(emptySet())
        private set
    var multiSelect by mutableStateOf(false)
        private set

    var interacting by mutableStateOf(false)
        private set
    var importing by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var menuAt by mutableStateOf<Pair<Vec, String?>?>(null)
    var saveFailed by mutableStateOf(false)
        private set

    var camera by mutableStateOf(opened.viewport?.let { Camera(it.x, it.y, it.zoom) } ?: Camera(zoom = 0.0))
        private set
    private var density = 1.0
    val worldPerPoint get() = density / camera.zoom
    val zoomPercent get() = (camera.zoom / density * 100).toInt()

    var pointer by mutableStateOf<Vec?>(null)
        private set

    var session: TransformSession? = null
        private set

    var sessionTick by mutableIntStateOf(0)
        private set

    var arriving: Set<String> = emptySet()
        private set
    var arrival by mutableFloatStateOf(1f)
        private set

    private var motion: Job? = null
    private var viewportSave: Job? = null
    private var dirtyCover = false
    private var coverSave: Job? = null
    var reducedMotion = false
    var haptic: (Haptic) -> Unit = {}

    private val attachments = HashMap<String, LineContent>()

    val live = shared?.let { LiveCanvas(graph, this, it, checkNotNull(opened.membership), scope) }

    init {
        document.elements.values.forEach { index.put(it.id, it.transform.bounds()); noteAttachments(it) }
    }

    private fun noteAttachments(e: CanvasElement) {
        if (e.type != LineType.name) return
        val line = graph.registry.decode(e) as? LineContent
        if (line == null || (line.startId == null && line.endId == null)) attachments.remove(e.id) else attachments[e.id] = line
    }

    private fun follow(moved: Map<String, ElementTransform>): Map<String, ElementTransform> {
        if (attachments.isEmpty()) return emptyMap()
        val routed = HashMap<String, ElementTransform>()
        for ((id, line) in attachments) {
            if (id in moved || (line.startId !in moved && line.endId !in moved)) continue
            val e = document.elements[id]?.takeIf { !it.locked } ?: continue
            val next = Connectors.route(e.transform, line) { moved[it] ?: document.elements[it]?.transform }
            if (next != e.transform) routed[id] = next
        }
        return routed
    }

    var following: Map<String, ElementTransform> = emptyMap()
        private set

    private fun OperationPayload.withFollowers(): OperationPayload {
        if (this !is ElementsTransformed) return this
        val routed = follow(changes.associate { it.id to it.after })
        return if (routed.isEmpty()) this else copy(changes = changes + routed.map { (id, t) -> TransformChange(id, document.elements.getValue(id).transform, t) })
    }

    private var sceneFor: Any? = null
    private var sceneArea: Rect? = null
    private var scene: List<CanvasElement> = emptyList()

    fun visibleElements(): List<CanvasElement> {
        val view = camera.visible
        val area = sceneArea
        val tooWide = area != null && area.width > view.width * 4
        if (sceneFor !== document || area == null || tooWide || !area.contains(view)) {
            val start = meter.now()
            val wide = view.inflate(max(view.width, view.height) * .35)
            scene = index.query(wide).mapNotNull { document.elements[it] }.filter { it.visible }.sortedWith(CanvasElement.DrawOrder)
            sceneArea = wide
            sceneFor = document
            meter.lastQueryMs = (meter.now() - start) / 1000f
        }
        return scene
    }

    fun transformOf(element: CanvasElement): ElementTransform = session?.transforms?.get(element.id) ?: following[element.id] ?: element.transform

    val selected: List<CanvasElement> get() = selection.mapNotNull { document.elements[it] }

    fun selectionCorners(): List<Vec>? {
        val items = selected.filter { it.visible }
        if (items.isEmpty()) return null
        if (items.size == 1) return transformOf(items[0]).corners()
        val b = items.map { it.copy(transform = transformOf(it)) }.unionBounds() ?: return null
        return listOf(Vec(b.left, b.top), Vec(b.right, b.top), Vec(b.right, b.bottom), Vec(b.left, b.bottom))
    }

    fun handles(): List<Pair<Handle, Vec>> {
        if (selected.none { !it.locked }) return emptyList()
        val c = selectionCorners()?.map(camera::toScreen) ?: return emptyList()
        if ((c[1] - c[0]).length < 36 * density && (c[3] - c[0]).length < 36 * density) return emptyList()
        val bottom = (c[2] + c[3]) / 2.0
        val center = (c[0] + c[2]) / 2.0
        val out = (bottom - center).let { if (it.length > 0) it / it.length else Vec(0.0, 1.0) }
        return c.map { Handle.SCALE to it } + (Handle.ROTATE to bottom + out * (ROTATE_OFFSET * density))
    }

    fun near(world: Vec, reach: Double): List<CanvasElement> =
        index.query(Rect(world.x - reach, world.y - reach, world.x + reach, world.y + reach)).mapNotNull { document.elements[it] }

    fun hit(at: Vec): Target {
        if (tools.drawsOnSurface) return Target.Surface
        val handles = handles()
        val grip = handles.filter { (it.second - at).length <= HANDLE_TOUCH * density }.minByOrNull { (it.second - at).length }
        if (grip != null) {
            val c = selectionCorners()!!
            return Target.Grip(grip.first, camera.toScreen((c[0] + c[2]) / 2.0))
        }
        val world = camera.toWorld(at)
        val slop = TOUCH * density / camera.zoom
        selected.firstOrNull { it.visible && it.transform.contains(world, slop) }?.let { return Target.Element(it.id, !it.locked) }
        val near = Rect(world.x - slop, world.y - slop, world.x + slop, world.y + slop)
        val top = index.query(near.inflate(MAX_REACH / camera.zoom * density)).mapNotNull { document.elements[it] }
            .filter { it.visible && it.transform.contains(world, slop + reach(it)) && isTouched(it, world, slop) }.maxWithOrNull(CanvasElement.DrawOrder)
        return if (top == null) Target.Empty else Target.Element(top.id, movable = false)
    }

    private fun reach(e: CanvasElement): Double {
        val i = (graph.registry.decode(e) as? StickerContent)?.insets ?: return 0.0
        return maxOf(i.left, i.top, i.right, i.bottom) * max(e.transform.scaledWidth, e.transform.scaledHeight)
    }

    private fun isTouched(e: CanvasElement, world: Vec, slop: Double): Boolean {
        val t = e.transform
        val content = when (val c = graph.registry.decode(e)) {
            is StickerContent -> c
            is StrokeContent -> return Strokes.touches(c.points, t.toLocal(world), c.width / 2 + slop / t.scale)
            is LineContent -> return Strokes.touches(Strokes.arc(t.width, c.bend.toDouble()), t.toLocal(world), c.width / 2 + slop / t.scale)
            else -> return true
        }
        val a = -t.rotation * PI / 180
        val dx = world.x - t.x
        val dy = world.y - t.y
        val i = content.insets
        val side = max(t.scaledWidth, t.scaledHeight)
        val w = t.scaledWidth + (i.left + i.right) * side
        val h = t.scaledHeight + (i.top + i.bottom) * side
        val x = (dx * cos(a) - dy * sin(a) + t.scaledWidth / 2 + i.left * side) / w
        val y = (dx * sin(a) + dy * cos(a) + t.scaledHeight / 2 + i.top * side) / h
        return images.isSolid(content.pictureId, x, y, slop / w, slop / h) ?: t.contains(world, slop)
    }

    private fun point(g: Gesture) {
        if (live == null) return
        pointer = when (g) {
            is Gesture.StrokeStart -> camera.toWorld(g.at)
            is Gesture.Stroke -> camera.toWorld(g.at)
            is Gesture.Transform -> camera.toWorld(g.centroid)
            Gesture.StrokeEnd, Gesture.StrokeCancel, Gesture.TransformEnd, Gesture.TransformCancel -> null
            else -> return
        }
    }

    fun onGesture(g: Gesture) {
        point(g)
        when (g) {
            is Gesture.StrokeStart, is Gesture.Stroke, Gesture.StrokeEnd, Gesture.StrokeCancel -> tools.onSurface(g)
            is Gesture.Tap -> if (g.target == Target.Surface) tools.onSurface(g) else tap(g.target)
            is Gesture.DoubleTap -> when (val t = g.target) {
                is Target.Element -> {
                    select(setOf(t.id))
                    val e = document.elements[t.id]
                    if (e != null && tools.canWrite(e)) tools.edit(e) else { inspecting = true; count("inspector.opened") }
                }
                Target.Empty -> fitAll()
                is Target.Grip, Target.Surface -> Unit
            }
            is Gesture.LongPress -> {
                haptic(Haptic.LONG_PRESS)
                val id = (g.target as? Target.Element)?.id
                if (id != null && id !in selection) select(if (multiSelect) selection + family(id) else family(id))
                menuAt = g.at to id
                graph.analytics.track("menu.opened", documentId = document.id) { "on_element" to (id != null) }
            }
            Gesture.TwoFingerTap -> if (canUndo) undo("two_finger_tap")
            Gesture.PanStart -> { stopMotion(); interacting = true; meter.begin() }
            is Gesture.Pan -> camera = camera.pannedBy(g.pan).let { if (g.zoom == 1.0) it else it.zoomedBy(g.zoom, g.centroid) }
            is Gesture.PanEnd -> { interacting = false; fling(g.velocity) }
            Gesture.TransformStart -> beginSession()
            is Gesture.Transform -> session?.let { s ->
                val about = camera.toWorld(g.centroid - g.pan)
                val snapped = s.update(now(), about, g.pan / camera.zoom, g.zoom, g.rotation, SNAP * density / camera.zoom)
                if (snapped) haptic(Haptic.SNAP)
                following = follow(s.transforms)
                sessionTick++
            }
            Gesture.TransformEnd -> endSession(save = true)
            Gesture.TransformCancel -> endSession(save = false)
        }
    }

    private fun tap(target: Target) {
        when (target) {
            is Target.Element -> {
                val family = family(target.id)
                val next = if (!multiSelect) family else if (target.id in selection) selection - family else selection + family
                if (next != selection) haptic(Haptic.SELECT)
                select(next)
            }
            Target.Empty -> { select(emptySet()); multiSelect = false }
            is Target.Grip, Target.Surface -> Unit
        }
    }

    private fun family(id: String): Set<String> {
        val group = document.elements[id]?.groupId ?: return setOf(id)
        return document.elements.values.filter { it.groupId == group && it.visible }.mapTo(HashSet()) { it.id }
    }

    val isGroup: Boolean get() = selected.let { items -> items.size > 1 && items[0].groupId != null && items.all { it.groupId == items[0].groupId } }

    fun toggleGroup() {
        val target = if (isGroup) null else newId()
        val changes = selected.map { GroupChange(it.id, it.groupId, target) }
        if (changes.size < 2) return
        apply(GroupsChanged(changes))
        multiSelect = false
        haptic(Haptic.SNAP)
        graph.analytics.track("selection.grouped", documentId = document.id) { "on" to (target != null); "count" to changes.size }
    }

    private fun beginSession() {
        stopMotion()
        val items = selected.filter { !it.locked && it.visible }
        if (items.isEmpty()) return
        val moving = items.mapTo(HashSet()) { it.id }
        val neighbours = if (!graph.settings.value.snapping) emptyList() else
            visibleElements().asSequence().filter { it.id !in moving }.map { it.transform.bounds() }
                .filter { it.overlaps(camera.visible) }.take(MAX_NEIGHBOURS).toList()
        session = TransformSession(items, now(), neighbours)
        interacting = true
        meter.begin()
        sessionTick++
    }

    private fun endSession(save: Boolean) {
        val s = session ?: return
        val payload = if (save) s.finish(now()) else null
        if (payload != null) apply(payload.withFollowers())
        session = null
        following = emptyMap()
        interacting = false
        sessionTick++
        meter.end("transform")
        if (!save) count("transform.cancelled")
    }

    fun onViewport(width: Int, height: Int, density: Float) {
        this.density = density.toDouble()
        if (camera.viewportWidth == width.toDouble() && camera.viewportHeight == height.toDouble()) return
        val zoom = if (camera.zoom == 0.0) this.density else camera.zoom
        camera = camera.copy(zoom = zoom, viewportWidth = width.toDouble(), viewportHeight = height.toDouble())
    }

    private fun stopMotion() { motion?.cancel(); motion = null }

    private fun fling(velocity: Vec) {
        if (reducedMotion || velocity.length < MIN_FLING * density) {
            meter.end("pan")
            return rememberViewport()
        }
        motion = scope.launch(motionContext) {
            try {
                var last = 0f
                val direction = velocity / velocity.length
                AnimationState(0f, velocity.length.toFloat().coerceAtMost(9_000f * density.toFloat() / 2)).animateDecay(exponentialDecay(2.8f)) {
                    camera = camera.pannedBy(direction * (value - last).toDouble())
                    last = value
                }
            } finally {
                meter.end("pan")
                rememberViewport()
            }
        }
    }

    var motionContext: kotlin.coroutines.CoroutineContext = kotlin.coroutines.EmptyCoroutineContext

    private fun glideTo(to: Camera) {
        stopMotion()
        if (reducedMotion) { camera = to; return rememberViewport() }
        val from = camera
        val isLevel = abs(ln(to.zoom / from.zoom)) < SAME_ZOOM
        motion = scope.launch(motionContext) {
            try {
                Animatable(0f).animateTo(1f, spring(dampingRatio = .9f, stiffness = 260f)) {
                    val t = value.toDouble()
                    val zoom = exp(ln(from.zoom) + (ln(to.zoom) - ln(from.zoom)) * t)
                    val k = if (isLevel) t else (1 / from.zoom - 1 / zoom) / (1 / from.zoom - 1 / to.zoom)
                    camera = from.copy(x = from.x + (to.x - from.x) * k, y = from.y + (to.y - from.y) * k, zoom = zoom)
                }
            } finally {
                rememberViewport()
            }
        }
    }

    private fun fit(bounds: Rect?) {
        if (bounds == null) return glideTo(camera.copy(x = 0.0, y = 0.0, zoom = density))
        val side = 28 * density
        glideTo(camera.fitting(bounds, Camera.Insets(side, 120 * density, side, 140 * density), 3 * density))
    }

    fun fitAll() {
        count("camera.fit_all")
        fit(document.elements.values.filter { it.visible }.unionBounds())
    }

    fun fitSelection() {
        count("camera.fit_selection")
        selected.unionBounds()?.let(::fit)
    }

    fun returnToOrigin() {
        count("camera.origin")
        fit(null)
    }

    private fun rememberViewport() {
        viewportSave?.cancel()
        viewportSave = scope.launch { delay(350); saveViewport() }
    }

    private fun saveViewport() {
        if (!camera.hasViewport) return
        val id = document.id
        val v = Viewport(camera.x, camera.y, camera.zoom)
        graph.scope.launch(graph.storage) { graph.documents.saveViewport(id, v) }
    }

    fun commit(payload: OperationPayload) = apply(payload)

    private fun apply(payload: OperationPayload, role: OperationRole = OperationRole.EDIT, targetId: String? = null) {
        val op = graph.documents.operation(document, payload, role, targetId)
        val result = if (shared != null) shared.edit(op) else OperationReducer.reduce(document, op).also { history.observe(op) }
        document = result.state
        canUndo = history.canUndo
        canRedo = history.canRedo
        result.removed.forEach { index.remove(it); attachments.remove(it) }
        result.upserted.forEach { id -> val e = document.elements.getValue(id); index.put(id, e.transform.bounds()); noteAttachments(e) }
        afterChange()
        graph.scope.launch(graph.storage) {
            try {
                if (shared != null) graph.documents.wait(op, result.state) else graph.documents.append(op, result)
            } catch (_: Exception) {
                graph.scope.launch { failToSave() }
            }
        }
        live?.changed()
    }

    fun failToSave() { saveFailed = true }

    private fun afterChange() {
        if (selection.any { it !in document.elements }) selection = selection.filterTo(HashSet()) { it in document.elements }
        dirtyCover = true
        if (closed) return
        coverSave?.cancel()
        coverSave = scope.launch { delay(COVER_IDLE_MS); saveCover() }
    }

    fun follow(next: DocumentState) {
        val before = document.elements
        document = next
        canUndo = history.canUndo
        canRedo = history.canRedo
        if (before === next.elements) return
        for (id in before.keys) if (id !in next.elements) { index.remove(id); attachments.remove(id) }
        for ((id, e) in next.elements) if (before[id] !== e) { index.put(id, e.transform.bounds()); noteAttachments(e) }
        session?.let { following = follow(it.transforms) }
        afterChange()
    }

    fun undo(source: String = "button") {
        if (session != null) return
        val (op, payload) = history.nextUndo() ?: return
        graph.analytics.track("edit.undo", documentId = document.id, operationId = op.id) { token("source", source); token("kind", payload.kind) }
        haptic(Haptic.UNDO)
        apply(payload, OperationRole.UNDO, op.id)
    }

    fun redo() {
        if (session != null) return
        val (op, payload) = history.nextRedo() ?: return
        graph.analytics.track("edit.redo", documentId = document.id, operationId = op.id) { token("kind", payload.kind) }
        haptic(Haptic.UNDO)
        apply(payload, OperationRole.REDO, op.id)
    }

    fun select(ids: Set<String>) { selection = ids }
    fun selectAll() { multiSelect = true; select(document.elements.values.filter { it.visible }.mapTo(HashSet()) { it.id }) }

    fun toggleMultiSelect() {
        multiSelect = !multiSelect
        if (!multiSelect && selection.size > 1) select(emptySet())
        graph.analytics.track("selection.multi", documentId = document.id) { "on" to multiSelect }
    }

    fun duplicate() {
        val shift = 24.0
        var z = document.topZ
        val at = now()
        val groups = HashMap<String, String>()
        val copies = selected.sortedWith(CanvasElement.DrawOrder).map {
            z += 1
            it.copy(
                id = newId(), z = z, groupId = it.groupId?.let { g -> groups.getOrPut(g) { newId() } }, locked = false, createdAt = at, modifiedAt = at,
                transform = it.transform.copy(x = it.transform.x + shift, y = it.transform.y + shift),
            )
        }.let { copied ->
            val ids = selected.sortedWith(CanvasElement.DrawOrder).map { it.id }.zip(copied.map { it.id }).toMap()
            copied.map { copy ->
                val line = graph.registry.decode(copy) as? LineContent ?: return@map copy
                copy.copy(content = LineType.encode(line.copy(startId = ids[line.startId], endId = ids[line.endId])))
            }
        }
        if (copies.isEmpty()) return
        apply(ElementsAdded(copies, AddSource.DUPLICATE))
        select(copies.mapTo(HashSet()) { it.id })
        welcome(selection)
    }

    fun delete() {
        val items = selected.filter { !it.locked }
        if (items.isEmpty()) return
        apply(ElementsRemoved(items))
        multiSelect = false
    }

    fun setAttributes(ids: Set<String>, change: (ElementAttributes) -> ElementAttributes) {
        val changes = ids.mapNotNull { document.elements[it] }
            .map { AttributeChange(it.id, it.attributes, change(it.attributes)) }.filter { it.before != it.after }
        if (changes.isNotEmpty()) apply(AttributesChanged(changes))
    }

    var cutting by mutableStateOf<CutoutState?>(null)
        private set

    fun canCut(e: CanvasElement) = !e.locked && when (val content = graph.registry.decode(e)) {
        is PhotoContent -> hasPicture(content.assetId)
        is StickerContent -> hasPicture(content.cutId)
        else -> false
    }

    fun editableSticker(e: CanvasElement): StickerContent? = sticker(e)?.let { if (hasPicture(it.sourceId) && hasPicture(it.maskId)) it else it.onItsOwn() }

    private fun hasPicture(id: String) = shared == null || graph.services.files.exists(graph.assets.original(id))
    fun canStyle(e: CanvasElement) = !e.locked && (sticker(e) != null || tools.contentOf(e) != null)
    fun sticker(e: CanvasElement) = graph.registry.decode(e) as? StickerContent

    fun startCutout() {
        val e = selected.singleOrNull()?.takeIf(::canCut) ?: return
        if (cutting == null) cutting = CutoutState(graph, this, e)
    }

    fun endCutout() {
        cutting?.close()
        cutting = null
    }

    fun placeStickers(source: CanvasElement, stickers: List<CanvasElement>, keepSource: Boolean) {
        val current = document.elements[source.id]
        apply(if (current == null || keepSource) ElementsAdded(stickers, AddSource.CREATE) else ElementsReplaced(listOf(current), stickers))
        multiSelect = false
        select(if (stickers.size == 1) setOf(stickers[0].id) else emptySet())
        haptic(Haptic.SNAP)
        welcome(stickers.mapTo(HashSet()) { it.id })
    }

    fun setStyle(style: StickerStyle) {
        val changes = selected.filter { !it.locked && it.schemaVersion == StickerType.version }.mapNotNull { e ->
            val content = sticker(e) ?: return@mapNotNull null
            if (content.style == style) null else ContentChange(e.id, e.content, StickerType.encode(content.copy(style = style)))
        }
        if (changes.isEmpty()) return
        apply(ContentChanged(changes))
        graph.analytics.track("sticker.styled", documentId = document.id) { "finish" to style.finish; "count" to changes.size }
    }

    fun toggleLock() {
        val lock = selected.any { !it.locked }
        setAttributes(selection) { it.copy(locked = lock) }
    }

    fun setTransform(id: String, change: (ElementTransform) -> ElementTransform) {
        val e = document.elements[id] ?: return
        val after = change(e.transform)
        if (after != e.transform && !e.locked) apply(ElementsTransformed(listOf(TransformChange(id, e.transform, after))).withFollowers())
    }

    fun rotateTo(id: String, degrees: Double) = setTransform(id) { it.copy(rotation = normalizeDegrees(degrees)) }

    fun moveLayer(move: LayerMove) {
        val order = document.drawOrder()
        val chosen = order.filter { it.id in selection }
        val rest = order.filter { it.id !in selection }
        if (chosen.isEmpty() || rest.isEmpty()) return
        val slot = when (move) {
            LayerMove.FRONT -> rest.size
            LayerMove.BACK -> 0
            LayerMove.FORWARD -> (rest.indexOfFirst { CanvasElement.DrawOrder.compare(it, chosen.last()) > 0 } + 1).let { if (it == 0) rest.size else it }
            LayerMove.BACKWARD -> rest.indexOfLast { CanvasElement.DrawOrder.compare(it, chosen.first()) < 0 }.coerceAtLeast(0)
        }
        val below = rest.getOrNull(slot - 1)?.z
        val above = rest.getOrNull(slot)?.z
        val low = below ?: (above!! - chosen.size - 1)
        val high = above ?: (low + chosen.size + 1)
        val gap = (high - low) / (chosen.size + 1)
        val changes = if (low + gap > low && low + gap < high) {
            chosen.mapIndexed { i, e -> LayerChange(e.id, e.z, low + gap * (i + 1)) }
        } else {
            val target = rest.subList(0, slot) + chosen + rest.subList(slot, rest.size)
            target.mapIndexed { i, e -> LayerChange(e.id, e.z, i + 1.0) }
        }.filter { it.before != it.after }
        if (changes.isNotEmpty() && order.map { it.id } != (rest.subList(0, slot) + chosen + rest.subList(slot, rest.size)).map { it.id }) {
            apply(LayersChanged(changes))
        }
    }

    fun setAppearance(next: DocumentAppearance) {
        if (next != document.appearance) apply(AppearanceChanged(document.appearance, next))
    }

    fun rename(title: String) {
        val next = title.trim().ifEmpty { "Untitled" }
        if (next != document.title) apply(DocumentRenamed(document.title, next), OperationRole.META)
    }

    var exporting by mutableStateOf<ExportState?>(null)
        private set

    fun canExport(e: CanvasElement) = graph.exporter.canExport(graph.registry.decode(e))

    fun startExport() {
        val content = selected.singleOrNull()?.let(graph.registry::decode)?.takeIf(graph.exporter::canExport) ?: return
        if (exporting != null) return
        graph.analytics.track("export.opened", documentId = document.id) { "sticker" to (content is StickerContent) }
        exporting = ExportState(graph, this, content)
    }

    fun endExport() {
        exporting?.close()
        exporting = null
    }

    private var importJob: Job? = null

    suspend fun awaitImport() { importJob?.join() }

    fun importCapture(photo: PickedPhoto) {
        graph.analytics.track("photo.captured", documentId = document.id)
        importPhotos(listOf(photo), thenCut = true)
    }

    fun importPhotos(photos: List<PickedPhoto>, thenCut: Boolean = false) {
        if (importing != null || photos.isEmpty()) return
        importing = 0 to photos.size
        importJob = graph.scope.launch {
            try {
                val result = graph.importer.import(photos) { importing = it to photos.size }
                place(result.assets)
                if (thenCut && result.assets.size == 1 && !closed) startCutout()
                if (result.failed > 0) {
                    graph.state.say(if (result.failed == 1) "One photo couldn't be read" else "${result.failed} photos couldn't be read")
                }
            } finally {
                importing = null
            }
        }
    }

    private fun place(assets: List<Asset>) {
        if (assets.isEmpty()) return
        val view = if (camera.hasViewport) camera.visible else Rect(-180.0, -400.0, 180.0, 400.0)
        val columns = ceil(sqrt(assets.size * .8)).toInt().coerceAtLeast(1)
        val side = view.width * if (assets.size == 1) .62 else .42
        val step = side * 1.06
        val rows = (assets.size + columns - 1) / columns
        val at = now()
        val random = Random(at)
        var z = document.topZ
        val elements = assets.mapIndexed { i, a ->
            val k = side / max(a.width, a.height)
            val inRow = if (i / columns == rows - 1) assets.size - (rows - 1) * columns else columns
            z += 1
            CanvasElement(
                id = newId(), type = PhotoType.name, schemaVersion = PhotoType.version, z = z,
                transform = ElementTransform(
                    x = view.center.x + (i % columns - (inRow - 1) / 2.0) * step + random.nextDouble(-.03, .03) * side,
                    y = view.center.y + (i / columns - (rows - 1) / 2.0) * step + random.nextDouble(-.03, .03) * side,
                    width = a.width * k, height = a.height * k,
                    rotation = random.nextDouble(-4.0, 4.0),
                ),
                content = PhotoType.encode(PhotoContent(a.id, a.width, a.height)),
                createdAt = at, modifiedAt = at,
            )
        }
        add(elements, AddSource.IMPORT)
        if (elements.size > 1 && camera.hasViewport) fit(document.elements.values.filter { it.visible }.unionBounds())
        if (closed) saveCover()
    }

    fun add(elements: List<CanvasElement>, source: AddSource) {
        apply(ElementsAdded(elements, source))
        multiSelect = false
        select(if (elements.size == 1) setOf(elements[0].id) else emptySet())
        welcome(elements.mapTo(HashSet()) { it.id })
    }

    private fun welcome(ids: Set<String>) {
        if (reducedMotion || ids.size > 400 || !camera.hasViewport) return
        arriving = ids
        arrival = 0f
        scope.launch(motionContext) {
            Animatable(0f).animateTo(1f, spring(dampingRatio = .55f, stiffness = 320f)) { arrival = value }
            arriving = emptySet()
        }
    }

    var inspecting by mutableStateOf(false)
    private var closed = false

    fun saveNow() {
        saveViewport()
        saveCover()
    }

    private fun saveCover() {
        if (!dirtyCover) return
        dirtyCover = false
        val state = document
        graph.scope.launch {
            withContext(graph.storage) { graph.covers.save(state) }
            graph.state.library.reload()
        }
    }

    fun close() {
        closed = true
        tools.close()
        tools.endWriting(save = true)
        endCutout()
        endExport()
        endSession(save = true)
        live?.close()
        saveNow()
        graph.analytics.track("document.closed", documentId = document.id) { "elements" to document.elements.size }
        scope.cancel()
    }

    private fun count(name: String) = graph.analytics.track(name, Level.INFO, document.id)
    private fun now() = Clock.System.now().toEpochMilliseconds()

    companion object {
        const val TOUCH = 8.0
        const val HANDLE_TOUCH = 22.0
        const val ROTATE_OFFSET = 34.0
        const val SNAP = 6.0
        const val MIN_FLING = 120.0
        const val SAME_ZOOM = 1e-4
        const val MAX_REACH = 80.0
        const val MAX_NEIGHBOURS = 60
        const val COVER_IDLE_MS = 2_500L
    }
}
