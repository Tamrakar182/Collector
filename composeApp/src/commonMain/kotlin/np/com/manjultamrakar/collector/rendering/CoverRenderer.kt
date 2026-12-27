package np.com.manjultamrakar.collector.rendering

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.span
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.canvas.Camera
import np.com.manjultamrakar.collector.canvas.unionBounds
import np.com.manjultamrakar.collector.imaging.ImageCache
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.imaging.StickerPictures
import np.com.manjultamrakar.collector.model.StickerContent
import okio.Path

class CoverRenderer(private val graph: AppGraph) {
    private val folder = graph.services.root / "previews"

    private val renderer = CanvasRenderer(graph.registry, builtInRenderers(graph.text))

    fun path(id: String): Path = folder / id

    suspend fun save(state: DocumentState) = try {
        graph.analytics.span("cover.render", state.id, { "elements" to state.elements.size }) {
            graph.services.files.createDirectories(folder)
            val shown = state.drawOrder().filter { it.visible }.takeLast(MAX_ELEMENTS)
            val bounds = shown.unionBounds()
            if (bounds == null) {
                graph.services.files.delete(path(state.id), mustExist = false)
            } else {
                val image = ImageBitmap(SIZE, SIZE)
                val camera = Camera(viewportWidth = SIZE.toDouble(), viewportHeight = SIZE.toDouble())
                    .fitting(bounds, Camera.Insets(.0, .0, .0, .0), Double.MAX_VALUE)
                val loaded = HashMap<String, ImageBitmap?>()
                for (e in shown) {
                    val id = (graph.registry.decode(e) as? StickerContent)?.pictureId ?: continue
                    if (StickerPictures.isDerived(id) && id !in loaded) loaded[id] = graph.pictures.file(id)?.let { graph.services.codec.decode(it, ImageCache.LEVELS[1]) }
                }
                val scope = ElementScope(
                    Canvas(image),
                    images = { id, pixels ->
                        loaded.getOrPut(id) {
                            val size = ImageCache.LEVELS[if (pixels > ImageCache.LEVELS[0]) 1 else 0]
                            graph.services.codec.decode(graph.assets.thumbnail(id, size), size)
                        }
                    },
                    placeholder = Color.Gray.copy(alpha = .3f),
                    outline = Color.Gray,
                    ink = state.appearance.background?.let { inkOn(Color(it)) } ?: Color(0xFF7A7A80),
                )
                shown.forEach { renderer.drawElement(scope, camera, it) }
                graph.services.codec.encode(image, path(state.id))
            }
            graph.documents.previewSaved(state.id)
        }
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        graph.analytics.error("cover.failed", e, state.id)
    }

    fun delete(id: String) = graph.services.files.delete(path(id), mustExist = false)

    fun copy(from: String, to: String) {
        if (graph.services.files.exists(path(from))) graph.services.files.copy(path(from), path(to))
    }

    private companion object {
        const val SIZE = 640
        const val MAX_ELEMENTS = 300
    }
}
