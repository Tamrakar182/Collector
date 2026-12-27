package np.com.manjultamrakar.collector

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import np.com.manjultamrakar.collector.app.PickedPhoto
import np.com.manjultamrakar.collector.app.Screen
import np.com.manjultamrakar.collector.model.AddSource
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.LineContent
import np.com.manjultamrakar.collector.model.NoteContent
import np.com.manjultamrakar.collector.model.ShapeContent
import np.com.manjultamrakar.collector.model.ShapeKind
import np.com.manjultamrakar.collector.model.StrokeContent
import np.com.manjultamrakar.collector.model.TapeContent
import np.com.manjultamrakar.collector.model.TextContent
import np.com.manjultamrakar.collector.model.encodeCreative
import np.com.manjultamrakar.collector.storage.newId
import okio.Buffer
import okio.source
import java.io.File
import kotlin.random.Random

class DebugActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as CollectorApplication).graph
        val editor = (graph.state.screen as? Screen.Editor)?.editor
        val n = intent.getIntExtra("n", 100)
        if (editor == null) Log.w(TAG, "open a collection first") else when (intent.getStringExtra("do")) {
            "import" -> editor.importPhotos(File(cacheDir, "pics").listFiles().orEmpty().sorted().map { f -> PickedPhoto { f.source() } })
            "photos" -> editor.importPhotos(List(n) { i -> PickedPhoto { photo(i) } })
            "swatches" -> {
                val random = Random(1)
                val spread = 40.0 * kotlin.math.sqrt(n.toDouble())
                editor.add(
                    List(n) { i ->
                        CanvasElement(
                            newId(), "debug.swatch", 1,
                            ElementTransform(random.nextDouble(-spread, spread), random.nextDouble(-spread, spread), 60.0, 40.0, random.nextDouble(360.0)),
                            z = i.toDouble(), content = JsonObject(emptyMap()), createdAt = 0, modifiedAt = 0,
                        )
                    },
                    AddSource.CREATE,
                )
            }
            "creative" -> {
                val random = Random(2)
                val only = intent.getIntExtra("kind", -1)
                val spread = 90.0 * kotlin.math.sqrt(n.toDouble())
                editor.add(
                    List(n) { i ->
                        val kind = if (only < 0) i % 6 else only
                        val content = when (kind) {
                            0 -> TextContent("Piece $i")
                            1 -> NoteContent("Remember number $i")
                            2 -> ShapeContent(ShapeKind.entries[i / 6 % ShapeKind.entries.size], 0xFF3E63DD)
                            3 -> LineContent(bend = .2f)
                            4 -> TapeContent()
                            else -> StrokeContent(List(120) { k -> if (k % 2 == 0) k - 60f else 25 * kotlin.math.sin(k / 6f) })
                        }
                        val encoded = encodeCreative(content)!!
                        CanvasElement(
                            newId(), encoded.type.name, encoded.type.version,
                            ElementTransform(random.nextDouble(-spread, spread), random.nextDouble(-spread, spread), 130.0, if (kind == 4) 30.0 else 90.0, random.nextDouble(-20.0, 20.0)),
                            z = i.toDouble(), content = encoded.json, createdAt = 0, modifiedAt = 0,
                        )
                    },
                    AddSource.CREATE,
                )
            }
            "verify" -> graph.scope.launch {
                val id = editor.document.id
                val line = withContext(graph.storage) {
                    val saved = graph.documents.open(id)!!.state
                    "log=${graph.documents.rebuild(id) == saved} fromStart=${graph.documents.rebuild(id, graph.documents.operationCount(id).toInt()) == saved} " +
                        "memory=${editor.document == saved} elements=${saved.elements.size} operations=${graph.documents.operationCount(id)}"
                }
                Log.i(TAG, line)
            }
        }
        finish()
    }

    private fun photo(i: Int): Buffer {
        val random = Random(i)
        val bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(Color.HSVToColor(floatArrayOf(random.nextFloat() * 360, .5f, .95f)))
        repeat(12) {
            paint.color = Color.HSVToColor(floatArrayOf(random.nextFloat() * 360, .7f, .8f))
            canvas.drawCircle(random.nextFloat() * 1200, random.nextFloat() * 900, 40 + random.nextFloat() * 220, paint)
        }
        return Buffer().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it.outputStream()); bitmap.recycle() }
    }

    private companion object { const val TAG = "CollectorDebug" }
}
