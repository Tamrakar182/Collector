package com.tamrakar.collector.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.app.AppGraph
import com.tamrakar.collector.imaging.ExportFrame
import com.tamrakar.collector.imaging.ExportLook
import com.tamrakar.collector.imaging.ExportSource
import com.tamrakar.collector.imaging.ExportedPiece
import com.tamrakar.collector.model.ElementContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Proportions of the exported picture; no [ratio] means the piece's own, or whatever is typed. */
enum class ExportShape(val label: String, val ratio: Double? = null) {
    ORIGINAL("Original"), SQUARE("Square", 1.0), PORTRAIT("4:5", 4 / 5.0), STORY("9:16", 9 / 16.0), WIDE("16:9", 16 / 9.0), CUSTOM("Custom")
}

/** The export screen for one piece. Main thread only. Nothing here changes the document. */
class ExportState(private val graph: AppGraph, private val editor: EditorState, content: ElementContent) {
    private val scope = CoroutineScope(graph.scope.coroutineContext + SupervisorJob(graph.scope.coroutineContext[Job]))
    private val documentId = editor.document.id

    val canSave = graph.services.saveImage != null
    val canShare = graph.services.shareFile != null

    /** Null until the picture has been read. */
    var source by mutableStateOf<ExportSource?>(null)
        private set
    var shape by mutableStateOf(ExportShape.ORIGINAL)
        private set

    /** As typed, so either can be empty or out of range for a moment. */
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
        // Custom starts from whatever was there.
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
