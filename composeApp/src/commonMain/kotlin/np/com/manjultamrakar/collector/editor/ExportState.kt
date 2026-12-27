package np.com.manjultamrakar.collector.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.app.IO
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.AppGraph
import np.com.manjultamrakar.collector.imaging.ExportFrame
import np.com.manjultamrakar.collector.imaging.ExportLook
import np.com.manjultamrakar.collector.imaging.ExportSource
import np.com.manjultamrakar.collector.imaging.ExportedPiece
import np.com.manjultamrakar.collector.model.ElementContent
import kotlin.math.roundToInt

enum class ExportShape(val label: String, val ratio: Double? = null) {
    ORIGINAL("Original"), SQUARE("Square", 1.0), PORTRAIT("4:5", 4 / 5.0), STORY("9:16", 9 / 16.0), WIDE("16:9", 16 / 9.0), CUSTOM("Custom")
}

class ExportState(private val graph: AppGraph, private val editor: EditorState, content: ElementContent) {
    private val scope = CoroutineScope(graph.scope.coroutineContext + SupervisorJob(graph.scope.coroutineContext[Job]))
    private val documentId = editor.document.id

    val canSave = graph.services.saveImage != null
    val canShare = graph.services.shareFile != null
    val downloads = graph.services.downloads

    var source by mutableStateOf<ExportSource?>(null)
        private set
    var shape by mutableStateOf(ExportShape.ORIGINAL)
        private set

    var width by mutableStateOf("")
        private set
    var height by mutableStateOf("")
        private set
    var margin by mutableFloatStateOf(0f)
    var background by mutableStateOf<Long?>(null)
    var busy by mutableStateOf(false)
        private set

    val frame: ExportFrame? get() = ExportFrame(width.toIntOrNull() ?: 0, height.toIntOrNull() ?: 0).takeIf { it.isValid }

    init {
        scope.launch {
            val opened = try {
                graph.exporter.open(content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                graph.analytics.error("piece.open_failed", e, documentId)
                null
            }
            if (opened == null) {
                graph.state.say("Couldn't read this picture")
                editor.endExport()
            } else {
                source = opened
                choose(ExportShape.ORIGINAL)
            }
        }
    }

    private fun ratio(): Double? = if (shape == ExportShape.ORIGINAL) source?.let { it.width.toDouble() / it.height } else shape.ratio

    fun choose(next: ExportShape) {
        shape = next
        val s = source ?: return
        val frame = ExportFrame.around(s.width, s.height, ratio() ?: return)
        width = frame.width.toString()
        height = frame.height.toString()
    }

    fun typeWidth(text: String) {
        width = digits(text)
        ratio()?.let { r -> height = follow(width) { it / r } }
    }

    fun typeHeight(text: String) {
        height = digits(text)
        ratio()?.let { r -> width = follow(height) { it * r } }
    }

    private fun digits(text: String) = text.filter { it in '0'..'9' }.take(5)
    private fun follow(typed: String, other: (Int) -> Double) = typed.toIntOrNull()?.let { other(it).roundToInt().toString() } ?: ""

    fun save() {
        val save = graph.services.saveImage ?: return
        export("save") {
            withContext(Dispatchers.IO) { save(it.path, it.mime) }
            graph.state.say("Saved to Photos")
            editor.endExport()
        }
    }

    fun share() {
        val share = graph.services.shareFile ?: return
        export("share") { share(it.path, it.mime) }
    }

    private fun export(target: String, deliver: suspend (ExportedPiece) -> Unit) {
        val from = source ?: return
        val look = ExportLook(frame ?: return, margin, background)
        if (busy) return
        busy = true
        scope.launch {
            try {
                val piece = graph.exporter.export(from, look, documentId)
                graph.analytics.track("piece.exported", documentId = documentId) {
                    token("target", target)
                    "shape" to shape
                    "background" to (look.background != null)
                }
                deliver(piece)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                graph.analytics.error("piece.export_failed", e, documentId) { token("target", target) }
                graph.state.say("Couldn't export this")
            } finally {
                busy = false
            }
        }
    }

    fun close() = scope.cancel()
}
