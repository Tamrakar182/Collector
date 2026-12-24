package com.tamrakar.collector.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import com.tamrakar.collector.analytics.Level
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.app.AppGraph
import com.tamrakar.collector.imaging.Cut
import com.tamrakar.collector.imaging.Cutter
import com.tamrakar.collector.imaging.Mask
import com.tamrakar.collector.imaging.MaskEditor
import com.tamrakar.collector.imaging.PixelImage
import com.tamrakar.collector.imaging.PixelPoint
import com.tamrakar.collector.imaging.Prompt
import com.tamrakar.collector.model.CanvasElement
import com.tamrakar.collector.model.CropRect
import com.tamrakar.collector.model.ElementTransform
import com.tamrakar.collector.model.PhotoContent
import com.tamrakar.collector.model.StickerContent
import com.tamrakar.collector.model.StickerStyle
import com.tamrakar.collector.model.StickerType
import com.tamrakar.collector.model.cropped
import com.tamrakar.collector.model.uncropped
import com.tamrakar.collector.storage.newId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.TimeSource

enum class CutTool { PICK, KEEP, ERASE }
enum class CutStep { SELECT, STYLE }

/**
 * Turning one photo, or a sticker cut from one, into stickers. Nothing touches the document until
 * [place]. The engine behind picking is unknown here; without one, the brushes do everything.
 */
class CutoutState(private val graph: AppGraph, private val editor: EditorState, private val source: CanvasElement) {
    private val scope = CoroutineScope(graph.scope.coroutineContext + SupervisorJob(graph.scope.coroutineContext[Job]))
    private val previous = editor.sticker(source)
    private val photoId = previous?.sourceId ?: (graph.registry.decode(source) as PhotoContent).assetId

    // Edits wait their turn, so tapping faster than the model answers loses nothing.
    private val turn = Mutex()
    private var photo: PixelImage? = null
    private var mask: MaskEditor? = null
    private var refined = previous?.refined ?: false
    private var cuts: List<Pair<Cut, Mask>> = emptyList()

    val canPick = graph.segmenter?.capabilities?.anyPoint == true
    val isEditing = previous != null

    var image by mutableStateOf<ImageBitmap?>(null)
        private set

    /** Darkens everything that will be cut away. */
    var veil by mutableStateOf<ImageBitmap?>(null)
        private set
    var working by mutableIntStateOf(0)
        private set
    var finding by mutableStateOf(false)
        private set
    var isEmpty by mutableStateOf(true)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var pieces by mutableIntStateOf(0)
        private set
    var hint by mutableStateOf<String?>(null)
        private set
    var tool by mutableStateOf(if (canPick) CutTool.PICK else CutTool.KEEP)
    var brush by mutableFloatStateOf(22f)
    var separate by mutableStateOf(false)
    var keepPhoto by mutableStateOf(false)
    var step by mutableStateOf(CutStep.SELECT)
        private set
    var style by mutableStateOf(previous?.style ?: DefaultStyle)

    /** Small copies of the cutouts, for previews. */
    var samples by mutableStateOf<List<PixelImage>>(emptyList())
        private set
    var placing by mutableStateOf(false)
        private set

    init {
        graph.analytics.track("cutout.opened", documentId = editor.document.id) { "again" to isEditing; "engine" to (graph.segmenter != null) }
        run("cutout.load") {
            val loaded = withContext(Dispatchers.IO) { graph.services.codec.pixels(graph.assets.original(photoId), MAX_SIDE) } ?: error("Unreadable photo")
            photo = loaded
            mask = MaskEditor(loaded.width, loaded.height)
            image = withContext(Dispatchers.Default) { graph.services.codec.bitmap(loaded) }
            if (previous != null) {
                val saved = withContext(Dispatchers.IO) { graph.services.codec.pixels(graph.assets.original(previous.maskId), MAX_SIDE) }
                if (saved != null) withContext(Dispatchers.Default) { mask!!.load(Mask.of(saved).resized(loaded.width, loaded.height)) }
                show()
            } else {
                show()
                findSubjects(loaded)
            }
        }
    }

    private suspend fun findSubjects(photo: PixelImage) {
        val engine = graph.segmenter ?: return
        finding = true
        try {
            val started = TimeSource.Monotonic.markNow()
            val found = engine.subjects(photo)
            graph.analytics.track("segmentation.subjects", documentId = editor.document.id, durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) { "count" to found.size }
            if (found.isEmpty()) {
                hint = if (canPick) "Tap what you want to keep" else "Paint over what you want to keep"
                if (!canPick) tool = CutTool.KEEP
            } else {
                withContext(Dispatchers.Default) { mask!!.add(found.map { it.mask }) }
                refined = true
                show()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Includes a missing native library, which is an Error and not an Exception.
            noEngine(e)
        } finally {
            finding = false
        }
    }

    private fun noEngine(e: Throwable) {
        graph.analytics.error("segmentation.failed", e, editor.document.id)
        hint = "Finding things isn't working here. Paint over what you want to keep."
        tool = CutTool.KEEP
    }

    /** On something already chosen, a tap takes that thing away again. */
    fun tap(x: Float, y: Float) = run("cutout.pick") {
        val engine = graph.segmenter ?: return@run
        val photo = photo ?: return@run
        val mask = mask ?: return@run
        if (x < 0 || y < 0 || x >= photo.width || y >= photo.height) return@run
        hint = null
        val remove = mask.isSelected(x.toInt(), y.toInt())
        val started = TimeSource.Monotonic.markNow()
        val found = try {
            engine.select(photo, listOf(Prompt(x, y)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return@run noEngine(e)
        }
        graph.analytics.track("segmentation.pick", documentId = editor.document.id, durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) {
            "found" to (found != null)
            "remove" to remove
        }
        if (found == null) {
            hint = "Nothing stood out there. Try another spot, or paint it."
        } else {
            withContext(Dispatchers.Default) { if (remove) mask.remove(found.mask) else mask.add(listOf(found.mask)) }
            refined = true
            show()
        }
    }

    fun paint(points: List<Offset>, radius: Float, keep: Boolean) = run("cutout.brush") {
        val mask = mask ?: return@run
        hint = null
        withContext(Dispatchers.Default) { mask.paint(points.map { PixelPoint(it.x, it.y) }, radius, keep) }
        graph.analytics.track("cutout.brushed", Level.DEBUG, editor.document.id) { "keep" to keep; "points" to points.size }
        show()
    }

    fun undo() = run("cutout.undo") { mask?.undo(); show() }
    fun clear() = run("cutout.clear") { mask?.clear(); show() }

    private suspend fun show() {
        val m = mask ?: return
        val shade = withContext(Dispatchers.Default) {
            isEmpty = m.isEmpty
            pieces = m.pieces().size
            val alpha = m.mask().alpha
            graph.services.codec.bitmap(PixelImage(m.width, m.height, IntArray(alpha.size) { ((255 - (alpha[it].toInt() and 255)) * 176 / 255) shl 24 }))
        }
        canUndo = m.canUndo
        veil = shade
    }

    fun next() = run("cutout.cut") {
        val photo = photo ?: return@run
        val mask = mask ?: return@run
        val split = separate && pieces > 1
        val made = withContext(Dispatchers.Default) {
            (if (split) mask.pieces() else listOf(mask.mask())).mapNotNull { m -> Cutter.cut(photo, m, refined)?.let { it to m } }
        }
        if (made.isEmpty()) {
            hint = "There is nothing selected yet"
            return@run
        }
        samples = withContext(Dispatchers.Default) { made.map { it.first.image.shrunk(SAMPLE_SIDE) } }
        cuts = made
        step = CutStep.STYLE
    }

    fun back() { step = CutStep.SELECT }

    fun place() {
        val photo = photo
        if (placing || cuts.isEmpty() || photo == null) return
        placing = true
        val ready = cuts
        val look = style
        // Not tied to this screen: once asked for, the stickers are made.
        graph.scope.launch {
            try {
                val started = TimeSource.Monotonic.markNow()
                val whole: ElementTransform = previous?.let { source.transform.uncropped(it.crop) } ?: source.transform
                val at = Clock.System.now().toEpochMilliseconds()
                val top = editor.document.topZ
                val replacing = !keepPhoto || isEditing
                val made = ready.mapIndexed { i, (cut, mask) ->
                    val crop = CropRect(
                        cut.box.left / photo.width.toDouble(), cut.box.top / photo.height.toDouble(),
                        cut.box.right / photo.width.toDouble(), cut.box.bottom / photo.height.toDouble(),
                    )
                    val picture = graph.importer.keep(cut.image, lossless = false, thumbnails = true)
                    val shape = graph.importer.keep(mask.toImage(), lossless = true, thumbnails = false)
                    val content = StickerContent(picture.id, picture.width, picture.height, photoId, photo.width, photo.height, shape.id, crop, refined, look)
                    // Made now, so the sticker arrives finished instead of gaining its outline later.
                    withContext(Dispatchers.IO) { graph.pictures.file(content.pictureId) }
                    source.copy(
                        id = if (isEditing && i == 0) source.id else newId(),
                        type = StickerType.name, schemaVersion = StickerType.version,
                        transform = whole.cropped(crop),
                        z = if (replacing && i == 0) source.z else top + 1 + i,
                        content = StickerType.encode(content),
                        createdAt = if (isEditing && i == 0) source.createdAt else at, modifiedAt = at,
                    )
                }
                editor.placeStickers(source, made, keepSource = !replacing)
                graph.analytics.track("cutout.placed", documentId = editor.document.id, durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) {
                    "pieces" to made.size
                    "finish" to look.finish
                    "keep_photo" to !replacing
                }
                editor.endCutout()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                graph.analytics.error("cutout.place_failed", e, editor.document.id)
                graph.state.say("Couldn't save the sticker. Close other apps or free some space, then try again.")
            } finally {
                placing = false
            }
        }
    }

    private fun run(name: String, block: suspend () -> Unit) {
        scope.launch {
            working++
            try {
                turn.withLock { block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Running out of memory is an Error; saying so beats a button that does nothing.
                graph.analytics.error("$name.failed", e, editor.document.id)
                if (photo == null) {
                    graph.state.say("This photo couldn't be opened")
                    editor.endCutout()
                } else {
                    hint = "That didn't work. Try again."
                }
            } finally {
                working--
            }
        }
    }

    fun close() {
        scope.cancel()
        // Kept briefly, as people often cut several photos in a row; then a few hundred MB go back.
        graph.scope.launch {
            delay(RELEASE_AFTER_MS)
            if ((graph.state.screen as? com.tamrakar.collector.app.Screen.Editor)?.editor?.cutting == null) graph.segmenter?.release()
        }
    }

    companion object {
        /** Photos are cut at this size. It bounds memory; the original is kept for later. */
        const val MAX_SIDE = 1600
        const val SAMPLE_SIDE = 720
        private const val RELEASE_AFTER_MS = 45_000L
        val DefaultStyle = StickerStyle(com.tamrakar.collector.model.StickerFinish.OUTLINE, shadow = .35f)
    }
}
